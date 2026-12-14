package com.example.ipa_board

import android.content.res.Configuration
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.viewpager2.widget.ViewPager2
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class SplitSettingsTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun withPage(test: (String) -> Unit) {
        LayoutFileManager.initDefaultLayout(context)
        val before = PageGroupTestState(context)
        val file = LayoutFileManager.createLayout(context, "split-${UUID.randomUUID()}", SettingsConstants.DEFAULT_LAYOUT)
        try {
            test(file)
        } finally {
            LayoutFileManager.deleteLayout(context, file)
            before.close()
        }
    }

    private fun open(file: String) =
        ActivityScenario.launch<SplitSettingsActivity>(SplitSettingsActivity.intent(context, file))

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }

    private fun SplitSettingsActivity.control(description: String) =
        descendants(findViewById(R.id.split_layer_list)).filterIsInstance<Button>()
            .single { it.contentDescription == description }

    @Test fun pageSettingsOpensTheSelectedPagesDraft() = withPage { file ->
        val groupId = PageGroupManager.active(context).id
        PageGroupManager.setPages(context, groupId, listOf(file))
        PageGroupManager.selectPage(context, file)
        val page = LayoutFileManager.loadLayout(context, file)!!
        ActivityScenario.launch(KeyboardPageActivity::class.java).use { scene ->
            scene.onActivity { it.findViewById<ViewPager2>(R.id.view_pager).setCurrentItem(1, false) }
            onView(withId(R.id.btn_page_split)).perform(scrollTo(), click())
            onView(withId(R.id.split_page_title)).check(matches(withText(context.getString(R.string.split_title, page.name))))
            onView(withId(R.id.split_cancel)).perform(click())
        }
        assertEquals(page, LayoutFileManager.loadLayout(context, file))
    }

    @Test fun zeroLayersSurviveSaveRecreateAndReopenWithoutLosingOtherEdits() = withPage { file ->
        val original = LayoutFileManager.loadLayout(context, file)!!
        open(file).use { scene ->
            scene.onActivity { activity ->
                val add = activity.findViewById<Button>(R.id.split_add_keyboard)
                assertEquals(View.GONE, add.visibility)
                assertFalse(activity.control("Background 0 · Raise layer").isEnabled)
                activity.findViewById<CheckBox>(R.id.split_enabled).performClick()
                val blankGestures = activity.findViewById<CheckBox>(R.id.split_blank_area_gestures)
                assertFalse(blankGestures.isChecked)
                blankGestures.performClick()
                activity.findViewById<EditText>(R.id.split_threshold_value).setText("710")
                activity.control("Keyboard 1 · Remove").performClick()
                assertEquals(View.VISIBLE, add.visibility)
                assertNotNull(activity.control("Keyboard 1 · Position · Right"))
                add.performClick()
                assertNotNull(activity.control("Keyboard 2 · Position · Left"))
                assertEquals(View.GONE, add.visibility)
                activity.control("Keyboard 1 · Raise layer").performClick()
                assertNotNull(activity.control("Keyboard 2 · Position · Right"))
                activity.control("Keyboard 2 · Remove").performClick()
                activity.control("Keyboard 1 · Remove").performClick()
            }
            scene.recreate()
            scene.onActivity { activity ->
                assertTrue(activity.findViewById<CheckBox>(R.id.split_enabled).isChecked)
                assertTrue(activity.findViewById<CheckBox>(R.id.split_blank_area_gestures).isChecked)
                assertEquals("710", activity.findViewById<EditText>(R.id.split_threshold_value).text.toString())
                // An independent key edit while the settings draft is open must survive Save.
                LayoutFileManager.saveLayout(context, file, original.withKeyText(0, 0, "other edit"))
                activity.findViewById<Button>(R.id.split_save_page).performClick()
            }
        }
        val saved = LayoutFileManager.loadLayout(context, file)!!
        assertEquals("other edit", saved.rows[0].slots[0].text)
        assertEquals(SplitLayoutConfig(enabled = true, thresholdDp = 710.0, layers = emptyList(),
            allowBlankAreaGestures = true), saved.split)
        open(file).use { scene -> scene.onActivity { activity ->
            val add = activity.findViewById<Button>(R.id.split_add_keyboard)
            assertEquals(View.VISIBLE, add.visibility)
            val blankGestures = activity.findViewById<CheckBox>(R.id.split_blank_area_gestures)
            assertTrue(blankGestures.isChecked)
            blankGestures.performClick()
            add.performClick()
            assertNotNull(activity.control("Keyboard 1 · Position · Left"))
            activity.findViewById<Button>(R.id.split_cancel).performClick()
        } }
        assertEquals(saved.split, LayoutFileManager.loadLayout(context, file)!!.split)
    }

    private fun awaitLandscapeEditor() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            var ready = false
            instrumentation.runOnMainSync {
                val editor = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<SplitLayerEditorActivity>().singleOrNull()
                if (editor != null && editor.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    val decor = editor.window.decorView
                    ready = decor.width > decor.height && descendants(decor).filterIsInstance<Button>()
                        .any { it.isEnabled && it.text == context.getString(R.string.split_editor_apply) }
                }
            }
            if (ready) return
            SystemClock.sleep(30)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("Layer editor did not become ready in landscape")
    }

    private fun pressInLandscapeEditor(label: Int) {
        awaitLandscapeEditor()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val editor = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<SplitLayerEditorActivity>().single()
            val button = descendants(editor.window.decorView).filterIsInstance<Button>()
                .single { it.text == editor.getString(label) }
            assertTrue(button.isEnabled && button.isShown)
            assertTrue(button.performClick())
            if (label == R.string.split_editor_width_reset) assertFalse(button.isEnabled)
        }
    }

    private fun SplitSettingsActivity.assertUncroppedWidth(widthLabel: String) {
        val expected = getString(R.string.split_full_width, widthLabel)
        assertTrue("Expected the page draft to display $expected",
            descendants(findViewById(R.id.split_layer_list)).filterIsInstance<TextView>().any { it.text == expected })
    }

    @Test fun landscapeEditorReturnsToPageDraftAndRequiresPageSave() = withPage { file ->
        val page = LayoutFileManager.loadLayout(context, file)!!
        val initial = SplitLayoutConfig(enabled = true, allowBlankAreaGestures = true,
            layers = listOf(SplitLayer(widthDp = 311.0)))
        LayoutFileManager.saveLayout(context, file, page.copy(split = initial))
        open(file).use { scene ->
            scene.onActivity { it.control("Keyboard 1 · Adaptive width").performClick() }
            pressInLandscapeEditor(R.string.split_editor_width_reset)
            pressInLandscapeEditor(R.string.split_editor_cancel)
            scene.onActivity {
                it.assertUncroppedWidth(it.getString(R.string.split_custom_width, 311.0))
                it.control("Keyboard 1 · Adaptive width").performClick()
            }
            pressInLandscapeEditor(R.string.split_editor_width_reset)
            pressInLandscapeEditor(R.string.split_editor_apply)
            assertEquals(initial, LayoutFileManager.loadLayout(context, file)!!.split)
            scene.onActivity { settings ->
                settings.assertUncroppedWidth(settings.getString(R.string.split_auto_page_width))
                val save = settings.findViewById<Button>(R.id.split_save_page)
                assertTrue(save.isEnabled && save.isShown)
                assertTrue(save.performClick())
                assertTrue(settings.isFinishing)
            }
        }
        val saved = LayoutFileManager.loadLayout(context, file)!!.split
        assertEquals(initial.copy(layers = listOf(SplitLayer())), saved)
    }

    @Test fun pageFileRoundTripRetainsIndependentCropAndBindings() = withPage { file ->
        val original = LayoutFileManager.loadLayout(context, file)!!
        assertFalse(original.split.enabled)
        val legacySplit = SplitLayoutConfig(enabled = true).toJson().apply { remove("allowBlankAreaGestures") }
        assertFalse(SplitLayoutConfig.fromJson(legacySplit).allowBlankAreaGestures)
        val config = SplitLayoutConfig(enabled = true, allowBlankAreaGestures = true, layers = listOf(
            SplitLayer(position = SplitPosition.CENTER, widthDp = 300.0, snap = false)
                .withCrop(-50.0, 340.0, 300.0)))
        val content = original.copy(split = config).toJson()
        val imported = LayoutFileManager.importLayout(context, content.byteInputStream(), "split-import-${UUID.randomUUID()}")
        try {
            val result = LayoutFileManager.loadLayout(context, imported)!!
            assertEquals(original.rows, result.rows)
            assertEquals(config, result.split)
            assertEquals(SplitSpan(-50.0, 340.0), result.split.layers.single().cropRange(300.0))
            assertEquals(original.split, LayoutFileManager.loadLayout(context, file)!!.split)
        } finally {
            LayoutFileManager.deleteLayout(context, imported)
        }
    }
}
