package com.example.ipa_board

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

object KeyboardRenderer {

    fun render(context: Context, container: ViewGroup, layout: KeyboardLayout, heightPx: Int, symbolColor: Int,
        popupBgColor: Int = Color.WHITE,
        popupSymbolColor: Int = Color.BLACK,
        shiftState: ShiftState = ShiftState.OFF,
        ctrlEnabled: Boolean = false,
        showUnassignedPlaceholders: Boolean = false,
        showKeyPreview: Boolean = false,
        fontSizeSp: Int = SettingsConstants.DEFAULT_KEYBOARD_FONT_SIZE,
        showGrid: Boolean = true,
        remoteKeyboardEnabled: Boolean = false,
        useSplit: Boolean = true,
        splitReferenceWidthDp: Float? = null,
        onKeyQuickSwipeItemClick: ((Int, Int, KeySlot, LongPressItem) -> Unit)? = null,
        onKeyLongItemClick: ((Int, Int, KeySlot, LongPressItem) -> Unit)? = null,
        onKeyLongClick: ((Int, Int, KeySlot) -> Unit)? = null,
        onKeyClick: ((Int, Int, KeySlot) -> Unit)? = null
    ) {
        container.removeAllViews()
        val shiftEnabled = shiftState != ShiftState.OFF
        
        fun createKey(rowIndex: Int, columnIndex: Int, slot: KeySlot): View {
            val capsLocked = slot.action == KeyAction.SHIFT && shiftState == ShiftState.CAPS_LOCK
            val functionLabel = if (capsLocked) context.getString(R.string.caps_lock_label) else slot.action.keyLabel
            val active = (slot.action == KeyAction.SHIFT && shiftEnabled) ||
                (slot.action == KeyAction.CTRL && ctrlEnabled) ||
                (slot.action == KeyAction.REMOTE_KEYBOARD && remoteKeyboardEnabled)
            val slotView = FrameLayoutWithBorder(context, symbolColor, active, showGrid).apply {
                isSelected = active
                if (slot.action == KeyAction.SHIFT) {
                    stateDescription = context.getString(when (shiftState) {
                        ShiftState.OFF -> R.string.shift_state_off
                        ShiftState.SINGLE -> R.string.shift_state_once
                        ShiftState.CAPS_LOCK -> R.string.caps_lock_label
                    })
                } else if (slot.action == KeyAction.REMOTE_KEYBOARD) {
                    stateDescription = context.getString(if (remoteKeyboardEnabled)
                        R.string.remote_keyboard_on else R.string.remote_keyboard_off)
                }
                multifunctionMode = slot.multifunctionMode
                popupConfiguration = slot.popupConfiguration
                previewEnabled = showKeyPreview
                this.popupBgColor = popupBgColor
                this.popupSymbolColor = popupSymbolColor
                this.shiftEnabled = shiftEnabled
                this.ctrlEnabled = ctrlEnabled
                tapPreview = when {
                    slot.action != KeyAction.TEXT -> functionLabel
                    slot.text == " " -> "␣"
                    slot.text == "\n" -> "↵"
                    slot.text == "\t" -> "⇥"
                    else -> slot.displayText(shiftEnabled)
                }.let { if (ctrlEnabled && slot.action == KeyAction.TEXT) "Ctrl+$it" else it }
                longPressItems = slot.effectiveLongPressItems
                longPressDefaultIndex = slot.effectiveLongPressDefaultIndex
                swipeLeftItem = slot.effectiveSwipeLeftItem
                swipeRightItem = slot.effectiveSwipeRightItem
                val firstItem = slot.defaultLongPressItem
                holdPreview = firstItem?.previewText(shiftEnabled, ctrlEnabled) ?: when {
                    slot.longPressAction != KeyAction.TEXT -> slot.longPressAction.keyLabel
                    slot.longPressText == " " -> "␣"
                    slot.longPressText == "\n" -> "↵"
                    slot.longPressText == "\t" -> "⇥"
                    else -> slot.longPressText
                }.let { if (ctrlEnabled && slot.longPressAction == KeyAction.TEXT && slot.longPressText.isNotEmpty()) "Ctrl+$it" else it }
            }

            val unassigned = slot.action == KeyAction.TEXT && slot.text.isEmpty()
            val label = when {
                capsLocked -> functionLabel
                unassigned && !showUnassignedPlaceholders -> ""
                else -> slot.displayText(shiftEnabled)
            }
            val textView = TextView(context).apply {
                textSize = fontSizeSp.coerceIn(SettingsConstants.MIN_KEYBOARD_FONT_SIZE, SettingsConstants.MAX_KEYBOARD_FONT_SIZE).toFloat()
                text = label + if (active) " •" else ""
                setTypeface(null, if (capsLocked) Typeface.BOLD else Typeface.NORMAL)
                maxLines = 2
                gravity = Gravity.CENTER
                setTextColor(symbolColor)
            }

            val description = when {
                unassigned -> "unassigned"
                slot.action == KeyAction.TEXT -> slot.displayText(shiftEnabled)
                else -> slot.action.title
            }
            slotView.contentDescription = "Row ${rowIndex + 1}, key ${columnIndex + 1}: $description" +
                if (active) ", active" else ""
            if (onKeyClick != null) {
                slotView.isFocusable = true
                slotView.setOnClickListener { onKeyClick(rowIndex, columnIndex, slot) }
            }
            if (onKeyQuickSwipeItemClick != null) {
                slotView.onSwipeLeftItemClick = { item ->
                    onKeyQuickSwipeItemClick(rowIndex, columnIndex, slot, item)
                }
                slotView.onSwipeRightItemClick = { item ->
                    onKeyQuickSwipeItemClick(rowIndex, columnIndex, slot, item)
                }
            }
            val popupMode = slot.multifunctionMode == MultifunctionMode.POPUP
            if ((onKeyLongItemClick != null || onKeyLongClick != null) && (slot.hasLongPress || popupMode)) {
                slotView.onLongPressItemClick = { item ->
                    if (onKeyLongItemClick != null) {
                        onKeyLongItemClick(rowIndex, columnIndex, slot, item)
                    } else {
                        onKeyLongClick?.invoke(rowIndex, columnIndex, slot)
                    }
                }
                slotView.setOnLongClickListener {
                    val firstItem = slot.defaultLongPressItem ?: LongPressItem(text = slot.longPressText, action = slot.longPressAction)
                    if (onKeyLongItemClick != null) {
                        onKeyLongItemClick(rowIndex, columnIndex, slot, firstItem)
                    } else {
                        onKeyLongClick?.invoke(rowIndex, columnIndex, slot)
                    }
                    true
                }
            }
            slotView.repeatForItem = { item ->
                if (item.action.repeatsWhileHeld) {
                    { slotView.onLongPressItemClick?.invoke(item); Unit }
                } else null
            }
            if (!popupMode && slot.defaultLongPressItem?.action?.repeatsWhileHeld == true) {
                slotView.onLongPressRepeat = {
                    val firstItem = slot.defaultLongPressItem ?: LongPressItem(text = slot.longPressText, action = slot.longPressAction)
                    if (onKeyLongItemClick != null) {
                        onKeyLongItemClick(rowIndex, columnIndex, slot, firstItem)
                    } else {
                        onKeyLongClick?.invoke(rowIndex, columnIndex, slot)
                    }
                }
            }
            slotView.addView(textView, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ))
            if (slot.hasLongPress && !popupMode) {
                val firstItem = slot.defaultLongPressItem
                // The persistent corner label shows the symbol, independently of Ctrl input mode.
                val longPressLabel = firstItem?.previewText(shiftEnabled)
                    ?: if (slot.longPressAction != KeyAction.TEXT) slot.longPressAction.keyLabel else slot.longPressText
                val longPressDesc = slot.effectiveLongPressItems.joinToString(", ") { it.description() }.ifEmpty {
                    if (slot.longPressAction != KeyAction.TEXT) slot.longPressAction.title else slot.longPressText
                }
                slotView.contentDescription = "${slotView.contentDescription}, long press: $longPressDesc"
                slotView.addView(TextView(context).apply {
                    text = longPressLabel
                    textSize = fontSizeSp.coerceIn(SettingsConstants.MIN_KEYBOARD_FONT_SIZE, SettingsConstants.MAX_KEYBOARD_FONT_SIZE) * 9f / SettingsConstants.DEFAULT_KEYBOARD_FONT_SIZE
                    setTextColor(symbolColor)
                    alpha = 0.65f
                    maxLines = 1
                    gravity = Gravity.CENTER
                }, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL
                ).apply {
                    topMargin = (2 * context.resources.displayMetrics.density).toInt()
                })
            }
            return slotView
        }

        val density = context.resources.displayMetrics.density.toDouble()
        var referenceWidth = Double.NaN
        var portraitWidth = Double.NaN
        var regionsByRow = emptyMap<Int, List<SplitKeyRegion>>()
        fun splitRow(pixelWidth: Int, row: Int): List<SplitKeyRegion>? {
            val width = splitReferenceWidthDp?.toDouble() ?: (pixelWidth / density)
            if (!layout.split.isActive(width)) return null
            val portrait = SplitPortraitWidth.resolve(context).toDouble()
            if (width != referenceWidth || portrait != portraitWidth) {
                regionsByRow = SplitLayoutGeometry.keys(layout, width, portrait).groupBy { it.row }
                referenceWidth = width
                portraitWidth = portrait
            }
            return regionsByRow[row].orEmpty()
        }

        val totalWeight = layout.rows.sumOf { it.heightWeight.toDouble() }.toFloat()
        for ((rowIndex, row) in layout.rows.withIndex()) {
            val renderKey = { column: Int -> createKey(rowIndex, column, row.slots[column]) }
            val view = if (useSplit && layout.split.enabled) {
                SplitRow(context, row, renderKey, { width -> splitRow(width, rowIndex) },
                    { width -> width / referenceWidth })
            } else LinearLayout(context).apply { addOrdinaryKeys(row, renderKey) }
            container.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                rowHeight(row.heightWeight, totalWeight, heightPx)))
        }
    }

    internal fun resizeRows(container: ViewGroup, layout: KeyboardLayout, heightPx: Int) {
        val totalWeight = layout.rows.sumOf { it.heightWeight.toDouble() }.toFloat()
        layout.rows.forEachIndexed { index, row ->
            val child = container.getChildAt(index)
            val params = child.layoutParams
            val height = rowHeight(row.heightWeight, totalWeight, heightPx)
            if (params.height != height) {
                params.height = height
                child.layoutParams = params
            }
        }
    }

    private fun rowHeight(weight: Float, totalWeight: Float, heightPx: Int): Int =
        if (totalWeight > 0) (weight / totalWeight * heightPx).toInt() else ViewGroup.LayoutParams.WRAP_CONTENT

    private fun LinearLayout.addOrdinaryKeys(row: RowLayout, makeKey: (Int) -> View) {
        row.slots.forEachIndexed { column, slot ->
            addView(makeKey(column), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, slot.widthWeight))
        }
    }

    /** The measured host width drives layout in multi-window as well as after rotation. */
    private class SplitRow(
        context: Context,
        val row: RowLayout,
        val makeKey: (Int) -> View,
        val regionsAt: (Int) -> List<SplitKeyRegion>?,
        val pixelsPerDp: (Int) -> Double
    ) : LinearLayout(context) {
        private var lastWidth = -1
        private var lastRegions: List<SplitKeyRegion>? = null

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val regions = regionsAt(width)
            if (width != lastWidth || regions !== lastRegions) {
                // Removing an active key also cancels its repeats and dismisses its popup.
                removeAllViewsInLayout()
                if (regions == null) {
                    layoutDirection = LAYOUT_DIRECTION_INHERIT
                    addOrdinaryKeys(row, makeKey)
                } else {
                    layoutDirection = LAYOUT_DIRECTION_LTR
                    val scale = pixelsPerDp(width)
                    var previousRight = 0
                    for (region in regions.sortedBy { it.left }) {
                        val left = (region.left * scale).roundToInt()
                        val right = (region.right * scale).roundToInt()
                        if (right <= left) continue
                        val params = LayoutParams(right - left, LayoutParams.MATCH_PARENT)
                        params.leftMargin = left - previousRight
                        addView(makeKey(region.column), params)
                        previousRight = right
                    }
                }
                lastWidth = width
                lastRegions = regions
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    private class FrameLayoutWithBorder(context: Context, symbolColor: Int, active: Boolean, showGrid: Boolean) : KeyPreviewFrameLayout(context) {
        init {
            val border = GradientDrawable().apply {
                setColor(if (active) Color.argb(65, Color.red(symbolColor), Color.green(symbolColor), Color.blue(symbolColor)) else Color.TRANSPARENT)
                val alphaColor = Color.argb(
                    30, 
                    Color.red(symbolColor), 
                    Color.green(symbolColor), 
                    Color.blue(symbolColor)
                )
                setStroke(if (showGrid) 1 else 0, alphaColor)
            }
            background = border
        }
    }
}
