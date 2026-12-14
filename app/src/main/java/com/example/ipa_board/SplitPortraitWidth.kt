package com.example.ipa_board

import android.content.Context
import android.content.res.Configuration
import android.view.WindowManager

/** The automatic layer width comes from the IME window; a miniature preview must never set it. */
internal object SplitPortraitWidth {
    @Suppress("DEPRECATION")
    private fun sampleKey(context: Context): String {
        val configuration = context.resources.configuration
        val display = context.getSystemService(WindowManager::class.java).defaultDisplay
        return "${display.displayId}:${configuration.densityDpi}:${configuration.smallestScreenWidthDp}"
    }

    fun resolve(context: Context): Float {
        val resources = context.resources
        val configuration = resources.configuration
        val shortSideDp = minOf(configuration.screenWidthDp, configuration.screenHeightDp)
        val metrics = resources.displayMetrics
        val fallback = if (shortSideDp > 0) shortSideDp.toFloat()
            else (minOf(metrics.widthPixels, metrics.heightPixels) / metrics.density).coerceAtLeast(1f)
        return context.getSharedPreferences("split_portrait_width", Context.MODE_PRIVATE)
            .getFloat(sampleKey(context), fallback)
    }

    fun record(context: Context, widthPx: Int) {
        val resources = context.resources
        if (widthPx <= 0 || resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) return
        val value = widthPx / resources.displayMetrics.density
        val prefs = context.getSharedPreferences("split_portrait_width", Context.MODE_PRIVATE)
        val key = sampleKey(context)
        if (prefs.getFloat(key, 0f) != value) prefs.edit().putFloat(key, value).apply()
    }
}
