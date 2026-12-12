package com.expressive.keyboard

// ============================================================================
// BANGLA PHONETIC (beta 89): Roman letters → Bangla, typed the way Avro Phonetic is typed.
// Rules written from the public Avro chart, not copied from any engine:
//   o (inherent vowel, after a consonant it adds nothing)  a আ/া  i ই/ি  I ঈ/ী  u উ/ু  U ঊ/ূ  e এ/ে  O ও/ো
//   OI ঐ/ৈ  OU ঔ/ৌ  rri ঋ/ৃ   (small "oi" and "ou" are o and i, o and u: boi → বই, bou → বউ)   k ক  kh খ  g গ  gh ঘ  Ng ঙ  c চ  ch ছ  j জ  jh ঝ  NG ঞ  T ট  Th ঠ  D ড  Dh ঢ  N ণ
//   t ত  th থ  d দ  dh ধ  n ন  p প  ph/f ফ  b ব  bh/v ভ  m ম  z য  r র  l ল  sh/S শ  Sh ষ  s স  h হ  R ড়  Rh ঢ়  y য়  ng ং
// A consonant followed straight by r makes ra-phala (pr → প্র), by z makes ya-phala (bz → ব্য), by w makes ba-phala (sw → স্ব).
// An r after a vowel and before a consonant is reph (korm → কর্ম). Common conjuncts are patterns (nd → ন্দ, kkh → ক্ষ, gg → জ্ঞ).
// Anything that is not a Roman letter (Bangla letters from a long-press, digits) passes through unchanged.
// This file has no Android code, so it is compiled and tested on a computer (AvroTest).
// ============================================================================

object Avro {
    private class Vowel(val independent: String, val sign: String)

    private val VOWELS: Map<String, Vowel> = mapOf(
        "o" to Vowel("অ", ""), "a" to Vowel("আ", "া"), "i" to Vowel("ই", "ি"), "I" to Vowel("ঈ", "ী"), "ii" to Vowel("ঈ", "ী"),
        "u" to Vowel("উ", "ু"), "U" to Vowel("ঊ", "ূ"), "uu" to Vowel("ঊ", "ূ"), "e" to Vowel("এ", "ে"),
        "OI" to Vowel("ঐ", "ৈ"), "O" to Vowel("ও", "ো"), "OU" to Vowel("ঔ", "ৌ"),
        "rri" to Vowel("ঋ", "ৃ")
    )

    /** Consonants and ready conjuncts. The longest match wins, so "kkh" beats "kk" and "k". */
    private val CONSONANTS: Map<String, String> = buildMap {
        putAll(
            mapOf(
                "k" to "ক", "kh" to "খ", "g" to "গ", "gh" to "ঘ", "Ng" to "ঙ", "c" to "চ", "ch" to "ছ", "j" to "জ", "jh" to "ঝ", "NG" to "ঞ",
                "T" to "ট", "Th" to "ঠ", "D" to "ড", "Dh" to "ঢ", "N" to "ণ", "t" to "ত", "th" to "থ", "d" to "দ", "dh" to "ধ", "n" to "ন",
                "p" to "প", "ph" to "ফ", "f" to "ফ", "b" to "ব", "bh" to "ভ", "v" to "ভ", "m" to "ম", "z" to "য", "r" to "র", "l" to "ল",
                "sh" to "শ", "S" to "শ", "Sh" to "ষ", "s" to "স", "h" to "হ", "R" to "ড়", "Rh" to "ঢ়", "y" to "য়", "Y" to "য়",
                "q" to "ক", "x" to "ক্স", "w" to "ও", "ng" to "ং"
            )
        )
        // conjuncts: the pattern is typed straight through, no comma needed
        val conj = """
            kk ক্ক|kt ক্ত|kT ক্ট|kn ক্ন|km ক্ম|kl ক্ল|ks ক্স|kkh ক্ষ|kSh ক্ষ|kShN ক্ষ্ণ|kShm ক্ষ্ম|khr খ্র
            gn গ্ন|gm গ্ম|gl গ্ল|gg জ্ঞ|ghn ঘ্ন|ngk ঙ্ক|ngkh ঙ্খ|ngg ঙ্গ|nggh ঙ্ঘ|ngm ঙ্ম
            cc চ্চ|cch চ্ছ|cNG চ্ঞ|jj জ্জ|jjh জ্ঝ|jNG জ্ঞ|NGc ঞ্চ|NGch ঞ্ছ|NGj ঞ্জ|NGjh ঞ্ঝ
            TT ট্ট|DD ড্ড|DDh ড্ঢ|NT ণ্ট|NTh ণ্ঠ|ND ণ্ড|NDh ণ্ঢ|NN ণ্ণ|Nm ণ্ম
            tt ত্ত|tth ত্থ|tn ত্ন|tm ত্ম|tp ত্প|dd দ্দ|ddh দ্ধ|db দ্ব|dbh দ্ভ|dm দ্ম|dg দ্গ|dgh দ্ঘ|dv দ্ভ
            nt ন্ত|nth ন্থ|nd ন্দ|ndh ন্ধ|nn ন্ন|ns ন্স|nm ন্ম|nT ন্ট|nD ন্ড
            pp প্প|pt প্ত|pn প্ন|pl প্ল|ps প্স|pT প্ট|bb ব্ব|bj ব্জ|bd ব্দ|bdh ব্ধ|bl ব্ল|bh ভ|bhr ভ্র
            mp ম্প|mph ম্ফ|mb ম্ব|mbh ম্ভ|mm ম্ম|ml ম্ল|mn ম্ন|ll ল্ল|lk ল্ক|lg ল্গ|lp ল্প|lT ল্ট|lD ল্ড|lm ল্ম|lb ল্ব|ld ল্দ
            shc শ্চ|shch শ্ছ|sht শ্ত|shn শ্ন|shm শ্ম|shl শ্ল|shb শ্ব|ShT ষ্ট|ShTh ষ্ঠ|ShN ষ্ণ|Shp ষ্প|Shph ষ্ফ|Shm ষ্ম|Shk ষ্ক
            st স্ত|sth স্থ|sT স্ট|sn স্ন|sp স্প|sph স্ফ|sm স্ম|sk স্ক|skh স্খ|sl স্ল|sb স্ব|ss স্স
            hn হ্ন|hm হ্ম|hl হ্ল|hN হ্ণ|ShSh ষ্ষ
        """.trimIndent()
        conj.split('|', '\n').map { it.trim() }.filter { it.isNotEmpty() }.forEach { entry ->
            val parts = entry.split(' ').filter { it.isNotEmpty() }
            if (parts.size == 2) put(parts[0], parts[1])
        }
    }

    private const val MAX_PATTERN = 4

    private enum class State { OTHER, CONSONANT, INHERENT, VOWEL }

    private sealed class Token {
        class Consonant(val key: String, val text: String) : Token()
        class VowelToken(val key: String, val vowel: Vowel) : Token()
        class Literal(val text: String) : Token()
    }

    /** The token that starts at [i], longest pattern first. A capital with no pattern of its own is read as the small letter. */
    private fun tokenAt(raw: String, i: Int): Pair<Token, Int> {
        var len = minOf(MAX_PATTERN, raw.length - i)
        while (len >= 1) {
            val key = raw.substring(i, i + len)
            VOWELS[key]?.let { return Token.VowelToken(key, it) to len }
            CONSONANTS[key]?.let { return Token.Consonant(key, it) to len }
            len--
        }
        val ch = raw[i]
        if (ch.isUpperCase()) {
            val low = ch.lowercaseChar().toString()
            VOWELS[low]?.let { return Token.VowelToken(low, it) to 1 }
            CONSONANTS[low]?.let { return Token.Consonant(low, it) to 1 }
        }
        return Token.Literal(raw.substring(i, i + Character.charCount(raw.codePointAt(i)))) to Character.charCount(raw.codePointAt(i))
    }

    fun compose(raw: String): String {
        val out = StringBuilder()
        var state = State.OTHER
        var i = 0
        while (i < raw.length) {
            val (token, len) = tokenAt(raw, i)
            i += len
            when (token) {
                is Token.Literal -> {
                    out.append(token.text)
                    state = State.OTHER
                }
                is Token.VowelToken -> {
                    val v = token.vowel
                    when {
                        state == State.CONSONANT -> {
                            if (token.key == "o") state = State.INHERENT
                            else {
                                out.append(v.sign)
                                state = State.VOWEL
                            }
                        }
                        else -> {
                            // a vowel on its own: "o" is অ at the start of a word and ও right after another vowel
                            out.append(if (token.key == "o" && state == State.VOWEL) "ও" else v.independent)
                            state = State.VOWEL
                        }
                    }
                }
                is Token.Consonant -> {
                    when (token.key) {
                        "ng" -> {
                            out.append("ং")
                            state = State.VOWEL
                        }
                        "r" -> {
                            val next = if (i < raw.length) tokenAt(raw, i).first else null
                            when {
                                state == State.CONSONANT -> {
                                    out.append("্র")
                                }
                                (state == State.INHERENT || state == State.VOWEL) && next is Token.Consonant && next.key != "ng" -> {
                                    out.append("র্")
                                    state = State.OTHER
                                }
                                else -> {
                                    out.append("র")
                                    state = State.CONSONANT
                                }
                            }
                        }
                        "z" -> if (state == State.CONSONANT) out.append("্য") else {
                            out.append("য")
                            state = State.CONSONANT
                        }
                        "w" -> if (state == State.CONSONANT) out.append("্ব") else {
                            out.append("ও")
                            state = State.VOWEL
                        }
                        else -> {
                            out.append(token.text)
                            state = State.CONSONANT
                        }
                    }
                }
            }
        }
        return out.toString()
    }
}
