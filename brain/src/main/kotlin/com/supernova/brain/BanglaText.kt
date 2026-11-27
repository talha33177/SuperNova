package com.supernova.brain

/**
 * Bangla in messages. The English voice can't say Bangla script at all, and reads Banglish
 * (Bangla written in English letters, "ami ashchi") as if it were English, which sounds like
 * nonsense. So Nova speaks Bangla script with a Bangla voice, and turns Banglish into Bangla
 * script first.
 */
object BanglaText {
    /** Bangla letters and signs (U+0980–U+09FF). */
    private val banglaLetter = Regex("[\\u0980-\\u09FF]")

    fun hasBanglaScript(text: String): Boolean = banglaLetter.containsMatchIn(text)

    /** A piece of speech and whether it's Bangla (needs the Bangla voice). */
    data class Part(val text: String, val bangla: Boolean)

    /**
     * Splits [text] into Bangla and non-Bangla parts, so each can be spoken with the right voice.
     * Spaces, digits and punctuation stay with the part they're in, so a sentence isn't chopped up.
     */
    fun split(text: String): List<Part> {
        if (!hasBanglaScript(text)) return listOf(Part(text, false))
        val parts = mutableListOf<Part>()
        val current = StringBuilder()
        var currentBangla: Boolean? = null
        for (ch in text) {
            val kind = when {
                ch in 'ঀ'..'৿' || ch == '।' || ch == '॥' -> true
                ch.isLetter() -> false
                else -> null // neutral: spaces, digits, punctuation, emoji
            }
            if (kind != null && currentBangla != null && kind != currentBangla) {
                // Neutral characters after the last word ("+ 200 " before "minutes") move to the next part;
                // punctuation that ends the last part ("says:", "অফার!") stays with it.
                val end = current.indexOfLast { isWordChar(it) || it in ENDINGS } + 1
                parts += Part(current.substring(0, end), currentBangla)
                val carried = current.substring(end)
                current.clear().append(carried)
            }
            if (kind != null) currentBangla = kind
            current.append(ch)
        }
        if (current.isNotBlank()) parts += Part(current.toString(), currentBangla ?: false)
        return parts.filter { it.text.isNotBlank() }
    }

    private const val ENDINGS = ".,!?:;)\"'।॥"

    private fun isWordChar(ch: Char) = ch.isLetter() || ch in 'ঀ'..'৿'

    /** Common Bangla words as people type them in English letters (Dhaka spelling included). */
    private val banglishWords = setOf(
        "ami", "amra", "tumi", "tomra", "apni", "apnara", "tui", "tora", "se", "shey", "she", "ora", "uni",
        "amar", "amake", "amk", "tomar", "tomake", "tmk", "tmr", "apnar", "apnake", "tor", "tore", "or", "ore", "tar", "take",
        "ki", "kí", "kno", "keno", "kn", "kemon", "kmn", "kothay", "kothai", "koi", "kobe", "kokhon", "kokhn", "keu", "kisu", "kichu", "kono",
        "ache", "ase", "achi", "asi", "acho", "aso", "achen", "asen", "achis", "asis", "nai", "nei", "na", "nah", "naki",
        "hobe", "hbe", "hoise", "hoyeche", "hoye", "hoy", "hocche", "hoitese", "hoilo", "holo", "hoini", "hoyni",
        "korbo", "krbo", "korcho", "korchi", "krtesi", "kortesi", "koro", "kor", "koren", "korlam", "korsi", "korsilam", "korte", "korish",
        "jabo", "jaba", "jacchi", "jaitesi", "jaitasi", "jao", "jai", "jaa", "gesi", "gechi", "gelam", "geli", "gele", "jete",
        "asbo", "ashbo", "aschi", "ashchi", "ashtesi", "astesi", "asho", "ashen", "aisa", "aisi", "ashlam", "aslam",
        "accha", "acha", "achha", "thik", "thikache", "accha", "hmm", "hum", "haan", "ha", "hae", "hya", "ji", "jii",
        "bhai", "vai", "bhaia", "vaiya", "apu", "apa", "dost", "mama", "khala", "chacha", "ammu", "abbu", "amma", "abba",
        "valo", "bhalo", "kharap", "khub", "onek", "beshi", "kom", "ektu", "aktu", "ekhon", "akhon", "ekhn", "akhn",
        "ajke", "aj", "kalke", "kal", "porshu", "pore", "age", "agey", "ar", "aro", "abar", "sathe", "shathe", "jonno", "jnno",
        "ei", "oi", "eta", "ota", "ekta", "akta", "eita", "oita", "eikhane", "oikhane", "ekhane", "okhane", "khane",
        "dao", "dio", "den", "dibo", "dimu", "nibo", "nimu", "nao", "nen", "bolo", "bol", "bolen", "bolbo", "bolsi", "bollam",
        "khaichi", "khaisi", "khaichilm", "khaichilam", "khabo", "khaba", "khao", "khaben", "khaiso", "khaisos",
        "pari", "parbo", "parba", "parsi", "lagbe", "lage", "lagse", "dekhi", "dekho", "dekhbo", "dekhsi", "shuno", "suno",
        "bari", "basa", "basay", "ghum", "ghumai", "office", "rasta", "jam", "shob", "sob", "sobai", "shobai", "mone", "jani", "janina",
        "kichhu", "acchi", "ashis", "ahis", "jas", "jash", "kortesis", "dekhis", "pathao", "pathiye", "pathai", "e", "re", "to",
    )

    /** Words that are also everyday English (or too short to be sure), so they don't count on their own. */
    private val alsoEnglish = setOf(
        "office", "jam", "she", "or", "take", "age", "den", "ha", "hum", "ar", "aj", "se", "mama", "e", "re", "to", "na", "ki",
    )

    /**
     * True when [text] looks like Banglish. Needs at least two Bangla words, and enough of them, so
     * an English message with a name or "bhai" in it stays English.
     */
    fun looksBanglish(text: String): Boolean {
        if (hasBanglaScript(text)) return false
        val words = text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        val bangla = words.count { it in banglishWords }
        val strong = words.count { it in banglishWords && it !in alsoEnglish }
        return strong >= 1 && bangla >= 2 && bangla * 10 >= words.size * 3 // at least 30 %
    }
}

/**
 * Before Nova sends something for you, she reads it out and waits for your "yes". This tells
 * whether what you said is that yes (English, Bangla or Banglish), and not "no", "wait" or a change.
 */
object HeardYes {
    private val yes = Regex(
        "\\b(?:yes|yeah|yep|yup|yah|ya|sure|ok|okay|okey|correct|right|send|send it|go ahead|do it|please do|" +
            "haan|han|ha|hae|hya|ji|jee|thik ache|thikache|pathao|pathiye dao|pathay dao)\\b",
    )
    // Bangla letters include vowel signs (marks), so whole words are found with look-arounds, not \b.
    private val banglaYes = Regex("(?<![\\p{L}\\p{M}])(?:হ্যাঁ|হ্যা|হাঁ|হা|জি|ঠিক আছে|পাঠাও|পাঠিয়ে দাও|পাঠান|ওকে)(?![\\p{L}\\p{M}])")
    private val notYes = Regex(
        "\\b(?:no|nope|nah|not|don't|dont|do not|wait|cancel|stop|change|instead|wrong|na|naa|hold on)\\b",
    )
    private val banglaNo = Regex("(?<![\\p{L}\\p{M}])(?:না|নাহ|দাঁড়াও|থামো|বাদ)(?![\\p{L}\\p{M}])")

    fun matches(heard: String): Boolean {
        val t = normalize(heard)
        if (t.isEmpty()) return false
        if (notYes.containsMatchIn(t) || banglaNo.containsMatchIn(t)) return false
        return yes.containsMatchIn(t) || banglaYes.containsMatchIn(t)
    }

    /**
     * A clear yes before Nova sends something to another person: an answer made only of yes-words, like
     * "Yes.", "Okay, that's fine.", "yes send it" or "haan pathao". Not a sentence that merely starts with
     * one, which is how the user often starts talking ("Okay, so I'm a software engineer.", "Yes, I want to…"
     * in the Live transcripts of 25–26 Nov 2026), not a question, and never a no or a change.
     */
    fun isClearYes(heard: String): Boolean {
        if (heard.trim().endsWith("?")) return false
        val t = normalize(heard)
        if (t.isEmpty() || notYes.containsMatchIn(t) || banglaNo.containsMatchIn(t)) return false
        val words = t.split(' ').map { it.trim('\'') }.filter { it.isNotEmpty() }
        if (words.any { it !in yesWords && it !in aroundYes }) return false
        return words.any { it in yesWords } || yesPairs.any { it in t }
    }

    private fun normalize(heard: String) =
        heard.lowercase().replace('’', '\'').replace(Regex("[^\\p{L}\\p{M}' ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** Words that say yes on their own. */
    private val yesWords = setOf(
        "yes", "yeah", "yep", "yup", "yah", "ya", "yea", "sure", "ok", "okay", "okey", "alright", "correct", "right",
        "fine", "absolutely", "definitely", "send", "haan", "han", "ha", "haa", "hae", "hya", "ji", "jee",
        "thikache", "pathao", "pathiye", "pathay", "হ্যাঁ", "হ্যা", "হাঁ", "হা", "জি", "পাঠাও", "পাঠিয়ে", "পাঠান", "ওকে",
    )

    /** Two words that say yes together. */
    private val yesPairs = listOf("go ahead", "do it", "of course", "all right", "thik ache", "ঠিক আছে")

    /** Small words a clear yes may have around it: "send it please", "that's fine", "sure, thanks Nova", "haan bhai". */
    private val aroundYes = setOf(
        "it", "that", "that's", "thats", "it's", "its", "this", "the", "message", "msg", "text", "reply", "location",
        "my", "him", "her", "them", "now", "then", "just", "totally", "please", "pls", "thanks", "thank", "you", "nova",
        "and", "go", "ahead", "do", "of", "course", "all", "good", "great", "perfect", "cool", "thik", "ache", "dao",
        "den", "dio", "bhai", "vai", "ঠিক", "আছে", "দাও", "দিন", "ভাই",
    )
}
