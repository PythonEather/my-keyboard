package com.expressive.keyboard

import android.content.Context

// ============================================================================
// 12.2.0 beta 69: LAYOUT SLOTS
// Four saved whole layouts (letters, symbols 1, symbols 2 in one text). One tap in the layout editor, or a [SLOT:n] key on the keyboard,
// makes a slot the layout in use. The slots live next to the other custom layouts ("slot:1" … "slot:4"; "slot:active" is the one in use).
// ============================================================================

object LayoutSlots {
    /** The layout ids of the three pages of a language: letters, symbols 1, symbols 2. */
    fun pageIds(lang: KeyboardLanguage): List<String> = (0..2).map { KeyboardLayouts.userLayoutId(lang, it) }

    /** The slot in use (1…4), or 0 when none is. */
    fun active(user: Map<String, List<String>>): Int {
        val n = user[FullLayouts.SLOT_ACTIVE]?.firstOrNull()?.toIntOrNull() ?: 0
        return if (n in 1..FullLayouts.SLOTS) n else 0
    }

    /** The saved text of slot [n], or null when the slot is empty. */
    fun text(user: Map<String, List<String>>, n: Int): String? =
        user[FullLayouts.slotKey(n)]?.joinToString("\n")?.takeIf { it.isNotBlank() }

    /** The changes that make [pages] the layout of [lang]: every page of the text is set, the pages after them go back to the normal layout. */
    private fun pageChanges(lang: KeyboardLanguage, pages: List<List<String>>): LinkedHashMap<String, List<String>?> {
        val ids = pageIds(lang)
        val changes = LinkedHashMap<String, List<String>?>()
        for (i in ids.indices) changes[FullLayouts.id(ids[i])] = pages.getOrNull(i)
        return changes
    }

    /** Saves [text] in slot [n] and makes it the layout in use. Null when done, otherwise the text of the problem. */
    fun save(context: Context, user: Map<String, List<String>>, lang: KeyboardLanguage, n: Int, text: String): String? {
        val parsed = FullLayouts.parsePages(text)
        val pages = parsed.pages ?: return parsed.error
        val changes = pageChanges(lang, pages)
        changes[FullLayouts.slotKey(n)] = text.lines()
        changes[FullLayouts.SLOT_ACTIVE] = listOf(n.toString())
        UserLayouts.saveMany(context, user, changes)
        return null
    }

    /** Makes the saved slot [n] the layout in use. Null when done, otherwise the text of the problem. */
    fun use(context: Context, user: Map<String, List<String>>, lang: KeyboardLanguage, n: Int): String? {
        val text = text(user, n) ?: return tr("Slot {0} is empty", n)
        val parsed = FullLayouts.parsePages(text)
        val pages = parsed.pages ?: return parsed.error
        val changes = pageChanges(lang, pages)
        changes[FullLayouts.SLOT_ACTIVE] = listOf(n.toString())
        UserLayouts.saveMany(context, user, changes)
        return null
    }

    /** No slot: the normal layouts of the language come back (the saved slots stay). */
    fun off(context: Context, user: Map<String, List<String>>, lang: KeyboardLanguage) {
        val changes = pageChanges(lang, emptyList())
        changes[FullLayouts.SLOT_ACTIVE] = null
        UserLayouts.saveMany(context, user, changes)
    }
}
