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

    private val SHAPES = setOf("round", "square", "pill", "sharp")

    val HELP: String = "Каждая строка — ряд клавиш. Буква, цифра или знак — одна клавиша: qwerty или q w e r t y.\n\n" +
        "Служебные клавиши: [SPACE:5] [SHIFT] [BACKSPACE] [ENTER] [SYMBOLS] [ABC] [PAGE] [GLOBE] [EMOJI] [GAP:0.5]. " +
        "После «:» — ширина (обычная клавиша — 1).\n\n" +
        "Команды: [HOME] [END] [LEFT] [RIGHT] [UP] [DOWN] [COPY] [CUT] [PASTE] [SELALL] [UNDO] [REDO] [TAB] [ESC] [FDEL] [WDEL].\n\n" +
        "Своя клавиша: {\"label\":\"→\",\"out\":\"->\",\"w\":1.5,\"hold\":[\"a\",\"b\"],\"act\":\"COPY\",\"shape\":\"pill\",\"color\":\"#FF8800\"}. " +
        "label — подпись, out — что вводит, w — ширина, hold — символы при удержании, act — команда, " +
        "shape — round, square, pill или sharp, color — цвет.\n\n" +
        "Высота ряда: @h=1.2 в начале строки. Строки с # — заметки. Знаки [ ] { } \\ # пишите с \\ перед ними."

    fun id(layoutId: String): String = PREFIX + layoutId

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
                        val b = if (k.action == null && k.customVariants == null && k.langVariants == null) known[k.label] else null
                        if (b == null) k else k.copy(langVariants = b.langVariants, upperLabel = k.upperLabel ?: b.upperLabel)
                    }
                    else -> k
                }
            }, r.heightWeight)
        }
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
                c == '[' -> {
                    val end = body.indexOf(']', i + 1)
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

    /** {"label":…}: своя клавиша со всеми свойствами. */
    private fun custom(json: String): KeyModel {
        val o = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw FormatError(tr("не читается {…}: {0}", e.message ?: ""))
        }
        val act = o.optString("act").trim().uppercase()
        val builtin: Pair<String, String>? = if (act.isEmpty()) null else (ACTIONS[act] ?: throw FormatError(tr("неизвестная команда «{0}»", act)))
        val label = o.optString("label").trim().take(12).ifEmpty { builtin?.second ?: "" }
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
        return KeyModel(
            label, weight = w, output = out, customVariants = hold, upperLabel = upper,
            action = builtin?.let { BUILTIN + it.first }, shape = shape, tint = tint
        )
    }

    // ---- обратно: ряды → текст (чтобы править то, что на клавиатуре сейчас) ----

    fun export(rows: List<KeyRow>): String {
        val sb = StringBuilder()
        sb.append(BEGIN).append('\n')
        for (r in rows) {
            if (r.heightWeight != 1f) sb.append("@h=").append(num(r.heightWeight)).append(' ')
            sb.append(r.keys.joinToString(" ") { exportKey(it) }).append('\n')
        }
        sb.append(END)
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

    private fun exportChar(k: KeyModel): String {
        val cmd = k.action?.takeIf { it.startsWith(BUILTIN) }?.removePrefix(BUILTIN)
        val name = if (cmd == null) null else ACTIONS.entries.firstOrNull { it.value.first == cmd }?.key
        val plain = k.output == null && k.customVariants == null && k.upperLabel == null && k.shape == null && k.tint == null
        if (name != null && plain && k.label == ACTIONS[name]?.second) {
            return if (k.weight == 1f) "[$name]" else "[$name:${num(k.weight)}]"
        }
        if (k.action == null && plain && k.weight == 1f && k.label.isNotBlank() && k.label.codePointCount(0, k.label.length) == 1) {
            return escape(k.label)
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
