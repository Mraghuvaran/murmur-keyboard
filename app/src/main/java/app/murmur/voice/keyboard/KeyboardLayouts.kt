package app.murmur.voice.keyboard

enum class KeyboardMode { LETTERS, SHIFT, SYMBOLS, SYMBOLS_2, EMOJI }

data class Key(
    val label: String,
    val output: String = label,
    val action: Action = Action.TEXT,
    val weight: Float = 1f,
    val repeatable: Boolean = false,
) {
    enum class Action { TEXT, SHIFT, BACKSPACE, ENTER, SPACE, SYMBOLS, EMOJI, LANGUAGE, SETTINGS, MIC, PASTE, LEFT, RIGHT, VOICE }

    /**
     * Actions that must be held rather than tapped. Leaving typed mode sits right beside the
     * spacebar, so a stray tap there must never be able to flip the keyboard back to voice.
     */
    val requiresLongPress: Boolean get() = action == Action.VOICE
}

object KeyboardLayouts {
    fun rows(mode: KeyboardMode, language: String, numberRow: Boolean): List<List<Key>> {
        if (mode == KeyboardMode.EMOJI) return emojiRows()
        if (mode == KeyboardMode.SYMBOLS || mode == KeyboardMode.SYMBOLS_2) return symbolRows(mode)
        val letters = alphabet(language)
        val rows = mutableListOf<List<Key>>()
        if (numberRow) rows += listOf("1234567890".map { Key(it.toString()) })
        rows += listOf(
            letters[0].map { Key(it.toString()) },
            letters[1].map { Key(it.toString()) },
            listOf(Key("⇧", action = Key.Action.SHIFT, weight = 1.5f)) +
                letters[2].map { Key(it.toString()) } +
                listOf(Key("⌫", action = Key.Action.BACKSPACE, weight = 1.5f, repeatable = true)),
            // Samsung-style bottom row: symbols, globe, comma, wide spacebar, period,
            // the voice-canvas key and Enter. Emoji now lives in the keyboard toolbar.
            listOf(
                Key("!#1", action = Key.Action.SYMBOLS, weight = 1.25f),
                Key("globe", action = Key.Action.LANGUAGE, weight = 1.1f),
                Key(",", weight = 0.95f),
                Key("space", output = " ", action = Key.Action.SPACE, weight = 3.7f),
                Key(".", weight = 0.95f),
                Key("◉", action = Key.Action.VOICE, weight = 1.05f),
                Key("↵", action = Key.Action.ENTER, weight = 1.4f),
            ),
        )
        return rows
    }

    private val alphabets = mapOf(
        "en" to listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"),
        "ru" to listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю"),
        "uk" to listOf("йцукенгшщзхї", "фівапролджє", "ячсмитьбю"),
        "be" to listOf("йцукенгшўзхі", "фывапролджэ", "ячсмітьбю"),
        "bg" to listOf("юшертъуиопя", "асдфгхйклжч", "зъцвбнм"),
        "sr" to listOf("љњертзуиопш", "асдфгхјклчћ", "ѕђцвбнмж"),
        "mk" to listOf("љњертзуиопш", "асдфгхјклчћ", "ѕѓцвбнмџ"),
        "el" to listOf("ερτυθιοπ", "ασδφγηξκλ", "ζχψωβνμ"),
        "he" to listOf("קראטוןמפף", "שדגכעילחך", "זסבהנמצצ"),
        "ar" to listOf("ضصثقفغعهخ", "شسيبلاتنم", "ئءؤرلاىةوز"),
        "fa" to listOf("ضصثقفغعهخ", "شسیبلاتنم", "ئءؤرلاىۀوژ"),
        "hy" to listOf(" ճխտզրբւպ", "ածսդֆգհյկլ", "ևցվբնմշ"),
        "ka" to listOf("ყვერთუიოპ", "ასდფგჰჯკლ", "ზხცვბნმ"),
        "hi" to listOf("कखगघङचछजझञ", "टठडढणतथदधन", "पफबभमयरलवश"),
        "th" to listOf("งจฉชซญฎฏฐ", "ฝๅบปแอิำื", "ฃคฅฆงหข"),
    )

    fun alphabet(language: String): List<String> = alphabets[language.substringBefore("-")]
        ?: alphabets["en"]!!

    private val alternatesByLabel: Map<String, List<String>> = mapOf(
        "q" to listOf("1"), "w" to listOf("2"), "e" to listOf("3", "é", "è", "ë"),
        "r" to listOf("4"), "t" to listOf("5"), "y" to listOf("6", "ý", "ÿ"),
        "u" to listOf("7", "ú", "û", "ü"), "i" to listOf("8", "í", "î", "ï"),
        "o" to listOf("9", "ó", "ô", "ö"), "p" to listOf("0"),
        "a" to listOf("@", "á", "à", "ä"), "s" to listOf("#", "ß"), "d" to listOf("$"),
        "f" to listOf("%"), "g" to listOf("&"), "h" to listOf("-"), "j" to listOf("+"),
        "k" to listOf("("), "l" to listOf(")"),
        "z" to listOf("*"), "x" to listOf("\""), "c" to listOf("'", "ç"),
        "v" to listOf(":"), "b" to listOf(";"), "n" to listOf("!", "ñ"), "m" to listOf("?"),
    )

    /** Secondary characters offered by long-pressing a letter key. */
    fun alternates(label: String): List<String> = alternatesByLabel[label.lowercase()].orEmpty()

    private fun symbolRows(mode: KeyboardMode): List<List<Key>> {
        val rows = if (mode == KeyboardMode.SYMBOLS) {
            listOf("1234567890", "@#$%&-+()", ".,?!'\":;")
        } else {
            listOf("~`|•√π÷×¶∆", "£¢€^°={}\\_", "<>/©®™[]")
        }
        val altToggle = if (mode == KeyboardMode.SYMBOLS) "#+=" else "123"
        return rows.mapIndexed { index, row ->
            val keys = row.map { Key(it.toString()) }
            if (index == 2) {
                listOf(Key(altToggle, action = Key.Action.SYMBOLS, weight = 1.5f)) +
                    keys +
                    listOf(Key("⌫", action = Key.Action.BACKSPACE, weight = 1.5f, repeatable = true))
            } else keys
        } + listOf(
            listOf(
                Key("ABC", action = Key.Action.SYMBOLS, weight = 1.7f),
                Key("space", output = " ", action = Key.Action.SPACE, weight = 4.2f),
                Key("◉", action = Key.Action.VOICE, weight = 1.1f),
                Key("↵", action = Key.Action.ENTER, weight = 1.8f),
            ),
        )
    }

    private fun emojiRows(): List<List<Key>> = listOf(
        listOf("😀", "😂", "🥹", "😍", "😎", "🤔", "🙌", "👍", "👎", "👏").map { Key(it) },
        listOf("❤️", "🔥", "✨", "🎉", "💡", "✅", "❌", "⭐", "💯", "🌿").map { Key(it) },
        listOf("☕", "🍕", "🚀", "📱", "💻", "📚", "🎵", "🌙", "☀️", "🌈").map { Key(it) },
        listOf(
            Key("ABC", action = Key.Action.SYMBOLS, weight = 1.7f),
            Key("space", output = " ", action = Key.Action.SPACE, weight = 4.2f),
            Key("⌫", action = Key.Action.BACKSPACE, weight = 1.8f, repeatable = true),
        ),
    )
}
