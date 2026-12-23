package com.parakey.keyboard.text

import android.content.Context
import com.parakey.keyboard.R

/** Offline English completion, contextual ranking and conservative spelling correction. */
object SuggestionEngine {

    private const val MAX_RANK_FOR_CORRECTION = 6_000
    private const val MAX_RANK_FOR_TWO_EDIT = 1_500
    private const val MAX_SUGGESTIONS = 3

    private val fallbackWords = listOf(
        "the", "be", "to", "of", "and", "a", "in", "that", "have", "it",
        "for", "not", "on", "with", "he", "as", "you", "do", "at", "this",
        "but", "his", "by", "from", "they", "we", "say", "her", "she", "or",
        "an", "will", "my", "one", "all", "would", "there", "their", "what",
        "so", "up", "out", "if", "about", "who", "get", "which", "go", "me",
        "when", "make", "can", "like", "time", "no", "just", "him", "know",
        "take", "people", "into", "year", "your", "good", "some", "could",
        "them", "see", "other", "than", "then", "now", "look", "only", "come",
        "its", "think", "also", "back", "after", "use", "two", "how", "our",
        "work", "first", "well", "way", "even", "new", "want", "because",
        "any", "these", "give", "day", "most", "us", "hello", "help", "thanks",
        "please", "message", "keyboard", "phone", "name", "test", "voice",
        "going", "want", "need", "today", "tomorrow",
    )

    // Common technical terms, product names and names that are not in the
    // AOSP list but should never be "corrected" into an unrelated word.
    private val protectedWords = setOf(
        "params", "nginx", "retries", "grafana", "biryani", "parakey",
        "priya", "jordan", "srihari", "kotlin", "gradle", "android",
        "github", "docker", "kubernetes", "postgres", "sqlite", "json",
        "api", "url", "uuid", "http", "https",
    )

    private val slang = setOf("lol", "bruh", "ngl", "rn", "gonna", "wanna", "lmao", "fr", "nah",
        "yep", "yeah", "omg", "ik", "irl", "dm", "gg", "kinda", "nvm", "fyi", "bro", "tho", "yup")
    private val shortcuts = setOf("pls", "plz", "btw", "idk", "omw", "lmk", "imo", "tbh", "brb", "gtg", "smh")
    private val typoMap = mapOf(
        "teh" to "the", "hte" to "the", "recieve" to "receive",
        "recieved" to "received", "definately" to "definitely",
        "adress" to "address", "seperate" to "separate", "occured" to "occurred",
        "untill" to "until", "wierd" to "weird", "freind" to "friend",
        "beleive" to "believe", "grammer" to "grammar", "tomorow" to "tomorrow",
        "becuase" to "because", "thier" to "their", "alot" to "a lot",
        "cant" to "can't", "dont" to "don't", "youre" to "you're",
        "theyre" to "they're", "wont" to "won't", "didnt" to "didn't",
        "doesnt" to "doesn't", "isnt" to "isn't", "wasnt" to "wasn't",
        "couldnt" to "couldn't", "shouldnt" to "shouldn't", "wouldnt" to "wouldn't",
        "mightve" to "might've", "couldve" to "could've", "shouldve" to "should've",
        "wouldve" to "would've", "mustve" to "must've", "mightnt" to "mightn't",
        "youve" to "you've", "weve" to "we've", "theyve" to "they've",
        "ive" to "I've", "im" to "I'm", "youll" to "you'll",
        "theyll" to "they'll", "youd" to "you'd", "thats" to "that's",
        "whats" to "what's", "hows" to "how's", "wheres" to "where's",
        "heres" to "here's", "theres" to "there's", "arent" to "aren't",
        "werent" to "weren't", "hasnt" to "hasn't", "havent" to "haven't",
        "hadnt" to "hadn't", "mustnt" to "mustn't", "neednt" to "needn't",
        "liek" to "like", "adn" to "and", "taht" to "that", "jsut" to "just",
        "becasue" to "because", "whta" to "what", "yuo" to "you",
        "neccessary" to "necessary", "accomodate" to "accommodate",
        "embarass" to "embarrass", "occassion" to "occasion",
        "tommorow" to "tomorrow", "wich" to "which", "becouse" to "because",
        "thnak" to "thank", "pls" to "please", "plz" to "please",
        "yall" to "y'all", "aint" to "ain't",
        "btw" to "by the way", "idk" to "I don't know", "omw" to "on my way",
        "lmk" to "let me know", "imo" to "in my opinion", "tbh" to "to be honest",
        "brb" to "be right back", "gtg" to "got to go", "smh" to "shaking my head",
    )

    private val bigrams = mapOf(
        "i" to listOf("am", "think", "will", "have", "was"),
        "you" to listOf("can", "are", "have", "will", "should"),
        "we" to listOf("will", "can", "are", "have", "should"),
        "they" to listOf("are", "will", "have", "can", "were"),
        "thank" to listOf("you"),
        "thanks" to listOf("for", "again"),
        "how" to listOf("are", "is", "do"),
        "what" to listOf("is", "are", "do"),
        "where" to listOf("are", "is"),
        "talk" to listOf("to", "soon"),
        "on" to listOf("the", "my", "a"),
        "at" to listOf("the", "home", "work"),
        "in" to listOf("the", "a", "my"),
        "to" to listOf("the", "be", "do", "see"),
        "for" to listOf("the", "you", "me"),
        "and" to listOf("the", "then", "i"),
        "please" to listOf("let", "send", "call"),
        "can" to listOf("you", "i", "we"),
        "do" to listOf("you", "not", "it"),
        "this" to listOf("is", "was", "will"),
        "that" to listOf("is", "was", "will"),
        "it" to listOf("is", "was", "will"),
        "my" to listOf("name", "phone", "friend"),
        "your" to listOf("name", "phone", "message"),
        "hello" to listOf("there", "again", "everyone"),
        "hi" to listOf("there", "how", "everyone"),
        "hey" to listOf("there", "how", "you"),
        "sorry" to listOf("about", "for", "I"),
        "happy" to listOf("birthday", "new", "to"),
        "merry" to listOf("christmas"),
        "good" to listOf("morning", "night", "afternoon", "evening", "luck", "job"),
        "have" to listOf("a", "you", "to", "been"),
        "let" to listOf("me", "us", "them"),
        "make" to listOf("sure", "it", "a"),
        "need" to listOf("to", "a", "help"),
        "want" to listOf("to", "a", "some"),
        "going" to listOf("to", "out", "home"),
        "just" to listOf("got", "wanted", "need"),
        "not" to listOf("sure", "now", "yet"),
        "will" to listOf("be", "do", "call"),
        "be" to listOf("there", "back", "able"),
        "call" to listOf("me", "you", "back"),
        "text" to listOf("me", "you", "back"),
        "send" to listOf("me", "it", "the"),
        "love" to listOf("you", "it", "this"),
        "miss" to listOf("you", "it"),
        "see" to listOf("you", "it"),
        "meet" to listOf("you", "at", "up"),
        "on" to listOf("the", "my", "a", "your"),
        "at" to listOf("the", "home", "work", "least"),
        "in" to listOf("the", "a", "my"),
        "with" to listOf("you", "me", "the"),
        "about" to listOf("it", "the", "you"),
        "from" to listOf("the", "my", "you"),
        "up" to listOf("to", "the", "with"),
        "out" to listOf("of", "with", "for"),
        "no" to listOf("problem", "way", "thanks"),
        "okay" to listOf("thanks", "sure", "then"),
        "sure" to listOf("thing", "thanks", "I"),
    )

    /** Everything loaded from resources. Published in one step, so a reader never sees half of it. */
    private class Lexicon(
        val words: List<String>,
        val rank: Map<String, Int> = emptyMap(),
        val phrases: Map<String, List<String>> = emptyMap(),
        val index: WordIndex? = null,
        val neural: NextWordModel? = null,
    ) {
        val byInitial = words.groupBy { it.first() }
        val byPair = words.filter { it.length > 1 }.groupBy { pair(it[0], it[1]) }
        val byEndpoints = words.groupBy { pair(it.first(), it.last()) }
    }

    private fun pair(a: Char, b: Char) = (a.code shl 16) or b.code

    @Volatile
    private var lexicon = Lexicon(fallbackWords)
    private val phrases get() = lexicon.phrases

    fun glideWords(first: Char, last: Char) = lexicon.byEndpoints[pair(first, last)].orEmpty()

    // In ambiguous contexts, offer a chip and let the writer choose.
    private val alternatives = mapOf(
        "meat" to "meet", "meet" to "meat", "their" to "there", "there" to "their",
        "your" to "you're", "you're" to "your", "hear" to "here", "here" to "hear",
        "its" to "it's", "it's" to "its", "too" to "to", "to" to "too",
        "right" to "write", "write" to "right", "no" to "know", "know" to "no",
        "then" to "than", "than" to "then", "weather" to "whether", "whether" to "weather",
    )
    private val conversational = mapOf(
        "i'll be" to listOf("there", "back", "home"),
        "see you" to listOf("soon", "tomorrow", "there"),
        "on my" to listOf("way", "phone", "own"),
        "going to" to listOf("the", "be", "get"),
        "at the" to listOf("end", "office", "moment"),
        "let me" to listOf("know", "check", "see"),
        "will" to listOf("be", "have", "meet", "call"),
        "i'll" to listOf("be", "meet", "call"),
        "we can" to listOf("meet", "go", "talk"),
        "talk to" to listOf("you", "me", "them"),
        "have a" to listOf("good", "great", "nice"),
        "in the" to listOf("morning", "afternoon", "evening"),
    )
    internal fun neuralPredictions(context: String) = lexicon.neural?.predict(context).orEmpty()

    /** Up to four plain words leading to the one being typed. Runs on every key, so it scans by hand. */
    fun context(before: String): String {
        val text = before.dropLast(currentWord(before).length).lowercase()
        fun plain(i: Int) = text[i] in 'a'..'z' || text[i] == '\''
        var i = text.length
        while (i > 0 && text[i - 1] == ' ') i--
        val words = ArrayList<String>(4)
        while (words.size < 4) {
            val end = i
            while (i > 0 && plain(i - 1)) i--
            if (i == end) break
            words.add(text.substring(i, end))
            val gap = i
            while (i > 0 && text[i - 1] == ' ') i--
            if (i == gap) break
        }
        return if (words.size == 1) words[0] else words.asReversed().joinToString(" ")
    }

    internal fun ranked(context: String, prediction: List<String>? = null): List<String> {
        val key = context.lowercase()
        val last = key.substringAfterLast(' ')
        val pair = key.split(' ').takeLast(2).joinToString(" ")
        val specific = if (last == pair) emptyList() else phrases[pair].orEmpty()
        val common = bigrams[last].orEmpty() + phrases[last].orEmpty()
        val model = prediction ?: neuralPredictions(key)
        val lead = conversational[pair].orEmpty() + specific.take(1) + conversational[last].orEmpty()
        val priority = if (last == pair) common.take(2) else model.take(2)
        return (lead + priority + specific + model + common).distinct()
    }

    val isReady: Boolean get() = lexicon.words !== fallbackWords

    /** Read the dictionary away from the caller's thread. [done] runs there once it can be used. */
    fun preload(context: Context, done: () -> Unit = {}) {
        val app = context.applicationContext
        Thread({ initialize(app); done() }, "parakey-dictionary").start()
    }

    /** Returns once the dictionary is usable, joining a load that is already running. */
    fun initialize(context: Context) {
        if (!isReady) load(context)
    }

    @Synchronized
    private fun load(context: Context) {
        if (isReady) return
        val words = LinkedHashSet<String>(64_000)
        try {
            context.resources.openRawResource(R.raw.words).bufferedReader().useLines { lines ->
                for (line in lines) {
                    val word = line.trim().lowercase()
                    if (word.length in 2..32 && word.all { it.isLetter() || it == '\'' }) words.add(word)
                }
            }
        } catch (_: Throwable) {
        }
        words.addAll(fallbackWords)
        val phrases = HashMap<String, List<String>>(16_000)
        context.resources.openRawResource(R.raw.phrases).bufferedReader().useLines { lines ->
            for (line in lines) phrases[line.substringBefore('\t')] = line.substringAfter('\t').split(' ')
        }
        val neural = context.resources.openRawResource(R.raw.nextword).buffered().use {
            NextWordModel(java.io.DataInputStream(it))
        }
        val unique = words.toList()
        val rank = HashMap<String, Int>(unique.size * 2)
        unique.forEachIndexed { index, word -> rank[word] = index }
        lexicon = Lexicon(unique, rank, phrases, WordIndex(unique.take(MAX_RANK_FOR_CORRECTION + 1)), neural)
    }

    fun frequencyRank(word: String) = lexicon.let { it.rank[word] ?: it.words.size }

    fun dictionarySize(): Int = lexicon.words.size

    fun suggestions(
        prefix: String,
        previousWord: String = "",
        personalWords: Collection<String> = emptyList(),
        preferred: List<String> = emptyList(),
        ranking: List<String>? = null,
    ): List<String> {
        if (prefix.isBlank()) return (preferred + nextWords(previousWord, personalWords, ranking)).distinct().take(MAX_SUGGESTIONS)
        val lower = prefix.lowercase()
        val results = ArrayList<String>(MAX_SUGGESTIONS + 2)
        val likely = (preferred + (ranking ?: ranked(previousWord))).distinct()
        val last = previousWord.substringAfterLast(' ')
        if (personalWords.none { it.equals(lower, true) }) {
            val grammar = when {
                lower == "their" && previousWord.isEmpty() -> "they're"
                last in setOf("you", "we", "i", "they", "he", "she") &&
                    previousWord.substringBeforeLast(' ', "").substringAfterLast(' ') in
                        setOf("will", "could", "can", "would", "should", "did") ->
                    mapOf("sent" to "send", "went" to "go", "saw" to "see", "did" to "do",
                        "took" to "take", "made" to "make", "gave" to "give")[lower]
                else -> null
            }
            if (grammar != null) results.add(matchCase(prefix, grammar))
        }
        val alternate = alternatives[lower]
        if (alternate != null && alternate in likely && lower !in likely &&
            personalWords.none { it.equals(lower, true) }) results.add(matchCase(prefix, alternate))
        val correction = correct(prefix, personalWords, context = previousWord, ranking = likely)
        if (correction != null && !correction.equals(prefix, ignoreCase = true)) {
            results.add(matchCase(prefix, correction))
        }
        val personal = personalWords
            .asSequence()
            .filter { it.lowercase().startsWith(lower) && it.lowercase() != lower }
            .map { matchCase(prefix, it) }
            .take(MAX_SUGGESTIONS)
            .toList()
        results.addAll(personal)
        for (word in likely) {
            if (word.length > lower.length && word.startsWith(lower, true)) results.add(matchCase(prefix, word))
        }
        var added = 0
        val sameStart = if (lower.length > 1) lexicon.byPair[pair(lower[0], lower[1])] else lexicon.byInitial[lower[0]]
        for (word in sameStart.orEmpty()) {
            if (added >= MAX_SUGGESTIONS + 2) break
            if (word.startsWith(lower) && word != lower) {
                val display = matchCase(prefix, word)
                if (!results.contains(display)) {
                    results.add(display)
                    added++
                }
            }
        }
        return results.distinct().take(MAX_SUGGESTIONS)
    }

    fun nextWords(previousWord: String, personalWords: Collection<String> = emptyList(), ranking: List<String>? = null): List<String> {
        if (previousWord.isBlank()) return listOf("the", "I", "you")
        val next = ranking ?: ranked(previousWord)
        return next.map { if (it == "i") "I" else it }.take(MAX_SUGGESTIONS)
    }

    fun correct(
        word: String,
        personalWords: Collection<String> = emptyList(),
        allowTwoEdit: Boolean = false,
        context: String = "",
        level: Int = 1,
        expandShortcuts: Boolean = true,
        ranking: List<String>? = null,
    ): String? {
        if (personalWords.any { it.equals(word, true) }) return null
        if (word.equals("i", ignoreCase = true) && word == "i") return "I"
        if (word.length < 2 || word.any { it.code > 127 }) return null
        if (word.any { it.isDigit() || it == '@' || it == '/' || it == ':' || it == '_' }) return null
        val lower = word.lowercase()
        // Names, acronyms and identifiers must never be rewritten, even if they
        // collide with an expansion entry.
        if (word.drop(1).any { it.isUpperCase() }) return null
        if (lower in protectedWords || lower in slang || (!expandShortcuts && lower in shortcuts)) return null
        // Common misspellings and contractions are checked before the known set.
        typoMap[lower]?.let { return matchCase(word, it) }
        val lexicon = lexicon
        if (lower in lexicon.rank || level == 0) return null
        // Never rewrite an apostrophe word; it is almost always a contraction.
        if (word.contains("'")) return null
        if (lower.length < 3) return null
        if (lower.length >= 8 || word.first().isLowerCase()) {
            repairBoundary(lower, level)?.let { return matchCase(word, it) }
        }
        if (word.first().isLowerCase()) {
            if (lower.length >= 5) {
                for (i in 1..lower.lastIndex) {
                    if (lower[i] != lower[i - 1]) continue
                    val shorter = lower.removeRange(i, i + 1)
                    if (frequencyRank(shorter) < 9000) return shorter
                }
            }
        }
        // Let context settle close candidates, but never rewrite a valid word.
        if (context.isNotBlank()) {
            (ranking ?: ranked(context)).take(if (level == 2) 12 else 4).firstOrNull {
                it.length >= 3 && (it.first() == lower.first() || lower.length >= 5) && oneEditAway(lower, it)
            }?.let { return matchCase(word, it) }
        }
        val first = lower.first()
        for (candidate in lexicon.index?.candidates(lower) ?: lexicon.byInitial[first].orEmpty()) {
            if (candidate.first() != first && lower.length < 6) continue
            if ((lexicon.rank[candidate] ?: Int.MAX_VALUE) > MAX_RANK_FOR_CORRECTION) break
            if (kotlin.math.abs(candidate.length - lower.length) > 1) continue
            if (oneEditAway(lower, candidate)) return matchCase(word, candidate)
        }
        // The two-edit pass is deliberately limited to the space/punctuation
        // commit path. Running it for every typed prefix would scan the whole
        // 43k dictionary on the UI thread for no visible benefit.
        if (!allowTwoEdit || lower.length < (if (level == 2) 5 else 6)) return null
        // Never rewrite a capitalised token as a two-edit guess: names and
        // products are the usual victims (Priya -> Prior, Nginx -> Nine).
        if (word.firstOrNull()?.isUpperCase() == true) return null
        for (candidate in lexicon.byInitial[first].orEmpty()) {
            if (kotlin.math.abs(candidate.length - lower.length) > 1) continue
            val candidateRank = lexicon.rank[candidate] ?: Int.MAX_VALUE
            if (candidateRank > MAX_RANK_FOR_TWO_EDIT) break
            if (!twoEditsAway(lower, candidate)) continue
            // Require a close length and a matching first letter, already true;
            // additionally prefer candidates that share the final letter so a
            // plural does not collapse into an unrelated word (params -> parts).
            if (candidate.last() != lower.last()) continue
            return matchCase(word, candidate)
        }
        return null
    }

    data class Revision(val original: String, val replacement: String)

    /** Optional chip only. A valid word on its own never triggers a multiword rewrite. */
    fun revision(before: String, personal: Collection<String>): Revision? {
        val tokens = before.takeLastWhile { it.isLetter() || it == '\'' || it == ' ' }.split(' ').takeLast(3)
        if (tokens.size < 2 || tokens.last().length < 2) return null
        val second = tokens[tokens.lastIndex-1]
        val third = tokens.last()
        if (second.length < 2 || (second+third).any { it !in 'a'..'z' } ||
            second in personal || third in personal || second in slang || third in slang) return null
        val combined = second + third
        if (combined.length >= 6 && frequencyRank(combined) < 10000 &&
            (!isKnown(second) || !isKnown(third))) return Revision("$second $third", combined)
        if (tokens.size < 3 || isKnown(second) || second in protectedWords) return null
        val first = tokens.first()
        val anchor = if (first.equals("ill", true)) "i'll" else first.lowercase()
        val options = bigrams[anchor].orEmpty() + conversational[anchor].orEmpty() + phrases[anchor].orEmpty().take(4)
        for (middle in options) {
            if (!oneEditAway(second, middle)) continue
            val next = phrases["$anchor $middle"].orEmpty() + conversational["$anchor $middle"].orEmpty() +
                phrases[middle].orEmpty().take(4)
            val end = next.firstOrNull { it == third || (!isKnown(third) && oneEditAway(third, it)) } ?: continue
            return Revision(tokens.joinToString(" "), matchCase(first, "$anchor $middle $end"))
        }
        return null
    }

    private fun repairBoundary(word: String, level: Int): String? {
        if (word.length !in 5..28) return null
        // Only split longer runs where each transition is attested in the phrase table.
        if (word.length >= 8) {
            fun follow(at: Int, last: String, depth: Int): String? {
                if (at == word.length) return if (depth >= 3) "" else null
                if (depth >= 6) return null
                for (next in phrases[last].orEmpty().take(5)) {
                    if (!word.startsWith(next, at)) continue
                    val tail = follow(at + next.length, next, depth + 1) ?: continue
                    return " $next$tail"
                }
                return null
            }
            for (n in minOf(9, word.length - 2) downTo 2) {
                val first = word.take(n).let { if (it == "im") "i'm" else it }
                follow(n, first, 1)?.let { return first + it }
            }
        }
        for (i in 2..word.length - 4) {
            val a = word.take(i)
            for (b in bigrams[a].orEmpty()) {
                if (!word.startsWith(b, i)) continue
                val c = word.drop(i + b.length)
                if (c in phrases["$a $b"].orEmpty().take(3)) return "$a $b $c"
            }
        }
        for (i in 2..word.length - 2) {
            val a = word.take(i)
            val b = word.drop(i)
            if (b in bigrams[a].orEmpty() || b in conversational[a].orEmpty()) return "$a $b"
            if (frequencyRank(a) < 2500 && frequencyRank(b) < 2500 &&
                b in phrases[a].orEmpty().take(if (level == 2) 8 else 3)) return "$a $b"
        }
        return null
    }

    private fun twoEditsAway(a: String, b: String): Boolean {
        if (a == b) return false
        if (kotlin.math.abs(a.length - b.length) > 2) return false
        var prev2 = IntArray(b.length + 1)
        var previous = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val current = IntArray(b.length + 1)
            current[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                current[j + 1] = minOf(
                    previous[j + 1] + 1,
                    current[j] + 1,
                    previous[j] + cost,
                )
                if (i > 0 && j > 0 && a[i] == b[j - 1] && a[i - 1] == b[j]) {
                    current[j + 1] = minOf(current[j + 1], prev2[j - 1] + 1)
                }
            }
            prev2 = previous
            previous = current
        }
        return previous[b.length] == 2
    }

    fun isKnown(word: String, personalWords: Collection<String> = emptyList()): Boolean {
        if (word.isBlank()) return true
        val lower = word.lowercase()
        return lower in lexicon.rank || personalWords.any { it.equals(word, ignoreCase = true) }
    }

    internal fun oneEditAwayForTest(a: String, b: String): Boolean = oneEditAway(a, b)

    internal fun twoEditsAwayForTest(a: String, b: String): Boolean = twoEditsAway(a, b)

    /** True for one substitution, insertion, deletion or adjacent transposition. */
    private fun oneEditAway(a: String, b: String): Boolean {
        if (a == b) return false
        if (a.length == b.length) {
            var i = 0
            while (i < a.length && a[i] == b[i]) i++
            if (i == a.length) return false
            // One substitution: everything after the mismatch must match.
            if (i + 1 >= a.length || a.regionMatches(i + 1, b, i + 1, a.length - i - 1)) return true
            // One adjacent transposition: swap the pair and compare the rest.
            return a[i] == b[i + 1] && a[i + 1] == b[i] &&
                a.regionMatches(i + 2, b, i + 2, a.length - i - 2)
        }
        val shorter = if (a.length < b.length) a else b
        val longer = if (a.length < b.length) b else a
        if (longer.length - shorter.length != 1) return false
        var i = 0
        while (i < shorter.length && shorter[i] == longer[i]) i++
        return shorter.substring(i) == longer.substring(i + 1)
    }

    private fun matchCase(original: String, replacement: String): String {
        if (original.firstOrNull()?.isUpperCase() == true) {
            return replacement.replaceFirstChar { it.uppercaseChar() }
        }
        return replacement
    }

    /** The letters and apostrophes touching the cursor. Runs on every key, so it scans by hand. */
    fun currentWord(textBeforeCursor: String): String {
        var i = textBeforeCursor.length
        while (i > 0) {
            val c = textBeforeCursor.codePointBefore(i)
            if (c != '\''.code && !Character.isLetter(c)) break
            i -= Character.charCount(c)
        }
        return textBeforeCursor.substring(i)
    }

    fun previousWord(textBeforeCursor: String): String =
        currentWord(textBeforeCursor.dropLast(currentWord(textBeforeCursor).length).trimEnd())
}
