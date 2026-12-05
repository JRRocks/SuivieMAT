package com.scanlist.app.domain.share

import java.nio.ByteBuffer

/**
 * Le bloc d'un partage, decoupe en morceaux pour la liaison.
 *
 * Les services Google « Appareils a proximite » portent des messages d'au plus 32 Ko :
 * un gros dossier part en plusieurs morceaux, numerotes, que l'autre telephone remet en
 * ordre. Quand tout est arrive, il le dit par un accuse de reception ; c'est seulement
 * alors que le telephone qui envoie affiche « Envoye ».
 *
 * Morceau : « SF », 'D', rang, total, puis les octets. Accuse : « SF », 'A'.
 */
object ShareFrames {

    /** Sous la limite de 32 768 octets d'un message, en-tete compris. */
    const val MAX_FRAME_BYTES = 32_000
    private const val HEADER_BYTES = 11
    private const val S: Byte = 'S'.code.toByte()
    private const val F: Byte = 'F'.code.toByte()
    private const val DATA: Byte = 'D'.code.toByte()
    private const val ACK: Byte = 'A'.code.toByte()

    fun split(block: ByteArray, maxFrameBytes: Int = MAX_FRAME_BYTES): List<ByteArray> {
        val chunk = maxFrameBytes - HEADER_BYTES
        require(chunk > 0)
        val count = maxOf(1, (block.size + chunk - 1) / chunk)
        return List(count) { index ->
            val from = index * chunk
            val to = minOf(block.size, from + chunk)
            ByteBuffer.allocate(HEADER_BYTES + (to - from))
                .put(S).put(F).put(DATA)
                .putInt(index)
                .putInt(count)
                .put(block, from, to - from)
                .array()
        }
    }

    val ack: ByteArray get() = byteArrayOf(S, F, ACK)

    fun isAck(frame: ByteArray): Boolean = frame.size == 3 && frame[0] == S && frame[1] == F && frame[2] == ACK

    /** Remet les morceaux en ordre ; tout ce qui n'est pas un morceau de ce partage est ignore. */
    class Assembler {
        private var count = -1
        private val parts = HashMap<Int, ByteArray>()

        sealed interface Step {
            data class Progress(val received: Int, val count: Int) : Step
            data class Complete(val block: ByteArray) : Step
            data object Ignored : Step
        }

        fun accept(frame: ByteArray): Step {
            if (frame.size < HEADER_BYTES || frame[0] != S || frame[1] != F || frame[2] != DATA) return Step.Ignored
            val buffer = ByteBuffer.wrap(frame, 3, 8)
            val index = buffer.int
            val total = buffer.int
            if (total <= 0 || index !in 0 until total) return Step.Ignored
            if (count == -1) count = total
            if (total != count) return Step.Ignored
            parts.putIfAbsent(index, frame.copyOfRange(HEADER_BYTES, frame.size))
            if (parts.size < count) return Step.Progress(parts.size, count)
            val size = parts.values.sumOf { it.size }
            val block = ByteBuffer.allocate(size)
            (0 until count).forEach { block.put(parts.getValue(it)) }
            return Step.Complete(block.array())
        }
    }
}
