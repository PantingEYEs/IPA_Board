package com.example.ipa_board.ime

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.drawable.toDrawable
import com.example.ipa_board.R

/** One non-focusable Status menu. Switching tabs only browses the options. */
internal class CandidateFilterMenu(
    private val context: Context,
    height: Int,
    private val scope: FilterScope,
    private val filters: CandidateFilters,
    private val source: (String) -> List<Candidate>,
    private val select: (CandidateFilter?, String?, ToneChoice?) -> Unit,
) {
    private val languages = scope.kinds.map { it.language }.distinct()
    private var language = filters.language ?: languages.first()
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply { addView(body) }
    private val tabs = LinearLayout(context)
    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.rgb(28, 28, 30))
        addView(tabs)
        addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }
    val popup = PopupWindow(root, -1, height, false).apply {
        isOutsideTouchable = true
        setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
    }
    var tones: Map<Char, ToneChoice> = emptyMap()

    private fun dp(value: Int) = (context.resources.displayMetrics.density * value).toInt()

    private fun LinearLayout.button(label: String, selected: Boolean = false, enabled: Boolean = true,
                                    description: String = label, action: () -> Unit) {
        val tab = this === tabs
        addView(TextView(context).apply {
            text = label
            contentDescription = description
            gravity = Gravity.CENTER
            textSize = 14f
            setPadding(dp(7), 0, dp(7), 0)
            minWidth = dp(40)
            setTextColor(if (selected) Color.BLACK else Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(7).toFloat()
                setColor(if (selected) Color.WHITE else Color.rgb(52, 52, 55))
            }
            isSelected = selected
            setOnClickListener { if (popup.isShowing) action() }
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.35f
        }, LinearLayout.LayoutParams(if (tab) 0 else -2, dp(38), if (tab) 1f else 0f).apply {
            setMargins(dp(2), dp(3), dp(2), dp(3))
        })
    }

    private fun row(title: String, build: LinearLayout.() -> Unit) {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(context).apply {
            text = title
            textSize = 13f
            setTextColor(Color.LTGRAY)
            setPadding(dp(8), 0, 0, 0)
        }, dp(72), -2)
        val buttons = LinearLayout(context).apply(build)
        row.addView(HorizontalScrollView(context).apply { addView(buttons) })
        body.addView(row)
    }

    fun refresh(indexFailed: Boolean) {
        tabs.removeAllViews()
        tabs.button(context.getString(R.string.terra_tone_all), filters.language == null) {
            popup.dismiss()
            select(null, null, null)
        }
        for (id in languages) {
            val title = when (id) { "ZH" -> "中文"; "JA" -> "日本語"; else -> "EN" }
            tabs.button(title, language == id) {
                language = id
                scroll.scrollTo(0, 0)
                refresh(indexFailed)
            }
        }
        tabs.button("Done") { popup.dismiss() }
        body.removeAllViews()
        val candidates = source(language)
        for (kind in scope.kinds.filter { it.language == language }) {
            val chosen = filters.value(kind)
            val pool = filters.matching(candidates, except = kind)
            fun LinearLayout.option(value: String, label: String = value, valid: Boolean = true) {
                button(label, chosen == value, chosen == value || valid) {
                    popup.dismiss()
                    select(kind, value.takeUnless { it == chosen }, null)
                }
            }
            when (kind) {
                CandidateFilter.TONE -> row(context.getString(R.string.terra_tone_title)) {
                    val labels = resources.getStringArray(R.array.terra_tones)
                    TerraTone.MARKS.forEachIndexed { i, mark ->
                        val choice = tones[mark]
                        val current = chosen == mark.toString()
                        val enabled = choice != null && filters.matching(choice.candidates, kind).isNotEmpty()
                        button(labels[i], current, current || enabled) {
                            popup.dismiss()
                            if (current) select(kind, null, null) else select(kind, mark.toString(), choice)
                        }
                    }
                }
                CandidateFilter.SCRIPT -> row("Script") {
                    for (value in listOf("简", "繁")) option(value, valid = pool.any { filters.matches(it, kind, value) })
                }
                CandidateFilter.JAPANESE -> row("Script") {
                    for (value in listOf("ひらがな", "カタカナ", "漢字"))
                        option(value, valid = pool.any { filters.matches(it, kind, value) })
                }
                CandidateFilter.ENGLISH -> row("Match") {
                    for (match in scope.english) option(match.name, match.name.lowercase().replaceFirstChar { it.uppercase() },
                        pool.any { it.kind == match })
                }
                CandidateFilter.STROKE -> {
                    if (filters.index == null) {
                        row("筆順") { button(if (indexFailed) "Unavailable" else "Loading…", enabled = false) {} }
                        continue
                    }
                    val prefix = chosen.orEmpty()
                    row("筆順") {
                        button("⌫", enabled = prefix.isNotEmpty(), description = "Remove last stroke") {
                            select(kind, prefix.dropLast(1).ifEmpty { null }, null)
                        }
                        HanFilterIndex.CODES.forEachIndexed { i, code ->
                            val next = prefix + code
                            button(HanFilterIndex.SYMBOLS[i].toString(), enabled = pool.any { filters.matches(it, kind, next) }) {
                                select(kind, next, null)
                            }
                        }
                    }
                    if (prefix.isNotEmpty()) row("已選") {
                        button(HanFilterIndex.symbols(prefix), selected = true, description = "Clear strokes") {
                            select(kind, null, null)
                        }
                    }
                }
                CandidateFilter.RADICAL -> if (filters.index != null) row("部首") {
                    val values = pool.flatMap { filters.han(it.text)?.radicals.orEmpty() }
                    (listOfNotNull(chosen) + values).distinct().forEach { option(it) }
                }
                CandidateFilter.TOTAL -> if (filters.index != null) row("總筆畫") {
                    val values = pool.flatMap { filters.han(it.text)?.totals.orEmpty() }
                    (listOfNotNull(chosen?.toInt()) + values).distinct().sorted().forEach { option(it.toString()) }
                }
            }
        }
    }
}
