package com.pocketgallery.data.embedding

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.util.concurrent.ConcurrentHashMap

/**
 * CLIP byte-level BPE tokenizer compatible with Xenova/mobileclip_s0 tokenizer.json.
 *
 * Implements: NFC-ish lowercase + whitespace collapse normalizer, GPT-2 regex
 * pre-tokenizer, byte-level encoding, BPE merges, and CLIP start/end tokens.
 */
class ClipTokenizer internal constructor(
    private val vocab: Map<String, Int>,
    private val bpeRanks: Map<Pair<String, String>, Int>,
) {
    private val bosId: Int = vocab["<|startoftext|>"] ?: 49406
    private val eosId: Int = vocab["<|endoftext|>"] ?: 49407
    private val unkId: Int = vocab["<|endoftext|>"] ?: eosId
    private val byteEncoder: Map<Int, Char> = bytesToUnicode()
    private val cache = ConcurrentHashMap<String, List<String>>()

    fun encode(text: String, maxLength: Int = CONTEXT_LENGTH): LongArray {
        val tokens = ArrayList<Int>(maxLength)
        tokens.add(bosId)
        val normalized = normalize(text)
        for (piece in preTokenize(normalized)) {
            val encoded = byteEncode(piece)
            for (bpeToken in bpe(encoded)) {
                val id = vocab[bpeToken] ?: unkId
                if (tokens.size >= maxLength - 1) break
                tokens.add(id)
            }
            if (tokens.size >= maxLength - 1) break
        }
        tokens.add(eosId)
        val out = LongArray(maxLength)
        for (i in 0 until minOf(tokens.size, maxLength)) out[i] = tokens[i].toLong()
        return out
    }

    private fun normalize(text: String): String {
        // tokenizer.json: NFC, collapse whitespace, lowercase
        val nfc = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
        return WS_RE.replace(nfc.lowercase(), " ").trim()
    }

    private fun preTokenize(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        val m = PATTERN.matcher(text)
        while (m.find()) out.add(m.group())
        return out
    }

    private fun byteEncode(token: String): String {
        val sb = StringBuilder(token.length)
        for (b in token.toByteArray(Charsets.UTF_8)) {
            val key = b.toInt() and 0xFF
            sb.append(byteEncoder[key] ?: '?')
        }
        return sb.toString()
    }

    private fun bpe(token: String): List<String> {
        cache[token]?.let { return it }
        if (token.isEmpty()) return emptyList()
        var word = token.map { it.toString() }.toMutableList()
        if (word.isEmpty()) return emptyList()
        var pairs = getPairs(word)
        while (pairs.isNotEmpty()) {
            var best: Pair<String, String>? = null
            var bestRank = Int.MAX_VALUE
            for (pair in pairs) {
                val rank = bpeRanks[pair] ?: Int.MAX_VALUE
                if (rank < bestRank) {
                    bestRank = rank
                    best = pair
                }
            }
            val bigram = best ?: break
            if (!bpeRanks.containsKey(bigram)) break
            val (first, second) = bigram
            val newWord = ArrayList<String>(word.size)
            var i = 0
            while (i < word.size) {
                var j = i
                while (j < word.size && word[j] != first) j++
                if (j > i) newWord.addAll(word.subList(i, j))
                if (j < word.size && j < word.size - 1 && word[j] == first && word[j + 1] == second) {
                    newWord.add(first + second)
                    i = j + 2
                } else if (j < word.size) {
                    newWord.add(word[j])
                    i = j + 1
                } else {
                    i = j
                }
            }
            word = newWord
            if (word.size == 1) break
            pairs = getPairs(word)
        }
        val result = word.toList()
        cache[token] = result
        return result
    }

    private fun getPairs(word: List<String>): Set<Pair<String, String>> {
        if (word.size < 2) return emptySet()
        val pairs = LinkedHashSet<Pair<String, String>>(word.size - 1)
        for (i in 0 until word.size - 1) {
            pairs.add(word[i] to word[i + 1])
        }
        return pairs
    }

    companion object {
        const val CONTEXT_LENGTH = 77
        private val WS_RE = Regex("\\s+")
        // CLIP/GPT-2 pre-tokenizer regex (Java version).
        private val PATTERN = java.util.regex.Pattern.compile(
            "'s|'t|'re|'ve|'m|'ll|'d|[\\p{L}]+|[\\p{N}]|[^\\s\\p{L}\\p{N}]+",
            java.util.regex.Pattern.CASE_INSENSITIVE
        )

        fun fromAssets(
            context: Context,
            vocabAsset: String = "models/bpe_vocab.json",
            mergesAsset: String = "models/bpe_merges.txt",
            tokenizerJsonAsset: String = "models/tokenizer.json",
        ): ClipTokenizer {
            return runCatching { fromTokenizerJson(context, tokenizerJsonAsset) }.getOrElse {
                fromVocabAndMerges(context, vocabAsset, mergesAsset)
            }
        }

        /** Parse a HuggingFace `tokenizer.json` (the contract bundled with CLIP). */
        fun fromJson(json: String): ClipTokenizer {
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
            val ranks = HashMap<Pair<String, String>, Int>(mergesArr.length())
            for (i in 0 until mergesArr.length()) {
                val line = mergesArr.getString(i)
                val parts = line.split(" ")
                if (parts.size == 2) ranks[parts[0] to parts[1]] = i
            }
            return ClipTokenizer(vocab, ranks)
        }

        private fun fromTokenizerJson(context: Context, asset: String): ClipTokenizer {
            val json = context.assets.open(asset).bufferedReader().use(BufferedReader::readText)
            return fromJson(json)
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
            val ranks = HashMap<Pair<String, String>, Int>()
            var rank = 0
            context.assets.open(mergesAsset).bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (line.startsWith("#")) return@forEach
                    val parts = line.trim().split(" ")
                    if (parts.size == 2) {
                        ranks[parts[0] to parts[1]] = rank++
                    }
                }
            }
            return ClipTokenizer(vocab, ranks)
        }

        /**
         * GPT-2 byte-to-unicode mapping. Maps each byte (0-255) to a printable
         * unicode char so BPE can operate on unicode strings.
         */
        private fun bytesToUnicode(): Map<Int, Char> {
            val bs = ArrayList<Int>()
            for (c in '!'.code..'~'.code) bs.add(c)
            for (c in '¡'.code..'¬'.code) bs.add(c)
            for (c in '®'.code..'ÿ'.code) bs.add(c)
            val cs = ArrayList(bs)
            var n = 0
            for (b in 0..255) {
                if (b !in bs) {
                    bs.add(b)
                    cs.add(256 + n)
                    n++
                }
            }
            val out = HashMap<Int, Char>(256)
            for (i in bs.indices) {
                out[bs[i]] = cs[i].toChar()
            }
            return out
        }
    }
}
