package net.ryuya_dev.galaxycapture

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout.LayoutParams
import android.window.OnBackInvokedCallback
import net.ryuya_dev.galaxycapture.hook.HookCallback
import net.ryuya_dev.galaxycapture.hook.HookCallback.MethodHookParam
import net.ryuya_dev.galaxycapture.hook.Hooks
import net.ryuya_dev.galaxycapture.hook.Reflect
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.HashMap
import java.util.LinkedHashMap
import kotlin.jvm.JvmField
import kotlin.jvm.JvmStatic

/** ページ遷移や破棄で無効になった予約は、既に取り出された場合も実行しない。 */
internal class DeferredListAction<T : Any>(
    private val post: (T, Runnable) -> Boolean,
    private val remove: (T, Runnable) -> Unit,
) {
    private var pending: Pair<T, Runnable>? = null

    fun cancel() {
        val (view, task) = pending ?: return
        pending = null
        remove(view, task)
    }

    fun schedule(view: T, current: () -> T?, attached: (T) -> Boolean, action: (T) -> Unit) {
        cancel()
        val task = object : Runnable {
            override fun run() {
                if (pending?.second !== this) return
                pending = null
                runCatching {
                    if (view === current() && attached(view)) action(view)
                }.onFailure { Hooks.log("GalaxyCapture list unavailable: " + it.javaClass.simpleName) }
            }
        }
        pending = view to task
        if (!post(view, task)) pending = null
    }
}

/** 純正の設定リストやツールバー、余白、角丸をそのまま使って設定ページを表示する。 */
object SamsungSettingsUi {
    private const val STATE: String = "galaxycapture.settings"
    private const val KEY: String = "galaxycapture."
    private val ACTIVITY_STATE: String = SamsungSettingsUi.STATE + ".activity"

    private val liveFragments = java.util.WeakHashMap<Any, Unit>()

    internal fun idleForHotReload(): Boolean = synchronized(liveFragments) { liveFragments.isEmpty() }

    /** 項目の絞り込みは画面の構築にだけ使い、すべての設定画面を破棄まで追跡する。 */
    internal fun <T : Any> attachFragment(
        owner: Any,
        allowedSettings: Set<String>?,
        createState: (Set<String>?) -> T,
    ): T {
        val state = createState(allowedSettings)
        Reflect.setAdditionalInstanceField(owner, STATE, state)
        synchronized(liveFragments) { liveFragments[owner] = Unit }
        return state
    }

    internal fun detachFragment(owner: Any) {
        Reflect.setAdditionalInstanceField(owner, STATE, null)
        synchronized(liveFragments) { liveFragments.remove(owner) }
    }

    private fun stateOf(owner: Any?): State? = Reflect.getAdditionalInstanceField(owner, STATE) as? State

    @JvmStatic
    @JvmOverloads
    fun install(loader: ClassLoader, allowedSettings: Set<String>? = null) {
        val fragment = Reflect.findClass("com.samsung.android.app.settings.SettingsFragment", loader)
        val preference = Reflect.findClass("androidx.preference.Preference", loader)
        val group = Reflect.findClass("androidx.preference.PreferenceGroup", loader)
        val addPreference = instanceMethod(group, "f", Void.TYPE, preference)
        val holder = Reflect.findClass("androidx.preference.PreferenceViewHolder", loader)
        val activity = Reflect.findClass("com.samsung.android.app.settings.SettingsActivity", loader)
        val bind = instanceMethod(preference, "onBindViewHolder", Void.TYPE, holder)
        val navigate = instanceMethod(activity, "onOptionsItemSelected", Boolean::class.javaPrimitiveType!!, MenuItem::class.java)
        val create = instanceMethod(fragment, "onCreate", Void.TYPE, Bundle::class.java)
        val configuration = instanceMethod(fragment, "onConfigurationChanged", Void.TYPE, Configuration::class.java)
        val resume = instanceMethod(fragment, "onResume", Void.TYPE)
        val pause = instanceMethod(fragment, "onPause", Void.TYPE)
        val destroy = instanceMethod(fragment, "onDestroy", Void.TYPE)
        Hooks.registerHooks { register ->
            register(bind, object : HookCallback() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val state = stateOf(param.thisObject) ?: return
                    if (state.active) state.bindMaster(param.args[0])
                }
            })
            register(navigate, object : HookCallback() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val state = Reflect.getAdditionalInstanceField(param.thisObject, ACTIVITY_STATE) as? State
                        ?: return
                    if (state.active && (param.args[0] as MenuItem).itemId == android.R.id.home) {
                        state.back()
                        param.setResult(true)
                    }
                }
            })
            register(create, object : HookCallback() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable() || !fragment.isInstance(param.thisObject)) return
                    try {
                        val owner = requireNotNull(param.thisObject)
                        val state = attachFragment(owner, allowedSettings) { settings ->
                            State(loader, owner, settings, addPreference)
                        }
                        state.addEntry()
                    } catch (error: Throwable) {
                        Hooks.log("GalaxyCapture settings unavailable: $error")
                    }
                }
            })
            register(configuration, object : HookCallback() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val state = stateOf(param.thisObject) ?: return
                    if (state.active) {
                        state.switchBar = null
                        state.switchRow = null
                        val adapter = Reflect.callMethod(state.list ?: return, "getAdapter")
                        if (adapter != null) Reflect.callMethod(adapter, "notifyDataSetChanged")
                    }
                }
            })
            register(resume, object : HookCallback() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    stateOf(param.thisObject)?.resume()
                }
            })
            register(pause, object : HookCallback() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    stateOf(param.thisObject)?.pause()
                }
            })
            register(destroy, object : HookCallback() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val owner = param.thisObject ?: return
                    if (!fragment.isInstance(owner)) return
                    try {
                        val state = stateOf(owner) ?: return
                        try {
                            state.pause()
                        } finally {
                            state.destroy()
                        }
                    } finally {
                        detachFragment(owner)
                    }
                }
            })
        }
    }

    private fun instanceMethod(
        owner: Class<*>,
        name: String,
        returnType: Class<*>,
        vararg parameters: Class<*>,
    ): Method {
        val method = try {
            owner.getDeclaredMethod(name, *parameters)
        } catch (missing: NoSuchMethodException) {
            owner.getMethod(name, *parameters)
        }
        check(!Modifier.isStatic(method.modifiers) && method.returnType == returnType) {
            "Unsupported Samsung settings method: ${owner.name}.$name"
        }
        return method
    }

    private class State(
        loader: ClassLoader,
        fragment: Any,
        private val allowedSettings: Set<String>?,
        private val addPreference: Method,
    ) {
        private val preference = Reflect.findClass("androidx.preference.Preference", loader)
        private val clickSetter = checkNotNull(HostCallbacks.findSetter(
            preference, "setOnPreferenceClickListener", Boolean::class.javaPrimitiveType!!, preference,
        ))
        private val changeSetter = checkNotNull(HostCallbacks.findSetter(
            preference, "setOnPreferenceChangeListener", Boolean::class.javaPrimitiveType!!,
            preference, Any::class.java,
        ))
        private val nativeSwitchSetter = runCatching {
            val bar = Reflect.findClass("androidx.appcompat.widget.SeslSwitchBar", loader)
            val widget = Reflect.findClass("androidx.appcompat.widget.SwitchCompat", loader)
            HostCallbacks.findSetter(bar, "c", Void.TYPE, widget, Boolean::class.javaPrimitiveType!!)
        }.getOrNull()
        private val masterPreferences = mutableListOf<Any>()
        @JvmField val loader: ClassLoader
        @JvmField val fragment: Any
        @JvmField val host: Context
        @JvmField val strings: Context
        @JvmField val preferences: MutableMap<String?, Any?> = LinkedHashMap<String?, Any?>()
        @JvmField val screens: MutableMap<String?, Any?> = LinkedHashMap<String?, Any?>()
        @JvmField var registered: Boolean = false
        @JvmField var master: Boolean = false
        @JvmField var active: Boolean = false
        @JvmField var manager: Any? = null
        @JvmField var originalScreen: Any? = null
        @JvmField var list: View? = null
        private val deferredList = DeferredListAction<View>(View::post) { view, task -> view.removeCallbacks(task) }

        private fun postListAction(expectedActive: Boolean, action: (View, Any) -> Unit) {
            val view = list ?: return
            deferredList.schedule(view, current = {
                if (active != expectedActive || (expectedActive && list !== view)) null
                else Reflect.callMethod(fragment, "getListView") as? View
            }, attached = { it.isAttachedToWindow }) { current ->
                val manager = Reflect.callMethod(current, "getLayoutManager") ?: return@schedule
                action(current, manager)
            }
        }

        @JvmField var switchBar: View? = null
        @JvmField var switchRow: View? = null
        @JvmField var originalTitle: CharSequence? = null
        @JvmField var originalListState: Parcelable? = null
        @JvmField val backCallback: OnBackInvokedCallback = OnBackInvokedCallback { this.back() }
        @JvmField var currentPage: String = "home"
        @JvmField
        val updates: BroadcastReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    refresh()
                }
            }

        init {
            this.loader = loader
            this.fragment = fragment
            host = Reflect.callMethod(fragment, "getContext") as Context
            strings = host.createPackageContext(BuildConfig.APPLICATION_ID, 0)
        }

        fun addEntry() {
            if (
                Reflect.callMethod(fragment, "findPreference", SamsungSettingsUi.KEY + "entry") !=
                    null
            )
                return
            val group = make("PreferenceCategory", "category", R.string.app_name)
            var last = Reflect.getObjectField(fragment, "mScreenRecorderFolderPickerPreference")
            if (last == null) last = Reflect.getObjectField(fragment, "mScreenRecorder")
            if (last == null) return
            Reflect.callMethod(
                group!!,
                "setOrder",
                (Reflect.callMethod(last, "getOrder") as Number).toInt() + 1,
            )
            val entry = make("Preference", "entry", R.string.custom_settings_entry)
            Reflect.callMethod(
                entry!!,
                "setSummary",
                strings.getText(R.string.custom_settings_summary),
            )
            click(entry, Runnable { this.open() })
            addPreference.invoke(group, entry)
            addPreference.invoke(Reflect.callMethod(fragment, "getPreferenceScreen"), group)
        }

        fun make(type: String?, key: String?, title: Int): Any? {
            val pref =
                Reflect.newInstance(
                    Reflect.findClass("androidx.preference." + type, loader),
                    host,
                    null,
                )
            Reflect.callMethod(pref!!, "setKey", SamsungSettingsUi.KEY + key)
            Reflect.callMethod(pref!!, "setTitle", strings.getText(title))
            Reflect.callMethod(pref!!, "setPersistent", false)
            return pref
        }

        fun screen(name: String?): Any? {
            val screen = make("PreferenceScreen", "screen." + name, R.string.custom_settings_entry)
            Reflect.callMethod(screen!!, "onAttachedToHierarchy", manager)
            screens.put(name, screen)
            val nativeRow = nativeSwitchSetter != null
            val master = checkNotNull(make(
                if (nativeRow) "Preference" else "SwitchPreferenceCompat",
                "master." + name,
                R.string.enabled,
            ))
            if (nativeRow) {
                Reflect.callMethod(
                    master, "setLayoutResource",
                    resource("layout", "settings_navigation_height_empty_preference"),
                )
                Reflect.callMethod(master, "setSelectable", false)
                Reflect.setAdditionalInstanceField(master, SamsungSettingsUi.STATE, this)
            } else {
                changeSetter.invoke(master, callback(changeSetter) { _, _, args ->
                    saveEnabled(args[1] as Boolean)
                })
                masterPreferences.add(master)
            }
            addPreference.invoke(screen, master)
            val group = make("PreferenceCategory", "group." + name, R.string.custom_settings_entry)
            Reflect.callMethod(group!!, "setTitle", "")
            addPreference.invoke(screen, group)
            return group
        }

        private fun callback(setter: Method, handler: InvocationHandler): Any? =
            HostCallbacks.create(loader, setter.parameterTypes.single(), handler)

        fun click(pref: Any?, action: Runnable) {
            clickSetter.invoke(pref, callback(clickSetter) { _, _, _ ->
                action.run()
                true
            })
        }

        private fun saveEnabled(enabled: Boolean): Boolean {
            val update = Bundle().apply { putBoolean("enabled", enabled) }
            return save(update)
        }

        private fun clearPages() {
            screens.clear()
            preferences.clear()
            masterPreferences.clear()
        }

        fun buildPages() {
            clearPages()
            manager = Reflect.callMethod(fragment, "getPreferenceManager")
            val home = screen("home")
            val groups =
                arrayOf<Array<String?>?>(
                    arrayOf<String?>(
                        "video",
                        "rotation",
                        "ignore_half_turns",
                        "single_window",
                        "secure_recording",
                    ),
                    arrayOf<String?>(
                        "audio",
                        "app_audio_only",
                        "include_call_audio",
                        "speaker_media",
                        "recording_volume",
                        "media_volume",
                        "mic_volume",
                    ),
                    arrayOf<String?>(
                        "controls",
                        "samsung_app",
                        "countdown",
                        "hide_duplicate_indicator",
                        "recording_icon_right",
                        "hide_recording_controls",
                    ),
                    arrayOf<String?>(
                        "screenshots",
                        CaptureSettings.EXCLUDE_VOLUME_BAR_IN_SCREENSHOT.key,
                        CaptureSettings.HIDE_GAME_SCREENSHOT_TOOLBAR.key,
                        CaptureSettings.SAMSUNG_CAPTURE_STANDBY.key,
                        CaptureSettings.SAMSUNG_CAPTURE_IDLE_TRIM.key,
                        CaptureSettings.SYSTEM_SCREENSHOT_STANDBY.key,
                        CaptureSettings.SKIP_SCREENSHOT_TOOLBAR_ANALYSIS.key,
                        CaptureSettings.SCREENSHOT_ANALYSIS_CPU_LIMIT.key,
                        "secure_screenshot",
                        "exclude_capture_controls",
                    ),
                )
            val titles =
                intArrayOf(
                    R.string.custom_video,
                    R.string.section_audio,
                    R.string.custom_controls,
                    R.string.section_screenshot,
                )
            val summaries =
                intArrayOf(
                    R.string.custom_video_detail,
                    R.string.custom_audio_detail,
                    R.string.custom_controls_detail,
                    R.string.custom_screenshot_detail,
                )
            val toggles = HashMap<String?, CaptureSettings.Toggle?>()
            for (toggle in CaptureSettings.all()) toggles.put(toggle!!.key, toggle)
            val callback = callback(changeSetter) { _, _, args ->
                val key = (Reflect.callMethod(args[0]!!, "getKey") as String)
                    .substring(SamsungSettingsUi.KEY.length)
                val update = Bundle()
                val value = args[1]
                if (value is Boolean) update.putBoolean(key, value)
                else update.putInt(key, AudioLevels.clamp(value as Int))
                save(update)
            }
            for (n in groups.indices) {
                val group: Array<String?>? = groups[n]
                val page: String? = group!![0]
                val keys = group.drop(1).filter { allowedSettings == null || it in allowedSettings }
                if (keys.isEmpty()) continue
                val navigation = make("Preference", "nav." + page, titles[n])
                Reflect.callMethod(navigation!!, "setSummary", strings.getText(summaries[n]))
                click(navigation, Runnable { showPage(page!!) })
                addPreference.invoke(home, navigation)
                val screen = screen(page)
                for (key in keys) {
                    val toggle = toggles.get(key)
                    val pref: Any? =
                        if (toggle == null)
                            make(
                                "SeekBarPreference",
                                key,
                                if (key == "media_volume") R.string.media_recording_volume
                                else R.string.mic_recording_volume,
                            )
                        else make("SwitchPreferenceCompat", key, toggle.title)
                    if (toggle != null)
                        Reflect.callMethod(pref!!, "setSummary", strings.getText(toggle.detail))
                    changeSetter.invoke(pref, callback)
                    preferences.put(key, pref)
                    addPreference.invoke(screen, pref)
                }
            }
        }

        fun resource(type: String?, name: String?): Int {
            val id = host.getResources().getIdentifier(name, type, host.getPackageName())
            check(id != 0) { "Samsung resource unavailable: " + type + "/" + name }
            return id
        }

        fun open() {
            if (active) return
            deferredList.cancel()
            try {
                if (screens.isEmpty()) buildPages()
                val activity: Activity? = host as Activity?
                originalScreen = Reflect.callMethod(fragment, "getPreferenceScreen")
                originalTitle = activity!!.getTitle()
                val nativeList = Reflect.callMethod(fragment, "getListView") as? View ?: return
                val layoutManager = Reflect.callMethod(nativeList, "getLayoutManager") ?: return
                list = nativeList
                originalListState = Reflect.callMethod(layoutManager, "onSaveInstanceState") as Parcelable?
                active = true
                Reflect.setAdditionalInstanceField(activity, SamsungSettingsUi.ACTIVITY_STATE, this)
                activity!!
                    .getOnBackInvokedDispatcher()
                    .registerOnBackInvokedCallback(1, backCallback)
                showPage("home")
            } catch (e: Throwable) {
                Hooks.log("GalaxyCapture custom settings: " + e)
                close()
            }
        }

        fun bindMaster(holder: Any?) {
            try {
                if (switchRow == null) {
                    val nativeSubPage =
                        (host as Activity)
                            .getLayoutInflater()
                            .inflate(resource("layout", "settings_sub_layout"), null)
                    val bar = checkNotNull(nativeSubPage.findViewById<View>(resource("id", "switch_bar")))
                    val row = bar.parent as View
                    val setter = checkNotNull(nativeSwitchSetter)
                    Reflect.callMethod(bar, "setSessionDescription", strings.getString(R.string.enabled))
                    setter.invoke(bar, callback(setter) { _, _, args ->
                        if (!saveEnabled(args[1] as Boolean)) refresh()
                        null
                    })
                    (row.parent as ViewGroup).removeView(row)
                    switchBar = bar
                    switchRow = row
                }
                val item: ViewGroup? = Reflect.getObjectField(holder!!, "itemView") as ViewGroup?
                if (switchRow!!.getParent() !== item) {
                    if (switchRow!!.getParent() != null)
                        (switchRow!!.getParent() as ViewGroup).removeView(switchRow)
                    item!!.removeAllViews()
                    item!!.addView(switchRow, LayoutParams(-1, -2))
                }
                Reflect.callMethod(switchBar!!, "setCheckedInternal", master)
            } catch (e: Throwable) {
                Hooks.log("GalaxyCapture switch bar: " + e)
            }
        }

        fun title(title: CharSequence?) {
            val activity: Activity? = host as Activity?
            activity!!.setTitle(title)
            val actionBar = Reflect.callMethod(activity, "getSupportActionBar")
            if (actionBar != null) Reflect.callMethod(actionBar, "p", title)
            val collapsing = activity!!.findViewById<View?>(resource("id", "collapsing_toolbar"))
            if (collapsing != null) Reflect.callMethod(collapsing, "setTitle", title)
            val toolbar = activity!!.findViewById<View?>(resource("id", "toolbar"))
            if (toolbar != null) Reflect.callMethod(toolbar, "setTitle", title)
            val appBar = activity!!.findViewById<View?>(resource("id", "app_bar"))
            if (appBar != null) Reflect.callMethod(appBar, "setExpanded", true)
        }

        fun showPage(name: String) {
            if (!active) return
            currentPage = name
            val title: Int =
                when (name) {
                    "video" -> R.string.custom_video
                    "audio" -> R.string.section_audio
                    "controls" -> R.string.custom_controls
                    "screenshots" -> R.string.section_screenshot
                    else -> R.string.custom_settings_entry
                }
            title(strings.getText(title))
            Reflect.callMethod(fragment, "setPreferenceScreen", screens.get(name))
            // 仕切りや角丸、スクロール、ツールバー連動、読み上げには純正のリストを使う。
            postListAction(expectedActive = true) { current, _ ->
                Reflect.callMethod(current, "scrollToPosition", 0)
            }
            refresh()
        }

        fun back() {
            if (currentPage == "home") close() else showPage("home")
        }

        fun close() {
            deferredList.cancel()
            if (active) {
                active = false
                (host as Activity)
                    .getOnBackInvokedDispatcher()
                    .unregisterOnBackInvokedCallback(backCallback)
                Reflect.setAdditionalInstanceField(host, SamsungSettingsUi.ACTIVITY_STATE, null)
                Reflect.callMethod(fragment, "setPreferenceScreen", originalScreen)
                title(originalTitle)
                (host as Activity).findViewById<View?>(resource("id", "app_bar"))?.let { appBar ->
                    Reflect.callMethod(appBar, "setExpanded", false)
                }
                originalListState?.let { saved ->
                    postListAction(expectedActive = false) { _, manager ->
                        Reflect.callMethod(manager, "onRestoreInstanceState", saved)
                    }
                }
            }
            switchBar = null
            switchRow = null
            list = null
        }

        fun destroy() {
            deferredList.cancel()
            try {
                if (active)
                    (host as Activity)
                        .getOnBackInvokedDispatcher()
                        .unregisterOnBackInvokedCallback(backCallback)
            } finally {
                active = false
                Reflect.setAdditionalInstanceField(host, SamsungSettingsUi.ACTIVITY_STATE, null)
                // ビューはすでに破棄されているので、再表示を予約せずに参照だけを解放する。
                switchBar = null
                switchRow = null
                clearPages()
                list = null
            }
        }

        fun save(update: Bundle?): Boolean {
            try {
                host
                    .getContentResolver()
                    .call(ConfigProvider.URI!!, "native_settings", null, update)
                return true
            } catch (e: Throwable) {
                Hooks.log("GalaxyCapture settings save: " + e)
                return false
            }
        }

        fun refresh() {
            try {
                val b = host.getContentResolver().call(ConfigProvider.URI!!, "config", null, null)
                if (b == null) return
                master = b.getBoolean("enabled", false)
                for (pref in masterPreferences) Reflect.callMethod(pref, "setChecked", master)
                if (switchBar != null) Reflect.callMethod(switchBar!!, "setCheckedInternal", master)
                for (toggle in CaptureSettings.all()) {
                    val pref = preferences.get(toggle!!.key)
                    if (pref == null) continue
                    Reflect.callMethod(
                        pref,
                        "setChecked",
                        b.getBoolean(toggle!!.key, toggle!!.defaultValue),
                    )
                    Reflect.callMethod(pref, "setEnabled", master)
                }
                for (key in arrayOf<String>("media_volume", "mic_volume")) {
                    val pref = preferences.get(key)
                    if (pref == null) continue
                    val value = AudioLevels.clamp(b.getInt(key, 100))
                    Reflect.callMethod(pref, "g", value, true)
                    Reflect.callMethod(pref, "setSummary", value.toString() + "%")
                    Reflect.callMethod(
                        pref,
                        "setEnabled",
                        master && b.getBoolean("recording_volume", false),
                    )
                }
            } catch (e: Throwable) {
                Hooks.log("GalaxyCapture settings refresh: " + e)
            }
        }

        fun resume() {
            if (!registered) {
                host.registerReceiver(
                    updates,
                    IntentFilter(HookRuntime.CONFIG_CHANGED),
                    ConfigProvider.PERMISSION,
                    Handler(Looper.getMainLooper()),
                    Context.RECEIVER_EXPORTED,
                )
                registered = true
            }
            refresh()
        }

        fun pause() {
            if (registered) host.unregisterReceiver(updates)
            registered = false
        }
    }
}
