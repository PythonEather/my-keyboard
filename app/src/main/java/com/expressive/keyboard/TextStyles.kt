package com.expressive.keyboard

// ============================================================================
// 12.2.0 beta 69: TEXT STYLES
// Letters are rewritten with Unicode look-alikes (bold, script, bubble, wide...) or marked with combining lines (underline,
// crossed...). Works in any app, because the result is plain text. One object: the list of styles, "apply to text" and
// "type in this style", and "Normal" (takes every style back off).
// ============================================================================

object TextStyles {
    class Style(
        val id: String,
        /** The name of the style in English; the chip shows it written in the style itself. */
        val name: String,
        /** false: the style needs the whole text at once (upside down reverses the order), so it cannot be typed letter by letter. */
        val typing: Boolean,
        val map: (String) -> String
    )

    private const val U_UNDER = 0x0332
    private const val U_DOUBLE_UNDER = 0x0333
    private const val U_STRIKE = 0x0336
    private const val U_SLASH = 0x0338
    private const val U_OVER = 0x0305
    private val MARKS = intArrayOf(U_UNDER, U_DOUBLE_UNDER, U_STRIKE, U_SLASH, U_OVER)

    private fun forEachCp(s: String, f: (Int) -> Unit) {
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            f(cp)
            i += Character.charCount(cp)
        }
    }

    private fun mapCp(s: String, f: (Int) -> Int): String {
        val sb = StringBuilder(s.length * 2)
        forEachCp(s) { sb.appendCodePoint(f(it)) }
        return sb.toString()
    }

    /** A–Z, a–z (and 0–9) moved to blocks that start at [upper], [lower] and [digit]; [special] are the holes in the Unicode blocks. */
    private fun block(upper: Int, lower: Int, digit: Int = -1, special: Map<Int, Int> = emptyMap()): (String) -> String = { s ->
        mapCp(s) { c ->
            when {
                special.containsKey(c) -> special.getValue(c)
                c >= 'A'.code && c <= 'Z'.code -> if (upper < 0) c else upper + (c - 'A'.code)
                c >= 'a'.code && c <= 'z'.code -> if (lower < 0) c else lower + (c - 'a'.code)
                c >= '0'.code && c <= '9'.code -> if (digit < 0) c else digit + (c - '0'.code)
                else -> c
            }
        }
    }

    private fun cpsOf(s: String): IntArray {
        val out = ArrayList<Int>(s.length)
        forEachCp(s) { out.add(it) }
        return out.toIntArray()
    }

    private fun table(from: String, to: String): Map<Int, Int> {
        val a = cpsOf(from)
        val b = cpsOf(to)
        val m = HashMap<Int, Int>(a.size * 2)
        for (i in a.indices) if (i < b.size) m[a[i]] = b[i]
        return m
    }

    private fun byTable(m: Map<Int, Int>): (String) -> String = { s -> mapCp(s) { c -> m[c] ?: c } }

    /** A line drawn through every letter: a combining mark after each character that is not a space. */
    private fun marked(mark: Int): (String) -> String = { s ->
        val sb = StringBuilder(s.length * 2)
        forEachCp(s) { cp ->
            sb.appendCodePoint(cp)
            if (!Character.isWhitespace(cp) && !isMark(cp)) sb.appendCodePoint(mark)
        }
        sb.toString()
    }

    private fun isMark(cp: Int): Boolean = MARKS.contains(cp)

    private val SMALL_CAPS = table("abcdefghijklmnopqrstuvwxyz", "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ")

    private val TINY = table(
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789",
        "ᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖqʳˢᵗᵘᵛʷˣʸᶻᴬᴮᶜᴰᴱᶠᴳᴴᴵᴶᴷᴸᴹᴺᴼᴾqᴿˢᵀᵁⱽᵂˣʸᶻ⁰¹²³⁴⁵⁶⁷⁸⁹"
    )

    private val FLIP = table(
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.,'?!()[]{}<>_;&",
        "ɐqɔpǝɟƃɥᴉɾʞlɯuodbɹsʇnʌʍxʎz" + "∀qƆpƎℲƃHIſʞ˥WNOԀbɹS⊥∩ΛMX⅄Z" + "0ƖᄅƐㄣϛ9ㄥ86" + "˙'،¿¡)(][}{><‾؛⅋"
    )

    private fun upsideDown(s: String): String {
        // the text is turned half a turn: the order of the letters is reversed as well
        val cps = cpsOf(s)
        val sb = StringBuilder(s.length)
        for (i in cps.indices.reversed()) {
            val c = cps[i]
            sb.appendCodePoint(FLIP[c] ?: c)
        }
        return sb.toString()
    }

    private val BRACKETED = { s: String ->
        mapCp(s) { c ->
            when {
                c >= 'a'.code && c <= 'z'.code -> 0x249C + (c - 'a'.code)
                c >= 'A'.code && c <= 'Z'.code -> 0x249C + (c - 'A'.code)
                else -> c
            }
        }
    }

    private val CIRCLED = { s: String ->
        mapCp(s) { c ->
            when {
                c >= 'A'.code && c <= 'Z'.code -> 0x24B6 + (c - 'A'.code)
                c >= 'a'.code && c <= 'z'.code -> 0x24D0 + (c - 'a'.code)
                c >= '1'.code && c <= '9'.code -> 0x2460 + (c - '1'.code)
                c == '0'.code -> 0x24EA
                else -> c
            }
        }
    }

    /** Styles that have capitals only: small letters are written as capitals. */
    private fun capitalsOnly(base: Int): (String) -> String = { s ->
        mapCp(s) { c ->
            when {
                c >= 'A'.code && c <= 'Z'.code -> base + (c - 'A'.code)
                c >= 'a'.code && c <= 'z'.code -> base + (c - 'a'.code)
                else -> c
            }
        }
    }

    private val WIDE = { s: String ->
        mapCp(s) { c ->
            when {
                c == ' '.code -> 0x3000
                c >= 0x21 && c <= 0x7E -> 0xFF01 + (c - 0x21)
                else -> c
            }
        }
    }

    private val SCRIPT_HOLES = mapOf(
        'B'.code to 0x212C, 'E'.code to 0x2130, 'F'.code to 0x2131, 'H'.code to 0x210B, 'I'.code to 0x2110,
        'L'.code to 0x2112, 'M'.code to 0x2133, 'R'.code to 0x211B, 'e'.code to 0x212F, 'g'.code to 0x210A, 'o'.code to 0x2134
    )
    private val FRAKTUR_HOLES = mapOf(
        'C'.code to 0x212D, 'H'.code to 0x210C, 'I'.code to 0x2111, 'R'.code to 0x211C, 'Z'.code to 0x2128
    )
    private val DOUBLE_HOLES = mapOf(
        'C'.code to 0x2102, 'H'.code to 0x210D, 'N'.code to 0x2115, 'P'.code to 0x2119, 'Q'.code to 0x211A,
        'R'.code to 0x211D, 'Z'.code to 0x2124
    )
    private val ITALIC_HOLES = mapOf('h'.code to 0x210E)

    val ALL: List<Style> = listOf(
        Style("bold", "Bold", true, block(0x1D5D4, 0x1D5EE, 0x1D7EC)),
        Style("italic", "Italic", true, block(0x1D608, 0x1D622)),
        Style("bold_italic", "Bold italic", true, block(0x1D63C, 0x1D656)),
        Style("serif_bold", "Serif bold", true, block(0x1D400, 0x1D41A, 0x1D7CE)),
        Style("serif_italic", "Serif italic", true, block(0x1D434, 0x1D44E, -1, ITALIC_HOLES)),
        Style("script", "Script", true, block(0x1D49C, 0x1D4B6, -1, SCRIPT_HOLES)),
        Style("bold_script", "Bold script", true, block(0x1D4D0, 0x1D4EA)),
        Style("fraktur", "Fraktur", true, block(0x1D504, 0x1D51E, -1, FRAKTUR_HOLES)),
        Style("bold_fraktur", "Bold fraktur", true, block(0x1D56C, 0x1D586)),
        Style("double", "Double", true, block(0x1D538, 0x1D552, 0x1D7D8, DOUBLE_HOLES)),
        Style("mono", "Mono", true, block(0x1D670, 0x1D68A, 0x1D7F6)),
        Style("bubble", "Bubble", true, CIRCLED),
        Style("dark_bubble", "Dark bubble", true, capitalsOnly(0x1F150)),
        Style("square", "Square", true, capitalsOnly(0x1F130)),
        Style("dark_square", "Dark square", true, capitalsOnly(0x1F170)),
        Style("brackets", "Brackets", true, BRACKETED),
        Style("small_caps", "Small caps", true, byTable(SMALL_CAPS)),
        Style("wide", "Wide", true, WIDE),
        Style("tiny", "Tiny", true, byTable(TINY)),
        Style("upside_down", "Upside down", false, { t: String -> upsideDown(t) }),
        Style("underline", "Underline", true, marked(U_UNDER)),
        Style("double_underline", "Double line", true, marked(U_DOUBLE_UNDER)),
        Style("crossed", "Crossed", true, marked(U_STRIKE)),
        Style("slashed", "Slashed", true, marked(U_SLASH)),
        Style("overline", "Overline", true, marked(U_OVER))
    )

    private val byId: Map<String, Style> = ALL.associateBy { it.id }

    fun get(id: String): Style? = byId[id]

    /** Every styled letter back to its plain letter (built once from the styles themselves). */
    private val REVERSE: Map<Int, Int> by lazy {
        val m = HashMap<Int, Int>(2048)
        val plain = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        for (st in ALL) {
            if (st.id == "upside_down" || st.id == "wide" || st.id.endsWith("line") || st.id == "crossed" || st.id == "slashed" || st.id == "overline") continue
            forEachCp(plain) { cp ->
                val out = st.map(String(Character.toChars(cp)))
                if (out.codePointCount(0, out.length) == 1) {
                    val o = out.codePointAt(0)
                    if (o != cp && !m.containsKey(o)) m[o] = cp
                }
            }
        }
        m
    }

    /** The text without any style: styled letters become plain letters, lines are taken off, wide letters become narrow. */
    fun plain(s: String): String {
        val sb = StringBuilder(s.length)
        forEachCp(s) { cp ->
            when {
                isMark(cp) -> Unit
                cp == 0x3000 -> sb.append(' ')
                cp in 0xFF01..0xFF5E -> sb.appendCodePoint(cp - 0xFF01 + 0x21)
                else -> sb.appendCodePoint(REVERSE[cp] ?: cp)
            }
        }
        return sb.toString()
    }

    /** The text in the style [id]; a text that already has another style is made plain first. */
    fun apply(id: String, s: String): String {
        val st = byId[id] ?: return s
        return st.map(plain(s))
    }

    /** What to type for the key [typed] while the style [id] is on; null when the key is not changed by the style (it is typed as usual). */
    fun typed(id: String, typed: String): String? {
        val st = byId[id] ?: return null
        if (!st.typing) return null
        if (typed.isEmpty() || typed.any { it.isWhitespace() }) return null
        val out = st.map(typed)
        return if (out == typed) null else out
    }
}
