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
}

object KeyboardLayouts {
    fun rows(mode: KeyboardMode, language: String, numberRow: Boolean): List<List<Key>> {
        if (mode == KeyboardMode.EMOJI) return emojiRows()
        if (mode == KeyboardMode.SYMBOLS || mode == KeyboardMode.SYMBOLS_2) return symbolRows(mode)
        val letters = alphabet(language)
        val rows = mutableListOf<List<Key>>()
        if (numberRow) rows += listOf("1234567890").map { Key(it.toString()) }
        rows += listOf(
            letters[0].map { Key(it.toString()) },
            letters[1].map { Key(it.toString()) },
            listOf(Key("⇧", action = Key.Action.SHIFT, weight = 1.5f)) +
                letters[2].map { Key(it.toString()) } +
                listOf(Key("⌫", action = Key.Action.BACKSPACE, weight = 1.5f, repeatable = true)),
            listOf(Key("123", action = Key.Action.SYMBOLS, weight = 1.5f)) +
                listOf(Key("☺", action = Key.Action.EMOJI)) +
                listOf(Key("space", output = " ", action = Key.Action.SPACE, weight = 5f)) +
                listOf(Key("◉", action = Key.Action.VOICE)) +
                listOf(Key("en", action = Key.Action.LANGUAGE)) +
                listOf(Key("↵", action = Key.Action.ENTER, weight = 1.5f)),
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

    private fun symbolRows(mode: KeyboardMode): List<List<Key>> {
        val rows = if (mode == KeyboardMode.SYMBOLS) {
            listOf("1234567890", "@#$%&-+()", ".,?!'\":;")
        } else {
            listOf("~`|•√π÷×¶∆", "£¢€^°={}\\_", "<>*()[]{}")
        }
        return rows.map { row -> row.map { Key(it.toString()) } } + listOf(
            listOf(
                Key("ABC", action = Key.Action.SYMBOLS, weight = 1.5f),
                Key("⌫", action = Key.Action.BACKSPACE, weight = 1.5f, repeatable = true),
                Key("↵", action = Key.Action.ENTER, weight = 1.5f),
            ),
        )
    }

    private fun emojiRows(): List<List<Key>> = listOf(
        listOf("😀", "😂", "🥹", "😍", "😎", "🤔", "🙌", "👍", "👎", "👏").map { Key(it) },
        listOf("❤️", "🔥", "✨", "🎉", "💡", "✅", "❌", "⭐", "💯", "🌿").map { Key(it) },
        listOf("☕", "🍕", "🚀", "📱", "💻", "📚", "🎵", "🌙", "☀️", "🌈").map { Key(it) },
        listOf(Key("ABC", action = Key.Action.SYMBOLS), Key("space", " ", Key.Action.SPACE, 5f), Key("⌫", action = Key.Action.BACKSPACE, repeatable = true)),
    )
}
