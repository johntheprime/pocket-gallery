package com.pocketgallery.data.embedding

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader

/**
 * Minimal CLIP BPE tokenizer for MobileCLIP text encoder.
 *
 * Loads `bpe_vocab.json` and `bpe_merges.txt` from assets. Produces token ids
 * padded/truncated to [contextLength] (77), with SOT/EOT tokens.
 *
 * This is a compact implementation intended for short search queries.
 */
class ClipTokenizer(
    private val vocab: Map<String, Int>,
    private val merges: List<Pair<String, String>>,
    private val contextLength: Int = 77,
) {
    private val bpeRanks: Map<Pair<String, String>, Int> =
        merges.mapIndexed { index, pair -> pair to index }.toMap()
    private val byteEncoder: Map<Int, Char> = bytesToUnicode()
    private val byteDecoder: Map<Char, Int> = byteEncoder.entries.associate { (k, v) -> v to k }
    private val cache = HashMap<String, String>()

    private val sot: Int = vocab["<|startoftext|>"] ?: 49406
    private val eot: Int = vocab["<|endoftext|>"] ?: 49407

    fun encode(text: String): IntArray {
        val tokens = ArrayList<Int>(contextLength)
        tokens.add(sot)
        val cleaned = basicClean(text.lowercase())
        for (token in cleaned.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            // Map UTF-8 bytes through CLIP byte encoder before BPE.
            val encoded = token.toByteArray(Charsets.UTF_8).map { b ->
                byteEncoder[b.toInt() and 0xFF] ?: '?'
            }.joinToString("")
            val bpeTokens = bpe(encoded)
            for (bpeToken in bpeTokens.split(" ")) {
                val id = vocab[bpeToken] ?: continue
                if (tokens.size < contextLength - 1) tokens.add(id)
            }
        }
        tokens.add(eot)
        val out = IntArray(contextLength)
        for (i in 0 until minOf(tokens.size, contextLength)) out[i] = tokens[i]
        // Remaining positions stay 0 (padding), which matches CLIP.
        return out
    }

    private fun basicClean(text: String): String {
        // Keep letters/numbers/basic punctuation/spaces; collapse whitespace.
        val sb = StringBuilder(text.length)
        for (c in text) {
            val keep = c.isLetterOrDigit() || c.isWhitespace() || c in ".,!?'-_/:%()[]"
            sb.append(if (keep) c else ' ')
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun bpe(token: String): String {
        cache[token]?.let { return it }
        val word = token.map { it.toString() }.toMutableList()
        if (word.isEmpty()) return ""
        word[word.lastIndex] = word.last() + "</w>"
        var pairs = getPairs(word)
        while (pairs.isNotEmpty()) {
            val bigram = pairs.minByOrNull { bpeRanks[it] ?: Int.MAX_VALUE } ?: break
            if (!bpeRanks.containsKey(bigram)) break
            val (first, second) = bigram
            val newWord = ArrayList<String>(word.size)
            var i = 0
            while (i < word.size) {
                var j = i
                while (j < word.size && word[j] != first) j++
                if (j >= word.size) {
                    newWord.addAll(word.subList(i, word.size))
                    break
                }
                if (j > i) newWord.addAll(word.subList(i, j))
                if (j < word.size - 1 && word[j] == first && word[j + 1] == second) {
                    newWord.add(first + second)
                    i = j + 2
                } else {
                    newWord.add(word[j])
                    i = j + 1
                }
            }
            word.clear()
            word.addAll(newWord)
            if (word.size == 1) break
            pairs = getPairs(word)
        }
        val result = word.joinToString(" ")
        cache[token] = result
        return result
    }

    private fun getPairs(word: List<String>): Set<Pair<String, String>> {
        val pairs = LinkedHashSet<Pair<String, String>>()
        for (i in 0 until word.size - 1) {
            pairs.add(word[i] to word[i + 1])
        }
        return pairs
    }

    companion object {
        fun fromAssets(
            context: Context,
            vocabAsset: String = "models/bpe_vocab.json",
            mergesAsset: String = "models/bpe_merges.txt",
            tokenizerJsonAsset: String = "models/tokenizer.json",
        ): ClipTokenizer {
            // Prefer HuggingFace tokenizer.json (Xenova MobileCLIP export).
            return runCatching { fromTokenizerJson(context, tokenizerJsonAsset) }.getOrElse {
                fromVocabAndMerges(context, vocabAsset, mergesAsset)
            }
        }

        private fun fromTokenizerJson(context: Context, asset: String): ClipTokenizer {
            val json = context.assets.open(asset).bufferedReader().use(BufferedReader::readText)
            val root = JSONObject(json)
            val model = root.getJSONObject("model")
            val vocabObj = model.getJSONObject("vocab")
            val vocab = HashMap<String, Int>(vocabObj.length())
            val keys = vocabObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                vocab[key] = vocabObj.getInt(key)
            }
            val mergesArr = model.getJSONArray("merges")
            val merges = ArrayList<Pair<String, String>>(mergesArr.length())
            for (i in 0 until mergesArr.length()) {
                val line = mergesArr.getString(i).trim()
                val parts = line.split(" ")
                if (parts.size == 2) merges.add(parts[0] to parts[1])
            }
            return ClipTokenizer(vocab, merges)
        }

        private fun fromVocabAndMerges(context: Context, vocabAsset: String, mergesAsset: String): ClipTokenizer {
            val vocabJson = context.assets.open(vocabAsset).bufferedReader().use(BufferedReader::readText)
            val obj = JSONObject(vocabJson)
            val vocab = HashMap<String, Int>(obj.length())
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                vocab[key] = obj.getInt(key)
            }
            val merges = ArrayList<Pair<String, String>>()
            context.assets.open(mergesAsset).bufferedReader().useLines { lines ->
                lines.forEachIndexed { index, line ->
                    if (index == 0 && line.startsWith("#")) return@forEachIndexed
                    val parts = line.trim().split(" ")
                    if (parts.size == 2) merges.add(parts[0] to parts[1])
                }
            }
            return ClipTokenizer(vocab, merges)
        }

        private fun bytesToUnicode(): Map<Int, Char> {
            val bs = ArrayList<Int>()
            for (b in '!'.code..'~'.code) bs.add(b)
            for (b in '¡'.code..'¬'.code) bs.add(b)
            for (b in '®'.code..'ÿ'.code) bs.add(b)
            val cs = ArrayList(bs)
            var n = 0
            for (b in 0..255) {
                if (b !in bs) {
                    bs.add(b)
                    cs.add(256 + n)
                    n++
                }
            }
            return bs.indices.associate { i -> bs[i] to cs[i].toChar() }
        }
    }
}
