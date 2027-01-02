package shared.meaning

/** Turns a text into numbers, so that texts that mean the same get nearly the same ones. Open it only for as long as it is used: it takes over 100 MB. */
interface TextModel : AutoCloseable {
    /** [text] as [MEANING_SIZE] numbers of length 1 together ([closeness] compares two). Only its first 250 or so word pieces count. */
    suspend fun read(text: String): FloatArray
}

/** Where a [TextModel] comes from. */
interface TextModelSource {
    /** Names the model: numbers of another one can't be compared with its own. */
    val id: String

    suspend fun open(): TextModel
}

/** How many numbers a text becomes. */
const val MEANING_SIZE = 384

/** [numbers] as bytes, lowest byte first. */
fun toBytes(numbers: FloatArray): ByteArray {
    val bytes = ByteArray(numbers.size * Float.SIZE_BYTES)
    for (i in numbers.indices) {
        val bits = numbers[i].toRawBits()
        for (b in 0 until Float.SIZE_BYTES) bytes[i * Float.SIZE_BYTES + b] = (bits ushr (b * Byte.SIZE_BITS)).toByte()
    }
    return bytes
}

/** How many bytes [toBytes] makes of one text's numbers. */
const val MEANING_BYTES = MEANING_SIZE * Float.SIZE_BYTES

/**
 * How close [question] is in meaning to the text whose numbers ([toBytes]) start at [at] in [bytes]: 1 for the same, lower for
 * less. Only good for putting texts in order: unrelated ones get 0.7 too.
 */
fun closeness(question: FloatArray, bytes: ByteArray, at: Int = 0): Float {
    require(question.size == MEANING_SIZE && at >= 0 && at + MEANING_BYTES <= bytes.size) { "not a text's numbers" }
    var sum = 0f
    for (i in question.indices) {
        var bits = 0
        for (b in 0 until Float.SIZE_BYTES) bits = bits or ((bytes[at + i * Float.SIZE_BYTES + b].toInt() and 0xFF) shl (b * Byte.SIZE_BITS))
        sum += question[i] * Float.fromBits(bits)
    }
    return sum
}
