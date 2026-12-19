package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

// ============================================================================
// СВОЙ ПОЛНЫЙ МАКЕТ ТЕКСТОМ
// Раскладка целиком записывается текстом: каждая строка — ряд клавиш. Такой макет хранится рядом со «своими
// местами клавиш» (ключ «full:<раскладка>») и, если он есть, заменяет раскладку целиком — любые ряды, ширины,
// высоты рядов, формы и цвета клавиш, свои символы при удержании и клавиши-команды (Home, Copy, ←…).
//
//   EK_Layout_Begin
//   @h=0.8 1 2 3 4 5 6 7 8 9 0
//   qwertyuiop
//   [GAP:0.5] a s d f g h j k l [GAP:0.5]
//   [SHIFT:1.5] z x c v b n m [BACKSPACE:1.5]
//   [SYMBOLS:1.5] [GLOBE] [SPACE:4] {"label":"→","out":"->","shape":"pill","color":"#FF8800"} [ENTER:1.5]
//   EK_Layout_End
// ============================================================================

object FullLayouts {
    /** Ключ в «своих местах клавиш»: PREFIX + id раскладки. */
    const val PREFIX = "full:"

    /** Начало действия клавиши-команды в KeyModel.action: «@key/home». Плагины пишут сюда «идПлагина/команда». */
    const val BUILTIN = "@key/"

    const val BEGIN = "EK_Layout_Begin"
    const val END = "EK_Layout_End"

    const val MAX_ROWS = 8
    const val MAX_KEYS = 16

    /** Разобранный макет: либо ряды, либо текст ошибки с номером строки. */
    class Parsed(val rows: List<KeyRow>?, val error: String?)

    private class FormatError(message: String) : Exception(message)

    /** Служебные клавиши: имя в тексте → слово из описания ряда плагина (его разбирает KeyboardLayouts.parseRow). */
    private val SPECIAL: Map<String, String> = mapOf(
        "SHIFT" to "shift", "BACKSPACE" to "backspace", "DEL" to "backspace", "SPACE" to "space", "ENTER" to "enter",
        "SYMBOLS" to "symbols", "ABC" to "abc", "PAGE" to "page", "GLOBE" to "globe", "EMOJI" to "emoji", "GAP" to "gap"
    )

    /** Клавиши-команды: имя → (команда редактора текста, подпись на клавише). Команды выполняет KeyboardService.scriptKey. */
    private val ACTIONS: Map<String, Pair<String, String>> = linkedMapOf(
        "HOME" to ("home" to "Home"),
        "END" to ("end" to "End"),
        "LEFT" to ("left" to "←"),
        "RIGHT" to ("right" to "→"),
        "UP" to ("up" to "↑"),
        "DOWN" to ("down" to "↓"),
        "COPY" to ("copy" to "Copy"),
        "CUT" to ("cut" to "Cut"),
        "PASTE" to ("paste" to "Paste"),
        "SELALL" to ("select_all" to "All"),
        "UNDO" to ("undo" to "Undo"),
        "REDO" to ("redo" to "Redo"),
        "TAB" to ("tab" to "Tab"),
        "ESC" to ("escape" to "Esc"),
        "FDEL" to ("forward_delete" to "⌦"),
        "WDEL" to ("delete_word" to "W⌫")
    )

    /** beta 69: key commands, the same keys as [DEL], [SPACE]... on the keyboard; a 4D key (and an own key with "act") can run them. name -> (command, label). */
    private val KEY_COMMANDS: Map<String, Pair<String, String>> = linkedMapOf(
        "DEL" to ("backspace" to "⌫"),
        "BACKSPACE" to ("backspace" to "⌫"),
        "SPACE" to ("space" to "␣"),
        "ENTER" to ("enter" to "↵"),
        "SHIFT" to ("shift" to "⇧"),
        "GLOBE" to ("globe" to "Lang")
    )

    /** A command by its name in the text: an editing command (HOME, COPY...) or a key command (DEL, SPACE...). */
    private fun commandNamed(name: String): Pair<String, String>? = ACTIONS[name] ?: KEY_COMMANDS[name]

    /** The name in the text of a command (the first name it has), or null. */
    private fun nameOfCommand(cmd: String): String? =
        ACTIONS.entries.firstOrNull { it.value.first == cmd }?.key ?: KEY_COMMANDS.entries.firstOrNull { it.value.first == cmd }?.key

    /** The label of a command on a key. */
    private fun labelOfCommand(cmd: String): String? =
        ACTIONS.values.firstOrNull { it.first == cmd }?.second ?: KEY_COMMANDS.values.firstOrNull { it.first == cmd }?.second

    /** The item of a 4D key for a command written by name ("HOME", "DEL", "SLOT:2"): BUILTIN + command, or null when the name is not a command. */
    private fun commandItem(name: String): String? {
        val n = name.trim().uppercase()
        if (n.startsWith("SLOT:")) {
            val k = n.substringAfter(':').trim().toIntOrNull() ?: return null
            return if (k in 1..SLOTS) BUILTIN + SLOT_COMMAND + k else null
        }
        val c = commandNamed(n) ?: return null
        return BUILTIN + c.first
    }

    private val SHAPES = setOf("round", "square", "pill", "sharp")

    val HELP: String = "Каждая строка — ряд клавиш. Буква, цифра или знак — одна клавиша: qwerty или q w e r t y.\n\n" +
        "Служебные клавиши: [SPACE:5] [SHIFT] [BACKSPACE] [ENTER] [SYMBOLS] [ABC] [PAGE] [GLOBE] [EMOJI] [GAP:0.5]. " +
        "После «:» — ширина (обычная клавиша — 1).\n\n" +
        "Команды: [HOME] [END] [LEFT] [RIGHT] [UP] [DOWN] [COPY] [CUT] [PASTE] [SELALL] [UNDO] [REDO] [TAB] [ESC] [FDEL] [WDEL].\n\n" +
        "Своя клавиша: {\"label\":\"→\",\"out\":\"->\",\"w\":1.5,\"hold\":[\"a\",\"b\"],\"act\":\"COPY\",\"shape\":\"pill\",\"color\":\"#FF8800\"}. " +
        "label — подпись, out — что вводит, w — ширина, hold — символы при удержании, act — команда, " +
        "shape — round, square, pill или sharp, color — цвет.\n\n" +
        "Высота ряда: @h=1.2 в начале строки. Строки с # — заметки. Знаки [ ] { } \\ # пишите с \\ перед ними."

    /** beta 69: the part of the help about pages, 4D keys and slots (a separate text, so the translated help above stays as it is). */
    val HELP_NEW: String = "Pages: a blank line starts the next page. First the letters, then symbols 1, then symbols 2.\n\n" +
        "4D key: one key with four swipes. [4D:12345] = tap 1, swipe left 2, up 3, right 4, down 5. " +
        "[4D: [HOME][COPY][END][PASTE]] = four commands (left, up, right, down), no tap. Commands ([DEL] [SPACE] [ENTER] [SHIFT] [SLOT:2] too) and signs can be mixed.\n\n" +
        "Slot key: [SLOT:2] switches the keyboard to saved layout 2. [SLOT:2:1.5] sets the width.\n\n" +
        "Key width: [a] is a normal key, [a:2] is the key a twice as wide, [4D*1.5:12345] is a 4D key 1.5 wide. Row height: @h=1.2 at the start of the line."

    /** The four layout slots (beta 69). */
    const val SLOTS = 4

    /** Where the text of a slot is kept in the user layouts: "slot:1" … "slot:4"; "slot:active" holds the number of the slot in use. */
    fun slotKey(n: Int): String = "slot:$n"
    const val SLOT_ACTIVE = "slot:active"

    /** Name of the command of a [SLOT:n] key in KeyModel.action: "@key/slot_2". */
    const val SLOT_COMMAND = "slot_"

    fun id(layoutId: String): String = PREFIX + layoutId

    /** The lines of a saved page without the frame lines and without blank lines at the ends, as one text. */
    fun pageBody(lines: List<String>): String =
        lines.filter { !isFrame(it.trim()) }.joinToString("\n").trim('\n', ' ', '\r')

    /** The small mark for a 4D item: the label of a command ("Home", "←"), the number of a slot ("L2"), or the text itself. */
    fun hintLabel(item: String): String {
        if (!item.startsWith(BUILTIN)) return item
        val cmd = item.removePrefix(BUILTIN)
        if (cmd.startsWith(SLOT_COMMAND)) return "L" + cmd.removePrefix(SLOT_COMMAND)
        return labelOfCommand(cmd) ?: ""
    }

    /**
     * Высота клавиатуры для своего макета: сумма высот рядов (ряд цифр — по своему масштабу) и число рядов.
     * null — макета нет или он не читается, тогда высоту задаёт обычная раскладка языка.
     */
    fun size(lines: List<String>?, numberRowScale: Float): Pair<Float, Int>? {
        if (lines == null) return null
        val rows = parse(lines.joinToString("\n")).rows ?: return null
        var sum = 0f
        for (r in rows) sum += if (r.heightWeight == KeyboardLayouts.NUMBER_ROW_WEIGHT) numberRowScale else r.heightWeight
        return sum to rows.size
    }

    /**
     * Ряды для клавиатуры: как у раскладки из плагина с {space}, подпись пробела и список языков подставляются.
     * base — обычные ряды языка: у простой клавиши-буквы из них возвращаются варианты языка (диакритика) и буква
     * с Shift у письменностей без регистра, которых в тексте нет.
     */
    fun build(lines: List<String>, spaceLabel: String, languages: List<String>, base: List<KeyRow> = emptyList()): List<KeyRow>? {
        val rows = parse(lines.joinToString("\n")).rows ?: return null
        val known = HashMap<String, KeyModel>()
        for (r in base) {
            for (k in r.keys) {
                if (k.type == KeyType.CHARACTER && (k.langVariants != null || k.upperLabel != null) && k.label !in known) known[k.label] = k
            }
        }
        return rows.map { r ->
            KeyRow(r.keys.map { k ->
                when (k.type) {
                    KeyType.SPACE -> k.copy(label = spaceLabel)
                    KeyType.GLOBE -> k.copy(extraVariants = if (languages.size > 1) languages else emptyList())
                    KeyType.CHARACTER -> {
                        val b = if (k.action == null && k.customVariants == null && k.langVariants == null && k.dirs == null) known[k.label] else null
                        if (b == null) k else k.copy(langVariants = b.langVariants, upperLabel = k.upperLabel ?: b.upperLabel)
                    }
                    else -> k
                }
            }, r.heightWeight)
        }
    }

    /** Several pages of one text: lines of every page, or the text of the error. */
    class Pages(val pages: List<List<String>>?, val error: String?)

    /**
     * A blank line starts the next page: letters, symbols 1, symbols 2 (at most three). Every page is checked the same way as a single
     * layout. The frame lines (EK_Layout_Begin / EK_Layout_End) and notes belong to no page.
     */
    fun parsePages(text: String): Pages {
        val blocks = ArrayList<MutableList<String>>()
        var cur = ArrayList<String>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (isFrame(line)) continue
            if (line.isEmpty()) {
                if (cur.isNotEmpty()) {
                    blocks += cur
                    cur = ArrayList()
                }
                continue
            }
            cur += raw
        }
        if (cur.isNotEmpty()) blocks += cur
        // a block of notes only is not a page
        val pages = blocks.filter { b -> b.any { !it.trim().startsWith("#") } }
        if (pages.isEmpty()) return Pages(null, tr("В макете нет ни одного ряда"))
        if (pages.size > 3) return Pages(null, tr("At most 3 pages: letters, symbols 1, symbols 2"))
        for ((i, b) in pages.withIndex()) {
            val r = parse(b.joinToString("\n"))
            if (r.rows == null) return Pages(null, if (pages.size > 1) tr("Page {0}: {1}", i + 1, r.error ?: "") else r.error)
        }
        return Pages(pages.map { it.toList() }, null)
    }

    /** All pages as one text: letters, then symbols 1, then symbols 2, with a blank line between them. */
    fun exportPages(pages: List<List<KeyRow>>): String {
        val sb = StringBuilder()
        sb.append(BEGIN).append('\n')
        pages.forEachIndexed { i, rows ->
            if (i > 0) sb.append('\n')
            sb.append(exportRows(rows))
        }
        sb.append(END)
        return sb.toString()
    }

    fun parse(text: String): Parsed {
        val rows = ArrayList<KeyRow>()
        var n = 0
        for (raw in text.lines()) {
            n++
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || isFrame(line)) continue
            try {
                rows += parseLine(line)
            } catch (e: FormatError) {
                return Parsed(null, tr("Строка {0}: {1}", n, e.message ?: ""))
            }
            if (rows.size > MAX_ROWS) return Parsed(null, tr("Рядов не больше {0}", MAX_ROWS))
        }
        if (rows.isEmpty()) return Parsed(null, tr("В макете нет ни одного ряда"))
        return Parsed(rows, null)
    }

    private fun isFrame(line: String): Boolean =
        line.equals(BEGIN, ignoreCase = true) || line.equals(END, ignoreCase = true) ||
            line.equals("OK_Layout_Begin", ignoreCase = true) || line.equals("OK_Layout_End", ignoreCase = true)

    private fun parseLine(line: String): KeyRow {
        var body = line
        var height = 1f
        if (body.startsWith("@h=")) {
            val cut = body.indexOf(' ').let { if (it < 0) body.length else it }
            height = body.substring(3, cut).toFloatOrNull()?.coerceIn(0.5f, 1.6f)
                ?: throw FormatError(tr("высота ряда — число от 0.5 до 1.6, например @h=1.2"))
            body = body.substring(cut).trim()
        }
        val keys = ArrayList<KeyModel>()
        var i = 0
        while (i < body.length) {
            val c = body[i]
            when {
                c.isWhitespace() -> i++
                // beta 69: "[]" and "{}" with nothing inside are two plain keys, not a broken command
                c == '[' && i + 1 < body.length && body[i + 1] == ']' -> {
                    keys += KeyModel("[")
                    keys += KeyModel("]")
                    i += 2
                }
                c == '{' && i + 1 < body.length && body[i + 1] == '}' -> {
                    keys += KeyModel("{")
                    keys += KeyModel("}")
                    i += 2
                }
                c == '[' -> {
                    val end = closingBracket(body, i)
                    if (end < 0) throw FormatError(tr("нет закрывающей ]"))
                    keys += named(body.substring(i + 1, end))
                    i = end + 1
                }
                c == '{' -> {
                    val end = closingBrace(body, i)
                    if (end < 0) throw FormatError(tr("нет закрывающей }"))
                    keys += custom(body.substring(i, end + 1))
                    i = end + 1
                }
                c == '\\' -> {
                    if (i + 1 >= body.length) throw FormatError(tr("после \\ нужен знак"))
                    val n = Character.charCount(body.codePointAt(i + 1))
                    keys += KeyModel(body.substring(i + 1, i + 1 + n))
                    i += 1 + n
                }
                c == ']' || c == '}' -> throw FormatError(tr("лишняя {0}", c))
                else -> {
                    val n = Character.charCount(body.codePointAt(i))
                    keys += KeyModel(body.substring(i, i + n))
                    i += n
                }
            }
        }
        if (keys.isEmpty()) throw FormatError(tr("в ряду нет клавиш"))
        if (keys.count { it.type != KeyType.SPACER } > MAX_KEYS) throw FormatError(tr("в ряду больше {0} клавиш", MAX_KEYS))
        return KeyRow(keys, height)
    }

    /** The ] that closes the [ at start: brackets inside count (a 4D key holds commands), a sign after \\ does not. -1: not closed. */
    private fun closingBracket(s: String, start: Int): Int {
        var depth = 0
        var i = start
        while (i < s.length) {
            val c = s[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == '[') depth++
            else if (c == ']') {
                depth--
                if (depth == 0) return i
            }
            i++
        }
        return -1
    }

    /** Конец JSON-объекта, который начинается в start: скобки внутри строк не считаются. -1 — не закрыт. */
    private fun closingBrace(s: String, start: Int): Int {
        var depth = 0
        var inString = false
        var i = start
        while (i < s.length) {
            val c = s[i]
            if (inString) {
                if (c == '\\') {
                    i++
                } else if (c == '"') {
                    inString = false
                }
            } else {
                if (c == '"') {
                    inString = true
                } else if (c == '{') {
                    depth++
                } else if (c == '}') {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    /** [ИМЯ] или [ИМЯ:ширина]: служебная клавиша или команда. */
    private fun named(raw: String): KeyModel {
        val body = raw.trim()
        val name = body.substringBefore(':').trim().uppercase()
        val arg = if (body.contains(':')) body.substringAfter(':').trim() else null
        if (name == "4D" || name.startsWith("4D*")) {
            // beta 71: [4D*1.5:12345] is a 4D key 1.5 wide
            val key = fourD(arg ?: "")
            if (name == "4D") return key
            val w = name.removePrefix("4D*").trim().toFloatOrNull()?.coerceIn(0.1f, 8f)
                ?: throw FormatError(tr("[{0}]: after 4D* comes the width as a number", raw))
            return key.copy(weight = w)
        }
        if (name == "SLOT") return slotButton(arg, raw)
        // beta 71: [a] is a plain key, [a:1.5] a plain key 1.5 wide (a sign that needs the backslash is written with it, like [\\[:2])
        val shortName = body.substringBefore(':').trim()
        val plainSign = if (shortName.startsWith("\\")) shortName.substring(1) else shortName
        if (plainSign.isNotEmpty() && plainSign.codePointCount(0, plainSign.length) == 1) {
            val pw = if (arg == null) 1f else (arg.toFloatOrNull()?.coerceIn(0.1f, 8f)
                ?: throw FormatError(tr("[{0}]: после «:» нужна ширина числом", raw)))
            return KeyModel(plainSign, weight = pw)
        }
        var width: Float? = null
        if (arg != null) {
            width = arg.toFloatOrNull()?.coerceIn(0.1f, 8f) ?: throw FormatError(tr("[{0}]: после «:» нужна ширина числом", raw))
        }
        val kind = SPECIAL[name]
        if (kind != null) {
            val spec = if (width != null) "{$kind:$width}" else "{$kind}"
            return KeyboardLayouts.parseRow(JSONArray().put(spec), true).keys.first()
        }
        val action = ACTIONS[name]
        if (action != null) {
            return KeyModel(action.second, weight = width ?: 1f, action = BUILTIN + action.first)
        }
        throw FormatError(tr("неизвестная клавиша [{0}]", raw))
    }

    /** [SLOT:2] or [SLOT:2:1.5]: the key that switches the keyboard to the saved layout 2 (the number after the second ":" is the width). */
    private fun slotButton(arg: String?, raw: String): KeyModel {
        val parts = (arg ?: "").split(':').map { it.trim() }
        val n = parts.firstOrNull()?.toIntOrNull()
        if (n == null || n < 1 || n > SLOTS) throw FormatError(tr("[{0}]: the slot is a number from 1 to {1}", raw, SLOTS))
        val w = if (parts.size > 1) (parts[1].toFloatOrNull()?.coerceIn(0.1f, 8f) ?: throw FormatError(tr("[{0}]: после «:» нужна ширина числом", raw))) else 1f
        return KeyModel("L$n", weight = w, action = BUILTIN + SLOT_COMMAND + n)
    }

    /** A 4D item written as text in JSON: "@HOME" is a command, anything else is text to type. */
    private fun dirItem(raw: String): String {
        if (raw.startsWith("@")) {
            val item = commandItem(raw.substring(1))
            if (item != null) return item
        }
        return raw
    }

    /** The items of a 4D key: tap (optional) and left, up, right, down. */
    private fun fourD(spec: String): KeyModel {
        val items = ArrayList<String>()
        var i = 0
        while (i < spec.length) {
            val c = spec[i]
            when {
                c.isWhitespace() -> i++
                c == '[' -> {
                    val end = closingBracket(spec, i)
                    if (end < 0) throw FormatError(tr("нет закрывающей ]"))
                    val nm = spec.substring(i + 1, end).trim().uppercase()
                    items += commandItem(nm) ?: throw FormatError(tr("неизвестная клавиша [{0}]", nm))
                    i = end + 1
                }
                c == '\\' -> {
                    if (i + 1 >= spec.length) throw FormatError(tr("после \\ нужен знак"))
                    val n = Character.charCount(spec.codePointAt(i + 1))
                    items += spec.substring(i + 1, i + 1 + n)
                    i += 1 + n
                }
                else -> {
                    val n = Character.charCount(spec.codePointAt(i))
                    items += spec.substring(i, i + n)
                    i += n
                }
            }
        }
        return when (items.size) {
            5 -> fourDKey(items[0], items.drop(1), true)
            4 -> fourDKey("•", items, false)
            else -> throw FormatError(tr("4D key: 4 values (left, up, right, down) or 5 (tap first), here {0}", items.size))
        }
    }

    private fun fourDKey(tap: String, dirs: List<String>, hasTap: Boolean): KeyModel {
        val cmd = if (hasTap && tap.startsWith(BUILTIN)) tap.removePrefix(BUILTIN) else null
        val label = if (cmd != null) hintLabel(tap).ifEmpty { cmd } else tap
        return KeyModel(label, action = if (cmd != null) tap else null, dirs = dirs, dirsNoTap = !hasTap)
    }

    /** {"label":…}: своя клавиша со всеми свойствами. */
    private fun custom(json: String): KeyModel {
        val o = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw FormatError(tr("не читается {…}: {0}", e.message ?: ""))
        }
        val act = o.optString("act").trim().uppercase()
        val builtin: Pair<String, String>? = if (act.isEmpty()) null else (commandNamed(act) ?: throw FormatError(tr("неизвестная команда «{0}»", act)))
        // beta 69: "dirs" makes a 4D key: four entries, left, up, right, down ("@HOME" is a command); "tap": false leaves the tap empty
        val dirsArr = o.optJSONArray("dirs")
        var dirs: List<String>? = null
        if (dirsArr != null) {
            if (dirsArr.length() > 4) throw FormatError(tr("\"dirs\": four entries, left, up, right, down"))
            dirs = (0 until 4).map { dirItem(dirsArr.optString(it, "")) }
        }
        val label = o.optString("label").trim().take(12).ifEmpty { builtin?.second ?: if (dirs != null) "•" else "" }
        if (label.isEmpty()) throw FormatError(tr("у клавиши {…} нет \"label\""))
        val w = (if (o.has("w")) o.optDouble("w", 1.0) else o.optDouble("weight", 1.0)).toFloat().coerceIn(0.2f, 8f)
        val out: String? = if (o.has("out")) o.optString("out").take(200) else if (o.has("output")) o.optString("output").take(200) else null
        val holdArr = o.optJSONArray("hold") ?: o.optJSONArray("variants")
        val hold = holdArr?.let { a -> (0 until minOf(a.length(), 12)).map { a.optString(it) }.filter { it.isNotEmpty() } }?.takeIf { it.isNotEmpty() }
        val shape = o.optString("shape").trim().lowercase().takeIf { it.isNotEmpty() }
        if (shape != null && shape !in SHAPES) throw FormatError(tr("форма «{0}» неизвестна: round, square, pill или sharp", shape))
        val colorText = o.optString("color").ifEmpty { o.optString("tint") }.trim()
        var tint: Int? = null
        if (colorText.isNotEmpty()) {
            tint = try {
                android.graphics.Color.parseColor(colorText)
            } catch (e: IllegalArgumentException) {
                throw FormatError(tr("цвет «{0}» не читается, пишите #RRGGBB", colorText))
            }
        }
        val upper = o.optString("upper").takeIf { it.isNotEmpty() }
        val noTap = dirs != null && (!o.optBoolean("tap", true) || (!o.has("label") && builtin == null))
        return KeyModel(
            label, weight = w, output = out, customVariants = hold, upperLabel = upper,
            action = builtin?.let { BUILTIN + it.first }, shape = shape, tint = tint, dirs = dirs, dirsNoTap = noTap
        )
    }

    // ---- обратно: ряды → текст (чтобы править то, что на клавиатуре сейчас) ----

    fun export(rows: List<KeyRow>): String = BEGIN + "\n" + exportRows(rows) + END

    /** The rows of one page as lines, every line ends with a line break. */
    fun exportRows(rows: List<KeyRow>): String {
        val sb = StringBuilder()
        for (r in rows) {
            if (r.heightWeight != 1f) sb.append("@h=").append(num(r.heightWeight)).append(' ')
            sb.append(r.keys.joinToString(" ") { exportKey(it) }).append('\n')
        }
        return sb.toString()
    }

    private fun num(f: Float): String = if (f == f.roundToInt().toFloat()) f.roundToInt().toString() else f.toString()

    private fun exportKey(k: KeyModel): String {
        val w = num(k.weight)
        return when (k.type) {
            KeyType.SPACER -> "[GAP:$w]"
            KeyType.SHIFT -> "[SHIFT:$w]"
            KeyType.BACKSPACE -> "[BACKSPACE:$w]"
            KeyType.SPACE -> "[SPACE:$w]"
            KeyType.ENTER -> "[ENTER:$w]"
            KeyType.MODE_SYMBOLS -> if (k.label == "ABC") "[ABC:$w]" else "[SYMBOLS:$w]"
            KeyType.SYMBOLS_PAGE -> "[PAGE:$w]"
            KeyType.GLOBE -> "[GLOBE:$w]"
            KeyType.STICKERS -> "[EMOJI:$w]"
            KeyType.CHARACTER -> exportChar(k)
        }
    }

    /** One item of a 4D key as text, or null when it cannot be written in the short form. */
    private fun compactItem(item: String): String? {
        if (item.startsWith(BUILTIN)) {
            val cmd = item.removePrefix(BUILTIN)
            if (cmd.startsWith(SLOT_COMMAND)) return "[SLOT:" + cmd.removePrefix(SLOT_COMMAND) + "]"
            val name = nameOfCommand(cmd) ?: return null
            return "[$name]"
        }
        if (item.isEmpty() || item.codePointCount(0, item.length) != 1 || item[0].isWhitespace()) return null
        return escape(item)
    }

    private fun jsonItem(item: String): String {
        if (item.startsWith(BUILTIN)) {
            val cmd = item.removePrefix(BUILTIN)
            if (cmd.startsWith(SLOT_COMMAND)) return "@SLOT:" + cmd.removePrefix(SLOT_COMMAND)
            val name = nameOfCommand(cmd)
            if (name != null) return "@$name"
        }
        return item
    }

    private fun exportFourD(k: KeyModel, dirs: List<String>): String {
        val plain = k.shape == null && k.tint == null && k.upperLabel == null && k.customVariants == null
        if (plain) {
            val tapItem = if (k.dirsNoTap) null else (k.action ?: k.output ?: k.label)
            val tap = if (tapItem == null) "" else compactItem(tapItem) ?: ""
            val all = dirs.map { compactItem(it) }
            if ((k.dirsNoTap || tap.isNotEmpty()) && all.all { it != null }) {
                return "[4D" + (if (k.weight != 1f) "*" + num(k.weight) else "") + ":" + tap + all.joinToString("") + "]"
            }
        }
        val o = JSONObject()
        o.put("label", k.label)
        if (k.dirsNoTap) o.put("tap", false)
        k.output?.let { o.put("out", it) }
        if (k.weight != 1f) o.put("w", num(k.weight).toDouble())
        o.put("dirs", JSONArray(dirs.map { jsonItem(it) }))
        val cmd = k.action?.takeIf { it.startsWith(BUILTIN) }?.removePrefix(BUILTIN)
        val name = if (cmd == null) null else nameOfCommand(cmd)
        if (name != null) o.put("act", name)
        k.upperLabel?.let { o.put("upper", it) }
        k.shape?.let { o.put("shape", it) }
        k.customVariants?.let { o.put("hold", JSONArray(it)) }
        k.tint?.let { o.put("color", String.format("#%08X", it)) }
        return o.toString()
    }

    private fun exportChar(k: KeyModel): String {
        val cmd = k.action?.takeIf { it.startsWith(BUILTIN) }?.removePrefix(BUILTIN)
        val fourDirs = k.dirs
        if (fourDirs != null) return exportFourD(k, fourDirs)
        if (cmd != null && cmd.startsWith(SLOT_COMMAND)) {
            val n = cmd.removePrefix(SLOT_COMMAND)
            return if (k.weight == 1f) "[SLOT:$n]" else "[SLOT:$n:${num(k.weight)}]"
        }
        val name = if (cmd == null) null else nameOfCommand(cmd)
        val plain = k.output == null && k.customVariants == null && k.upperLabel == null && k.shape == null && k.tint == null
        if (name != null && plain && k.label == commandNamed(name)?.second) {
            return if (k.weight == 1f) "[$name]" else "[$name:${num(k.weight)}]"
        }
        if (k.action == null && plain && k.weight == 1f && k.label.isNotBlank() && k.label.codePointCount(0, k.label.length) == 1) {
            return escape(k.label)
        }
        if (k.action == null && plain && k.weight != 1f && k.label.codePointCount(0, k.label.length) == 1 &&
            !k.label[0].isWhitespace() && k.label != ":"
        ) {
            return "[" + escape(k.label) + ":" + num(k.weight) + "]"
        }
        val o = JSONObject()
        o.put("label", k.label)
        val out = k.output
        if (out != null) o.put("out", out)
        if (k.weight != 1f) o.put("w", num(k.weight).toDouble())
        val hold = k.customVariants
        if (hold != null) o.put("hold", JSONArray(hold))
        if (name != null) o.put("act", name)
        val upper = k.upperLabel
        if (upper != null) o.put("upper", upper)
        val shape = k.shape
        if (shape != null) o.put("shape", shape)
        val tint = k.tint
        if (tint != null) o.put("color", String.format("#%08X", tint))
        return o.toString()
    }

    private fun escape(s: String): String =
        if (s == "[" || s == "]" || s == "{" || s == "}" || s == "\\" || s == "#") "\\" + s else s
}

/** Скругление клавиши с формой из своего макета; без формы — как у темы. */
internal fun keyShapeFractions(type: KeyType, shape: String?): Pair<Float, Float> = when (shape) {
    "pill" -> 0.5f to 0.5f
    "square" -> 0.1f to 0.18f
    "sharp" -> 0f to 0.08f
    "round" -> 0.38f to 0.5f
    else -> shapeFractions(type)
}
