package com.expressive.keyboard

import android.content.Context
import android.content.SharedPreferences

/**
 * Settings of the 12.0.0 beta features. They live in their own preference file and not in KeyboardSettings: that class is close to
 * the 255-argument limit of one call (see KeyboardSettingGroups.kt), and the keyboard service reads these on the typing path, where
 * a plain preference lookup is all that is needed. Call [init] once (the service and the settings app both do).
 */
internal object BetaPrefs {
    const val FILE = "v12_beta_prefs"

    const val LINK_CLEANER = "link_cleaner"
    const val PLAIN_PASTE = "plain_paste"
    const val UNIT_CONVERT = "unit_convert"
    const val CODE_EXPIRY = "code_expiry"
    const val CODE_EXPIRY_SEC = "code_expiry_sec"
    const val KEY_HEATMAP = "key_heatmap"
    const val DIAG_SAMPLING = "diag_sampling"
    const val SLOW_FRAME_LOG = "slow_frame_log"
    const val SLOW_FRAME_MS = "slow_frame_ms"
    const val AUTO_SCRIPT = "auto_script"
    const val SMART_QUOTES = "smart_quotes"
    const val RU_DASH = "ru_dash"
    const val DEFER_WORK = "defer_work"
    const val SAFE_MODE = "safe_mode"
    const val HEALTH_CHECK = "health_check"
    const val BETA_UPDATES = "beta_updates"
    const val BETA_JOINED_AT = "beta_joined_at"
    const val SEGMENTED_DOWNLOAD = "segmented_download"
    const val NEW_LOOK = "new_look"
    const val FADE_TOP_BAR = "fade_top_bar"
    const val CARD_TINT = "card_tint"
    const val CARD_COLOR = "card_color"
    const val FRAME_BUDGET = "frame_budget"
    const val GL_FEED = "gl_feed"
    const val SCENE_FAST = "scene_fast"
    const val SCENE_INSTANCED = "scene_instanced"
    const val SCENE_REUSE = "scene_reuse"
    const val SCENE_INST_ALPHA = "scene_inst_alpha"
    const val SCENE_FLAT = "scene_flat"
    const val SCENE_INPLACE = "scene_inplace"
    const val GL_DATA_FEED = "gl_data_feed"
    const val LUA_PACKED = "lua_packed"
    const val LUA_GC_TIGHT = "lua_gc_tight"
    const val LUA_FLAT = "lua_flat"
    const val LUA_PROFILER = "lua_profiler"
    const val LUA_NATIVE_JSON = "lua_native_json"
    const val FLAT_KEYS = "flat_keys"
    const val PREV_WORD_CACHE = "prev_word_cache"
    const val ASK_LATER = "ask_later"
    const val CLIP_OFFER_SLIDE = "clip_offer_slide"
    const val CLIP_OFFER_RESERVE = "clip_offer_reserve"
    const val EMOJI_AHEAD = "emoji_ahead"
    const val ASK_OFF_THREAD = "ask_off_thread"
    const val GL_PRIORITY = "gl_priority"
    const val SCENE_FAST_SHADOW = "scene_fast_shadow"
    const val SCENE_LIGHT_CAP = "scene_light_cap"
    const val GL_SURFACE_VIEW = "gl_surface_view"
    const val GL_REMEMBER_LEVEL = "gl_remember_level"
    const val GL_SMOOTH_SCALE = "gl_smooth_scale"
    const val GL_SHARPEN = "gl_sharpen"
    const val GAME_ACTIVITY = "game_activity"
    const val SCENE_AUTO_CULL = "scene_auto_cull"
    const val FIELD_WAITS = "field_waits_off_main"
    const val SUBTYPE_OFF_THREAD = "subtype_off_thread"
    const val DICT_BINARY = "dict_binary"
    const val QJS_PACKED = "qjs_packed"
    const val QJS_RAW = "qjs_raw"
    const val NATIVE_NOISE = "native_noise"
    const val GL_ASYNC_CLOSE = "gl_async_close"
    const val PHYSICS_BG_MESH = "physics_bg_mesh"
    const val PHYSICS_STEP_NO_WAIT = "physics_step_no_wait"
    const val TEXTURE_QUICK_STAMP = "texture_quick_stamp"
    const val MEDIA_STOP_OFF_MAIN = "media_stop_off_main"
    const val LUA_FAST_DEADLINE = "lua_fast_deadline"
    const val LUA_POOL = "lua_pool"
    const val LUA_MEM_SCALE = "lua_mem_scale"
    const val TOOLBAR_CACHE = "toolbar_cache"
    const val AUDIO_OFF_MAIN = "audio_off_main"
    const val STABLE_SCREEN_TURN = "stable_screen_turn"
    const val PHYSICS_FAST_CONVERT = "physics_fast_convert"
    const val TELEX_FIX = "telex_fix"
    const val TURKISH_CASE = "turkish_case"
    const val WORDLIST_CLEAN = "wordlist_clean"
    const val WAVY_SLIDERS = "wavy_sliders"
    /** 12.1.0 beta 1: the outline of the cards on the main menu (off = flat), and how strong it is (10..100). Read when the menu opens. */
    const val MENU_OUTLINE = "menu_card_outline"
    const val MENU_OUTLINE_STRENGTH = "menu_card_outline_strength"
    const val THEMES_STAGGER = "themes_stagger"
    const val VOICE_THREAD = "voice_thread"
    const val PANEL_STEPS = "panel_steps"

    @Volatile private var sp: SharedPreferences? = null

    /** Set once the performance switches of the alphas were put back to their defaults (12.1.0 beta 1). */
    private const val PERF_BETA1_DONE = "perf_defaults_beta1"

    /** Set once the three rendering switches that were tests in betas 23 to 26 were put to their new defaults (12.1.0 beta 28). */
    private const val PERF_BETA28_DONE = "perf_defaults_beta28"

    /** Game screen in its own Activity, GL layers on a SurfaceView in that screen, smooth resolution scaling: the default way from beta 28. */
    private val PERF_BETA28_ON = arrayOf(GAME_ACTIVITY, GL_SURFACE_VIEW, GL_SMOOTH_SCALE)

    /** The performance and rendering features of the alphas. In beta 1 they are the default way, so a phone that still has one of them switched off from the test period starts on them. */
    private val PERF_DEFAULT_ON = arrayOf(
        FRAME_BUDGET, GL_FEED, SCENE_FAST, GL_DATA_FEED, SCENE_INSTANCED, QJS_PACKED, QJS_RAW, DICT_BINARY, LUA_PACKED, LUA_FLAT,
        LUA_NATIVE_JSON, NATIVE_NOISE, GL_ASYNC_CLOSE, PHYSICS_BG_MESH, PHYSICS_STEP_NO_WAIT, TEXTURE_QUICK_STAMP, MEDIA_STOP_OFF_MAIN,
        AUDIO_OFF_MAIN, TOOLBAR_CACHE, STABLE_SCREEN_TURN, PHYSICS_FAST_CONVERT, TELEX_FIX, TURKISH_CASE, WORDLIST_CLEAN, WAVY_SLIDERS,
        THEMES_STAGGER, LUA_FAST_DEADLINE, LUA_POOL, LUA_MEM_SCALE, LUA_GC_TIGHT, PREV_WORD_CACHE, ASK_LATER, FIELD_WAITS,
        SUBTYPE_OFF_THREAD, CLIP_OFFER_SLIDE, EMOJI_AHEAD, ASK_OFF_THREAD
    )

    fun init(context: Context) {
        if (sp == null) {
            val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            if (!p.getBoolean(PERF_BETA1_DONE, false)) {
                // forget the stored value of each switch: it is then on, as the default says; a switch can still be turned off afterwards
                val e = p.edit()
                for (k in PERF_DEFAULT_ON) e.remove(k)
                e.putBoolean(PERF_BETA1_DONE, true).apply()
            }
            if (!p.getBoolean(PERF_BETA28_DONE, false)) {
                val e = p.edit()
                for (k in PERF_BETA28_ON) e.remove(k)
                e.putBoolean(PERF_BETA28_DONE, true).apply()
            }
            sp = p
        }
    }

    fun prefs(context: Context): SharedPreferences {
        init(context)
        return sp!!
    }

    private fun b(key: String, def: Boolean) = sp?.getBoolean(key, def) ?: def
    private fun i(key: String, def: Int) = sp?.getInt(key, def) ?: def

    val linkCleaner: Boolean get() = b(LINK_CLEANER, true)
    val plainPaste: Boolean get() = b(PLAIN_PASTE, false)
    val unitConvert: Boolean get() = b(UNIT_CONVERT, true)
    val codeExpiry: Boolean get() = b(CODE_EXPIRY, true)
    val codeExpirySec: Int get() = i(CODE_EXPIRY_SEC, 120).coerceIn(30, 900)
    val keyHeatmap: Boolean get() = b(KEY_HEATMAP, false)
    val diagSampling: Boolean get() = b(DIAG_SAMPLING, false)
    val slowFrameLog: Boolean get() = b(SLOW_FRAME_LOG, false)
    val slowFrameMs: Int get() = i(SLOW_FRAME_MS, 32).coerceIn(17, 200)
    val autoScript: Boolean get() = b(AUTO_SCRIPT, false)
    val smartQuotes: Boolean get() = b(SMART_QUOTES, false)
    val ruDash: Boolean get() = b(RU_DASH, false)
    val deferWork: Boolean get() = b(DEFER_WORK, true)
    val safeMode: Boolean get() = b(SAFE_MODE, true)
    val healthCheck: Boolean get() = b(HEALTH_CHECK, true)
    val betaUpdates: Boolean get() = b(BETA_UPDATES, false)
    val segmentedDownload: Boolean get() = b(SEGMENTED_DOWNLOAD, true)
    val newLook: Boolean get() = b(NEW_LOOK, true)
    /** 12.1.0 alpha 31: the top of a settings page is a fade, not a solid bar. Off = the old bars. */
    val fadeTopBar: Boolean get() = b(FADE_TOP_BAR, true)
    /** 12.1.0 alpha: short time limit for plugin frames plus a rest after a slow frame. Off = the old 300 ms limit for frames. */
    val frameBudget: Boolean get() = b(FRAME_BUDGET, true)
    /** 12.1.0 alpha 2: mesh data goes to the GPU through one reusable buffer and changed parts only. Off = the old upload. */
    val glFeed: Boolean get() = b(GL_FEED, true)
    /** 12.1.0 alpha 3: the 3D scene tests the view first, reuses its surfaces and lists, and keeps uniform locations as numbers. Off = the old way of collecting the surfaces. */
    val sceneFast: Boolean get() = b(SCENE_FAST, true)
    /** 12.1.0 alpha 17: objects that share a model are drawn in one call (OpenGL ES 3.0), and a scene may hold 2048 objects, not 256. Off = the old drawing and the old limit. */
    val sceneInstanced: Boolean get() = b(SCENE_INSTANCED, true)
    /** 12.1.0 beta 11: a change to a scene copies only the objects that changed (the others are reused), and an unchanged object keeps its matrices. Off = copy every object and compute every matrix each time, as in beta 10. */
    val sceneReuseOn: Boolean get() = sp?.getBoolean(SCENE_REUSE, true) ?: false
    /** 12.1.0 beta 14: neighbouring see-through surfaces of one model are drawn in one instanced call, in the same order. Off = one call each, as in beta 13. Needs the instanced drawing above. */
    val sceneInstAlpha: Boolean get() = b(SCENE_INST_ALPHA, true)
    /** 12.1.0 beta 15: a kb.scene patch of a Lua plugin is read straight from the flat arguments into the scene, without a map and a list for each object, and the list of pictures is kept until a patch could change it. Off = the beta 14 way. Read at every call. */
    val sceneFlat: Boolean get() = b(SCENE_FLAT, true)
    /** 12.1.0 beta 16: the copy of the scene for drawing is updated in place when a patch only changes objects (no new map for every patch). Off = a new map each time, as in beta 15. Needs the reuse switch above. */
    val sceneInPlace: Boolean get() = b(SCENE_INPLACE, true)
    /** For the object limit only: false until the preferences are read (a test on a computer has none), so tests keep the old limit. */
    val sceneInstancedOn: Boolean get() = sp?.getBoolean(SCENE_INSTANCED, true) ?: false
    /** 12.1.0 alpha 18: a GL shader may read the built-ins from the KbBuiltins uniform block and a list of numbers from the iData float texture (OpenGL ES 3.0). Off = neither is fed, as before alpha 18. Read when the shader is linked. */
    val glDataFeed: Boolean get() = b(GL_DATA_FEED, true)
    /** 12.1.0 alpha 4: a list of numbers crosses between a Lua plugin and the keyboard as one array, not one boxed number each. Off = the old way. Read when a plugin loads. */
    val luaPacked: Boolean get() = b(LUA_PACKED, true)
    /** 12.1.0 alpha 6: Lua collects when its heap has grown 30% (not 150%) over the live size. Less memory at the peak, a little more collection work. Read when a plugin loads. */
    val luaGcTight: Boolean get() = b(LUA_GC_TIGHT, true)
    /** 12.1.0 alpha 7: what a Lua plugin sends to the keyboard (scene patches, overlays) crosses as three flat arrays in one call, not one JNI call per value. Off = the old way. Read when a plugin loads. */
    val luaFlat: Boolean get() = b(LUA_FLAT, true)
    /** 12.1.0 beta 18: a Lua plugin is profiled (which Lua function was running when the time passed) and the report lists the slowest functions. The plugin runs a little slower while it is on. Off by default. Needs the fast deadline check. Read when a plugin loads. */
    val luaProfiler: Boolean get() = b(LUA_PROFILER, false)
    /** 12.1.0 alpha 21: kb.json.decode of a Lua plugin (and the JSON values the keyboard hands to it) is parsed by C code, not by a Lua script. Off = the Lua parser, as before. Read when a plugin loads. */
    val luaNativeJson: Boolean get() = b(LUA_NATIVE_JSON, true)
    /** 12.1.0 alpha 27: kb.noise for Lua plugins (read when a plugin loads) and kb.noiseGrid for every plugin (read when called). Off = neither is available. */
    val nativeNoise: Boolean get() = b(NATIVE_NOISE, true)
    /** 12.1.0 alpha 28: closing a plugin's OpenGL layer does not make the main thread wait for the drawing thread to stop; the thread stops on its own and frees the surface. Off = wait (up to 0.8 s), as before. Read when a layer closes. */
    val glAsyncClose: Boolean get() = b(GL_ASYNC_CLOSE, true)
    /** 12.1.0 alpha 28: kb.physics.addMesh returns at once and a second thread builds the mesh; the first step or ray cast waits for it. Off = built inside the call, as before. Read when a physics world is made. */
    val physicsBgMesh: Boolean get() = b(PHYSICS_BG_MESH, true)
    /** 12.1.0 alpha 29: while a physics mesh is still being built, `step` makes no step (returns 0) instead of waiting for it; ray casts still wait. Off = wait, as in alpha 28. Needs the switch above. Read when a physics world is made. */
    val physicsStepNoWait: Boolean get() = b(PHYSICS_STEP_NO_WAIT, true)
    /** 12.1.0 alpha 29: a plugin's texture file is told apart from a changed one by a sample of its text, not by hashing all of it (225 ms for a big picture in a report). Off = hash everything, as before. */
    val textureQuickStamp: Boolean get() = b(TEXTURE_QUICK_STAMP, true)
    /** 12.1.0 alpha 29: letting go of the media sessions (when a game closes or the keyboard hides) runs on a background thread. Off = on the main thread, as before. */
    val mediaStopOffMain: Boolean get() = b(MEDIA_STOP_OFF_MAIN, true)
    /** 12.1.0 alpha 32: the list of toolbar buttons is built again only when the plugins, their buttons or the language change, not at every redraw of the toolbar. Off = built at every redraw, as before. */
    val toolbarCache: Boolean get() = b(TOOLBAR_CACHE, true)
    /** 12.1.0 alpha 32: a key sound is started, and a plugin voice released, on a background thread. Reports showed the main thread waiting 104 to 267 ms for the sound service and 107 ms for MediaPlayer.release. Off = on the main thread, as before. */
    val audioOffMain: Boolean get() = b(AUDIO_OFF_MAIN, true)
    /** 12.1.0 alpha 33: the wrapper that turns the screen for a landscape game stays in the keyboard's layout when the turn is 0, so a game starting or ending no longer builds the whole keyboard again. Off = no wrapper at turn 0, as before. Read when the keyboard is drawn. */
    val stableScreenTurn: Boolean get() = b(STABLE_SCREEN_TURN, true)
    /** 12.1.0 alpha 33: the numbers of a physics call (mesh vertices and indices) are converted in one pass, the indices straight to int. Off = as before. */
    val physicsFastConvert: Boolean get() = b(PHYSICS_FAST_CONVERT, true)
    /** 12.1.0 alpha 33: Vietnamese Telex puts the tone on the right letter of the word as it is now (toasn gives toán), and uow gives ươ. Off = the old rules. */
    val telexFix: Boolean get() = b(TELEX_FIX, true)
    /** 12.1.0 alpha 33: Turkish and Azerbaijani capitals: I and ı, İ and i are pairs (Shift+i gives İ, and a capital İ is looked up as i). Off = as before. */
    val turkishCase: Boolean get() = b(TURKISH_CASE, true)
    /** 12.1.0 alpha 33: downloaded word lists are cleaned when read: Turkish İ words that were broken by lowercasing, Vietnamese letters stored as base letter plus mark, Russian-only letters in the Ukrainian list. Off = lists as downloaded. */
    val wordlistClean: Boolean get() = b(WORDLIST_CLEAN, true)
    /** 12.1.0 alpha 35: the tracks of the sliders in Settings are wavy where the slider is filled, and the group titles on the main menu get a wavy line. Off = the plain Material tracks. Read when a page opens. */
    val wavySliders: Boolean get() = b(WAVY_SLIDERS, true)
    /** 12.1.0 alpha 35: the theme cards on the Themes page are built one row per frame instead of all in the first frame (the page used to freeze for a moment when it opened). Off = all at once. Read when the page opens. */
    val themesStagger: Boolean get() = b(THEMES_STAGGER, true)
    /** 12.1.0 beta 2: plugin voices (start, setAudio, stop) run on one audio thread, a sound that was decoded once is not decoded again, and the microphone events for plugins wait for the last one to be handled. Off = on the main thread, as in beta 1. Read when a voice starts. */
    val voiceThread: Boolean get() = b(VOICE_THREAD, true)
    /** 12.1.0 beta 2: the emoji and clipboard panels show their frame first and build the list in the next frame, and an emoji cell whose picture sheet is ready no longer starts an effect of its own. Off = all in one frame, as in beta 1. Read when a panel opens. */
    val panelSteps: Boolean get() = b(PANEL_STEPS, true)
    /** 12.1.0 alpha 29: the Lua VM checks the time limit at calls and jumps back instead of through a count hook that costs a test at every instruction. Off = the count hook, as before. Read when a plugin loads. */
    val luaFastDeadline: Boolean get() = b(LUA_FAST_DEADLINE, true)
    /** 12.1.0 alpha 29: small blocks of a Lua plugin's memory (up to 256 bytes) come from a pool. Off = every block from malloc, as before. Read when a plugin loads. */
    val luaPool: Boolean get() = b(LUA_POOL, true)
    /** 12.1.0 alpha 29: the memory limit of a Lua plugin is a sixth of the phone's memory, between 96 and 256 MB (at most 128 MB in a 32-bit app). Off = 256 MB, as before. Read when a plugin loads. */
    val luaMemScale: Boolean get() = b(LUA_MEM_SCALE, true)
    /** 12.1.0 alpha 7: a key with a skin is no longer drawn into its own offscreen layer. Off (default) = the old way. Read when a key is drawn. */
    val flatKeys: Boolean get() = b(FLAT_KEYS, false)
    /** 12.1.0 alpha 8: the word before the previous one (for word triples) is read from the typing app once per word, not at every pause between letters. Off = the old way. */
    val prevWordCache: Boolean get() = b(PREV_WORD_CACHE, true)
    /** 12.1.0 alpha 9: reading the text from the typing app when a field opens and when the cursor moves is done after the first frame / once after a burst of moves. Off = right away, as before. */
    val askLater: Boolean get() = b(ASK_LATER, true)
    /** 12.1.0 alpha 9: the paste offer above the toolbar fades and slides inside its own row instead of popping in. Off = pops in, as before. */
    val clipOfferSlide: Boolean get() = b(CLIP_OFFER_SLIDE, true)
    /** 12.1.0 alpha 9: the row of the paste offer above the toolbar is always there, so the keyboard window never changes height. Off (default) = the row exists only while there is an offer. */
    val clipOfferReserve: Boolean get() = b(CLIP_OFFER_RESERVE, false)
    /** 12.1.0 alpha 9: emoji picture sheets of the open and the neighbouring categories are decoded in the background, and no text emoji is drawn while a sheet loads. Off = as before. */
    val emojiAhead: Boolean get() = b(EMOJI_AHEAD, true)
    /** 12.1.0 alpha 10: the late check of the first capital letter asks the typing app on a helper thread, so the main thread never waits for the answer. Off = on the main thread, as in alpha 9. */
    val askOffThread: Boolean get() = b(ASK_OFF_THREAD, true)
    /** 12.1.0 beta 21: the GL drawing thread runs at a higher priority than the default. Read when the thread starts. Off = the default priority. */
    val glPriority: Boolean get() = b(GL_PRIORITY, true)
    /** 12.1.0 beta 22: sun shadows in 3D scenes read the shadow picture once per pixel instead of nine times. Read when the 3D program is built. Off by default. */
    val sceneFastShadow: Boolean get() = b(SCENE_FAST_SHADOW, false)
    /** 12.1.0 beta 22: only the first four lights of a 3D scene light the pixels. Read when the 3D program is built. Off by default. */
    val sceneLightCap: Boolean get() = b(SCENE_LIGHT_CAP, false)
    /** 12.1.0 beta 23: GL layers are drawn on a SurfaceView (a layer of their own, no TextureView copy) instead of a TextureView. Read when a GL layer starts. Off by default. */
    val glSurfaceView: Boolean get() = b(GL_SURFACE_VIEW, true)
    /** 12.1.0 beta 26: a GL layer starts at the resolution step it last settled on (per plugin layer) instead of at 100%. On by default. Read when a GL layer starts. */
    val glRememberLevel: Boolean get() = b(GL_REMEMBER_LEVEL, true)
    /** 12.1.0 beta 26: the resolution changes without resizing the surface: the layer draws into a fixed-size buffer at a smaller viewport and a last pass stretches it. Off by default. Read when a GL layer starts. */
    val glSmoothScale: Boolean get() = b(GL_SMOOTH_SCALE, true)
    /** 12.1.0 beta 26: the last pass of smooth scaling also sharpens (five reads per pixel instead of one). On by default, only used with smooth scaling. */
    val glSharpen: Boolean get() = b(GL_SHARPEN, true)
    /** 12.1.0 beta 24: a full-screen plugin screen without keys runs in an Activity of its own (same process) instead of the keyboard window. Read when the screen opens. Off by default. */
    val gameActivity: Boolean get() = b(GAME_ACTIVITY, true)
    /** 12.1.0 beta 27: every 3D scene that does not say anything about `culling` skips objects outside the view and draws opaque ones near to far. Off by default. Read every frame. */
    val sceneAutoCull: Boolean get() = b(SCENE_AUTO_CULL, false)
    /** 12.1.0 alpha 22: "is the field empty" is asked on the helper thread, and picking a suggestion does not ask the app what stands before the cursor when the keyboard already knows. Alpha 23: the word before the previous one is asked on the helper thread, and the shortcut check on a space waits at most 40 ms. Off = all of them ask on the main thread, as before. */
    val fieldWaitsOffMain: Boolean get() = b(FIELD_WAITS, true)
    /** 12.1.0 alpha 22: the check of the input-method subtype when a field opens (two calls to Android) runs on a background thread. Off = on the main thread, as before. */
    val subtypeOffThread: Boolean get() = b(SUBTYPE_OFF_THREAD, true)
    /** 12.1.0 alpha 19: the word pairs and word triples of a language are read from a file that was built once and is mapped into memory. Off = the text is parsed at every start, as before. Read when a dictionary loads. */
    val dictBinary: Boolean get() = b(DICT_BINARY, true)
    /** 12.1.0 alpha 19: a long list of numbers (or a Float32Array, Float64Array, Int32Array) crosses between a QuickJS plugin and the keyboard as bytes, not as text. Off = as text, as before. Read when a plugin loads. */
    val qjsPacked: Boolean get() = b(QJS_PACKED, true)
    val qjsRaw: Boolean get() = b(QJS_RAW, true)

    /**
     * The beta program, like the one in Google Play: on = test versions are offered, off = only final releases. Phones that never
     * chose follow the build they run: a test build counts as joined, a final build as not joined.
     */
    fun enrolled(context: Context, defaultIfNeverChosen: Boolean): Boolean {
        val p = prefs(context)
        return if (p.contains(BETA_UPDATES)) p.getBoolean(BETA_UPDATES, false) else defaultIfNeverChosen
    }

    fun joinedAt(context: Context): Long = prefs(context).getLong(BETA_JOINED_AT, 0L)

    fun setBetaProgram(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(BETA_UPDATES, on).putLong(BETA_JOINED_AT, if (on) System.currentTimeMillis() else 0L).apply()
    }

    fun setBool(context: Context, key: String, value: Boolean) = prefs(context).edit().putBoolean(key, value).apply()
    fun setInt(context: Context, key: String, value: Int) = prefs(context).edit().putInt(key, value).apply()
    fun setString(context: Context, key: String, value: String) = prefs(context).edit().putString(key, value).apply()
}
