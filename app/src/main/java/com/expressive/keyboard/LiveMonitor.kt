package com.expressive.keyboard

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.view.Display
import java.io.File
import java.io.FileInputStream
import java.util.Locale

/** One thread of this app and how much of one core it used in the last second. */
internal class ThreadRow(val tid: Int, val name: String, val percent: Int)

/**
 * One second of the live monitor. A number the phone does not give is -1 (or empty), and the screen then says "not readable"
 * and never shows a made-up number.
 */
internal class LiveSample(
    val atMs: Long,
    /**
     * 12.2.0 beta 79: load of the WHOLE PHONE in percent (-1 when the phone does not give it), and where it came from: "stat" (/proc/stat),
     * "idle" (an estimate from the idle-time counters of every core) or "" (not readable). It is never the load of this app: that is [appPct].
     */
    val loadPct: Int, val loadSource: String,
    /** The same for every core, from the idle-time counters; -1 for a core that gives none. */
    val coreLoad: IntArray,
    /** This app's CPU use as a share of the whole phone (all cores), -1 when not readable. */
    val appPct: Int,
    val clocksMhz: IntArray, val maxMhz: IntArray,
    /** Android's thermal status 0 (none) to 6 (shutdown), -1 when the phone does not give it. */
    val thermal: Int, val batteryC: Float,
    val gpuLoad: Int, val gpuSource: String,
    val pssMb: Int, val javaMb: Int, val nativeMb: Int, val heapUsedMb: Int, val gcCount: Long,
    val freeMb: Int, val lowMb: Int, val totalMb: Int,
    /** /proc/meminfo in kilobytes in the order of the MonitorMath.MEM_ constants (-1 for a line the phone lacks). */
    val mem: LongArray,
    val threads: List<ThreadRow>,
    /** 12.2.0 beta 80: power, storage and the GPU's own timer. */
    val extra: LiveExtra = LiveExtra.NONE
) {
    /** One /proc/meminfo value in kilobytes, -1 when the phone did not give it. */
    fun memKb(i: Int): Long = if (i >= 0 && i < mem.size) mem[i] else -1L
}

/**
 * 12.2.0 beta 80: the sources a phone gives without root that the first monitor left out. A number that is not given is [Int.MIN_VALUE] (current),
 * -1 (the rest) or -1f (the GPU time).
 * [batteryMa] is what the battery reports as its current right now, in mA; phones differ in the sign (most show a minus while discharging) and some
 * give microamps, so the report prints it as reported. [gpuAppMs] is the time the GPU spent on the 3D layers of THIS app per frame, from the GPU's
 * own timer (GpuTimer); it is not a load and says nothing about other apps.
 */
internal class LiveExtra(
    val batteryMa: Int, val batteryMv: Int, val charging: Boolean,
    val storageFreeB: Long, val storageTotalB: Long,
    val gpuAppMs: Float, val gpuAppMaxMs: Float, val gpuLayers: Int
) {
    companion object {
        val NONE = LiveExtra(Int.MIN_VALUE, -1, false, -1L, -1L, -1f, -1f, 0)
    }
}

/** A group of cores that share a top clock (on a Redmi 9C: cpu0-3 at 2.3 GHz and cpu4-7 at 1.8 GHz). Clock and load are averages over the cores of the group; -1 when unknown. */
internal class ClusterRow(val cores: IntArray, val maxMhz: Int, val nowMhz: Int, val avgMhz: Int, val nowLoad: Int, val avgLoad: Int) {
    val label: String get() = MonitorMath.coreLabel(cores)
}

/**
 * 12.2.0 beta 78: the live monitor. Once a second, on a thread of its own, it reads what the phone lets this app read: total CPU load,
 * the clock of every core, the thermal status, a GPU load file where there is one, the memory of this app and of the phone, and how
 * much CPU every thread of this app used. The newest [CAP] seconds are kept in memory (nothing is written to disk).
 *
 * It runs while the Diagnostics page shows a live tab, and for a few minutes after the MCP tool read_perf asked for the "monitor" view,
 * so an AI that plays blind gets the same numbers. A probe at the start tests which files can be opened and writes that into the report,
 * so every number on the screen comes from a file that was really read on this phone.
 */
internal object LiveMonitor {
    const val CAP = 600
    private const val MEMORY_EVERY_MS = 3000L

    private val lock = Any()
    private val ring = ArrayList<LiveSample>()
    private var thread: Thread? = null
    private var users = 0
    private var keepUntil = 0L
    private var appContext: Context? = null

    @Volatile private var probeLines: List<String> = emptyList()
    @Volatile private var gpuRenderer = ""
    @Volatile private var gpuVendor = ""
    @Volatile private var lastError = ""

    // facts that do not change while the app runs
    @Volatile private var cores = 0
    @Volatile private var hz = 100
    private var maxFreqMhz = IntArray(0)
    @Volatile private var clusterGroups: List<IntArray> = emptyList()
    private var idlePaths: Array<Array<String>> = emptyArray()
    private var prevIdleUs = LongArray(0)
    private var prevIdleAt = 0L
    private var gpuLoadPath: String? = null
    @Volatile private var staticInfo = ""
    @Volatile private var displayHz = 0f
    @Volatile private var esVersion = ""
    @Volatile private var vulkanVersion = ""

    // numbers from the previous second
    private var prevCpu: LongArray? = null
    private var prevAppTicks = -1L
    private var prevAt = 0L
    private val prevThread = HashMap<Int, Long>()
    private var memAt = -1000000L
    private var pss = 0; private var javaMb = 0; private var nativeMb = 0
    /** 12.2.0 beta 116: the rest of the PSS split (code, stack, graphics, private other, system, swap), as one report line. */
    @Volatile private var memSplit = ""
    private var batteryAt = -1000000L
    private var batteryC = -1f
    private var batteryMa = Int.MIN_VALUE
    private var batteryMv = -1
    private var charging = false
    private var storageAt = -1000000L
    private var storageFreeB = -1L
    private var storageTotalB = -1L
    private var timerExt = false

    private val GPU_LOAD_FILES = listOf(
        "/sys/kernel/ged/hal/gpu_utilization",
        "/sys/kernel/debug/ged/hal/gpu_utilization",
        "/d/ged/hal/gpu_utilization"
    )

    // ------------------------------------------------------------------------------------------------ control

    /** The Diagnostics page shows a live tab: keep sampling until [release]. */
    fun acquire(context: Context) {
        synchronized(lock) {
            appContext = context.applicationContext
            users++
            startIfNeeded()
        }
    }

    fun release() {
        synchronized(lock) { if (users > 0) users-- }
    }

    /** The MCP monitor view asked: sample for [minutes] more minutes. */
    fun keepAlive(context: Context, minutes: Int) {
        synchronized(lock) {
            appContext = context.applicationContext
            keepUntil = maxOf(keepUntil, SystemClock.elapsedRealtime() + minutes * 60_000L)
            startIfNeeded()
        }
    }

    fun running(): Boolean = synchronized(lock) { thread != null }

    private fun wanted(): Boolean = users > 0 || SystemClock.elapsedRealtime() < keepUntil

    private fun startIfNeeded() {
        if (thread != null) return
        val t = Thread({ loop() }, "kb-monitor")
        t.isDaemon = true
        thread = t
        t.start()
    }

    private fun loop() {
        val ctx = synchronized(lock) { appContext } ?: run { synchronized(lock) { thread = null }; return }
        try { init(ctx) } catch (e: Throwable) { lastError = "init " + e.javaClass.simpleName }
        while (true) {
            synchronized(lock) {
                if (!wanted()) { thread = null; return }
            }
            val t0 = SystemClock.elapsedRealtime()
            try { sample(ctx) } catch (e: Throwable) { lastError = "sample " + e.javaClass.simpleName }
            val spent = SystemClock.elapsedRealtime() - t0
            try { Thread.sleep((1000L - spent).coerceAtLeast(200L)) } catch (e: InterruptedException) { }
        }
    }

    // ------------------------------------------------------------------------------------------------ reading

    private fun readText(path: String, max: Int = 512): String? = try {
        FileInputStream(path).use { ins ->
            val buf = ByteArray(max)
            val n = ins.read(buf)
            if (n <= 0) null else String(buf, 0, n)
        }
    } catch (e: Throwable) {
        null
    }

    private fun init(ctx: Context) {
        var n = 0
        while (n < 16 && File("/sys/devices/system/cpu/cpu$n").exists()) n++
        cores = if (n > 0) n else Runtime.getRuntime().availableProcessors()
        hz = try { Os.sysconf(OsConstants._SC_CLK_TCK).toInt().coerceAtLeast(1) } catch (e: Throwable) { 100 }
        maxFreqMhz = IntArray(cores) { i ->
            (readText("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq", 32)?.trim()?.toIntOrNull() ?: 0) / 1000
        }
        clusterGroups = MonitorMath.clusters(maxFreqMhz)
        // 12.2.0 beta 79: the idle-time counters of every core (microseconds spent in each idle state), when the phone lists them
        idlePaths = Array(cores) { i ->
            val base = "/sys/devices/system/cpu/cpu$i/cpuidle"
            val states = File(base).list()?.filter { it.startsWith("state") }?.sorted() ?: emptyList()
            states.map { "$base/$it/time" }.filter { p -> readText(p, 32)?.trim()?.toLongOrNull() != null }.toTypedArray()
        }
        try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            esVersion = am.deviceConfigurationInfo.glEsVersion ?: ""
        } catch (e: Throwable) { }
        try {
            for (f in ctx.packageManager.systemAvailableFeatures) {
                if (f.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION && f.version > 0) vulkanVersion = MonitorMath.vulkanText(f.version)
            }
        } catch (e: Throwable) { }
        try {
            val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            displayHz = dm.getDisplay(Display.DEFAULT_DISPLAY).refreshRate
        } catch (e: Throwable) { }
        queryRenderer()
        probeLines = runProbe(ctx)
        gpuLoadPath = GPU_LOAD_FILES.firstOrNull { p -> readText(p, 128)?.let { MonitorMath.parseLoad(it) } != null }
        staticInfo = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE
    }

    /** Asks OpenGL for the name of the graphics chip on a 1 x 1 pixel surface that lives for a moment. */
    private fun queryRenderer() {
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val ver = IntArray(2)
            if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) return
            val want = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
            val configs = arrayOfNulls<EGLConfig>(1)
            val num = IntArray(1)
            if (!EGL14.eglChooseConfig(display, want, 0, configs, 0, 1, num, 0) || num[0] < 1) return
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return
            gpuRenderer = GLES20.glGetString(GLES20.GL_RENDERER) ?: ""
            gpuVendor = GLES20.glGetString(GLES20.GL_VENDOR) ?: ""
            timerExt = (GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: "").contains("GL_EXT_disjoint_timer_query")
        } catch (e: Throwable) {
            lastError = "renderer " + e.javaClass.simpleName
        } finally {
            try {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            } catch (e: Throwable) { }
        }
    }

    private fun names(dir: String): String {
        val list = File(dir).list() ?: return "not listed"
        return if (list.isEmpty()) "empty" else list.sorted().take(24).joinToString(", ")
    }

    /** Which files this phone lets the app open. Written once into the report, so nobody has to guess what is readable. */
    private fun runProbe(ctx: Context): List<String> {
        val out = ArrayList<String>()
        fun test(label: String, path: String) {
            val t = readText(path, 160)
            out.add(label + ": " + (if (t == null) "no access" else "ok, starts with \"" + t.trim().replace('\n', ' ').take(40) + "\""))
        }
        test("cpu total load (/proc/stat)", "/proc/stat")
        test("cpu0 clock", "/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq")
        test("cpu0 max clock", "/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq")
        test("cpu4 clock", "/sys/devices/system/cpu/cpu4/cpufreq/scaling_cur_freq")
        test("cpu online list", "/sys/devices/system/cpu/online")
        test("cpu0 time in each clock", "/sys/devices/system/cpu/cpu0/cpufreq/stats/time_in_state")
        test("this app (/proc/self/stat)", "/proc/self/stat")
        test("ram details (/proc/meminfo)", "/proc/meminfo")
        test("zram numbers (/sys/block/zram0/mm_stat)", "/sys/block/zram0/mm_stat")
        test("cpu0 idle time (cpuidle state0)", "/sys/devices/system/cpu/cpu0/cpuidle/state0/time")
        out.add("cpuidle states of cpu0: " + names("/sys/devices/system/cpu/cpu0/cpuidle"))
        out.add("cores with idle-time counters (used for the whole-phone load estimate): " + idlePaths.count { it.isNotEmpty() } + " of " + cores)
        out.add("core clusters (cores with the same top clock): " + clusterGroups.joinToString("; ") { g -> MonitorMath.coreLabel(g) + " top " + (if (g[0] < maxFreqMhz.size) maxFreqMhz[g[0]] else 0) + " MHz" })
        out.add("threads of this app listed: " + (File("/proc/self/task").list()?.size ?: -1))
        var ok = 0
        val zones = ArrayList<String>()
        for (i in 0 until 12) {
            val temp = readText("/sys/class/thermal/thermal_zone$i/temp", 32)
            if (temp != null) {
                ok++
                val type = readText("/sys/class/thermal/thermal_zone$i/type", 32)?.trim() ?: "?"
                zones.add("$type " + temp.trim())
            }
        }
        out.add("thermal zones readable: $ok of 12" + (if (zones.isEmpty()) "" else " (" + zones.take(6).joinToString(", ") + ")"))
        test("battery temperature", "/sys/class/power_supply/battery/temp")
        for (p in GPU_LOAD_FILES) test("gpu load file $p", p)
        out.add("gpu file names in /sys/kernel/ged/hal: " + names("/sys/kernel/ged/hal"))
        out.add("gpu node names in /sys/class/devfreq: " + names("/sys/class/devfreq"))
        out.add("gpu node names in /sys/kernel/gpu: " + names("/sys/kernel/gpu"))
        out.add("gpu node names in /sys/class/kgsl: " + names("/sys/class/kgsl"))
        out.add("gpu load used by the screen: " + (gpuLoadPath ?: "none found yet"))
        out.add("gpu timer for this app's own 3D draws (GL_EXT_disjoint_timer_query listed by the driver): " + (if (timerExt) "yes" else "no"))
        try {
            val raw = (ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            out.add("battery current (BatteryManager): " + (if (raw == Int.MIN_VALUE || raw == 0) "not given" else "ok, raw value $raw"))
        } catch (e: Throwable) { out.add("battery current (BatteryManager): no access") }
        try {
            val sf = StatFs(ctx.filesDir.path)
            out.add("free storage (StatFs): ok, " + f1(sf.availableBytes / 1e9) + " of " + f1(sf.totalBytes / 1e9) + " GB")
        } catch (e: Throwable) { out.add("free storage (StatFs): no access") }
        return out
    }

    private fun sample(ctx: Context) {
        val now = SystemClock.elapsedRealtime()
        val dt = if (prevAt == 0L) 0L else now - prevAt
        prevAt = now

        // CPU load, as two separate numbers. The whole phone: /proc/stat when the phone lets the app read it (Android 8 and later usually
        // does not), else an estimate from the idle-time counters of every core. This app: only its own threads (appPct below).
        val cur = readText("/proc/stat", 8192)?.let { MonitorMath.parseCpuLine(it) }
        val sysPct = MonitorMath.percent(prevCpu, cur)
        prevCpu = cur
        val coreLoad = readCoreLoad()
        val appTicks = readText("/proc/self/stat", 1024)?.let { MonitorMath.parseThreadStat(it) }?.ticks ?: -1L
        var appPct = -1
        if (appTicks >= 0L && prevAppTicks >= 0L && dt > 0L && cores > 0) {
            appPct = (MonitorMath.busyPercent(appTicks - prevAppTicks, dt, hz) / cores).coerceIn(0, 100)
        }
        prevAppTicks = appTicks
        val estimate = MonitorMath.averageLoad(coreLoad, IntArray(cores) { it })
        val loadPct = if (sysPct != null) sysPct else estimate
        val loadSource = if (sysPct != null) "stat" else if (estimate >= 0) "idle" else ""

        // clocks
        val clocks = IntArray(cores) { i ->
            val khz = readText("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq", 32)?.trim()?.toIntOrNull()
            if (khz == null) -1 else khz / 1000
        }
        for (i in 0 until minOf(cores, maxFreqMhz.size)) if (clocks[i] > maxFreqMhz[i]) maxFreqMhz[i] = clocks[i]

        // heat
        val thermal = if (Build.VERSION.SDK_INT >= 29) {
            try { (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus } catch (e: Throwable) { -1 }
        } else -1
        if (now - batteryAt >= 5000L) {
            batteryAt = now
            try {
                val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val t = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
                batteryC = if (t == Int.MIN_VALUE) -1f else t / 10f
                val mv = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
                batteryMv = if (mv > 0) mv else -1
                val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            } catch (e: Throwable) { }
            try {
                // microamps on most phones, milliamps on some: a value of 10000 or more is taken as microamps
                val raw = (ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                batteryMa = MonitorMath.currentMa(raw)
            } catch (e: Throwable) { batteryMa = Int.MIN_VALUE }
        }
        if (now - storageAt >= 10000L) {
            storageAt = now
            try {
                val sf = StatFs(ctx.filesDir.path)
                storageFreeB = sf.availableBytes
                storageTotalB = sf.totalBytes
            } catch (e: Throwable) { storageFreeB = -1L; storageTotalB = -1L }
        }

        // GPU load, only from a file that gave a number in the probe
        var gpuLoad = -1
        var gpuSource = ""
        val gp = gpuLoadPath
        if (gp != null) {
            val v = readText(gp, 128)?.let { MonitorMath.parseLoad(it) }
            if (v != null) { gpuLoad = v; gpuSource = gp }
        }

        // memory of this app: the heavy read happens every few seconds
        if (now - memAt >= MEMORY_EVERY_MS) {
            memAt = now
            try {
                val mi = Debug.MemoryInfo()
                Debug.getMemoryInfo(mi)
                pss = mi.totalPss / 1024
                javaMb = (mi.getMemoryStat("summary.java-heap")?.toIntOrNull() ?: 0) / 1024
                nativeMb = (mi.getMemoryStat("summary.native-heap")?.toIntOrNull() ?: 0) / 1024
                memSplit = "code " + ((mi.getMemoryStat("summary.code")?.toIntOrNull() ?: 0) / 1024) +
                    " MB, stack " + ((mi.getMemoryStat("summary.stack")?.toIntOrNull() ?: 0) / 1024) +
                    " MB, graphics " + ((mi.getMemoryStat("summary.graphics")?.toIntOrNull() ?: 0) / 1024) +
                    " MB, private other " + ((mi.getMemoryStat("summary.private-other")?.toIntOrNull() ?: 0) / 1024) +
                    " MB, system " + ((mi.getMemoryStat("summary.system")?.toIntOrNull() ?: 0) / 1024) +
                    " MB, swapped out " + ((mi.getMemoryStat("summary.total-swap")?.toIntOrNull() ?: 0) / 1024) + " MB"
            } catch (e: Throwable) { }
        }
        var free = 0; var low = 0; var total = 0
        try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val m = ActivityManager.MemoryInfo()
            am.getMemoryInfo(m)
            free = (m.availMem shr 20).toInt(); low = (m.threshold shr 20).toInt(); total = (m.totalMem shr 20).toInt()
        } catch (e: Throwable) { }
        val env = PerfEnv.read()
        val mem = readText("/proc/meminfo", 8192)?.let { MonitorMath.memArray(it) } ?: MonitorMath.memFromTotals(total, free)

        // threads of this app
        val rows = ArrayList<ThreadRow>()
        val seen = HashSet<Int>()
        val tids = File("/proc/self/task").list()
        if (tids != null) {
            for (name in tids) {
                val tid = name.toIntOrNull() ?: continue
                val t = readText("/proc/self/task/$tid/stat", 1024)?.let { MonitorMath.parseThreadStat(it) } ?: continue
                seen.add(tid)
                val before = prevThread[tid]
                prevThread[tid] = t.ticks
                if (before != null && dt > 0L) {
                    val pct = MonitorMath.threadPercent(t.ticks - before, dt, hz)
                    if (pct > 0) rows.add(ThreadRow(tid, t.name, pct))
                }
            }
            prevThread.keys.retainAll(seen)
        }
        rows.sortByDescending { it.percent }

        val s = LiveSample(
            System.currentTimeMillis(), loadPct, loadSource, coreLoad, appPct, clocks, maxFreqMhz.copyOf(), thermal, batteryC, gpuLoad, gpuSource,
            pss, javaMb, nativeMb, env[0].toInt(), env[1], free, low, total, mem, rows.take(10),
            GpuTimes.snapshot().let { g ->
                LiveExtra(batteryMa, batteryMv, charging, storageFreeB, storageTotalB, g?.avgMs ?: -1f, g?.maxMs ?: -1f, g?.layers ?: 0)
            }
        )
        synchronized(lock) {
            ring.add(s)
            if (ring.size > CAP) ring.removeAt(0)
        }
    }

    // ------------------------------------------------------------------------------------------------ reading for the screen

    /** The newest [seconds] samples, oldest first. */
    fun history(seconds: Int): List<LiveSample> = synchronized(lock) {
        if (ring.size <= seconds) ArrayList(ring) else ArrayList(ring.subList(ring.size - seconds, ring.size))
    }

    fun latest(): LiveSample? = synchronized(lock) { if (ring.isEmpty()) null else ring[ring.size - 1] }

    fun coreCount(): Int = cores
    fun chipName(): String = staticInfo
    fun gpuName(): String = gpuRenderer
    fun gpuVendorName(): String = gpuVendor
    fun glEs(): String = esVersion
    fun vulkan(): String = vulkanVersion
    fun refreshHz(): Float = displayHz
    fun probe(): List<String> = probeLines
    fun gpuLoadFile(): String? = gpuLoadPath

    /**
     * 12.2.0 beta 79: the load of every core from the idle-time counters of the kernel (cpuidle). Android stopped letting apps read /proc/stat
     * in 8.0, but these counters sit in the same place as the core clocks, which this phone does let the app read. A core that gives no
     * counter is -1. Everything is -1 when no counter moved, because a counter that is stuck is not a phone at 100%. It is an estimate and
     * the screen and the report say so.
     */
    private fun readCoreLoad(): IntArray {
        val none = IntArray(cores) { -1 }
        var any = false
        val idle = LongArray(cores) { i ->
            val paths = if (i < idlePaths.size) idlePaths[i] else null
            if (paths == null || paths.isEmpty()) {
                -1L
            } else {
                var sum = 0L
                var ok = true
                for (p in paths) {
                    val v = readText(p, 32)?.trim()?.toLongOrNull()
                    if (v == null) { ok = false; break }
                    sum += v
                }
                if (ok) { any = true; sum } else -1L
            }
        }
        val at = SystemClock.elapsedRealtime()
        val before = prevIdleUs
        val beforeAt = prevIdleAt
        if (any) { prevIdleUs = idle; prevIdleAt = at }
        if (!any || before.size != cores || beforeAt <= 0L) return none
        val wallUs = (at - beforeAt) * 1000L
        if (wallUs <= 0L) return none
        val out = IntArray(cores) { -1 }
        var moved = 0L
        for (i in 0 until cores) {
            if (idle[i] < 0L || before[i] < 0L) continue
            val d = idle[i] - before[i]
            if (d > 0L) moved += d
            out[i] = MonitorMath.idleLoad(d, wallUs) ?: -1
        }
        return if (moved > 0L) out else none
    }

    /** One row per cluster (cores that share the same top clock): the clock now and on average, and the load now and on average where known. */
    fun clusterRows(h: List<LiveSample>): List<ClusterRow> {
        val out = ArrayList<ClusterRow>()
        if (h.isEmpty()) return out
        for (g in clusterGroups) {
            var clockSum = 0L
            var clockN = 0
            var loadSum = 0L
            var loadN = 0
            var nowMhz = -1
            var nowLoad = -1
            for ((idx, s) in h.withIndex()) {
                var cs = 0
                var cn = 0
                var ls = 0
                var ln = 0
                for (c in g) {
                    val mhz = if (c < s.clocksMhz.size) s.clocksMhz[c] else -1
                    if (mhz >= 0) { cs += mhz; cn++ }
                    val l = if (c < s.coreLoad.size) s.coreLoad[c] else -1
                    if (l >= 0) { ls += l; ln++ }
                }
                val meanClock = if (cn > 0) cs / cn else -1
                val meanLoad = if (ln > 0) ls / ln else -1
                if (meanClock >= 0) { clockSum += meanClock; clockN++ }
                if (meanLoad >= 0) { loadSum += meanLoad; loadN++ }
                if (idx == h.size - 1) { nowMhz = meanClock; nowLoad = meanLoad }
            }
            var top = 0
            for (c in g) if (c < maxFreqMhz.size && maxFreqMhz[c] > top) top = maxFreqMhz[c]
            out.add(
                ClusterRow(
                    g, top, nowMhz, if (clockN > 0) (clockSum / clockN).toInt() else -1,
                    nowLoad, if (loadN > 0) (loadSum / loadN).toInt() else -1
                )
            )
        }
        return out
    }

    /** The average clock of every core in the window as a percent of its top clock, -1 when unknown. */
    private fun clockPct(rows: List<ClusterRow>): Int {
        var num = 0L
        var den = 0L
        for (r in rows) {
            if (r.avgMhz >= 0 && r.maxMhz > 0) {
                num += r.avgMhz.toLong() * r.cores.size
                den += r.maxMhz.toLong() * r.cores.size
            }
        }
        return if (den > 0L) (num * 100L / den).toInt() else -1
    }

    /** The sentence under the two CPU numbers: does a slowdown come from this app? [ru] picks the language. */
    fun verdictText(h: List<LiveSample>, ru: Boolean): String {
        val apps = h.filter { it.appPct >= 0 }
        val appAvg = if (apps.isEmpty()) -1 else apps.map { it.appPct }.average().toInt()
        val loads = h.filter { it.loadPct >= 0 }
        val sysAvg = if (loads.isEmpty()) -1 else loads.map { it.loadPct }.average().toInt()
        return MonitorMath.verdict(appAvg, sysAvg, clockPct(clusterRows(h)), ru)
    }

    fun thermalLabel(status: Int): String = when (status) {
        0 -> "Normal"
        1 -> "Light"
        2 -> "Moderate"
        3 -> "Severe"
        4 -> "Critical"
        5 -> "Emergency"
        6 -> "Shutdown"
        else -> "Unknown"
    }

    // ------------------------------------------------------------------------------------------------ reading for the report and MCP

    private fun f1(v: Double) = String.format(Locale.US, "%.1f", v)

    /** The lines of the live monitor for the last [seconds] seconds: averages and peaks, and what the phone lets the app read. */
    fun summaryText(seconds: Int): String {
        val h = history(seconds)
        if (h.isEmpty()) return "Live monitor: no samples yet."
        val sb = StringBuilder()
        sb.append("Live monitor: ").append(h.size).append(" samples over the last ").append((h.last().atMs - h.first().atMs) / 1000L).append(" s")
        sb.append(", chip ").append(staticInfo).append(", ").append(cores).append(" cores\n")
        // 12.2.0 beta 79: two separate CPU numbers, each with its own label, so a reader never takes this app's load for the phone's
        val apps = h.filter { it.appPct >= 0 }
        if (apps.isEmpty()) sb.append("CPU of THIS APP ONLY: not readable\n")
        else sb.append("CPU of THIS APP ONLY: average ").append(apps.map { it.appPct }.average().toInt()).append("%, peak ").append(apps.maxOf { it.appPct })
            .append("% of all cores (from /proc/self/stat)\n")
        val loads = h.filter { it.loadPct >= 0 }
        if (loads.isEmpty()) sb.append("CPU of the WHOLE PHONE, all apps: NOT READABLE on this phone. Android blocks /proc/stat for apps since 8.0 and the idle-time counters of the cores gave no numbers. The CPU use of other apps is invisible here, so a low number for this app does not prove that the phone is idle.\n")
        else sb.append("CPU of the WHOLE PHONE, all apps: average ").append(loads.map { it.loadPct }.average().toInt()).append("%, peak ").append(loads.maxOf { it.loadPct })
            .append("%, now ").append(loads.last().loadPct).append("% (")
            .append(if (loads.last().loadSource == "stat") "from /proc/stat" else "an ESTIMATE from the idle-time counters of the cores, not /proc/stat").append(")\n")
        sb.append("Clocks (MHz, lowest / highest seen / hardware max):")
        for (i in 0 until cores) {
            val seen = h.map { if (i < it.clocksMhz.size) it.clocksMhz[i] else -1 }.filter { it >= 0 }
            val max = if (i < maxFreqMhz.size) maxFreqMhz[i] else 0
            sb.append(" cpu").append(i).append(if (seen.isEmpty()) " off" else " " + seen.min() + "/" + seen.max() + "/" + max)
        }
        sb.append('\n')
        val rows = clusterRows(h)
        if (rows.isNotEmpty()) {
            sb.append("CPU clusters (cores that share a top clock; clock in MHz, average over the window):\n")
            for (r in rows) {
                sb.append("  ").append(r.label).append(" (top ").append(r.maxMhz).append(" MHz): clock now ").append(if (r.nowMhz < 0) "off" else r.nowMhz.toString())
                    .append(", average ").append(if (r.avgMhz < 0) "-" else r.avgMhz.toString())
                    .append(if (r.avgMhz >= 0 && r.maxMhz > 0) " (" + (r.avgMhz * 100 / r.maxMhz) + "% of top)" else "")
                    .append(if (r.avgLoad < 0) "; load not readable" else "; load average " + r.avgLoad + "%, now " + r.nowLoad + "% (estimate)").append('\n')
            }
        }
        sb.append("Verdict: ").append(verdictText(h, false)).append('\n')
        val th = h.map { it.thermal }.filter { it >= 0 }
        sb.append("Thermal status: ").append(if (th.isEmpty()) "not given by this phone" else thermalLabel(th.last()) + " now, worst " + thermalLabel(th.max())).append('\n')
        val bat = h.last().batteryC
        if (bat >= 0f) sb.append("Battery temperature: ").append(f1(bat.toDouble())).append(" C\n")
        val g = h.filter { it.gpuLoad >= 0 }
        sb.append("GPU load: ").append(if (g.isEmpty()) "not readable on this phone (see the probe lines)" else "average " + g.map { it.gpuLoad }.average().toInt() + "%, peak " + g.maxOf { it.gpuLoad } + "% from " + g.last().gpuSource).append('\n')
        val gt = h.filter { it.extra.gpuAppMs >= 0f }
        if (gt.isEmpty()) sb.append("GPU time of this app's own 3D layers: no number (").append(GpuTimes.status).append(")\n")
        else sb.append("GPU time of this app's own 3D layers (the GPU's own timer, GL_EXT_disjoint_timer_query; only this app's drawing, not the load of the GPU): average ")
            .append(f1(gt.map { it.extra.gpuAppMs.toDouble() }.average())).append(" ms per frame, peak ").append(f1(gt.maxOf { it.extra.gpuAppMs }.toDouble()))
            .append(" ms, ").append(gt.last().extra.gpuLayers).append(" layer(s) measured. A 60 fps frame has 16.7 ms.\n")
        val ex = h.last().extra
        sb.append("Battery power: ")
            .append(if (ex.batteryMa == Int.MIN_VALUE) "current not given by this phone" else "current " + ex.batteryMa + " mA as the phone reports it (the sign differs between phones)")
            .append(if (ex.batteryMv >= 0) ", " + ex.batteryMv + " mV" else "").append(if (ex.charging) ", charging" else ", not charging").append('\n')
        sb.append("Free storage: ")
            .append(if (ex.storageFreeB < 0L) "not readable" else f1(ex.storageFreeB / 1e9) + " of " + f1(ex.storageTotalB / 1e9) + " GB (" + (ex.storageFreeB * 100L / maxOf(ex.storageTotalB, 1L)) + "% free)").append('\n')
        val l = h.last()
        sb.append("Memory now: PSS ").append(l.pssMb).append(" MB, Java ").append(l.javaMb).append(" MB, native ").append(l.nativeMb)
            .append(" MB, heap used ").append(l.heapUsedMb).append(" MB; phone free ").append(l.freeMb).append(" of ").append(l.totalMb)
            .append(" MB, low-memory line ").append(l.lowMb).append(" MB; garbage collections in this window ").append(l.gcCount - h.first().gcCount).append('\n')
        if (memSplit.isNotEmpty()) sb.append("Memory split of the PSS (the same moment): Java ").append(l.javaMb).append(" MB, native ").append(l.nativeMb).append(" MB, ").append(memSplit).append('\n')
        val rt = l.memKb(MonitorMath.MEM_TOTAL)
        if (rt > 0L) {
            val ra = l.memKb(MonitorMath.MEM_AVAIL)
            val cb = MonitorMath.sumKb(l.memKb(MonitorMath.MEM_CACHED), l.memKb(MonitorMath.MEM_BUFFERS))
            val fromMeminfo = l.memKb(MonitorMath.MEM_FREE) >= 0L
            sb.append("RAM (decimal GB like DevCheck, ").append(if (fromMeminfo) "from /proc/meminfo" else "only total and available from Android; /proc/meminfo is not readable")
                .append("): total ").append(MonitorMath.gbText(rt)).append(" GB, available ").append(MonitorMath.gbText(ra))
                .append(" GB, used ").append(MonitorMath.gbText(if (ra >= 0L) rt - ra else -1L)).append(" GB, cached and buffers ").append(MonitorMath.gbText(cb))
                .append(" GB, free ").append(MonitorMath.gbText(l.memKb(MonitorMath.MEM_FREE))).append(" GB\n")
            val st = l.memKb(MonitorMath.MEM_SWAP_TOTAL)
            val sf = l.memKb(MonitorMath.MEM_SWAP_FREE)
            if (st > 0L && sf >= 0L) sb.append("ZRAM or swap: total ").append(MonitorMath.gbText(st)).append(" GB, in use ").append(MonitorMath.mbText(st - sf))
                .append(" MB, swap cached ").append(MonitorMath.mbText(l.memKb(MonitorMath.MEM_SWAP_CACHED))).append(" MB\n")
            else sb.append("ZRAM or swap: none, or not readable\n")
            if (fromMeminfo) sb.append("RAM detail (MB): shared ").append(MonitorMath.mbText(l.memKb(MonitorMath.MEM_SHMEM))).append(", kernel slab ").append(MonitorMath.mbText(l.memKb(MonitorMath.MEM_SLAB)))
                .append(", app memory ").append(MonitorMath.mbText(l.memKb(MonitorMath.MEM_ANON))).append(", mapped files ").append(MonitorMath.mbText(l.memKb(MonitorMath.MEM_MAPPED)))
                .append(", active ").append(MonitorMath.mbText(l.memKb(MonitorMath.MEM_ACTIVE))).append(", inactive ").append(MonitorMath.mbText(l.memKb(MonitorMath.MEM_INACTIVE)))
                .append(", dirty ").append(MonitorMath.mbText(l.memKb(MonitorMath.MEM_DIRTY))).append('\n')
            val avails = h.map { it.memKb(MonitorMath.MEM_AVAIL) }.filter { it >= 0L }
            if (avails.isNotEmpty()) sb.append("Available RAM in this window: lowest ").append(MonitorMath.gbText(avails.min())).append(" GB, highest ").append(MonitorMath.gbText(avails.max())).append(" GB\n")
        }
        val sums = HashMap<String, Int>()
        for (s in h) for (t in s.threads) sums[t.name] = (sums[t.name] ?: 0) + t.percent
        val top = sums.entries.sortedByDescending { it.value }.take(8)
        if (top.isNotEmpty()) {
            sb.append("Busiest threads of this app (average % of one core over the window):")
            for (e in top) sb.append(" ").append(e.key).append(" ").append(e.value / h.size).append("%,")
            sb.setLength(sb.length - 1)
            sb.append('\n')
        }
        return sb.toString().trimEnd()
    }

    /** One line per second for the last [seconds] seconds, so a stutter can be matched to heat, a slow clock or a busy thread. */
    fun timelineText(seconds: Int): String {
        val h = history(seconds)
        if (h.isEmpty()) return "No samples yet."
        val sb = StringBuilder("# second | phone cpu% | app cpu% | cpu0 / cpu4 MHz | thermal | gpu% | pss MB | RAM available MB | busiest thread\n")
        val t0 = h.last().atMs
        for (s in h) {
            val c0 = if (s.clocksMhz.isNotEmpty()) s.clocksMhz[0] else -1
            val c4 = if (s.clocksMhz.size > 4) s.clocksMhz[4] else -1
            val top = s.threads.firstOrNull()
            sb.append("t-").append((t0 - s.atMs) / 1000L).append(" | ").append(if (s.loadPct >= 0) s.loadPct.toString() else "-").append(" | ").append(if (s.appPct >= 0) s.appPct.toString() else "-")
                .append(" | ").append(c0).append(" / ").append(c4).append(" | ").append(if (s.thermal >= 0) thermalLabel(s.thermal) else "-")
                .append(" | ").append(if (s.gpuLoad >= 0) s.gpuLoad.toString() else "-").append(" | ").append(s.pssMb).append(" | ").append(MonitorMath.mbText(s.memKb(MonitorMath.MEM_AVAIL)))
                .append(" | ").append(if (top == null) "-" else top.name + " " + top.percent + "%").append('\n')
        }
        return sb.toString().trimEnd()
    }

    /** The probe for the diagnostic report; null until the monitor has run once. */
    fun reportBlock(): String? {
        val p = probeLines
        if (p.isEmpty()) return null
        return "Live monitor probe (which files this phone lets the app read; GPU chip " + (if (gpuRenderer.isEmpty()) "unknown" else gpuRenderer) +
            ", OpenGL ES " + esVersion + ", Vulkan " + (if (vulkanVersion.isEmpty()) "not declared by the phone" else vulkanVersion + " (feature flag, major.minor only)") + "):\n" + p.joinToString("\n") { "  $it" } +
            (if (lastError.isEmpty()) "" else "\n  last monitor error: $lastError") + "\n" + summaryText(60)
    }
}
