package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject

/*
 * 12.2.0 beta 32, PocketLight Model editor: the MCP tools for the meshes the editor makes.
 *
 *  - mesh_info reads the editable meshes of a project (models/<name>.mesh.json, written by the Mesh button of the Studio) and says what is
 *    in them (MeshInfo), parts included. It changes nothing.
 *  - mesh_view (beta 33) draws a text picture of a mesh seen from the front, back, left, right, top or at an angle (MeshViews.render), so an
 *    AI that cannot see the screen can check the shape. It changes nothing.
 *  - mesh_edit (beta 32) builds and changes a mesh with a list of steps: add a shape of a size at a place, pick faces, move, scale, rotate,
 *    mirror, array, extrude, paint, delete, and make parts with pivots. It writes models/<name>.mesh.json and the .glb beside it, like Save
 *    in the editor, needs the Write switch and keeps the old project for undo. An AI can build a whole model from a list of boxes.
 *
 *  - 12.2.0 beta 35: mesh_edit also bevels edges (bevel), bakes a soft shadow into the colours (shadow), moves, welds and deletes single
 *    points (move_points, weld, delete_points) and makes animation clips with keyframes on the parts (clip, key, delete_key, clear_track,
 *    delete_clip). The clips are kept in the mesh file and survive later mesh_edit calls. mesh_info lists the clips and, with points, the
 *    numbered points. mesh_view can draw the pose of a clip.
 *
 *  - 12.2.0 beta 39: mesh_edit also unwraps the faces into a picture (unwrap), paints the picture (tex_fill, tex_dab, tex_remove) and builds a
 *    skeleton (bone, delete_bone, bind, smooth_bones); key, delete_key, clear_track and copy_pose take a bone instead of a part. The picture is
 *    kept in models/<name>.paint.png, the layout and the bones in the mesh file. mesh_info lists them.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpMeshes {
    /** Meshes shown by one mesh_info call without a path. */
    const val MAX_SHOWN = 8

    /** Steps one mesh_edit call may carry. */
    const val MAX_OPS = 200

    /** Points one mesh_info call with points lists. */
    const val MAX_POINTS = 200

    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    fun meshInfo(w: StudioWriter, a: JSONObject): String {
        val id = a.optString("project")
        if (id.isBlank()) throw McpError("E_ARGS", "Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
        val entries = PluginPackage.list(stored)
        val meshes = entries.filter { MeshJson.isMeshPath(it.path) }
        val wanted = a.optString("path")
        val targets = if (wanted.isNotBlank()) {
            meshes.filter { it.path == wanted }.ifEmpty { throw McpError("E_NOT_FOUND", "No mesh file \"$wanted\" in this project.", "Use list_files. A mesh file is models/<name>.mesh.json, made by the Mesh button of the Studio or by mesh_edit.") }
        } else {
            meshes
        }
        if (targets.isEmpty()) return "This project has no editable meshes (models/<name>.mesh.json). Make one with the Mesh button of the Studio toolbar or with mesh_edit, then call mesh_info again."
        val out = ArrayList<String>()
        for (e in targets.take(MAX_SHOWN)) {
            val text = if (e.big) null else PluginPackage.read(stored, e.path)
            if (text == null) {
                out += "${e.path}: kept on disk as a big file, so it cannot be read here."
                continue
            }
            val mesh = try {
                MeshJson.read(text)
            } catch (ex: IllegalArgumentException) {
                out += "${e.path}: could not be read (${ex.message})"
                continue
            }
            val glb = entries.firstOrNull { it.path == MeshJson.glbPath(e.path) }?.bytes
            var clipNote: String? = null
            val clips = try { MeshAnim.readClips(text) } catch (ex: IllegalArgumentException) { clipNote = "The clips of this file could not be read (${ex.message})."; emptyList<MeshClip>() }
            var extraNote: String? = null
            val extras = try { MeshExtras.readFrom(stored, e.path, text) } catch (ex: IllegalArgumentException) { extraNote = "The picture or bones of this file could not be read (${ex.message})."; MeshExtras.NONE }
            var block = MeshInfo.lines(e.path, mesh, glb, clips, extras).joinToString("\n")
            if (extraNote != null) block += "\n" + extraNote
            if (clipNote != null) block += "\n" + clipNote
            if (a.optBoolean("points", false)) {
                val lines = MeshPoints.pointLines(mesh, emptyList(), MAX_POINTS)
                block += "\nPoints (number: x y z)" + (if (mesh.vertexCount > MAX_POINTS) ", the first $MAX_POINTS of ${mesh.vertexCount}" else "") + ":\n" + lines.joinToString("\n")
            }
            out += block
        }
        if (targets.size > MAX_SHOWN) out += "${targets.size - MAX_SHOWN} more meshes are not shown. Send path to look at one."
        return out.joinToString("\n\n")
    }

    // ------------------------------------------------------------------------------------------------ mesh_edit

    private fun finite(v: Any?): Double? = (v as? Number)?.toDouble()?.takeIf { it.isFinite() }

    /** [key] of [o] as three numbers (or one number used three times when [single]); [def] when it is not there. */
    private fun vec(o: JSONObject, key: String, label: String, def: FloatArray?, single: Boolean = false): FloatArray {
        if (!o.has(key) || o.isNull(key)) return def ?: bad("$label needs \"$key\".", "Send \"$key\" as [x, y, z].")
        val v = o.opt(key)
        if (single) finite(v)?.let { return floatArrayOf(it.toFloat(), it.toFloat(), it.toFloat()) }
        val l = v as? JSONArray
        if (l == null || l.length() != 3) bad("$label: \"$key\" must be [x, y, z]${if (single) " or one number" else ""}.", "For example \"$key\": [0, 1, 0].")
        return FloatArray(3) { finite(l.opt(it))?.toFloat() ?: bad("$label: \"$key\" must hold numbers.", "For example \"$key\": [0, 1, 0].") }
    }

    private fun num(o: JSONObject, key: String, label: String, def: Float?): Float {
        if (!o.has(key) || o.isNull(key)) return def ?: bad("$label needs \"$key\".", "Send \"$key\" as a number.")
        return finite(o.opt(key))?.toFloat() ?: bad("$label: \"$key\" must be a number.", "For example \"$key\": 0.5.")
    }

    private fun colorOf(o: JSONObject, label: String, def: Int?): Int {
        if (!o.has("color") || o.isNull("color")) return def ?: bad("$label needs \"color\".", "Send \"color\" like \"#5E8C45\".")
        return MeshJson.parseColor(o.opt("color")?.toString().orEmpty()) ?: bad("$label: \"color\" must look like #RRGGBB.", "For example \"#5E8C45\".")
    }

    private fun partOf(m: EditMesh, name: String, label: String): Int =
        m.partNumber(name).also { if (it < 0) bad("$label: there is no part called \"$name\".", "The parts are: ${m.parts.joinToString(", ") { p -> p.name }}. Make one with the part step.") }

    /** The point numbers of [key] of [o], each one a point of the mesh. */
    private fun pointList(o: JSONObject, st: MeshState, label: String): List<Int> {
        val l = o.optJSONArray("points") ?: bad("$label needs \"points\".", "Send a list of point numbers, for example \"points\": [0, 1]. Call mesh_info with points: true to see them.")
        val out = ArrayList<Int>()
        for (k in 0 until l.length()) {
            val n = finite(l.opt(k))
            if (n == null || n != Math.floor(n) || n < 0 || n >= st.mesh.vertexCount) bad("$label: point ${l.opt(k)} does not exist (the mesh has ${st.mesh.vertexCount} points, numbered from 0).", "Call mesh_info with points: true to see the points.")
            out.add(n.toInt())
        }
        return out
    }

    /** The part a modifier step works on: "part" by name, else the part of the first picked face, else the first part. */
    private fun modPart(st: MeshState, o: JSONObject, label: String): Int {
        if (o.has("part") && !o.isNull("part")) return partOf(st.mesh, o.optString("part"), label)
        val first = st.sel.filter { it in st.mesh.faces.indices }.minOrNull()
        return if (first == null) 0 else st.mesh.faces[first].part.coerceIn(0, st.mesh.parts.size - 1)
    }

    private fun axisOf(o: JSONObject, label: String): Int =
        when (o.optString("axis").lowercase()) { "x" -> 0; "y" -> 1; "z" -> 2; else -> bad("$label: \"axis\" must be x, y or z.", "For example \"axis\": \"x\".") }

    /** The number of the clip [o] names in "clip". */
    private fun clipNumber(clips: List<MeshClip>, o: JSONObject, label: String): Int {
        val name = o.optString("clip")
        val i = MeshAnim.find(clips, name)
        if (i < 0) bad("$label: there is no clip called \"$name\".", if (clips.isEmpty()) "Make one first with { \"op\": \"clip\", \"name\": \"walk\", \"duration\": 1 }." else "The clips are: ${clips.joinToString(", ") { c -> c.name }}.")
        return i
    }

    private fun replaceClip(clips: List<MeshClip>, at: Int, with: MeshClip): List<MeshClip> = clips.mapIndexed { k, c -> if (k == at) with else c }

    /** The track a key step works on: the bone in \"bone\" (its track is \"bone:\" and the name) or else the part in \"part\". */
    private fun trackName(st: MeshState, extras: MeshExtras, o: JSONObject, label: String, boneKey: String = "bone", partKey: String = "part"): String {
        if (o.has(boneKey) && !o.isNull(boneKey)) {
            val rig = extras.activeRig ?: bad("$label: the mesh has no bones.", "Make one first with { \"op\": \"bone\", \"name\": \"spine\", \"head\": [0, 0, 0] }.")
            val bi = rig.find(o.optString(boneKey))
            if (bi < 0) bad("$label: there is no bone called \"${o.optString(boneKey)}\".", "The bones are: ${rig.bones.joinToString(", ") { it.name }}.")
            return MeshRig.TRACK + rig.bones[bi].name
        }
        return st.mesh.parts[partOf(st.mesh, o.optString(partKey), label)].name
    }

    /** The picture of [extras] when its layout is for the faces [baked] (the mesh with its modifiers applied), else a clear error. */
    private fun fitTex(extras: MeshExtras, baked: EditMesh, label: String): MeshTex =
        extras.tex?.takeIf { it.fits(baked) } ?: bad("$label: the mesh has no picture that fits its faces.", "Send { \"op\": \"unwrap\" } first, and again after a step that adds, cuts or deletes faces.")

    /** [key] of [o] as a place in the picture: [u, v], each from 0 to 1. */
    private fun uvOf(o: JSONObject, key: String, label: String): FloatArray {
        val l = o.optJSONArray(key)
        if (l == null || l.length() != 2) bad("$label needs \"$key\": [u, v].", "u runs from 0 (left) to 1 (right) and v from 0 (top) to 1 (bottom) of the picture.")
        return FloatArray(2) { k -> (finite(l.opt(k))?.toFloat() ?: bad("$label: \"$key\" must hold numbers.", "For example \"$key\": [0.5, 0.5].")).also { if (it < 0f || it > 1f) bad("$label: \"$key\" must hold numbers from 0 to 1.", "For example \"$key\": [0.5, 0.5].") } }
    }

    /** What [applyOps] gives back: the new state, the clips, the number of steps and a line for each step that has more to say. */
    class Result(val state: MeshState, val steps: Int, val clips: List<MeshClip> = emptyList(), val notes: List<String> = emptyList(), val extras: MeshExtras = MeshExtras.NONE)

    /** Runs the steps in [ops] on [start], in order. An error names the step (1 is the first). Nothing is changed in place. */
    fun applyOps(start: MeshState, ops: JSONArray, startClips: List<MeshClip> = emptyList(), startExtras: MeshExtras = MeshExtras.NONE): Result {
        var st = start
        var clips = startClips
        var extras = startExtras
        val notes = ArrayList<String>()
        var lastColor = 0xCCCCCC
        for (i in 0 until ops.length()) {
            val o = ops.optJSONObject(i) ?: bad("Step ${i + 1} is not an object.", "Send { \"op\": \"add\", \"shape\": \"box\" }.")
            val kind = o.optString("op")
            val label = "Step ${i + 1} ($kind)"
            try {
                st = when (kind) {
                    "add" -> {
                        val shape = o.optString("shape")
                        if (shape !in MeshPrims.KINDS) bad("$label: \"shape\" must be box, cylinder, wedge or plane (got \"$shape\").", "A box is 1 unit big; send size to make it bigger or flatter.")
                        val color = colorOf(o, label, lastColor)
                        lastColor = color
                        val size = vec(o, "size", label, floatArrayOf(1f, 1f, 1f), single = true)
                        val part = if (o.has("part") && !o.isNull("part")) partOf(st.mesh, o.optString("part"), label) else 0
                        val sides = if (!o.has("sides") || o.isNull("sides")) MeshPrims.CYLINDER_SIDES else {
                            val n = finite(o.opt("sides"))
                            if (n == null || n != Math.floor(n) || n < 3 || n > MeshPrims.MAX_SIDES) bad("$label: \"sides\" must be a whole number from 3 to ${MeshPrims.MAX_SIDES}.", "Only a cylinder uses it; the default is ${MeshPrims.CYLINDER_SIDES}.")
                            n.toInt()
                        }
                        MeshOps.add(st, MeshPrims.place(shape, color, size, vec(o, "rotate", label, floatArrayOf(0f, 0f, 0f)), vec(o, "at", label, floatArrayOf(0f, 0f, 0f)), part, sides), part)
                    }
                    "select" -> when {
                        o.optBoolean("all", false) -> MeshOps.selectAll(st)
                        o.optBoolean("none", false) -> MeshOps.selectNone(st)
                        o.optBoolean("piece", false) -> MeshOps.piece(st)
                        o.has("part") -> MeshOps.selectPart(st, partOf(st.mesh, o.optString("part"), label))
                        o.has("faces") -> {
                            val l = o.optJSONArray("faces") ?: bad("$label: \"faces\" must be a list of face numbers.", "For example \"faces\": [0, 1, 4].")
                            val set = HashSet<Int>()
                            for (k in 0 until l.length()) {
                                val n = finite(l.opt(k))
                                if (n == null || n != Math.floor(n) || n < 0 || n >= st.mesh.faces.size) bad("$label: face ${l.opt(k)} does not exist (the mesh has ${st.mesh.faces.size} faces, numbered from 0).", "Call mesh_info to see the size of the mesh.")
                                set.add(n.toInt())
                            }
                            MeshState(st.mesh, set)
                        }
                        else -> bad("$label needs one of: all, none, piece, part or faces.", "For example { \"op\": \"select\", \"part\": \"turret\" }.")
                    }
                    "move" -> vec(o, "by", label, null).let { MeshOps.move(st, it[0], it[1], it[2]) }
                    "scale" -> vec(o, "by", label, null, single = true).let { f ->
                        if (f.any { it <= 0f }) bad("$label: every number in \"by\" must be more than 0.", "A negative scale would turn the faces inside out; use the mirror step for a mirror image.")
                        MeshOps.scale(st, f[0], f[1], f[2])
                    }
                    "rotate" -> {
                        val d = vec(o, "degrees", label, null)
                        val about = if (o.has("about") && !o.isNull("about")) vec(o, "about", label, null) else null
                        MeshOps.rotate(st, d[0], d[1], d[2], about)
                    }
                    "extrude" -> MeshOps.extrude(st, num(o, "dist", label, null))
                    "inset" -> {
                        val wd = num(o, "width", label, null)
                        if (wd <= 0f) bad("$label: \"width\" must be more than 0.", "For example \"width\": 0.05.")
                        MeshOps.inset(st, wd, num(o, "depth", label, 0f))
                    }
                    "paint" -> MeshOps.paint(st, colorOf(o, label, null))
                    "delete" -> MeshOps.delete(st)
                    "mirror" -> {
                        val axis = when (o.optString("axis").lowercase()) { "x" -> 0; "y" -> 1; "z" -> 2; else -> bad("$label: \"axis\" must be x, y or z.", "The picked faces are copied through the plane where that axis is \"at\" (default 0).") }
                        MeshOps.mirror(st, axis, num(o, "at", label, 0f))
                    }
                    "array" -> {
                        val count = num(o, "count", label, null)
                        if (count != Math.floor(count.toDouble()).toFloat() || count < 2 || count > MeshOps.MAX_ARRAY) bad("$label: \"count\" must be a whole number from 2 to ${MeshOps.MAX_ARRAY}.", "count 8 gives the picked faces and 7 copies.")
                        val off = vec(o, "offset", label, null)
                        MeshOps.array(st, count.toInt(), off[0], off[1], off[2])
                    }
                    "part" -> {
                        val name = o.optString("name")
                        if (name.isBlank()) bad("$label needs \"name\".", "For example { \"op\": \"part\", \"name\": \"turret\", \"pivot\": \"bottom\", \"parent\": \"body\" }.")
                        val clean = MeshOps.cleanPartName(name)
                        val existing = st.mesh.partNumber(clean)
                        var next = if (existing < 0) MeshOps.addPart(st, clean) else MeshOps.moveToPart(st, existing)
                        val idx = next.mesh.partNumber(clean)
                        if (o.has("pivot") && !o.isNull("pivot")) {
                            val pv = o.opt("pivot")
                            val xyz = if (pv is String) MeshOps.pivotSpot(next.mesh, idx, pv) else vec(o, "pivot", label, null)
                            next = MeshOps.setPivot(next, idx, xyz[0], xyz[1], xyz[2])
                        }
                        if (o.has("parent")) {
                            val par = if (o.isNull("parent")) "" else o.optString("parent")
                            next = MeshOps.setParent(next, idx, if (par.isBlank()) -1 else partOf(next.mesh, par, label))
                        }
                        next
                    }
                    "bevel" -> {
                        val wd = num(o, "width", label, null)
                        if (wd <= 0f) bad("$label: \"width\" must be more than 0.", "For example \"width\": 0.05.")
                        val which = if (o.has("edges") && !o.isNull("edges")) o.opt("edges") else "sharp"
                        val keys: List<Long> = when {
                            which == "sharp" -> MeshPoints.sharp(st.mesh, st.sel, num(o, "angle", label, 35f))
                            which == "outline" -> {
                                if (st.sel.isEmpty()) bad("$label: edges \"outline\" needs picked faces.", "Pick faces with a select step first, or use edges \"sharp\".")
                                MeshPoints.outline(st.mesh, st.sel)
                            }
                            which is JSONArray -> (0 until which.length()).map { k ->
                                val pair = which.optJSONArray(k)
                                val a0 = if (pair != null && pair.length() == 2) finite(pair.opt(0)) else null
                                val b0 = if (pair != null && pair.length() == 2) finite(pair.opt(1)) else null
                                if (a0 == null || b0 == null || a0 != Math.floor(a0) || b0 != Math.floor(b0) || a0 < 0 || b0 < 0 || a0 >= st.mesh.vertexCount || b0 >= st.mesh.vertexCount || a0 == b0)
                                    bad("$label: edge ${k + 1} of \"edges\" must be two different point numbers of the mesh.", "For example \"edges\": [[0, 1], [1, 2]]. Call mesh_info with points: true to see the points.")
                                MeshPoints.edgeKey(a0.toInt(), b0.toInt())
                            }
                            else -> bad("$label: \"edges\" must be \"sharp\", \"outline\" or a list of [a, b] point pairs.", "For example { \"op\": \"bevel\", \"width\": 0.05 } bevels the sharp edges of the picked faces.")
                        }
                        if (keys.isEmpty()) bad("$label: there is no edge to bevel.", "With edges \"sharp\" the picked faces (every face when none are picked) need edges where two faces meet at the angle or more (default 35 degrees).")
                        val r = MeshPoints.bevel(st.mesh, keys, wd)
                        if (r.done == 0) bad("$label: no edge could be bevelled (${r.note ?: "none was usable"}).", "An edge needs exactly two faces and both ends of it must meet exactly three faces, like the edges of a box.")
                        notes += "Step ${i + 1} (bevel): ${r.done} edge${if (r.done == 1) "" else "s"} bevelled" + (if (r.skipped > 0) ", ${r.skipped} left as they were (${r.note})" else "") + "."
                        MeshState(r.mesh, emptySet())
                    }
                    "shadow" -> {
                        val strength = num(o, "strength", label, 1f)
                        MeshState(MeshPoints.bakeShadow(st.mesh, st.sel, strength), st.sel)
                    }
                    "move_points" -> {
                        val by = vec(o, "by", label, null)
                        MeshState(MeshPoints.movePoints(st.mesh, pointList(o, st, label), by[0], by[1], by[2]), st.sel)
                    }
                    "weld" -> MeshState(MeshPoints.weld(st.mesh, pointList(o, st, label)), emptySet())
                    "delete_points" -> MeshState(MeshPoints.deletePoints(st.mesh, pointList(o, st, label)), emptySet())
                    "clip" -> {
                        val clean = MeshAnim.cleanName(o.optString("name"))
                        if (clean.isEmpty()) bad("$label needs \"name\".", "For example { \"op\": \"clip\", \"name\": \"walk\", \"duration\": 1, \"loop\": true }. A name has letters, digits, _ and - (24 at most).")
                        val dur = if (o.has("duration") && !o.isNull("duration")) num(o, "duration", label, null) else null
                        if (dur != null && (dur < MeshAnim.MIN_DURATION || dur > MeshAnim.MAX_DURATION)) bad("$label: \"duration\" must be from ${MeshAnim.MIN_DURATION} to ${MeshAnim.MAX_DURATION} seconds.", "For example \"duration\": 1.5.")
                        val loopNow = if (o.has("loop") && !o.isNull("loop")) o.optBoolean("loop", true) else null
                        val at = MeshAnim.find(clips, clean)
                        clips = if (at < 0) {
                            if (clips.size >= MeshAnim.MAX_CLIPS) bad("$label: a mesh has at most ${MeshAnim.MAX_CLIPS} clips.", "Delete one with delete_clip first.")
                            clips + MeshClip(clean, dur ?: 1f, loopNow ?: true, emptyList())
                        } else {
                            var c = clips[at]
                            if (dur != null) c = MeshAnim.withDuration(c, dur)
                            if (loopNow != null) c = MeshClip(c.name, c.duration, loopNow, c.tracks)
                            replaceClip(clips, at, c)
                        }
                        st
                    }
                    "key" -> {
                        val ci = clipNumber(clips, o, label)
                        val c = clips[ci]
                        val part = trackName(st, extras, o, label)
                        val t = num(o, "t", label, null)
                        val cur = MeshAnim.sample(c.trackOf(part), t)
                        val pos = if (o.has("pos") && !o.isNull("pos")) vec(o, "pos", label, null) else floatArrayOf(cur[0], cur[1], cur[2])
                        val rot = if (o.has("rot") && !o.isNull("rot")) vec(o, "rot", label, null) else floatArrayOf(cur[3], cur[4], cur[5])
                        val sc = if (o.has("scale") && !o.isNull("scale")) vec(o, "scale", label, null, single = true) else floatArrayOf(cur[6], cur[7], cur[8])
                        clips = replaceClip(clips, ci, MeshAnim.setKey(c, part, t, floatArrayOf(pos[0], pos[1], pos[2], rot[0], rot[1], rot[2], sc[0], sc[1], sc[2])))
                        if (o.has("ease")) {
                            val ease = MeshAnim.EASES.indexOf(o.optString("ease"))
                            if (ease < 0) bad("$label: \"ease\" must be ${MeshAnim.EASES.joinToString(", ")}.", "For example \"ease\": \"smooth\".")
                            clips = replaceClip(clips, ci, MeshAnim.setEase(clips[ci], part, t, ease))
                        }
                        st
                    }
                    "copy_pose" -> {
                        val ci = clipNumber(clips, o, label)
                        val c = clips[ci]
                        val from = trackName(st, extras, o, label)
                        val to = if (o.has("to_part") || o.has("to_bone")) trackName(st, extras, o, label, "to_bone", "to_part") else from
                        val t = num(o, "t", label, null)
                        val toT = num(o, "to_t", label, t)
                        var v = MeshAnim.sample(c.trackOf(from), t)
                        if (o.optBoolean("flip", false)) v = MeshAnim.mirrorPose(v)
                        clips = replaceClip(clips, ci, MeshAnim.setKey(c, to, toT, v))
                        st
                    }
                    "loop_cut" -> {
                        val e = o.optJSONArray("edge")
                        if (e == null || e.length() != 2) bad("$label needs \"edge\": [a, b].", "Call mesh_info with points: true to see the points.")
                        val r = MeshLoop.cut(st.mesh, e.optInt(0, -1), e.optInt(1, -1), num(o, "ratio", label, 0.5f))
                        notes.add("$label: loop cut through ${r.cut} faces")
                        MeshState(r.mesh, r.picked)
                    }
                    "boolean" -> {
                        val example = "For example { \"op\": \"boolean\", \"mode\": \"subtract\", \"part\": \"body\", \"with\": \"cutter\" }."
                        val mode = MeshBoolean.MODES.indexOf(o.optString("mode").lowercase())
                        if (mode < 0) bad("$label: \"mode\" must be subtract, join or intersect.", example)
                        val other = o.optString("with")
                        if (other.isBlank()) bad("$label needs \"with\", the name of the second part.", example)
                        val done = MeshBoolean.combine(st, modPart(st, o, label), partOf(st.mesh, other, label), mode)
                        notes.add("$label: the faces were numbered again, ${done.mesh.faces.size} faces now")
                        done
                    }
                    "modifier" -> {
                        val pi = modPart(st, o, label)
                        val type = o.optString("type")
                        val mod = when (type) {
                            "mirror" -> MeshMod("mirror", axis = axisOf(o, label), at = num(o, "at", label, 0f))
                            "array" -> {
                                val count = num(o, "count", label, null)
                                if (count != Math.floor(count.toDouble()).toFloat()) bad("$label: \"count\" must be a whole number from 2 to ${MeshOps.MAX_ARRAY}.", "count 4 gives the part and 3 copies.")
                                MeshMod("array", count = count.toInt(), offset = vec(o, "offset", label, null))
                            }
                            "solidify" -> MeshMod("solidify", thickness = num(o, "thickness", label, 0.05f))
                            "subdivide" -> {
                                val levels = num(o, "levels", label, 1f)
                                if (levels != Math.floor(levels.toDouble()).toFloat()) bad("$label: \"levels\" must be 1 or 2.", "For example \"levels\": 2.")
                                MeshMod("subdivide", levels = levels.toInt(), smooth = o.optBoolean("smooth", false))
                            }
                            "decimate" -> {
                                val ratio = num(o, "ratio", label, 0.5f)
                                if (!(ratio >= MeshMods.MIN_RATIO && ratio <= MeshMods.MAX_RATIO)) bad("$label: \"ratio\" must be from ${MeshMods.MIN_RATIO} to ${MeshMods.MAX_RATIO}.", "ratio 0.5 keeps half of the triangles.")
                                MeshMod("decimate", ratio = ratio)
                            }
                            "camo" -> {
                                val colors: List<Int> = if (o.has("colors") && !o.isNull("colors")) {
                                    val l = o.optJSONArray("colors") ?: bad("$label: \"colors\" must be a list of colours.", "For example \"colors\": [\"#5E6B3A\", \"#2F3B22\", \"#7A5C34\"]. The first one is the base.")
                                    (0 until l.length()).map { k -> MeshJson.parseColor(l.optString(k)) ?: bad("$label: colour ${k + 1} of \"colors\" must look like #RRGGBB.", "For example \"#5E6B3A\".") }
                                } else {
                                    MeshMods.presetColors(o.optString("preset").ifBlank { "woodland" }) ?: bad("$label: \"preset\" must be woodland, desert or winter.", "Or send \"colors\", 2 to 5 colours; the first one is the base.")
                                }
                                MeshMod("camo", colors = colors, size = num(o, "size", label, 1.5f), seed = num(o, "seed", label, 1f).toInt())
                            }
                            else -> bad("$label: \"type\" must be mirror, array, solidify, subdivide, decimate or camo (got \"$type\").", "For example { \"op\": \"modifier\", \"type\": \"mirror\", \"axis\": \"x\" }.")
                        }
                        notes.add("$label: ${mod.label()} is on part ${st.mesh.parts[pi].name}")
                        MeshMods.add(st, pi, mod)
                    }
                    "remove_modifier" -> {
                        val pi = modPart(st, o, label)
                        val index = if (o.has("index") && !o.isNull("index")) num(o, "index", label, null).toInt() else null
                        MeshMods.remove(st, pi, index)
                    }
                    "clear_modifiers" -> MeshMods.clear(st, modPart(st, o, label))
                    "apply_modifiers" -> {
                        val only = if (o.has("part") && !o.isNull("part")) partOf(st.mesh, o.optString("part"), label) else null
                        val done = MeshMods.apply(st, only)
                        notes.add("$label: the faces were numbered again, ${done.mesh.faces.size} faces now")
                        done
                    }
                    "knife" -> {
                        val r = if (o.has("points") && !o.isNull("points")) {
                            val l = pointList(o, st, label)
                            if (l.size != 2) bad("$label: \"points\" must hold two point numbers.", "For example { \"op\": \"knife\", \"points\": [0, 2] }: two corners of one face that are not next to each other.")
                            MeshCut.knifePoints(st.mesh, l[0], l[1])
                        } else {
                            val e = o.optJSONArray("edges")
                            val p0 = e?.optJSONArray(0)
                            val p1 = e?.optJSONArray(1)
                            if (e == null || e.length() != 2 || p0 == null || p1 == null || p0.length() != 2 || p1.length() != 2) bad("$label needs \"points\": [a, b] or \"edges\": [[a, b], [c, d]].", "Call mesh_info with points: true to see the points. For example { \"op\": \"knife\", \"edges\": [[0, 1], [2, 3]] }.")
                            MeshCut.knifeEdges(st.mesh, MeshPoints.edgeKey(p0.optInt(0, -1), p0.optInt(1, -1)), MeshPoints.edgeKey(p1.optInt(0, -1), p1.optInt(1, -1)), num(o, "ratio", label, 0.5f))
                        }
                        notes.add("$label: ${r.note}")
                        MeshState(r.mesh, r.picked)
                    }
                    "bridge" -> {
                        val l: List<Int> = if (o.has("faces") && !o.isNull("faces")) {
                            val arr = o.optJSONArray("faces") ?: bad("$label: \"faces\" must be two face numbers.", "For example \"faces\": [4, 9].")
                            (0 until arr.length()).map { k -> arr.optInt(k, -1) }
                        } else {
                            st.sel.sorted()
                        }
                        if (l.size != 2) bad("$label needs two faces.", "Send \"faces\": [a, b] or pick exactly two faces with a select step first.")
                        val r = MeshCut.bridge(st.mesh, l[0], l[1])
                        notes.add("$label: ${r.note}")
                        MeshState(r.mesh, r.picked)
                    }
                    "merge" -> {
                        val only = if (o.has("points") && !o.isNull("points")) pointList(o, st, label) else null
                        val r = MeshCut.mergeNear(st.mesh, only, num(o, "distance", label, 0.01f))
                        notes.add("$label: ${r.note}")
                        MeshState(r.mesh, emptySet())
                    }
                    "delete_key" -> {
                        val ci = clipNumber(clips, o, label)
                        val part = trackName(st, extras, o, label)
                        val gone = MeshAnim.deleteKey(clips[ci], part, num(o, "t", label, null))
                        if (gone === clips[ci]) bad("$label: \"$part\" has no key at that time in clip \"${clips[ci].name}\".", "Call mesh_info to see the keys of the clips.")
                        clips = replaceClip(clips, ci, gone)
                        st
                    }
                    "clear_track" -> {
                        val ci = clipNumber(clips, o, label)
                        val part = trackName(st, extras, o, label)
                        clips = replaceClip(clips, ci, MeshAnim.clearTrack(clips[ci], part))
                        st
                    }
                    "unwrap" -> {
                        val size = if (o.has("size") && !o.isNull("size")) num(o, "size", label, null).toInt() else MeshTex.DEFAULT_SIZE
                        if (size !in MeshTex.SIZES) bad("$label: \"size\" must be ${MeshTex.SIZES.joinToString(", ")}.", "For example \"size\": 256.")
                        val made = MeshTex.unwrap(MeshMods.bake(st.mesh), size)
                        extras = extras.withTex(made)
                        notes.add("$label: ${made.line()}, packed by ${if (MeshAtlas.used) "xatlas" else "rows"}; the colours the faces have now are painted into it")
                        st
                    }
                    "tex_fill" -> {
                        val baked = MeshMods.bake(st.mesh)
                        val tex = fitTex(extras, baked, label)
                        val faces: List<Int> = when {
                            o.has("part") && !o.isNull("part") -> {
                                val pi = partOf(st.mesh, o.optString("part"), label)
                                baked.faces.indices.filter { baked.faces[it].part == pi }
                            }
                            o.has("faces") && !o.isNull("faces") -> {
                                val l = o.optJSONArray("faces") ?: bad("$label: \"faces\" must be a list of face numbers.", "For example \"faces\": [0, 1, 4]. The numbers are those of the mesh with its modifiers applied.")
                                (0 until l.length()).map { k ->
                                    val n = finite(l.opt(k))
                                    if (n == null || n != Math.floor(n) || n < 0 || n >= baked.faces.size) bad("$label: face ${l.opt(k)} does not exist (the mesh has ${baked.faces.size} faces after its modifiers, numbered from 0).", "Call mesh_info to see the size of the mesh.")
                                    n.toInt()
                                }
                            }
                            else -> {
                                require(baked.faces.size == st.mesh.faces.size) { "the picked faces are numbered before the modifiers; send \"part\" or \"faces\" instead" }
                                st.sel.sorted()
                            }
                        }
                        if (faces.isEmpty()) bad("$label has no faces to fill.", "Send \"part\": name, or \"faces\": [numbers], or pick faces with a select step first.")
                        extras = extras.withTex(MeshTex.fill(tex, faces, colorOf(o, label, null)))
                        st
                    }
                    "tex_dab" -> {
                        val tex = fitTex(extras, MeshMods.bake(st.mesh), label)
                        val at = uvOf(o, "at", label)
                        val radius = num(o, "radius", label, 3f)
                        if (radius < 0.5f || radius > 64f) bad("$label: \"radius\" must be from 0.5 to 64 pixels.", "For example \"radius\": 3.")
                        val color = colorOf(o, label, null)
                        val px = tex.pixels.copyOf()
                        if (o.has("to") && !o.isNull("to")) {
                            val to = uvOf(o, "to", label)
                            MeshTex.stroke(px, tex.size, at[0], at[1], to[0], to[1], radius, color)
                        } else {
                            MeshTex.dab(px, tex.size, at[0] * tex.size, at[1] * tex.size, radius, color)
                        }
                        extras = extras.withTex(tex.withPixels(px))
                        st
                    }
                    "tex_remove" -> {
                        extras = extras.withTex(null)
                        st
                    }
                    "bone" -> {
                        val clean = MeshRig.cleanName(o.optString("name"))
                        if (clean.isEmpty()) bad("$label needs \"name\".", "For example { \"op\": \"bone\", \"name\": \"spine\", \"head\": [0, 0.5, 0], \"tail\": [0, 1.5, 0] }. A name has letters, digits, _ and - (24 at most).")
                        val head = vec(o, "head", label, null)
                        val tail = if (o.has("tail") && !o.isNull("tail")) vec(o, "tail", label, null) else floatArrayOf(head[0], head[1] + 0.5f, head[2])
                        val rig0 = extras.rig ?: MeshRig(emptyList())
                        val at = rig0.find(clean)
                        var parent = if (at >= 0) rig0.bones[at].parent else -1
                        if (o.has("parent")) {
                            val pn = if (o.isNull("parent")) "" else o.optString("parent")
                            parent = if (pn.isBlank()) -1 else rig0.find(pn)
                            if (parent < 0 && pn.isNotBlank()) bad("$label: there is no bone called \"$pn\" to sit on.", "Make the parent bone first. The bones are: ${rig0.bones.joinToString(", ") { it.name }.ifEmpty { "none yet" }}.")
                        }
                        if (at >= 0 && parent >= 0) {
                            var up = parent
                            var guard = 0
                            while (up != -1 && guard <= rig0.bones.size) {
                                require(up != at) { "bone \"$clean\" cannot sit on itself or on a bone that sits on it" }
                                up = rig0.bones[up].parent
                                guard++
                            }
                        }
                        extras = extras.withRig(rig0.put(MeshBone(clean, head, tail, parent)))
                        st
                    }
                    "delete_bone" -> {
                        val rig0 = extras.rig
                        val bi = rig0?.find(o.optString("name")) ?: -1
                        if (rig0 == null || bi < 0) bad("$label: there is no bone called \"${o.optString("name")}\".", "Call mesh_info to list the bones.")
                        val gone = rig0.bones[bi].name
                        extras = extras.withRig(rig0.remove(bi))
                        clips = clips.map { c -> c.withTracks(c.tracks.filter { !it.part.equals(MeshRig.TRACK + gone, ignoreCase = true) }) }
                        st
                    }
                    "bind" -> {
                        val rig0 = extras.activeRig ?: bad("$label: the mesh has no bones.", "Make one first with the bone step.")
                        val part = st.mesh.parts[partOf(st.mesh, o.optString("part"), label)].name
                        val bn = if (o.has("bone") && !o.isNull("bone")) o.optString("bone") else ""
                        extras = extras.withRig(rig0.pin(part, bn.ifBlank { null }))
                        notes.add(if (bn.isBlank()) "$label: part $part follows its nearest bones again" else "$label: every point of part $part follows bone $bn alone")
                        st
                    }
                    "smooth_bones" -> {
                        val rig0 = extras.activeRig ?: bad("$label: the mesh has no bones.", "Make one first with the bone step.")
                        val v = num(o, "value", label, null)
                        if (v < 0f || v > 1f) bad("$label: \"value\" must be from 0 (hard) to 1 (soft).", "For example \"value\": 0.3.")
                        extras = extras.withRig(rig0.withSmooth(v))
                        st
                    }
                    "delete_clip" -> {
                        val ci = clipNumber(clips, o, label)
                        clips = clips.filterIndexed { k, _ -> k != ci }
                        st
                    }
                    else -> bad("Step ${i + 1}: \"op\" must be add, select, move, scale, rotate, extrude, inset, paint, delete, mirror, array, part, bevel, shadow, move_points, weld, delete_points, clip, key, delete_key, clear_track, delete_clip, copy_pose, loop_cut, modifier, remove_modifier, clear_modifiers, apply_modifiers, knife, bridge, merge, unwrap, tex_fill, tex_dab, tex_remove, bone, delete_bone, bind, smooth_bones or boolean (got \"$kind\").", "Send { \"op\": \"add\", \"shape\": \"box\" }.")
                }
            } catch (e: IllegalArgumentException) {
                bad("$label: ${e.message}", "Nothing was saved. Fix the step and send the list again.")
            }
        }
        return Result(st, ops.length(), clips, notes, extras)
    }

    private fun meshEdit(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        return synchronized(w) {
            val id = a.optString("project")
            if (id.isBlank()) bad("Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
            val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
            val rawPath = a.optString("path")
            if (rawPath.isBlank()) bad("Missing argument \"path\".", "Send the mesh file, for example models/tank.mesh.json. It is made when it is not there yet.")
            val path = PluginPackage.cleanPath(rawPath) ?: bad("\"$rawPath\" is not a valid file name.", "Use letters, digits, _ . - and / only, for example models/tank.mesh.json.")
            if (!MeshJson.isMeshPath(path) || path.removePrefix("models/").removeSuffix(MeshJson.SUFFIX).contains('/')) bad("\"path\" must look like models/<name>.mesh.json (got \"$path\").", "For example models/tank.mesh.json.")
            val ops = a.optJSONArray("ops") ?: bad("Missing argument \"ops\".", "Send a list, for example [{\"op\":\"add\",\"shape\":\"box\",\"size\":[2,0.5,3],\"color\":\"#5E8C45\"}].")
            if (ops.length() < 1 || ops.length() > MAX_OPS) bad("Send 1 to $MAX_OPS steps (got ${ops.length()}).", "Split the work over several calls; the mesh in the file is the start of the next call.")

            val entries = PluginPackage.list(stored).map { it.path }.toSet()
            val glbPath = MeshJson.glbPath(path)
            if (glbPath in entries && path !in entries) bad("$glbPath is already in the project and was not made by the mesh editor.", "Pick another name, for example models/${MeshJson.safeStem(path.removePrefix("models/").removeSuffix(MeshJson.SUFFIX))}2.mesh.json.")
            val fresh = a.optBoolean("fresh", false)
            val existed = path in entries && !fresh
            var startClips: List<MeshClip> = emptyList()
            var startExtras = MeshExtras.NONE
            val start = if (existed) {
                val text = PluginPackage.read(stored, path) ?: throw McpError("E_FAILED", "$path could not be read.", "It may be a big file kept on disk. Send fresh: true to start a new mesh in its place.")
                val mesh = try { MeshJson.read(text) } catch (e: IllegalArgumentException) { bad("$path cannot be used: ${e.message}", "Fix the file or send fresh: true to start a new mesh in its place.") }
                startClips = try { MeshAnim.readClips(text) } catch (e: IllegalArgumentException) { bad("$path has clips that cannot be used: ${e.message}", "Fix the file or send fresh: true to start a new mesh in its place.") }
                startExtras = try { MeshExtras.readFrom(stored, path, text) } catch (e: IllegalArgumentException) { bad("$path has a picture or bones that cannot be used: ${e.message}", "Fix the file or send fresh: true to start a new mesh in its place.") }
                MeshState(mesh, emptySet())
            } else {
                MeshState.EMPTY
            }
            val result = applyOps(start, ops, startClips, startExtras)
            val mesh = result.state.mesh
            if (mesh.isEmpty()) bad("The mesh has no faces after these steps, so there is nothing to save.", "Start with an add step.")
            val stem = path.removePrefix("models/").removeSuffix(MeshJson.SUFFIX)
            val glb = try { MeshGlb.write(mesh, stem, result.clips, result.extras) } catch (e: IllegalArgumentException) { bad("Not saved: ${e.message}", "Nothing was changed.") }
            val saved = try {
                val png = MeshTex.pngPath(path)
                val picture = result.extras.tex?.png()
                val puts = mutableListOf(path to MeshJson.write(mesh, stem, result.clips, result.extras).toByteArray(Charsets.UTF_8), glbPath to glb)
                if (picture != null) puts.add(png to picture)
                PluginPackage.putAll(stored, puts, if (picture == null) listOf(png) else emptyList())
            } catch (e: IllegalArgumentException) {
                bad("Not saved: ${e.message}", "Nothing was changed.")
            }
            w.save(id, stored, saved)
            val b = mesh.bounds()
            // 12.2.0 beta 39: what the picture and the bones came to
            val texNow = result.extras.tex
            val texNote = if (texNow == null) "" else if (texNow.fits(MeshMods.bake(mesh))) " Picture: ${texNow.line()}, saved as ${MeshTex.pngPath(path)} and in the .glb." else " Warning: the faces changed after the unwrap, so the .glb leaves the picture out. Send an unwrap step again."
            val rigNow = result.extras.activeRig
            val rigNote = if (rigNow == null) "" else " Bones: ${rigNow.bones.joinToString(", ") { it.name }}; the .glb is a skin of them with weights from the distance to each bone, and only the bone tracks of the clips are in it."
            "${if (existed) "Changed" else "Made"} $path after ${result.steps} step${if (result.steps == 1) "" else "s"}: ${mesh.faces.size} faces, ${mesh.triangleCount} triangles, ${mesh.vertexCount} points" +
                (if (mesh.hasDefaultParts()) "" else ", ${mesh.parts.size} parts (${mesh.parts.joinToString(", ") { it.name }})") +
                (if (result.clips.isEmpty()) "" else ", ${result.clips.size} clip${if (result.clips.size == 1) "" else "s"} (${result.clips.joinToString(", ") { it.name }})") +
                String.format(java.util.Locale.US, ". Size %.2f x %.2f x %.2f units.", b[3] - b[0], b[4] - b[1], b[5] - b[2]) +
                " Saved $glbPath (${ModelReport.sizeText(glb.size)}). Put it in a scene with add_object, or look at it with mesh_info and model_info. Undo brings the old project back." +
                (if (result.state.sel.isEmpty()) "" else " ${result.state.sel.size} faces were picked at the end.") +
                (if (result.notes.isEmpty()) "" else " " + result.notes.joinToString(" ")) +
                texNote + rigNote +
                (if (mesh.triangleCount > ModelInspector.TRIANGLES_BIG) " Warning: ${mesh.triangleCount} triangles is a lot for a Redmi 9C (rule of thumb, not a measurement)." else "")
        }
    }

    // ------------------------------------------------------------------------------------------------ mesh_view

    private fun meshView(w: StudioWriter, a: JSONObject): String {
        val id = a.optString("project")
        if (id.isBlank()) bad("Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
        val path = a.optString("path")
        if (path.isBlank()) bad("Missing argument \"path\".", "Send the mesh file, for example models/tank.mesh.json. Call mesh_info to list the meshes.")
        val entry = PluginPackage.list(stored).firstOrNull { it.path == path && MeshJson.isMeshPath(it.path) }
            ?: throw McpError("E_NOT_FOUND", "No mesh file \"$path\" in this project.", "Call mesh_info to list the meshes (models/<name>.mesh.json), or make one with mesh_edit.")
        val viewName = a.optString("view").ifBlank { "front" }
        val preset = MeshViews.find(viewName) ?: bad("\"view\" must be one of ${MeshViews.NAMES.joinToString(", ")} (got \"$viewName\").", "For example \"view\": \"front\".")
        val cols = if (a.has("width") && !a.isNull("width")) {
            val n = finite(a.opt("width"))
            if (n == null || n != Math.floor(n) || n < MeshViews.MIN_COLS || n > MeshViews.MAX_COLS) bad("\"width\" must be a whole number from ${MeshViews.MIN_COLS} to ${MeshViews.MAX_COLS}.", "For example \"width\": 72.")
            n.toInt()
        } else {
            MeshViews.DEFAULT_COLS
        }
        val mode = a.optString("mode").ifBlank { "shade" }.lowercase()
        if (mode != "shade" && mode != "parts" && mode != "lit") bad("\"mode\" must be shade, parts or lit (got \"$mode\").", "shade shows light and dark, parts shows the letter of each part, lit draws it with the engine's own lights.")
        val light = a.optString("light").ifBlank { MeshLit.SUN }.lowercase()
        if (light != MeshLit.SUN && light != MeshLit.CAMERA) bad("\"light\" must be sun or camera (got \"$light\").", "light only matters with mode lit: sun is a fixed sun in the world, camera lights from the side of the eye.")
        val text = if (entry.big) null else PluginPackage.read(stored, entry.path)
        if (text == null) throw McpError("E_FAILED", "$path is kept on disk as a big file, so it cannot be read here.", "Make the mesh again with mesh_edit (fresh: true).")
        val mesh = try { MeshJson.read(text) } catch (e: IllegalArgumentException) { throw McpError("E_FAILED", "$path could not be read (${e.message}).", "Fix the file or make it again with mesh_edit (fresh: true).") }
        val clipName = a.optString("clip")
        val extras = try { MeshExtras.readFrom(stored, entry.path, text) } catch (e: IllegalArgumentException) { MeshExtras.NONE }
        // 12.2.0 beta 38: the picture shows the part with its modifiers applied
        val baked = try { MeshMods.bake(mesh) } catch (e: IllegalArgumentException) { mesh }
        val shown = if (clipName.isBlank()) baked else {
            val clips = try { MeshAnim.readClips(text) } catch (e: IllegalArgumentException) { throw McpError("E_FAILED", "The clips of $path could not be read (${e.message}).", "Fix the file or make it again with mesh_edit (fresh: true).") }
            val clip = clips.firstOrNull { it.name.equals(clipName, ignoreCase = true) } ?: throw McpError("E_NOT_FOUND", "No clip \"$clipName\" in $path.", "Call mesh_info to list the clips of the mesh.")
            val at = if (a.has("time") && !a.isNull("time")) (finite(a.opt("time"))?.toFloat() ?: bad("\"time\" must be a number of seconds.", "For example \"time\": 0.5.")) else 0f
            val rig = extras.activeRig
            if (rig != null) rig.pose(baked, clip, MeshAnim.wrap(clip, at), rig.weights(baked)) else MeshAnim.pose(baked, clip, MeshAnim.wrap(clip, at))
        }
        if (mode == "lit") return MeshLit.text(MeshLit.Cache(), shown, preset, cols, light, path)
        return MeshViews.render(shown, preset, cols, mode == "parts", path)
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "mesh_info", "Look at the editable meshes of a project",
            "Reads the editable meshes of a project (models/<name>.mesh.json, made by the Mesh button of the Studio or by mesh_edit) and reports faces, triangles, points, colours, parts, the size in units, whether the .glb beside it is saved, and warnings. Without path it reports up to $MAX_SHOWN meshes.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"One mesh file, for example models/tank.mesh.json."},"points":{"type":"boolean","description":"Also list the numbered points (up to 200), for the point steps of mesh_edit."}},"required":["project"]}""",
            "Call it to see what a model made in the mesh editor holds before you put it in a scene. The .glb that a game loads is made from the mesh file when the user saves in the editor or when mesh_edit runs; call model_info on that .glb for the engine's own report (parts, materials, size). " +
                "A mesh file that cannot be read is listed with the reason. It changes nothing and needs no Write switch. To change a mesh, call mesh_edit. With points: true it also lists the numbered points of the mesh (up to 200), the numbers that the point steps of mesh_edit use. A mesh with animation clips lists each clip: its name, its length, whether it loops and the keys it has on which parts.",
            readOnly = true
        ) { a -> meshInfo(w, a) },
        McpTool(
            "mesh_edit", "Build or change a mesh with a list of steps",
            "Builds or changes an editable mesh (models/<name>.mesh.json) with a list of steps and saves it with the .glb beside it (and the painted picture, when there is one), like Save in the mesh editor: unwrap into a picture and paint it, bones with weights, add a shape of a size at a place, pick faces, move, scale, rotate, mirror, array, extrude, inset, paint, delete, bevel edges, bake shadows, move single points, cut with a knife, bridge faces, merge points, cut or join two parts, put modifiers (mirror, array, solidify, subdivide, decimate, camo) on parts, make parts with pivots and make animation clips with keyframes on the parts. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The mesh file, for example models/tank.mesh.json. It is made when it is not there yet."},"ops":{"type":"array","maxItems":$MAX_OPS,"items":{"type":"object","properties":{"op":{"type":"string","enum":["add","select","move","scale","rotate","extrude","inset","paint","delete","mirror","array","part","bevel","shadow","move_points","weld","delete_points","clip","key","delete_key","clear_track","delete_clip","copy_pose","loop_cut","modifier","remove_modifier","clear_modifiers","apply_modifiers","knife","bridge","merge","unwrap","tex_fill","tex_dab","tex_remove","bone","delete_bone","bind","smooth_bones","boolean"]}},"required":["op"]}},"fresh":{"type":"boolean","description":"Start a new mesh even when the file exists (undo brings the old one back)."}},"required":["project","path","ops"]}""",
            "path is models/<name>.mesh.json. If it exists the steps change it; if not, a new mesh starts empty. fresh: true starts a new mesh in place of an existing one. ops is a list of up to $MAX_OPS steps, run in order; if one fails nothing is saved and the error names the step (1 is the first). " +
                "Every step has op and works on the picked faces; a new shape is picked at once. Units are the model's own units (the editor's grid is 1 unit). " +
                "Steps: add { shape: box|cylinder|wedge|plane, sides: 3 to 64 for a cylinder (default 8; n sides make 4n - 4 triangles), size: [x, y, z] or one number (default 1; a box is 1 unit big), at: [x, y, z], rotate: [x, y, z] degrees, color: \"#RRGGBB\" (default: the colour of the last add, else grey), part: name of an existing part }; " +
                "select { all: true } or { none: true } or { piece: true } (the whole shape that holds the picked faces) or { part: name } or { faces: [numbers] }; " +
                "move { by: [x, y, z] }; scale { by: [x, y, z] or one number }, round the middle of the picked faces; rotate { degrees: [x, y, z], about: [x, y, z] (optional, default the middle of the picked faces) }, turning round x first, then y, then z; " +
                "extrude { dist } along the face, negative goes in; " +
                "inset { width, depth } makes a smaller copy of each picked face inside it, width units from the edges, joined to the old edges by slanted faces, then moves the copy depth along the face (more than 0 is a raised panel, less than 0 a sunk one, default 0) and picks the copies; " +
                "paint { color }; delete; " +
                "mirror { axis: x|y|z, at: number (default 0) } copies the picked faces to the other side of that plane, as a mirror image that is picked afterwards; " +
                "array { count: 2 to ${MeshOps.MAX_ARRAY}, offset: [x, y, z] } makes count - 1 more copies of the picked faces, each one offset further, and picks all of them; " +
                "part { name, pivot: \"middle\" | \"bottom\" | \"origin\" | [x, y, z], parent: part name or \"\" for none } puts the picked faces into the part (made when it is new; the pivot of a new part is the middle of its faces unless you send one). " +
                "A model always has the part body. The .glb has one node for each part: a part turns round its pivot and its parent part carries it, so a turret on a hull is { op: \"part\", name: \"turret\", pivot: \"bottom\", parent: \"body\" }. " +
                "bevel { width, edges: \"sharp\" (default) or \"outline\" or [[a, b], ...], angle: degrees (default 35) } cuts the corner of edges into a slanted strip that is width units wide, so the edge catches the light. sharp bevels the edges of the picked faces (of every face when none are picked) where two faces meet at angle degrees or more, outline bevels the edge round the picked faces, and a list names edges by the numbers of their two points (see mesh_info with points: true). An edge can be bevelled when two faces share it and each end of it meets exactly three faces, like the edges of a box or a wedge; the answer counts the edges that were done and the ones that were left. Bevel renumbers the points and lets the picked faces go; " +
                "shadow { strength: more than 0 and at most 2, default 1 } bakes a soft shadow into the colours of the picked faces (of every face when none are picked): a face that has other faces close in front of it, in a corner or a gap, gets darker, but never below 30 % of its colour. The shadow is part of the saved colours, so it costs nothing in the game, and paint brings a colour back; " +
                "move_points { points: [numbers], by: [x, y, z] } moves single points and stretches the faces that use them; weld { points: [numbers] } joins two or more points into one point in their middle and drops a face that is left with fewer than three points; delete_points { points: [numbers] } deletes the faces that use the points. Weld and delete_points renumber the points and let the picked faces go. " +
                "Animation (a clip is a named animation of the parts, kept in the mesh file and shown by the timeline of the editor; it is saved in the .glb too, so a game can play it by name): clip { name, duration: seconds from 0.1 to 60 (default 1), loop: true or false (default true) } makes a clip, or changes the length and the loop of a clip that exists; key { clip, part, t: seconds, pos: [x, y, z], rot: [x, y, z], scale: [x, y, z] } sets the pose of a part at the time t: pos is how far the part moved from where it stands, rot how many degrees it turned round its pivot (x first, then y, then z) and scale how much it grew (more than 0, or one number); a value you leave out keeps what the part has at that time, so { op: \"key\", clip: \"drive\", part: \"turret\", t: 2, rot: [0, 90, 0] } is enough; between two keys every number slides in a straight line, and before the first and after the last key the part keeps that pose; delete_key { clip, part, t }; clear_track { clip, part } removes every key of a part; delete_clip { clip }. key also takes ease: linear (default), smooth, in, out or step, for the way from that key to the next; copy_pose { clip, part, t, to_part (default the same), to_t (default t), flip } sets a key with the pose of another part or time, flip mirrors it left to right; loop_cut { edge: [a, b], ratio: 0.01 to 0.99 (default 0.5) } cuts the strip of four-sided faces that the edge crosses. " +
                "Modelling tools: knife { points: [a, b] } cuts the face that has both points as corners, not next to each other, in two, or knife { edges: [[a, b], [c, d]], ratio: 0.01 to 0.99 (default 0.5) } cuts a face between a point on each of two of its edges (the faces on the other side of those edges get the new point too); bridge { faces: [i, j] } (default the two picked faces) joins two faces that have the same number of corners with a ring of faces and takes the two faces away; merge { distance: more than 0 and at most 10 (default 0.01), points: [numbers] (default every point) } joins the points that are closer than the distance into one point in their middle, which closes the seam of a mirror or an array. Knife and bridge pick the faces they made; bridge and merge renumber the points. Modifiers are a list on a part. The .glb, the Lit view, mesh_view, mesh_read and mesh_render show the result, and the mesh file keeps the faces as they are, so a modifier can come off again: modifier { part: name (default the part of the first picked face, else body), type: mirror, array, solidify, subdivide, decimate or camo } with mirror { axis: x|y|z, at } (a mirror image of the whole part), array { count: 2 to 64, offset: [x, y, z] } (count - 1 more copies), solidify { thickness } (a second skin inside the first, so a plane becomes a plate and a box a hollow box), subdivide { levels: 1 or 2, smooth: true or false } (every face cut into four-sided faces; smooth rounds the shape the way Catmull-Clark does), decimate { ratio: 0.05 to 0.95 (default 0.5) } (fewer triangles: every face becomes triangles and about this share of them stays, the border of each part and colour does not move so no gap opens, no point moves; a round shape may keep more, because it stops before it bends the shape; unwrap again after it) and camo { preset: woodland, desert or winter (default woodland), or colors: [2 to 5 colours, the first is the base], size: units one picture tile covers (default 1.5), seed: whole number } (a camouflage picture laid over the whole part with its own UV, in place of the face colours of that part). Modifiers run in order, so mirror then array copies the mirrored part too; a part holds up to 6 and one camo, and the result may have up to 60000 faces. remove_modifier { part, index (default the last) }, clear_modifiers { part } and apply_modifiers { part (default every part) } makes the result real faces and takes the modifiers off (camo stays; the faces are numbered again and none is picked). boolean { mode: subtract, join or intersect, part: name (default the part of the first picked face, else body), with: name of a second part } (12.2.0 beta 43) cuts the second part out of the first, joins them or keeps only where they overlap; both must be closed shapes (a plane is not), their modifiers are applied first, the result is triangles that keep their colours and all belong to the first part, the second part is left with no faces, and it needs an unwrap again. " +
                "Picture (12.2.0 beta 39): unwrap { size: 128, 256 or 512 (default 256) } cuts the faces (the mesh with its modifiers applied) into islands, lays them out in a square picture and paints the colours the faces have now into it, so the model looks as before and can be painted over; it is saved as models/<name>.paint.png with the layout in the mesh file, and the .glb gets it as the base colour picture. Unwrap again after a step that adds, cuts or deletes faces, else the .glb leaves the picture out (moving, turning and scaling faces keeps it). tex_fill { color, part: name | faces: [numbers] } fills the islands of those faces (default the picked faces); tex_dab { color, at: [u, v], to: [u, v] (optional, makes a line), radius: pixels 0.5 to 64 (default 3) } paints a dot or a line, u from 0 (left) to 1 (right) and v from 0 (top) to 1 (bottom); tex_remove drops the picture. A part with a camo modifier keeps its camo and is not painted. " +
                "Bones (12.2.0 beta 39): bone { name, head: [x, y, z], tail: [x, y, z] (default 0.5 above the head), parent: bone name or \"\" } makes a bone (or moves the bone of that name), up to 32; a bone turns round its head and carries the bones that sit on it. With bones the .glb is a skin: every point follows up to four bones, the nearest the most (weights from the distance to the line from head to tail); smooth_bones { value: 0 hard to 1 soft, default 0.3 } says how far a bone's pull reaches over the next; bind { part, bone } makes every point of a part follow one bone alone (a turret on a bone), with bone \"\" it is let go; delete_bone { name }. Keys of a bone go in the same clips: key, delete_key, clear_track and copy_pose take bone (and to_bone) in place of part. With bones only the bone tracks of the clips are written to the .glb, the keys of parts are not. " +
                "A mesh holds up to 16 clips and a part up to 64 keys in a clip; a part that turns carries the parts that sit on it. " +
                "Example, a tank: [{\"op\":\"add\",\"shape\":\"box\",\"size\":[2,0.5,3.4],\"at\":[0,0.6,0],\"color\":\"#5E8C45\"},{\"op\":\"add\",\"shape\":\"box\",\"size\":[1.2,0.4,1.4],\"at\":[0,1.05,0]},{\"op\":\"part\",\"name\":\"turret\",\"pivot\":\"bottom\",\"parent\":\"body\"},{\"op\":\"add\",\"shape\":\"cylinder\",\"size\":[0.12,1.6,0.12],\"at\":[0,1.1,1.4],\"rotate\":[90,0,0],\"color\":\"#3F5F2F\"},{\"op\":\"part\",\"name\":\"gun\",\"pivot\":[0,1.1,0.6],\"parent\":\"turret\"}]. " +
                "The answer says how many faces, parts and clips the mesh has. Look at it with mesh_info and model_info, and put it in a scene with add_object. The file mesh_edit writes can be opened in the mesh editor on the phone. A .glb that the mesh editor did not make is never replaced.",
            readOnly = false
        ) { a -> meshEdit(w, a) },
        McpTool(
            "mesh_view", "Draw a text picture of a mesh",
            "Draws a text picture of an editable mesh (models/<name>.mesh.json) seen from the front, back, left, right, top or at an angle, so you can check the shape of what you built without seeing the screen. Each character is one small patch of the model: its brightness shows how the face is lit, or with mode parts it is the letter of the part, or with mode lit the brightness the engine's own renderer gives it under a sun. It changes nothing.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The mesh file, for example models/tank.mesh.json."},"view":{"type":"string","enum":["front","back","left","right","top","iso"],"description":"Where the camera is. Default front."},"width":{"type":"integer","minimum":20,"maximum":120,"description":"How many characters wide the picture is. Default 72."},"mode":{"type":"string","enum":["shade","parts","lit"],"description":"shade (default) shows light and dark; parts shows the letter of each part; lit draws the model with the engine's own loader, lights and renderer, as the lit view of the editor does."},"light":{"type":"string","enum":["sun","camera"],"description":"Only with mode lit. sun (default) is a fixed sun in the world; camera lights from the side of the eye."},"clip":{"type":"string","description":"Draw the model in the pose this animation clip has (the clips are listed by mesh_info)."},"time":{"type":"number","minimum":0,"description":"Seconds into the clip. Default 0."}},"required":["project","path"]}""",
            "Call it after mesh_edit to look at the result. The views are flat, without perspective: front looks along -z with x to the right and y up; back looks along +z; right is seen from +x (z runs to the left); left is seen from -x (z runs to the right); top is seen from above (x to the right, and the front of the model, +z, at the bottom); iso is seen from the front, the right side and above. A character is twice as tall as it is wide, so the picture keeps its proportions; the first line gives the size of the model in units and how much one character covers. Faces that look away from the camera are not drawn (as in the editor), so a face turned inside out shows as a hole. The picture is at most 60 rows tall and 120 characters wide. With mode parts each character is the letter of its part, and the last line says which letter is which part, which is the way to check where a turret or a wheel is. With mode lit the picture is drawn with the engine's own model loader, lights and renderer, the same ones as the Lit button of the editor, but with every colour white, so a character shows only the light. It is the CPU renderer of the Studio's quick preview, not the GL one of the keyboard, so it has no shadows, pictures or shaders. Light sun (default) is a fixed sun in the world, so a face has the same shade from every view; light camera lights from the side of the eye, so the faces that look at you are bright. A mesh that has no faces, or that the engine cannot read back, gets one line that says so. With clip (and time, in seconds, default 0) the model is drawn in the pose that animation clip has at that time, so you can check a turret turn or a leg swing; a looping clip wraps the time round. It changes nothing and needs no Write switch. Example: {\"project\":\"my.tank\",\"path\":\"models/tank.mesh.json\",\"view\":\"top\",\"mode\":\"parts\"}.",
            readOnly = true
        ) { a -> meshView(w, a) }
    ) + McpMeshRead.tools(w)
}
