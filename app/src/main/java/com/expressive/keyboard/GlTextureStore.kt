package com.expressive.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Base64

/**
 * Where the bytes of a plugin's texture file come from. The script engine registers a file when a gl layer names it
 * (`textures: { iTex0: "brick.png" }`), the GL thread reads it once, the first time the layer is drawn.
 * Nothing is decoded here: files stay base64 inside the plugin, or on disk for big ones.
 */
internal object GlTextureFiles {
    /** [stamp] changes when the file changes (plugin updated), so a texture uploaded earlier is replaced. */
    class Source(val stamp: Int, val from: String? = null, val load: () -> ByteArray?)

    private const val MAX = 640
    private val map: MutableMap<String, Source> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Source>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Source>?): Boolean = size > MAX
        }
    )

    /** false when the plugin has no such file (or, for a `user:` source, the user has not chosen a picture). */
    fun register(ctx: Context, plugin: KeyboardPlugin, path: String): Boolean {
        GlTextures.userOption(path)?.let { return registerUser(ctx.applicationContext, plugin, path, it) }
        // 12.2.0 beta 77: a picture a mod made while it runs (kb.bake.texture) is known by registerBytes, so it is not "a file missing from the .zip"
        val key = plugin.id + "/" + path
        val stored = plugin.files[path] ?: return map.containsKey(key)
        // 12.3.0 beta 54: kb.scene asks for the same pictures again and again; the very same text as last time needs no work
        // (a big file kept on disk is still looked at, it can change by itself)
        if (!stored.startsWith(PluginParser.MEDIA_MARK) && map[key]?.from === stored) return true
        val app = ctx.applicationContext
        var stamp = (if (BetaPrefs.textureQuickStamp) quickStamp(stored) else stored.hashCode()) * 31 + stored.length
        if (stored.startsWith(PluginParser.MEDIA_MARK)) {
            PluginParser.mediaFile(app, plugin.id, stored)?.let { stamp = stamp * 31 + it.length().toInt() + it.lastModified().toInt() }
        }
        map[key] = Source(stamp, stored) { read(app, plugin, path, stored) }
        return true
    }

    /**
     * 12.1.0 alpha 29: the stamp of a file that is told apart from its changed self by 64 characters spread over the whole text and its
     * length, not by every character. `String.hashCode()` of a big base64 picture took 225 ms the first time (a report's main thread
     * stack during loading). A change to a picture changes the encoded text from the changed spot to its end and usually its length, so the sample sees it.
     */
    private fun quickStamp(s: String): Int {
        val n = s.length
        if (n <= 256) return s.hashCode()
        var h = 17
        val step = n / 64
        var i = 0
        while (i < n) {
            h = h * 31 + s[i].code
            i += step
        }
        for (k in 1..16) h = h * 31 + s[n - k].code
        return h
    }

    /** A picture the user chose in one of the plugin's own `image` settings; a plugin can never name another plugin's picture. */
    private fun registerUser(app: Context, plugin: KeyboardPlugin, path: String, option: String): Boolean {
        if (plugin.config.none { it.id == option && it.type == "image" }) return false
        val f = UserPictures.file(app, plugin.id, option)
        if (!f.isFile) return false
        map[plugin.id + "/" + path] = Source(f.lastModified().toInt() * 31 + f.length().toInt()) { if (f.isFile) f.readBytes() else null }
        return true
    }

    fun get(pluginId: String, path: String): Source? = map[pluginId + "/" + path]

    /** 12.1.0 beta 66: a file the Plugin Studio holds in memory (a terrain being painted), made known under the plugin's id; its stamp follows its bytes. */
    fun registerBytes(pluginId: String, path: String, bytes: ByteArray) {
        map[pluginId + "/" + path] = Source(bytes.contentHashCode() * 31 + bytes.size) { bytes }
    }

    private fun read(app: Context, plugin: KeyboardPlugin, path: String, stored: String): ByteArray? {
        if (stored.startsWith(PluginParser.MEDIA_MARK)) {
            val f = PluginParser.mediaFile(app, plugin.id, stored) ?: return null
            if (f.length() > GlTextures.MAX_FILE_BYTES) throw IllegalArgumentException("file \"$path\" is larger than 16 MB")
            return f.readBytes()
        }
        return Base64.decode(stored, Base64.DEFAULT)
    }
}

/**
 * The textures of one GL renderer. Used on its GL thread only. A texture is created the first time a shader needs it,
 * kept while the layer still lists it, and deleted when the layer stops listing it or the file changes.
 * Pixel (0, 0) of an image is its bottom-left corner, like vUv, so `texture(iTex0, vUv)` shows the picture upright.
 * Colors are premultiplied by alpha, like everything the layer draws.
 */
internal class GlTexturePool(private val glVersion: () -> Int) {
    private class Tex(val id: Int, val w: Int, val h: Int, val stamp: Int, val shared: Boolean)

    class Entry(val index: Int, val spec: GlTexSpec)

    private val cache = HashMap<String, Tex>()

    /** 12.2.0 beta 60: called with the bytes this pool holds on the GPU (width times height times 4 of each picture) and why it changed. */
    var onBytes: ((Long, String) -> Unit)? = null
    private var counted = 0L
    private fun gpuBytesOf(t: Tex): Long = if (t.shared || t.id == 0) 0L else t.w.toLong() * t.h.toLong() * 4L
    private fun changed(delta: Long, cause: String) {
        if (delta == 0L) return
        counted = (counted + delta).coerceAtLeast(0L)
        onBytes?.invoke(counted, cause)
    }
    private val errors = LinkedHashMap<String, String>()
    private var byName: Map<String, Entry> = emptyMap()
    private var synced: OverlayItem.Gl? = null
    private var fallback = 0
    private var blank = 0
    private var standIn = 0
    private var maxSide = 0
    private var aniso = -1f

    // 12.2.0 beta 94: the pictures of the 3D scene are decoded off the GL thread and uploaded a few per frame
    private class Decoded(val packed: TexturePack.Image?, val bitmap: Bitmap?)
    private val pending = HashMap<String, java.util.concurrent.Future<Decoded>>()
    private var uploadNs = 0L
    var waiting = false
        private set
    var loaded = 0
        private set

    /** Pictures that are not in the layer's `textures` but are still in use: the ones of the 3D scene's models and objects. */
    var extraKeep: () -> Collection<GlTexSpec> = { emptyList() }

    /** 12.1.0 beta 52: the compressed copy of a plugin picture from its pack (plugin id, path, file bytes), or null. */
    var packed: (String, String, ByteArray) -> TexturePack.Image? = { _, _, _ -> null }

    /** Call at the start of every frame: cheap unless the layer item changed. */
    fun sync(item: OverlayItem.Gl) {
        uploadNs = 0L
        waiting = false
        if (item === synced) return
        synced = item
        pending.clear()
        byName = item.textures.withIndex().associate { it.value.name to Entry(it.index, it.value) }
        val live = HashMap<String, GlTexSpec>()
        for (s in item.textures) live[s.key] = s
        for (s in extraKeep()) live[s.key] = s
        val entries = cache.entries.iterator()
        var freedBytes = 0L
        while (entries.hasNext()) {
            val e = entries.next()
            val spec = live[e.key]
            if (spec == null || e.value.stamp != stampOf(item, spec)) {
                drop(e.value)
                freedBytes += gpuBytesOf(e.value)
                entries.remove()
            }
        }
        if (freedBytes > 0L) changed(-freedBytes, "pictures the layer no longer lists were freed")
        errors.keys.retainAll(item.textures.map { s -> s.name }.toSet())
    }

    fun entry(name: String): Entry? = byName[name]

    /** Binds the texture of [e] to its own unit (unit 0 belongs to iPrev) and points the sampler uniform at it. */
    fun bind(item: OverlayItem.Gl, e: Entry, loc: Int) {
        val tex = texture(item, e.spec)
        val unit = 1 + e.index
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex.id)
        GLES20.glUniform1i(loc, unit)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    /** Binds the picture of [spec] (a model's or an object's, not one of the layer's `textures`) to texture [unit] and points sampler [loc] at it. */
    fun bindSpec(item: OverlayItem.Gl, spec: GlTexSpec, loc: Int, unit: Int) {
        val tex = texture(item, spec, true)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex.id)
        GLES20.glUniform1i(loc, unit)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    fun size(item: OverlayItem.Gl, e: Entry): FloatArray {
        val tex = texture(item, e.spec)
        return floatArrayOf(tex.w.toFloat(), tex.h.toFloat())
    }

    /** The context is going away with its thread: the textures go with it. */
    fun release() {
        cache.clear()
        if (counted != 0L) { counted = 0L; onBytes?.invoke(0L, "the layer was closed") }
        errors.clear()
        byName = emptyMap()
        synced = null
        fallback = 0
        blank = 0
        standIn = 0
        aniso = -1f
        pending.clear()
    }

    private fun stampOf(item: OverlayItem.Gl, spec: GlTexSpec): Int =
        if (spec.isEmpty || spec.src.startsWith("data:")) 0 else GlTextureFiles.get(item.pluginId, spec.src)?.stamp ?: -1

    private fun drop(t: Tex) {
        if (!t.shared && t.id != 0) GLES20.glDeleteTextures(1, intArrayOf(t.id), 0)
    }

    private fun texture(item: OverlayItem.Gl, spec: GlTexSpec, scene: Boolean = false): Tex {
        cache[spec.key]?.let { return it }
        if (spec.isEmpty) return Tex(blankId(), 1, 1, 0, true).also { cache[spec.key] = it }
        val stamp = stampOf(item, spec)
        var job: java.util.concurrent.Future<Decoded>? = null
        if (scene && !spec.src.startsWith("data:")) {
            job = pending[spec.key] ?: startDecode(item, spec).also { pending[spec.key] = it }
            if (!job.isDone || uploadNs >= SceneLoadThread.UPLOAD_BUDGET_NS) {
                waiting = true
                if (standIn == 0) standIn = onePixel(byteArrayOf(-1, -1, -1, -1)) // white until the picture arrives
                return Tex(standIn, 1, 1, stamp, true) // not cached: it is asked for again in the next frame
            }
            pending.remove(spec.key)
            loaded++
        }
        val t0 = System.nanoTime()
        val tex = try {
            val ready = job?.let { try { it.get() } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e } }
            upload(item, spec, stamp, scene, ready)
        } catch (t: Throwable) {
            // a broken image is reported once and replaced by a 1x1 magenta pixel; it is not decoded again every frame
            errors[spec.name] = "texture ${spec.name}: ${t.message ?: t.javaClass.simpleName}"
            GlSupport.fail(item.frag, errors.values.joinToString("; "))
            Tex(fallbackId(), 1, 1, stamp, true)
        }
        cache[spec.key] = tex
        uploadNs += System.nanoTime() - t0
        changed(gpuBytesOf(tex), "picture " + spec.name + " (" + tex.w + "x" + tex.h + ") was loaded")
        return tex
    }

    private fun limit(): Int {
        if (maxSide == 0) {
            val v = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, v, 0)
            maxSide = minOf(GlTextures.MAX_SIDE, if (v[0] > 0) v[0] else 2048)
        }
        return maxSide
    }

    private fun fallbackId(): Int {
        if (fallback == 0) fallback = onePixel(byteArrayOf(-1, 0, -1, -1)) // magenta: a broken image
        return fallback
    }

    /** A transparent pixel for a slot without a picture: the shader can see it by iTexNSize being 1x1. */
    private fun blankId(): Int {
        if (blank == 0) blank = onePixel(byteArrayOf(0, 0, 0, 0))
        return blank
    }

    private fun onePixel(rgba: ByteArray): Int {
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        val px = java.nio.ByteBuffer.allocateDirect(4).put(rgba)
        px.position(0)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return id[0]
    }

    private fun bytesOf(item: OverlayItem.Gl, spec: GlTexSpec): ByteArray {
        val src = spec.src
        if (src.startsWith("data:")) {
            val comma = src.indexOf(',')
            require(src.substring(0, comma).contains(";base64")) { "a data: URI must be base64" }
            return Base64.decode(src.substring(comma + 1), Base64.DEFAULT)
        }
        val source = GlTextureFiles.get(item.pluginId, src) ?: throw IllegalArgumentException("no file \"$src\" in the plugin")
        val bytes = source.load() ?: throw IllegalArgumentException("file \"$src\" is missing")
        require(bytes.size <= GlTextures.MAX_FILE_BYTES) { "file \"$src\" is larger than 16 MB" }
        return bytes
    }

    /** null when the phone did not take the compressed picture: the file is then decoded as before. */
    private fun uploadPacked(img: TexturePack.Image, spec: GlTexSpec, stamp: Int): Tex? {
        if (img.width > limit() || img.height > limit()) return null
        val id = IntArray(1)
        GLES20.glGetError()
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, spec.minFilter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, spec.magFilter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, spec.wrap.gl)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, spec.wrap.gl)
        for (i in 0 until (if (spec.mipmap) img.levels.size else 1)) {
            val data = img.levels[i]
            val buf = java.nio.ByteBuffer.allocateDirect(data.size).put(data)
            buf.position(0)
            // GL_COMPRESSED_RGB8_ETC2: part of every OpenGL ES 3.0, and it reads ETC1 data
            GLES20.glCompressedTexImage2D(GLES20.GL_TEXTURE_2D, i, 0x9274, TexturePack.side(img.width, i), TexturePack.side(img.height, i), 0, data.size, buf)
        }
        if (spec.mipmap) sceneFilter(spec)
        if (GLES20.glGetError() != GLES20.GL_NO_ERROR) {
            GLES20.glDeleteTextures(1, id, 0)
            return null
        }
        return Tex(id[0], img.width, img.height, stamp, false)
    }

    private fun startDecode(item: OverlayItem.Gl, spec: GlTexSpec): java.util.concurrent.Future<Decoded> {
        limit() // asks GL, so it is done here, not on the loading thread
        val usePacked = glVersion() >= 3 && !spec.nearest
        return SceneLoadThread.submit {
            val bytes = bytesOf(item, spec)
            val img = if (usePacked) packed(item.pluginId, spec.src, bytes) else null
            Decoded(img, if (img == null) decode(bytes, spec) else null)
        }
    }

    /** Smoother ground seen at a flat angle (2x anisotropy); the Low tier mixes no mipmap levels instead. Scene pictures only. */
    private fun sceneFilter(spec: GlTexSpec) {
        if (!spec.mipmap || spec.nearest) return
        if (GlTier.current == QualityTier.LOW) {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_NEAREST)
            return
        }
        if (aniso < 0f) {
            aniso = 0f
            if ((GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: "").contains("GL_EXT_texture_filter_anisotropic")) {
                val v = FloatArray(1)
                GLES20.glGetFloatv(0x84FF, v, 0) // GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT
                aniso = minOf(2f, v[0])
            }
        }
        if (aniso > 1f) GLES20.glTexParameterf(GLES20.GL_TEXTURE_2D, 0x84FE, aniso) // GL_TEXTURE_MAX_ANISOTROPY_EXT
    }

    private fun upload(item: OverlayItem.Gl, spec: GlTexSpec, stamp: Int, scene: Boolean, ready: Decoded?): Tex {
        val bytes by lazy { bytesOf(item, spec) }
        val t0 = System.nanoTime()
        // only pictures of the 3D scene: a shader's own textures may hold exact numbers, and "nearest" pixel art must stay exact
        if (scene && glVersion() >= 3 && !spec.nearest && !spec.src.startsWith("data:")) {
            val img = ready?.packed
            val tex = img?.let { uploadPacked(it, spec, stamp) }
            if (img != null && tex != null) {
                val size = img.levels.take(if (spec.mipmap) img.levels.size else 1).sumOf { it.size.toLong() }
                PackStore.notePicture(spec.src, true, System.nanoTime() - t0, size)
                return tex
            }
        }
        val bmp = ready?.bitmap ?: decode(bytes, spec)
        try {
            val id = IntArray(1)
            GLES20.glGetError() // an old error flag must not be blamed on this image
            GLES20.glGenTextures(1, id, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, spec.minFilter)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, spec.magFilter)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, spec.wrap.gl)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, spec.wrap.gl)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            if (spec.mipmap) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
            if (scene) sceneFilter(spec)
            val err = GLES20.glGetError()
            if (err != GLES20.GL_NO_ERROR) {
                GLES20.glDeleteTextures(1, id, 0)
                throw IllegalStateException("OpenGL error 0x" + Integer.toHexString(err) + " while uploading the image")
            }
            if (scene) {
                val base = bmp.width.toLong() * bmp.height * 4
                PackStore.notePicture(if (spec.src.startsWith("data:")) "inside model" else spec.src, false, System.nanoTime() - t0, if (spec.mipmap) base * 4 / 3 else base)
            }
            return Tex(id[0], bmp.width, bmp.height, stamp, false)
        } finally {
            bmp.recycle()
        }
    }

    /** Decodes at most as large as needed, scales to the upload size and flips it so that the first row is the bottom one. */
    private fun decode(bytes: ByteArray, spec: GlTexSpec): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "not a PNG, JPEG or WebP image" }
        // OpenGL ES 2: repeat and mipmaps need power-of-two sizes
        val needPot = glVersion() < 3 && (spec.wrap != GlTexSpec.Wrap.CLAMP || spec.mipmap)
        val (tw, th) = GlTextures.targetSize(bounds.outWidth, bounds.outHeight, limit(), needPot)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= tw && bounds.outHeight / (sample * 2) >= th) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: throw IllegalArgumentException("the image could not be decoded")
        val m = Matrix().apply { postScale(tw.toFloat() / src.width, -th.toFloat() / src.height) }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) src.recycle()
        return out
    }
}
