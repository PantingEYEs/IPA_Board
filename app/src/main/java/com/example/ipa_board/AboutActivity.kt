package com.example.ipa_board

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.net.toUri
import androidx.core.view.isEmpty
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.ipa_board.ipa.IpaResourceManager
import org.json.JSONObject
import kotlin.concurrent.thread

private const val NOTICE_PATH = "notice_path"

private fun Activity.aboutBody(): FrameLayout {
    setContentView(R.layout.activity_about)
    ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.about_root)) { view, insets ->
        val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val padding = (16 * resources.displayMetrics.density).toInt()
        view.setPadding(safe.left + padding, safe.top, safe.right + padding, safe.bottom)
        insets
    }
    findViewById<View>(R.id.btn_back).setOnClickListener { finish() }
    return findViewById(R.id.about_body)
}

class AboutActivity : Activity() {
    internal var launchLink: (Intent) -> Unit = { startActivity(it) }
    private val expanded = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        layoutInflater.inflate(R.layout.about_overview, aboutBody(), true)
        val version = installedVersion {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName
        }
        findViewById<TextView>(R.id.about_version).text = version?.let { getString(R.string.about_version, it) }
            ?: getString(R.string.about_version_missing)
        findViewById<View>(R.id.about_github).setOnClickListener { open(AboutLink.PROFILE) }
        findViewById<View>(R.id.about_feedback).setOnClickListener { open(AboutLink.FEEDBACK) }

        val container = findViewById<LinearLayout>(R.id.about_groups)
        for (group in AboutNotices.groups.keys) {
            val header = Button(this).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                tag = group
            }
            val files = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            container.addView(header)
            container.addView(files)
            fun show(visible: Boolean) {
                if (visible) {
                    expanded.add(group)
                    if (files.isEmpty()) populate(group, files)
                } else expanded.remove(group)
                header.text = getString(if (visible) R.string.about_collapse else R.string.about_expand, group)
                files.visibility = if (visible) View.VISIBLE else View.GONE
            }
            show(savedInstanceState?.getStringArrayList("expanded")?.contains(group) == true)
            header.setOnClickListener { show(group !in expanded) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("expanded", ArrayList(expanded))
        super.onSaveInstanceState(outState)
    }

    private fun open(link: AboutLink) {
        val error = findViewById<View>(R.id.about_error)
        error.visibility = View.GONE
        try {
            launchLink(Intent(Intent.ACTION_VIEW, link.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            error.visibility = View.VISIBLE
        } catch (_: SecurityException) {
            error.visibility = View.VISIBLE
        }
    }

    private fun populate(group: String, files: LinearLayout) {
        if (group == AboutNotices.IPA) {
            val versions = TextView(this).apply {
                setTextColor(getColor(R.color.management_text_secondary))
                setText(R.string.about_loading)
            }
            files.addView(versions)
            thread(name = "About-IPA") {
                val bundled = runCatching {
                    val client = JSONObject(assets.open(AboutNotices.CLIENT).bufferedReader().use { it.readText() })
                    getString(R.string.about_ipa_versions, client.getString("engineVersion"), client.getString("dictionaryVersion"))
                }.getOrNull()
                // Snapshot only. Opening About must never install or initialize an engine.
                val installed = runCatching { IpaResourceManager(this).snapshot() }.getOrNull()
                val active = installed?.let { getString(R.string.about_ipa_active, it.engineVersion, it.dictionaryVersion) }
                    ?: getString(R.string.about_ipa_missing)
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) versions.text = listOfNotNull(bundled, active).joinToString("\n")
                }
            }
        }
        for (path in AboutNotices.groups.getValue(group)) {
            files.addView(Button(this).apply {
                tag = path
                text = path.removePrefix("licenses/").removePrefix("engines/ipa/bundled/")
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(getColor(R.color.management_text_secondary))
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener {
                    startActivity(Intent(this@AboutActivity, AboutNoticeActivity::class.java).putExtra(NOTICE_PATH, path))
                }
            })
        }
    }
}

class AboutNoticeActivity : Activity() {
    private var page = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = aboutBody()
        val path = intent.getStringExtra(NOTICE_PATH) ?: return finish()
        findViewById<TextView>(R.id.about_heading).text = path.substringAfterLast('/')
        val body = TextView(this).apply {
            setTextColor(getColor(R.color.management_text))
            setText(R.string.about_loading)
            setTextIsSelectable(true)
        }
        container.addView(body)
        page = savedInstanceState?.getInt("page") ?: 0
        thread(name = "About-notice") {
            val pages = AboutNotices.load(path) { name -> assets.open(name).use { it.readBytes() } }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                if (pages.isEmpty()) {
                    body.setText(R.string.about_unavailable)
                    return@runOnUiThread
                }
                val previous = findViewById<Button>(R.id.about_previous)
                val next = findViewById<Button>(R.id.about_next)
                val scroll = findViewById<ScrollView>(R.id.about_scroll)
                fun display(index: Int) {
                    page = index.coerceIn(pages.indices)
                    // Plain text only, including upstream HTML. Never execute scripts or follow links.
                    body.text = pages[page]
                    previous.isEnabled = page > 0
                    next.isEnabled = page < pages.lastIndex
                    findViewById<TextView>(R.id.about_page).text = getString(R.string.about_page, page + 1, pages.size)
                    scroll.scrollTo(0, 0)
                }
                if (pages.size > 1) findViewById<View>(R.id.about_pager).visibility = View.VISIBLE
                previous.setOnClickListener { display(page - 1) }
                next.setOnClickListener { display(page + 1) }
                display(page)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page", page)
        super.onSaveInstanceState(outState)
    }
}
