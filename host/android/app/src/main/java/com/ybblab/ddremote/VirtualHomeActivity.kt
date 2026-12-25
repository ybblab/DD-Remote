// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat

/**
 * The home screen of the isolated virtual display. Android gives a virtual display no launcher of its own, so this
 * draws one: the chosen wallpaper, a centred head that reads in three steps (the date as a label, the time as the
 * one large figure, the device's name as a footnote) kept well clear of the top edge, a frosted search pill, and every allowed app as a full-colour icon with a one-line
 * label in pages. What this desktop is gets explained once by the controller, in a dialog.
 * It also keeps the display non-empty and is the target of the Home key.
 */
class VirtualHomeActivity : Activity() {
    private val app get() = application as RemoteApp
    private lateinit var deviceView: TextView
    private lateinit var searchContainer: LinearLayout
    private lateinit var searchIcon: ImageView
    private lateinit var emptyView: TextView
    private lateinit var pager: AppPager
    private lateinit var search: EditText
    private lateinit var uiPrefs: SharedPreferences
    private var entries: List<AppEntry> = emptyList()
    private var receiverRegistered = false

    private val policyListener = AppPolicyStore.PolicyListener {
        runOnUiThread { renderApps() }
    }

    private val wallpaperListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "virtual_wallpaper") runOnUiThread { applyWallpaper() }
    }

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ACTION_CLOSE) {
                finishAndRemoveTask()
            }
        }
    }

    private data class AppEntry(
        val label: String,
        val component: ComponentName,
        val icon: Drawable?,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uiPrefs = getSharedPreferences("ui", Context.MODE_PRIVATE)
        applyWallpaper()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false

        val compact = resources.configuration.screenHeightDp in 1..479
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(if (compact) 28 else 64), dp(20), dp(10))
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                view.setPadding(dp(20), bars.top + dp(if (compact) 20 else 44), dp(20), bars.bottom + dp(10))
                insets
            }
        }

        val shadow = Color.argb(72, 12, 24, 42)
        root.addView(TextClock(this).apply {
            val rawPattern = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEMMMMd")
            val pattern = formatDateWeekdayPattern(rawPattern)
            format12Hour = pattern
            format24Hour = pattern
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.01f
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(Color.argb(230, 255, 255, 255))
            setShadowLayer(dp(5).toFloat(), 0f, dp(1).toFloat(), shadow)
            includeFontPadding = false
        })
        root.addView(TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "H:mm"
            textSize = if (compact) 52f else 76f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            letterSpacing = -0.035f
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(Color.WHITE)
            setShadowLayer(dp(6).toFloat(), 0f, dp(1).toFloat(), shadow)
            includeFontPadding = false
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        deviceView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            setTextColor(Color.argb(184, 255, 255, 255))
            setShadowLayer(dp(4).toFloat(), 0f, dp(1).toFloat(), shadow)
        }
        root.addView(deviceView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(if (compact) 6 else 10)
        })
        updateDeviceName()

        searchContainer = searchBox()
        val searchWidth = if (resources.configuration.screenWidthDp > 500) dp(460) else ViewGroup.LayoutParams.MATCH_PARENT
        root.addView(searchContainer, LinearLayout.LayoutParams(searchWidth, dp(40)).apply {
            topMargin = dp(if (compact) 16 else 30)
            bottomMargin = dp(if (compact) 10 else 14)
        })

        emptyView = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(Color.argb(225, 255, 255, 255))
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), Color.argb(72, 12, 24, 42))
            setPadding(dp(8), dp(12), dp(8), 0)
            visibility = android.view.View.GONE
        }
        root.addView(emptyView)

        pager = AppPager(this)
        root.addView(pager, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        window.insetsController?.setSystemBarsAppearance(
            0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
        app.appPolicy.addListener(policyListener)
        uiPrefs.registerOnSharedPreferenceChangeListener(wallpaperListener)
        ContextCompat.registerReceiver(
            this,
            closeReceiver,
            IntentFilter(ACTION_CLOSE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        ContextCompat.registerReceiver(
            this,
            packageReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
        receiverRegistered = true
        renderApps()
    }

    override fun onResume() {
        super.onResume()
        // Only the copy on the isolated display counts: that is the desktop controllers draw for themselves.
        if ((display?.displayId ?: 0) != android.view.Display.DEFAULT_DISPLAY) VirtualHomeState.set(true)
        applyWallpaper()
        updateDeviceName()
        renderApps()
    }

    private fun applyWallpaper() {
        window.setBackgroundDrawable(app.virtualWallpaperDrawable())
        if (::searchContainer.isInitialized) styleSearchBox()
    }

    private fun updateDeviceName() {
        deviceView.text = currentDeviceName()
    }

    private fun currentDeviceName(): String =
        runCatching { Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: Build.MODEL.orEmpty().trim().ifEmpty { getString(R.string.ui_kind_phone) }

    override fun onPause() {
        VirtualHomeState.set(false)
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        // Virtual Home is the root screen of the isolated display; keep it alive on Back.
    }

    override fun onDestroy() {
        VirtualHomeState.set(false)
        app.appPolicy.removeListener(policyListener)
        if (::uiPrefs.isInitialized) uiPrefs.unregisterOnSharedPreferenceChangeListener(wallpaperListener)
        if (receiverRegistered) {
            runCatching { unregisterReceiver(closeReceiver) }
            runCatching { unregisterReceiver(packageReceiver) }
            receiverRegistered = false
        }
        loader.shutdownNow()
        super.onDestroy()
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            renderApps()
        }
    }

    private val loader = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var renderGeneration = 0

    /** Every launcher app the owner allows, loaded off the main thread: icons for a full phone take a moment. */
    private fun renderApps() {
        val generation = ++renderGeneration
        runCatching {
            loader.execute {
                val entries = loadEntries()
                runOnUiThread { if (generation == renderGeneration && !isDestroyed) showEntries(entries) }
            }
        }
    }

    private fun loadEntries(): List<AppEntry> {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val entries = pm.queryIntentActivities(intent, 0)
            .filter {
                it.activityInfo.packageName != packageName &&
                    app.appPolicy.isPackageAllowed(it.activityInfo.packageName)
            }
            .map {
                AppEntry(
                    label = it.loadLabel(pm).toString(),
                    component = ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                    icon = runCatching { it.loadIcon(pm) }.getOrNull(),
                )
            }
            .distinctBy { it.component.flattenToString() }
            .sortedWith(compareBy(java.text.Collator.getInstance()) { it.label })
            .toMutableList()

        if (app.appPolicy.isPackageAllowed(packageName)) {
            selfTestComponent()?.let { component ->
                entries.add(
                    AppEntry(
                        label = getString(R.string.self_test),
                        component = component,
                        icon = runCatching { pm.getApplicationIcon(packageName) }.getOrNull(),
                    ),
                )
            }
        }
        return entries
    }

    private fun showEntries(loaded: List<AppEntry>) {
        entries = loaded
        showFiltered()
    }

    /** All the apps, or the ones whose name holds what is typed in the search box. */
    private fun showFiltered() {
        val query = search.text.toString().trim()
        val shown = if (query.isEmpty()) entries
            else entries.filter { it.label.contains(query, ignoreCase = true) || it.component.packageName.contains(query, ignoreCase = true) }
        emptyView.visibility = if (shown.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        emptyView.setText(if (entries.isEmpty()) R.string.virtual_home_empty else R.string.virtual_home_no_match)
        pager.setItems(shown.map(::cell), columns())
    }

    private fun cell(entry: AppEntry): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
        setPadding(dp(2), dp(8), dp(2), 0)
        isClickable = true
        isFocusable = true
        setOnClickListener { launchOnCurrentDisplay(entry.component) }
        // A press shrinks the icon slightly, as on a phone's launcher.
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            false
        }
        addView(ImageView(this@VirtualHomeActivity).apply {
            setImageDrawable(entry.icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
        })
        addView(TextView(this@VirtualHomeActivity).apply {
            text = entry.label
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(Color.WHITE)
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), Color.argb(115, 10, 20, 36))
            setPadding(0, dp(6), 0, 0)
        })
    }

    /** A frosted search pill under the clock that narrows the apps as you type; typing comes from the controller's keyboard. */
    private fun searchBox(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(12), 0)
        searchIcon = ImageView(this@VirtualHomeActivity).apply {
            setImageResource(android.R.drawable.ic_menu_search)
            layoutParams = LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(8) }
        }
        addView(searchIcon)
        search = EditText(this@VirtualHomeActivity).apply {
            setHint(R.string.virtual_home_search)
            textSize = 13.5f
            background = null
            setSingleLine(true)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setPadding(0, 0, 0, 0)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { showFiltered() }
            })
            // Enter opens the only match, as a launcher's search does.
            setOnEditorActionListener { _, _, _ ->
                val query = text.toString().trim()
                entries.filter { it.label.contains(query, ignoreCase = true) }.singleOrNull()?.let { launchOnCurrentDisplay(it.component) }
                true
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        addView(search)
        searchContainer = this
        styleSearchBox()
    }

    private fun styleSearchBox() {
        val id = uiPrefs.getString("virtual_wallpaper", null)
        val hasPhoto = CustomWallpapers.isId(id) && app.customWallpapers.exists(id!!)
        val textInk = Color.WHITE
        val hintInk = Color.argb(192, 255, 255, 255)
        searchContainer.background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(if (hasPhoto) Color.argb(88, 14, 18, 28) else Color.argb(46, 255, 255, 255))
            setStroke(dp(1).coerceAtLeast(1), Color.argb(72, 255, 255, 255))
        }
        searchIcon.setColorFilter(hintInk)
        search.setHintTextColor(hintInk)
        search.setTextColor(textInk)
    }

    /** Four columns on a phone; comfortable airy columns (5–8) in tablet / large-screen mode. */
    private fun columns(): Int {
        val widthDp = resources.configuration.screenWidthDp
        return when {
            widthDp <= 0 -> COLUMNS
            widthDp >= 600 -> (widthDp / 116).coerceIn(5, 8)
            else -> (widthDp / 84).coerceIn(COLUMNS, 6)
        }
    }

    private fun launchOnCurrentDisplay(component: ComponentName) {
        if (!app.appPolicy.isPackageAllowed(component.packageName)) return
        // Do not retry a rejected engine launch with an unscoped intent. The profile and target
        // display must be verified by the same engine that enforces the application policy.
        fun failed() {
            if (!isDestroyed && !isFinishing) Toast.makeText(this, R.string.start_failed, Toast.LENGTH_SHORT).show()
        }
        if ((display?.displayId ?: 0) <= 0 || !app.bridge.ready()) return failed()
        val command = org.json.JSONObject()
            .put("op", "launch")
            .put("component", component.flattenToString())
        runCatching {
            loader.execute {
                val ok = runCatching { app.bridge.call(command).json.optBoolean("ok") }.getOrDefault(false)
                if (!ok) runOnUiThread { failed() }
            }
        }.onFailure { failed() }
    }

    private fun dp(value: Int) = (resources.displayMetrics.density * value).toInt()

    companion object {
        private const val COLUMNS = 4
        const val ACTION_CLOSE = "com.ybblab.ddremote.action.CLOSE_VIRTUAL_HOME"

        /**
         * Ensures a readable space between the date and weekday tokens when ICU returns them adjacent
         * (for example zh-CN's `M月d日EEEE` -> `M月d日 EEEE`), while preserving patterns that already have
         * punctuation or whitespace (such as `EEEE, MMMM d` or `M月d日(EEEE)`).
         */
        internal fun formatDateWeekdayPattern(pattern: String): String {
            val out = StringBuilder(pattern.length + 2)
            var inQuote = false
            for (i in pattern.indices) {
                val ch = pattern[i]
                if (ch == '\'') {
                    inQuote = !inQuote
                    out.append(ch)
                    continue
                }
                if (!inQuote && out.isNotEmpty()) {
                    val prev = out[out.length - 1]
                    val enteringWeekday = ch == 'E' && prev != 'E' && !prev.isWhitespace() && prev !in ",，、·(（-"
                    val leavingWeekday = prev == 'E' && ch != 'E' && !ch.isWhitespace() && ch !in ",，、·)）-"
                    if (enteringWeekday || leavingWeekday) {
                        out.append(' ')
                    }
                }
                out.append(ch)
            }
            return out.toString()
        }
    }
}

/**
 * Whether the virtual home is what the isolated display shows right now. A controller that draws the desktop itself
 * shows its own copy while this is true, and the phone sends it no video in the meantime.
 */
object VirtualHomeState {
    fun interface Listener { fun onChanged(visible: Boolean) }

    @Volatile var visible = false
        private set
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<Listener>()

    fun set(value: Boolean) {
        if (visible == value) return
        visible = value
        listeners.forEach { it.onChanged(value) }
    }

    fun addListener(listener: Listener) { listeners.add(listener) }
    fun removeListener(listener: Listener) { listeners.remove(listener) }
}
