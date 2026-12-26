package com.expressive.keyboard

/** Поиск по настройкам на главном экране: пункт → раздел, где он находится. */
object SettingsSearch {
    private val index: List<Pair<String, SettingsPage>> = buildList {
        fun add(page: SettingsPage, vararg titles: String) = titles.forEach { add(it to page) }
        add(SettingsPage.THEMES, "Minecraft", "Samsung", "Nothing", "Жидкое стекло", "Неоморфизм", "Неон", "Настройки темы",
            "Создать тему", "Своя тема", "Импорт темы", "Размытие клавиш", "Зернистость стекла", "Красить в мой акцентный цвет",
            "Светлая или тёмная", "Тёмная тема", "AMOLED", "Шрифт в этой теме", "Скругление клавиш в теме")
        add(SettingsPage.MCP, "MCP", "PocketLight MCP", "PocketKey MCP", "Theme editor MCP")
        add(SettingsPage.ANIMATIONS, "Анимация нажатия", "Сила анимации нажатия", "Подсветка нажатой клавиши", "Соседние клавиши отодвигаются", "Цветная волна на кнопках", "Скорость волны", "Яркость волны", "Плавная смена букв и цифр", "Свои анимации", "Создать анимацию", "Скорость анимаций",
            "Подсказка над клавишей", "Переход между панелями")
        add(SettingsPage.COLORS, "Акцентный цвет", "Акцент: Enter, Shift, нажатие, подсветка", "Текст на акценте", "Палитра Material You",
            "Фон клавиатуры", "Размещение фото", "Ширина фото", "Высота фото", "Масштаб фото", "Клавиши букв", "Текст на буквах", "Служебные клавиши", "Непрозрачность клавиш", "Подложка клавиш", "Размытие под клавиатурой",
            "Сила размытия", "Вернуть цвета темы", "Выбрать картинку", "Затемнение", "Размытие")
        add(SettingsPage.SIZE, "Высота клавиш", "Скругление клавиш", "Промежуток между клавишами", "Промежуток между рядами",
            "Отступы по бокам", "Отступ снизу", "Режим одной руки", "Ширина клавиатуры", "Размер клавиатуры в альбомной",
            "Плавающая клавиатура", "Ширина плавающей клавиатуры", "Высота клавиш плавающей клавиатуры")
        add(SettingsPage.KEYS, "Ряд цифр", "Подсказки на клавишах",
            "Всплывающая буква при нажатии", "Контур клавиш", "Кнопка смены языка", "Кнопка эмодзи", "Кнопка микрофона",
            "Верхняя панель", "Строка подсказок", "Панель редактирования", "Удержание кнопки панели функций", "Удержание кнопки языка", "Клавиша слева от пробела", "Клавиша справа от пробела",
            "Шрифт", "Начертание", "Толщина букв", "Размер букв", "Загрузить свой шрифт", "Форма кнопок", "Количество волн", "Глубина волн")
        add(SettingsPage.LAYOUT, "Свои места клавиш", "Поменять местами", "Вернуть как было", "Символ на клавише", "Добавить клавишу", "Весь макет текстом")
        add(SettingsPage.TOOLBAR, "Кнопка панели функций", "Кнопки", "Порядок по умолчанию", "Стиль эмодзи", "Возврат к буквам после эмодзи", "Свой шрифт эмодзи", "Заменить иконки кнопок", "Вернуть все иконки")
        add(SettingsPage.MY_WORDS, "Добавить слова", "Свои слова", "Словарь пользователя", "Диакритика", "Загрузить словарь из файла")
        add(SettingsPage.POWER, "Когда включать", "Экономия заряда", "Анимация нажатия клавиш", "Размытие и жидкое стекло")
        add(SettingsPage.KEYS, "Кнопка справа вверху", "Подсказкам вся ширина", "Вид окна удержания")
        add(SettingsPage.LONG_PRESS, "Символы при удержании", "Свои символы", "Добавить или изменить", "Вернуть стандартные символы")
        add(SettingsPage.LANGUAGES, "Раскладка языка", "Своя раскладка", "Включённые языки", "Добавить язык", "Скачивать словарь автоматически", "Китайский (пиньинь)", "Японский (ромадзи → кана)")
        add(SettingsPage.TYPING, "Калькулятор", "Ответ после знака «=»", "Автоисправление", "Т9", "Насколько смело исправлять", "Системная проверка правописания",
            "Знаки после пробела", "Пробел после запятой", "Ключ Claude API", "Ключ Gemini", "Ключ OpenAI", "Ключ Groq", "Ключ OpenRouter", "Кто исправляет", "Добавить свой сервис", "Проверить подключение",
            "Исправление текста ИИ", "Заглавная в начале предложения", "Точка двойным пробелом", "Два дефиса — длинное тире", "Тире", "Инкогнито", "Исправлять во всех приложениях", "Динамические зоны клавиш")
        add(SettingsPage.GESTURES, "Мгновенный ввод", "Свайп-набор", "След за пальцем", "Свайп вверх по клавише", "Удержание пробела",
            "Чувствительность свайпа по клавише", "Отправка долгим нажатием Enter", "Задержка удержания Enter", "Парные скобки", "Свайп по пробелу", "Скорость курсора по пробелу", "Скорость курсора вверх-вниз", "Свайп влево по ⌫", "Задержка удержания")
        add(SettingsPage.CLIPBOARD, "История буфера", "Сколько хранить", "Сколько записей", "Скриншоты в буфер", "Категории буфера", "Создать категорию", "Создать скрытую категорию",
            "Long copied text", "Save as a file above", "Where to save", "Delete files after", "Keep the newest", "Delete all long texts")
        add(SettingsPage.FEEDBACK, "Вибрация при нажатии", "Характер отклика", "Длительность", "Сила", "Звук нажатия", "Громкость", "Свой звук нажатия")
        add(SettingsPage.PLUGINS, "Импорт из файла", "Импорт из буфера обмена", "Сохранить пример мода (.js)", "Сохранить пример плагина")
        add(SettingsPage.CLIPBOARD, "Snippets", "Clean links when pasting", "Paste as plain text", "Unit converter", "One-time codes",
            "Quotation marks of the language", "Russian dash")
        add(SettingsPage.DIAGNOSTICS, "Safe mode", "Check after an update", "Parts of the keyboard", "Key accuracy", "Theme contrast", "Changed settings")
        add(SettingsPage.THEMES, "New settings look", "Section card colour", "App icon")
        add(SettingsPage.BACKUP, "Automatic backup")
        add(SettingsPage.COLORS, "Effects", "Extra effects", "Press shockwave", "Tilt parallax", "Ambient glow", "Typing glow", "Key glow",
            "Edge swipe for one hand", "Space bar cursor ticks", "GIF", "Ключ KLIPY", "Ключ GIPHY API")
        add(SettingsPage.DIAGNOSTICS, "Diagnostics", "Collect timings", "Slow-frame log", "Language packs", "All numbers", "Write to disk later")
        add(SettingsPage.BETA_PROGRAM, "Beta program", "Join the beta program", "Leave the beta program", "Beta updates", "Test versions")
        add(SettingsPage.BACKUP, "Экспорт настроек", "Импорт настроек", "Сбросить настройки", "Очистить выученные слова", "Очистить недавние эмодзи")
    }

    private class Entry(val shown: String, val hay: String, val page: SettingsPage)

    private var cacheLang: String? = null
    private var pageEntries: List<Entry> = emptyList()
    private var itemEntries: List<Entry> = emptyList()

    /** Переводы и нижний регистр считаются один раз на язык, а не на каждую набранную букву. */
    private fun ensureCache() {
        val lang = I18n.lang
        if (lang == cacheLang) return
        pageEntries = SettingsPage.entries.filter { it != SettingsPage.HOME && it != SettingsPage.THEME_EDITOR }
            .map { Entry(tr(it.title), (tr(it.title) + "\u0000" + tr(it.subtitle) + "\u0000" + it.title).lowercase(), it) }
        itemEntries = index.map { (t, p) ->
            val shown = tr(t)
            val easy = PLAIN_WORDS[shown] ?: shown
            Entry(easy, (easy + "\u0000" + shown + "\u0000" + t).lowercase(), p)
        }
        cacheLang = lang
    }

    fun find(query: String): List<Pair<String, SettingsPage>> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        ensureCache()
        val pages = pageEntries.filter { it.hay.contains(q) }.map { it.shown to it.page }
        val items = itemEntries.filter { it.hay.contains(q) }.map { it.shown to it.page }
        return (pages + items).distinct().take(30)
    }
}
