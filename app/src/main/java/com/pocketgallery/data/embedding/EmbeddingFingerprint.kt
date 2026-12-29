package com.pocketgallery.data.embedding

import java.security.MessageDigest

/**
 * Stable identity of the whole embedding recipe: the bundled model files, the
 * input contract, the storage codec and the preprocessing revision.
 *
 * [OnnxEmbeddingEngine.MODEL_VERSION] is a hand-written label; forgetting to
 * bump it after a preprocessing change leaves rows that still look valid but
 * rank badly — exactly what happened with the double-normalized input and the
 * float16 codec. This fingerprint is derived from facts instead, so replacing a
 * model file or changing the recipe invalidates the index automatically.
 */
object EmbeddingFingerprint {

    /** Side length of the square bundled model input (pixels). */
    const val INPUT_SIZE = 136

    /** Output dimension of MobileCLIP-S0. */
    const val DIM = 512

    /** Bump when preprocessing changes (channel order, scaling, crop, mean/std). */
    const val RECIPE_VERSION = 1

    /** Bump when the on-disk vector encoding changes. */
    const val CODEC_VERSION = 2

    /**
     * 16 hex chars derived from the model asset sizes plus the explicit
     * contract versions. Asset sizes are a cheap, reliable proxy for "this is a
     * different model file" and avoid hashing the model on every start.
     */
    fun compute(
        visionModelBytes: Long,
        textModelBytes: Long,
        tokenizerBytes: Long,
        /** Non-blank for imported models so same-size replacements still invalidate. */
        variant: String = "",
        /** Input side length; imported bundles may keep a different size. */
        inputSize: Int = INPUT_SIZE,
    ): String {
        val material = buildString {
            append("vision=").append(visionModelBytes)
            append(";text=").append(textModelBytes)
            append(";tokenizer=").append(tokenizerBytes)
            append(";input=").append(inputSize)
            append(";dim=").append(DIM)
            append(";recipe=").append(RECIPE_VERSION)
            append(";codec=").append(CODEC_VERSION)
            if (variant.isNotBlank()) append(";variant=").append(variant)
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { byte -> "%02x".format(byte) }
    }

    /** Persisted label for the index: model version plus fingerprint. */
    fun indexLabel(modelVersion: String, fingerprint: String): String =
        if (fingerprint.isBlank()) modelVersion else "$modelVersion+$fingerprint"

    /**
     * True when an index built under [stored] must be rebuilt for [current].
     * A missing stored value means "first start after this shipped": adopt the
     * current recipe without discarding a healthy index.
     */
    fun invalidatesIndex(stored: String?, current: String): Boolean =
        stored != null && current.isNotBlank() && stored != current
}
