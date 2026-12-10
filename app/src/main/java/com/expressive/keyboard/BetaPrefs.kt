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
    /** 12.1.0 beta 40: one emoji for the word being typed (or just typed) as a chip in the suggestion strip. On by default. */
    const val EMOJI_SUGGESTIONS = "emoji_suggestions"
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
    const val LUA_PROFILER = "lua_profiler"
    const val FLAT_KEYS = "flat_keys"
    const val CLIP_OFFER_RESERVE = "clip_offer_reserve"
    /** 12.1.0 beta 29: full-screen games back in the keyboard window (the old way). Off by default. */
    const val LEGACY_GAME_WINDOW = "legacy_game_window"
    /** 12.1.0 beta 32: a landscape game on a phone held portrait opens in an upright game screen and the picture is turned in the last GL pass, so the layer keeps the SurfaceView. On by default since beta 33 (the beta 31 switch with the TextureView was removed). */
    const val GAME_TURN_GL = "game_turn_gl"
    /** 12.1.0 beta 31: a physics world is made ahead on the warm-up thread. On by default; the switch is in Performance (beta). */
    const val PHYSICS_SPARE_WORLD = "physics_spare_world"
    /** 12.1.0 beta 39: Lua plugins use the generational garbage collector. Off by default; the switch is in Performance (beta). */
    const val LUA_GC_GEN = "lua_gc_gen"
    const val SCENE_FAST_SHADOW = "scene_fast_shadow"
    const val SCENE_LIGHT_CAP = "scene_light_cap"
    const val SCENE_NO_DISCARD = "scene_no_discard"
    const val GL_CAP_HALF = "gl_cap_half"
    const val GL_PROBE_UP = "gl_probe_up"
    const val SCENE_FLAT_COLOR = "scene_flat_color"
    const val SCENE_MEDIUMP = "scene_mediump"
    const val GL_NO_SHARPEN = "gl_no_sharpen"
    const val GL_PASS_SPLIT = "gl_pass_split"
    const val GL_LOCK_FULL = "gl_lock_full"
    const val GL_FULL_SCREEN = "gl_full_screen"
    const val GL_FPS60 = "gl_fps60"
    const val SCENE_AUTO_CULL = "scene_auto_cull"
    const val GL_TIER = "gl_tier"
    /** 12.1.0 beta 1: the outline of the cards on the main menu (off = flat), and how strong it is (10..100). Read when the menu opens. */
    const val MENU_OUTLINE = "menu_card_outline"
    const val MENU_OUTLINE_STRENGTH = "menu_card_outline_strength"

    @Volatile private var sp: SharedPreferences? = null

    /** Set once the stored values of the switches that became permanent were forgotten (12.1.0 beta 29). */
    private const val PERF_BETA29_DONE = "perf_permanent_beta29"

    /** Keys of the performance switches that are gone: the way they switched on is the only way now. Their stored values are removed once. */
    private val PERF_GONE = arrayOf("frame_budget", "gl_feed", "scene_fast", "scene_instanced", "scene_reuse", "scene_inst_alpha", "scene_flat", "scene_inplace", "gl_data_feed", "lua_packed", "lua_gc_tight", "lua_flat", "lua_native_json", "native_noise", "gl_async_close", "physics_bg_mesh", "physics_step_no_wait", "texture_quick_stamp", "media_stop_off_main", "lua_fast_deadline", "lua_pool", "lua_mem_scale", "prev_word_cache", "ask_later", "clip_offer_slide", "emoji_ahead", "ask_off_thread", "field_waits_off_main", "subtype_off_thread", "dict_binary", "qjs_packed", "qjs_raw", "gl_priority", "gl_surface_view", "gl_remember_level", "gl_smooth_scale", "gl_sharpen", "game_activity", "voice_thread", "panel_steps", "telex_fix", "turkish_case", "wordlist_clean", "wavy_sliders", "themes_stagger", "toolbar_cache", "audio_off_main", "stable_screen_turn", "physics_fast_convert")

    fun init(context: Context) {
        if (sp == null) {
            val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            if (!p.getBoolean(PERF_BETA29_DONE, false)) {
                val e = p.edit()
                for (k in PERF_GONE) e.remove(k)
                e.putBoolean(PERF_BETA29_DONE, true).apply()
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
    val emojiSuggestions: Boolean get() = b(EMOJI_SUGGESTIONS, true)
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
    /** 12.1.0 alpha: short time limit for plugin frames plus a rest after a slow frame. Always on since 12.1.0 beta 29. */
    val frameBudget: Boolean get() = true
    /** 12.1.0 alpha 2: mesh data goes to the GPU through one reusable buffer and changed parts only. Always on since 12.1.0 beta 29. */
    val glFeed: Boolean get() = true
    /** 12.1.0 alpha 3: the 3D scene tests the view first, reuses its surfaces and lists, and keeps uniform locations as numbers. Always on since 12.1.0 beta 29. */
    val sceneFast: Boolean get() = true
    /** 12.1.0 alpha 17: objects that share a model are drawn in one call (OpenGL ES 3.0), and a scene may hold 2048 objects, not 256. Always on since 12.1.0 beta 29. */
    val sceneInstanced: Boolean get() = true
    /** 12.1.0 beta 11: a change to a scene copies only the objects that changed (the others are reused), and an unchanged object keeps its matrices. Always on since 12.1.0 beta 29. */
    val sceneReuseOn: Boolean get() = true
    /** 12.1.0 beta 14: neighbouring see-through surfaces of one model are drawn in one instanced call, in the same order. Always on since 12.1.0 beta 29. */
    val sceneInstAlpha: Boolean get() = true
    /** 12.1.0 beta 15: a kb.scene patch of a Lua plugin is read straight from the flat arguments into the scene, without a map and a list for each object, and the list of pictures is kept until a patch could change it. Always on since 12.1.0 beta 29. */
    val sceneFlat: Boolean get() = true
    /** 12.1.0 beta 16: the copy of the scene for drawing is updated in place when a patch only changes objects (no new map for every patch). Always on since 12.1.0 beta 29. */
    val sceneInPlace: Boolean get() = true
    /** For the object limit only: false until the preferences are read (a test on a computer has none), so tests keep the old limit. Always on since 12.1.0 beta 29. */
    val sceneInstancedOn: Boolean get() = true
    /** 12.1.0 alpha 18: a GL shader may read the built-ins from the KbBuiltins uniform block and a list of numbers from the iData float texture (OpenGL ES 3.0). Always on since 12.1.0 beta 29. */
    val glDataFeed: Boolean get() = true
    /** 12.1.0 alpha 4: a list of numbers crosses between a Lua plugin and the keyboard as one array, not one boxed number each. Always on since 12.1.0 beta 29. */
    val luaPacked: Boolean get() = true
    /** 12.1.0 alpha 6: Lua collects when its heap has grown 30% (not 150%) over the live size. Less memory at the peak, a little more collection work. Read when a plugin loads. Always on since 12.1.0 beta 29. */
    val luaGcTight: Boolean get() = true
    /** 12.1.0 alpha 7: what a Lua plugin sends to the keyboard (scene patches, overlays) crosses as three flat arrays in one call, not one JNI call per value. Always on since 12.1.0 beta 29. */
    val luaFlat: Boolean get() = true
    /** 12.1.0 beta 18: a Lua plugin is profiled (which Lua function was running when the time passed) and the report lists the slowest functions. The plugin runs a little slower while it is on. Off by default. Needs the fast deadline check. Read when a plugin loads. */
    val luaProfiler: Boolean get() = b(LUA_PROFILER, false)
    /** 12.1.0 alpha 21: kb.json.decode of a Lua plugin (and the JSON values the keyboard hands to it) is parsed by C code, not by a Lua script. Always on since 12.1.0 beta 29. */
    val luaNativeJson: Boolean get() = true
    /** 12.1.0 alpha 27: kb.noise for Lua plugins (read when a plugin loads) and kb.noiseGrid for every plugin (read when called). Always on since 12.1.0 beta 29. */
    val nativeNoise: Boolean get() = true
    /** 12.1.0 alpha 28: closing a plugin's OpenGL layer does not make the main thread wait for the drawing thread to stop; the thread stops on its own and frees the surface. Always on since 12.1.0 beta 29. */
    val glAsyncClose: Boolean get() = true
    /** 12.1.0 alpha 28: kb.physics.addMesh returns at once and a second thread builds the mesh; the first step or ray cast waits for it. Always on since 12.1.0 beta 29. */
    val physicsBgMesh: Boolean get() = true
    /** 12.1.0 alpha 29: while a physics mesh is still being built, `step` makes no step (returns 0) instead of waiting for it; ray casts still wait. Always on since 12.1.0 beta 29. */
    val physicsStepNoWait: Boolean get() = true
    /** 12.1.0 alpha 29: a plugin's texture file is told apart from a changed one by a sample of its text, not by hashing all of it (225 ms for a big picture in a report). Always on since 12.1.0 beta 29. */
    val textureQuickStamp: Boolean get() = true
    /** 12.1.0 alpha 29: letting go of the media sessions (when a game closes or the keyboard hides) runs on a background thread. Always on since 12.1.0 beta 29. */
    val mediaStopOffMain: Boolean get() = true
    /** 12.1.0 alpha 32: the list of toolbar buttons is built again only when the plugins, their buttons or the language change, not at every redraw of the toolbar. Always on since 12.1.0 beta 29. */
    val toolbarCache: Boolean get() = true
    /** 12.1.0 alpha 32: a key sound is started, and a plugin voice released, on a background thread. Reports showed the main thread waiting 104 to 267 ms for the sound service and 107 ms for MediaPlayer.release. Always on since 12.1.0 beta 29. */
    val audioOffMain: Boolean get() = true
    /** 12.1.0 alpha 33: the wrapper that turns the screen for a landscape game stays in the keyboard's layout when the turn is 0, so a game starting or ending no longer builds the whole keyboard again. Always on since 12.1.0 beta 29. */
    val stableScreenTurn: Boolean get() = true
    /** 12.1.0 alpha 33: the numbers of a physics call (mesh vertices and indices) are converted in one pass, the indices straight to int. Always on since 12.1.0 beta 29. */
    val physicsFastConvert: Boolean get() = true
    /** 12.1.0 alpha 33: Vietnamese Telex puts the tone on the right letter of the word as it is now (toasn gives toán), and uow gives ươ. Always on since 12.1.0 beta 29. */
    val telexFix: Boolean get() = true
    /** 12.1.0 alpha 33: Turkish and Azerbaijani capitals: I and ı, İ and i are pairs (Shift+i gives İ, and a capital İ is looked up as i). Always on since 12.1.0 beta 29. */
    val turkishCase: Boolean get() = true
    /** 12.1.0 alpha 33: downloaded word lists are cleaned when read: Turkish İ words that were broken by lowercasing, Vietnamese letters stored as base letter plus mark, Russian-only letters in the Ukrainian list. Always on since 12.1.0 beta 29. */
    val wordlistClean: Boolean get() = true
    /** 12.1.0 alpha 35: the tracks of the sliders in Settings are wavy where the slider is filled, and the group titles on the main menu get a wavy line. Always on since 12.1.0 beta 29. */
    val wavySliders: Boolean get() = true
    /** 12.1.0 alpha 35: the theme cards on the Themes page are built one row per frame instead of all in the first frame (the page used to freeze for a moment when it opened). Always on since 12.1.0 beta 29. */
    val themesStagger: Boolean get() = true
    /** 12.1.0 beta 2: plugin voices (start, setAudio, stop) run on one audio thread, a sound that was decoded once is not decoded again, and the microphone events for plugins wait for the last one to be handled. Always on since 12.1.0 beta 29. */
    val voiceThread: Boolean get() = true
    /** 12.1.0 beta 2: the emoji and clipboard panels show their frame first and build the list in the next frame, and an emoji cell whose picture sheet is ready no longer starts an effect of its own. Always on since 12.1.0 beta 29. */
    val panelSteps: Boolean get() = true
    /** 12.1.0 alpha 29: the Lua VM checks the time limit at calls and jumps back instead of through a count hook that costs a test at every instruction. Always on since 12.1.0 beta 29. */
    val luaFastDeadline: Boolean get() = true
    /** 12.1.0 alpha 29: small blocks of a Lua plugin's memory (up to 256 bytes) come from a pool. Always on since 12.1.0 beta 29. */
    val luaPool: Boolean get() = true
    /** 12.1.0 alpha 29: the memory limit of a Lua plugin is a sixth of the phone's memory, between 96 and 256 MB (at most 128 MB in a 32-bit app). Always on since 12.1.0 beta 29. */
    val luaMemScale: Boolean get() = true
    /** 12.1.0 alpha 7: a key with a skin is no longer drawn into its own offscreen layer. Off (default) = the old way. Read when a key is drawn. */
    val flatKeys: Boolean get() = b(FLAT_KEYS, false)
    /** 12.1.0 alpha 8: the word before the previous one (for word triples) is read from the typing app once per word, not at every pause between letters. Always on since 12.1.0 beta 29. */
    val prevWordCache: Boolean get() = true
    /** 12.1.0 alpha 9: reading the text from the typing app when a field opens and when the cursor moves is done after the first frame / once after a burst of moves. Always on since 12.1.0 beta 29. */
    val askLater: Boolean get() = true
    /** 12.1.0 alpha 9: the paste offer above the toolbar fades and slides inside its own row instead of popping in. Always on since 12.1.0 beta 29. */
    val clipOfferSlide: Boolean get() = true
    /** 12.1.0 alpha 9: the row of the paste offer above the toolbar is always there, so the keyboard window never changes height. Off (default) = the row exists only while there is an offer. */
    val clipOfferReserve: Boolean get() = b(CLIP_OFFER_RESERVE, false)
    /** 12.1.0 alpha 9: emoji picture sheets of the open and the neighbouring categories are decoded in the background, and no text emoji is drawn while a sheet loads. Always on since 12.1.0 beta 29. */
    val emojiAhead: Boolean get() = true
    /** 12.1.0 alpha 10: the late check of the first capital letter asks the typing app on a helper thread, so the main thread never waits for the answer. Always on since 12.1.0 beta 29. */
    val askOffThread: Boolean get() = true
    /** 12.1.0 beta 21: the GL drawing thread runs at a higher priority than the default. Read when the thread starts. Always on since 12.1.0 beta 29. */
    val glPriority: Boolean get() = true
    /** 12.1.0 beta 22: sun shadows in 3D scenes read the shadow picture once per pixel instead of nine times. Read when the 3D program is built. Off by default. */
    val sceneFastShadow: Boolean get() = b(SCENE_FAST_SHADOW, false)
    /** 12.1.0 beta 22: only the first four lights of a 3D scene light the pixels. Read when the 3D program is built. Off by default. */
    val sceneLightCap: Boolean get() = b(SCENE_LIGHT_CAP, false)
    val sceneNoDiscard: Boolean get() = b(SCENE_NO_DISCARD, false)
    val glCapHalf: Boolean get() = b(GL_CAP_HALF, false)
    val glProbeUp: Boolean get() = b(GL_PROBE_UP, false)
    val sceneFlatColor: Boolean get() = b(SCENE_FLAT_COLOR, false)
    /** 12.1.0 beta 46: the lighting maths of the 3D scene runs in 16 bit (half precision) where it is safe. On by default (in the beta 45 test on the 9C the world draw fell from 19.2 to 12.1 ms); if the phone refuses the shader the normal one is used. Read when the 3D program is built. */
    val sceneMediump: Boolean get() = b(SCENE_MEDIUMP, true)
    val glNoSharpen: Boolean get() = b(GL_NO_SHARPEN, false)
    val glPassSplit: Boolean get() = b(GL_PASS_SPLIT, false)
    val glLockFull: Boolean get() = b(GL_LOCK_FULL, false)
    val glFullScreen: Boolean get() = b(GL_FULL_SCREEN, false)
    /** 12.1.0 beta 47: test switch. Every 3D layer asks for 60 fps instead of the fps its plugin set (still lowered by the phone's heat). Read when a GL layer starts. Off by default. */
    val glFps60: Boolean get() = b(GL_FPS60, false)
    /** 12.1.0 beta 23: GL layers are drawn on a SurfaceView (a layer of their own, no TextureView copy) instead of a TextureView. Read when a GL layer starts. Always on since 12.1.0 beta 29. */
    val glSurfaceView: Boolean get() = true
    /** 12.1.0 beta 26: a GL layer starts at the resolution step it last settled on (per plugin layer) instead of at 100%. On by default. Read when a GL layer starts. Always on since 12.1.0 beta 29. */
    val glRememberLevel: Boolean get() = true
    /** 12.1.0 beta 26: the resolution changes without resizing the surface: the layer draws into a fixed-size buffer at a smaller viewport and a last pass stretches it. Always on since 12.1.0 beta 29. */
    val glSmoothScale: Boolean get() = true
    /** 12.1.0 beta 26: the last pass of smooth scaling also sharpens (five reads per pixel instead of one). On by default, only used with smooth scaling. Always on since 12.1.0 beta 29. */
    val glSharpen: Boolean get() = true
    /** 12.1.0 beta 24: a full-screen plugin screen without keys runs in an Activity of its own (same process) instead of the keyboard window. Read when the screen opens. Always on since 12.1.0 beta 29. */
    val gameActivity: Boolean get() = !b(LEGACY_GAME_WINDOW, false)
    /** 12.1.0 beta 32: a game that wants landscape, on a phone held portrait, opens in an upright game screen (Android never turns the display); a GL layer that fills the screen is drawn on a SurfaceView and the last GL pass turns its frame (no TextureView copy). On by default since beta 33; off means Android turns the screen as before. Read when the screen opens. */
    val gameTurnGl: Boolean get() = b(GAME_TURN_GL, true)
    /** 12.1.0 beta 31: when a mod's script mentions kb.physics, one physics world is made ahead on the warm-up thread and its create() takes it. On by default; the first switch of the new Performance (beta) list. */
    val physicsSpareWorld: Boolean get() = b(PHYSICS_SPARE_WORLD, true)
    /** 12.1.0 beta 39: a Lua plugin runs with Lua's generational collector (young objects are collected often and the big old heap is left alone) instead of the incremental one. Off by default. Read when the plugin starts. */
    val luaGcGen: Boolean get() = b(LUA_GC_GEN, false)
    /** 12.1.0 beta 27: every 3D scene that does not say anything about `culling` skips objects outside the view and draws opaque ones near to far. Off by default. Read every frame. */
    val sceneAutoCull: Boolean get() = b(SCENE_AUTO_CULL, false)
    /** 12.1.0 beta 69: "auto" (the tier follows the phone and the frame times) or a tier id: low, medium, high. */
    val glTier: String get() = sp?.getString(GL_TIER, "auto") ?: "auto"
    /** 12.1.0 alpha 22: "is the field empty" is asked on the helper thread, and picking a suggestion does not ask the app what stands before the cursor when the keyboard already knows. Alpha 23: the word before the previous one is asked on the helper thread, and the shortcut check on a space waits at most 40 ms. Always on since 12.1.0 beta 29. */
    val fieldWaitsOffMain: Boolean get() = true
    /** 12.1.0 alpha 22: the check of the input-method subtype when a field opens (two calls to Android) runs on a background thread. Always on since 12.1.0 beta 29. */
    val subtypeOffThread: Boolean get() = true
    /** 12.1.0 alpha 19: the word pairs and word triples of a language are read from a file that was built once and is mapped into memory. Always on since 12.1.0 beta 29. */
    val dictBinary: Boolean get() = true
    /** 12.1.0 alpha 19: a long list of numbers (or a Float32Array, Float64Array, Int32Array) crosses between a QuickJS plugin and the keyboard as bytes, not as text. Always on since 12.1.0 beta 29. */
    val qjsPacked: Boolean get() = true
    val qjsRaw: Boolean get() = true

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
