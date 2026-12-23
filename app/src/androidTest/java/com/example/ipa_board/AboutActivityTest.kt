package com.example.ipa_board

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.ipa_board.ime.EngineSettings
import com.example.ipa_board.ipa.IpaResourceManager
import org.junit.Assert.*
import org.junit.Test

class AboutActivityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun homeOpensAboutWithPackageVersionAndLeavesSettingsUntouched() {
        val monitor = instrumentation.addMonitor(AboutActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { home ->
                val prefs = context.getSharedPreferences(SettingsConstants.PREFS_NAME, Context.MODE_PRIVATE)
                val before = prefs.all
                val engines = EngineSettings.preferences(context).all
                val installed = IpaResourceManager(context).snapshot()
                home.onActivity { it.findViewById<View>(R.id.btn_entry_about).performClick() }
                val about = instrumentation.waitForMonitorWithTimeout(monitor, 5000) as AboutActivity
                instrumentation.runOnMainSync {
                    try {
                        @Suppress("DEPRECATION")
                        val info = context.packageManager.getPackageInfo(context.packageName, 0)
                        val version = about.findViewById<TextView>(R.id.about_version).text.toString()
                        assertEquals("Version ${requireNotNull(info.versionName)}", version)
                        about.findViewById<View>(R.id.about_groups).findViewWithTag<View>(AboutNotices.IPA).performClick()
                        about.findViewById<View>(R.id.btn_back).performClick()
                        assertTrue(about.isFinishing)
                    } finally { about.finish() }
                }
                home.onActivity { assertNotNull(it.findViewById<View>(R.id.btn_entry_about)) }
                assertEquals(before, prefs.all)
                assertEquals(engines, EngineSettings.preferences(context).all)
                assertEquals(installed, IpaResourceManager(context).snapshot())
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    @Test fun linksRequestExternalDestinationsAndReportFailuresWithoutLeavingAbout() {
        ActivityScenario.launch(AboutActivity::class.java).use { screen ->
            screen.onActivity { about ->
                val error = about.findViewById<View>(R.id.about_error)
                val github = about.findViewById<Button>(R.id.about_github)
                val feedback = about.findViewById<Button>(R.id.about_feedback)
                assertEquals("PantingEYEs", github.text.toString())
                assertEquals("Feedback", feedback.text.toString())
                val requests = mutableListOf<Intent>()
                about.launchLink = { requests.add(it); throw ActivityNotFoundException() }
                github.performClick()
                assertEquals(View.VISIBLE, error.visibility)
                about.launchLink = { requests.add(it); throw SecurityException() }
                feedback.performClick()
                assertEquals(View.VISIBLE, error.visibility)
                assertFalse(about.isFinishing)
                assertEquals(listOf("https://github.com/PantingEYEs",
                    "https://github.com/PantingEYEs/IPA_Board/releases"), requests.map { it.dataString })
                assertTrue(requests.all { it.action == Intent.ACTION_VIEW && it.hasCategory(Intent.CATEGORY_BROWSABLE) })
                about.launchLink = {}
                github.performClick()
                assertEquals(View.GONE, error.visibility)
            }
        }
    }

    @Test fun allNoticeGroupsExposeTheirDocumentsOnce() {
        ActivityScenario.launch(AboutActivity::class.java).use { screen ->
            screen.onActivity { about ->
                val container = about.findViewById<LinearLayout>(R.id.about_groups)
                assertEquals(AboutNotices.groups.size * 2, container.childCount)
                val indexed = mutableListOf<String>()
                for (group in AboutNotices.groups.keys) {
                    val header = container.findViewWithTag<Button>(group)
                    assertNotNull(group, header)
                    assertEquals(about.getString(R.string.about_expand, group), header.text.toString())
                    val files = container.getChildAt(container.indexOfChild(header) + 1) as LinearLayout
                    assertEquals(View.GONE, files.visibility)
                    assertTrue(header.performClick())
                    assertEquals(View.VISIBLE, files.visibility)
                    assertEquals(about.getString(R.string.about_collapse, group), header.text.toString())
                    val paths = (0 until files.childCount).mapNotNull { files.getChildAt(it).tag as? String }
                    assertEquals(group, AboutNotices.groups.getValue(group), paths)
                    assertTrue(paths.all { files.findViewWithTag<View>(it).isShown })
                    indexed.addAll(paths)
                    assertTrue(header.performClick())
                    assertEquals(View.GONE, files.visibility)
                }
                assertEquals(AboutNotices.groups.values.flatten().toSet(), indexed.toSet())
                assertEquals(indexed.size, indexed.toSet().size)
            }
        }
    }

    @Test fun bundledNoticePagesCanBeReadAndReturningKeepsTheListPosition() {
        val monitor = instrumentation.addMonitor(AboutNoticeActivity::class.java.name, null, false)
        val path = "licenses/ONNX-Runtime-ThirdPartyNotices.txt"
        try {
            ActivityScenario.launch(AboutActivity::class.java).use { screen ->
                var scrollY = 0
                screen.onActivity { about ->
                    about.findViewById<View>(R.id.about_groups).findViewWithTag<View>("ONNX Runtime").performClick()
                }
                instrumentation.waitForIdleSync()
                screen.onActivity { about ->
                    val scroll = about.findViewById<ScrollView>(R.id.about_scroll)
                    scroll.scrollTo(0, 100)
                    scrollY = scroll.scrollY
                    assertTrue(scroll.findViewWithTag<View>(path).performClick())
                }
                val notice = instrumentation.waitForMonitorWithTimeout(monitor, 5000) as AboutNoticeActivity
                try {
                    val deadline = SystemClock.elapsedRealtime() + 5000
                    var ready = false
                    while (!ready && SystemClock.elapsedRealtime() < deadline) {
                        instrumentation.runOnMainSync { ready = notice.findViewById<View>(R.id.about_pager).isShown }
                        if (!ready) SystemClock.sleep(30)
                    }
                    assertTrue(ready)
                    val original = context.assets.open(path).bufferedReader().use { it.readText() }
                    instrumentation.runOnMainSync {
                        val body = notice.findViewById<FrameLayout>(R.id.about_body).getChildAt(0) as TextView
                        val first = body.text.toString()
                        assertTrue(first.isNotBlank())
                        notice.findViewById<View>(R.id.about_next).performClick()
                        assertTrue(original.startsWith(first + body.text))
                        notice.findViewById<View>(R.id.about_previous).performClick()
                        assertEquals(first, body.text.toString())
                        notice.findViewById<View>(R.id.btn_back).performClick()
                    }
                } finally { instrumentation.runOnMainSync { notice.finish() } }
                screen.onActivity { about ->
                    val scroll = about.findViewById<ScrollView>(R.id.about_scroll)
                    assertEquals(scrollY, scroll.scrollY)
                    assertTrue(scroll.findViewWithTag<View>(path).isShown)
                }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }
}
