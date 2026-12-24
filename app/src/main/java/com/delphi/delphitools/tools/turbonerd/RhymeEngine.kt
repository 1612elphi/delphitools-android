package com.delphi.delphitools.tools.turbonerd

import java.text.Collator

enum class RhymeMode(val label: String) {
    /** Every sound from the stressed vowel on. */
    Perfect("Perfect"),

    /** Only the vowels from the stressed vowel on. */
    Near("Near"),
}

data class RhymeGroup(val syllables: Int, val words: List<String>)

/** dt-ios RhymeEngine: rhymes from the Shavian dictionaries' ARPAbet; words rhyme when their keys match. */
object RhymeEngine {
    /** ARPAbet vowels carry a stress digit: 1 primary, 2 secondary, 0 none. */
    fun isVowel(phone: String) = phone.lastOrNull()?.isDigit() == true

    fun syllables(phones: List<String>) = phones.count(::isVowel)

    /** Where the rhyme starts: the last primary stress, else the last secondary, else the last vowel. */
    fun tailStart(phones: List<String>): Int? =
        "120".firstNotNullOfOrNull { stress -> phones.indexOfLast { it.endsWith(stress) }.takeIf { it >= 0 } }

    fun key(phones: List<String>, mode: RhymeMode): String {
        val sounds = phones.drop(tailStart(phones) ?: return "")
        return (if (mode == RhymeMode.Near) sounds.filter(::isVowel) else sounds)
            .joinToString(" ") { if (isVowel(it)) it.dropLast(1) else it }
    }

    fun index(lexicon: Map<String, List<String>>, mode: RhymeMode): Map<String, List<String>> {
        val index = HashMap<String, MutableList<String>>()
        for ((word, phones) in lexicon) {
            val key = key(phones, mode)
            if (key.isNotEmpty()) index.getOrPut(key) { ArrayList(4) } += word
        }
        return index
    }

    /** The dictionary form of what was typed; it has straight apostrophes. */
    fun normalise(text: String) = text.trim().lowercase().replace('\u2019', '\'')

    /** The first word of each group, then the second of each, and so on: rhymes of every length. */
    fun sample(groups: List<RhymeGroup>, count: Int): List<String> {
        val depths = 0 until (groups.maxOfOrNull { it.words.size } ?: 0)
        return depths.asSequence().flatMap { depth -> groups.asSequence().mapNotNull { it.words.getOrNull(depth) } }.take(count).toList()
    }
}

/** A dictionary with its rhyme index per mode. */
class RhymeTable(val lexicon: Map<String, List<String>>) {
    private val indexes = RhymeMode.entries.associateWith { lazy { RhymeEngine.index(lexicon, it) } }

    /** Rhymes of [word] grouped by syllable count, [common] words first in each group; null when the word is not in the dictionary. */
    fun rhymes(word: String, mode: RhymeMode, common: Set<String>): List<RhymeGroup>? {
        val phones = lexicon[word] ?: return null
        val order = compareBy<String> { it !in common }.thenBy(Collator.getInstance()) { it }
        return indexes.getValue(mode).value[RhymeEngine.key(phones, mode)].orEmpty()
            .filter { it != word }
            .groupBy { RhymeEngine.syllables(lexicon.getValue(it)) }
            .toSortedMap()
            .map { (count, words) -> RhymeGroup(count, words.sortedWith(order)) }
    }
}
