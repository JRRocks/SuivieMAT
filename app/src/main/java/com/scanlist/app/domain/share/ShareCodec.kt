package com.scanlist.app.domain.share

import com.scanlist.app.domain.model.FolderKind
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ReferenceState
import com.scanlist.app.domain.model.ScanMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater

/**
 * Le dossier (ou la comparaison) mis en octets pour la liaison : un en-tete, puis le
 * contenu compresse et son empreinte.
 *
 * En-tete : « SMAT », la version du format, le genre (D dossier, C comparaison),
 * l'empreinte CRC32 et la longueur du contenu compresse. Un bloc abime en route, coupe
 * ou d'une autre version est refuse avant d'ecrire quoi que ce soit.
 *
 * Les enumerations passent par leur nom, comme en base : un ordre change entre deux
 * versions ne fausserait rien en silence.
 */
object ShareCodec {

    const val FORMAT_VERSION = 1

    private val MAGIC = byteArrayOf('S'.code.toByte(), 'M'.code.toByte(), 'A'.code.toByte(), 'T'.code.toByte())
    private const val FOLDER: Byte = 'D'.code.toByte()
    private const val COMPARISON: Byte = 'C'.code.toByte()

    /** Garde-fous contre un bloc forge ou abime : bien au-dela d'un vrai dossier. */
    private const val MAX_INFLATED_BYTES = 64 * 1024 * 1024
    private const val MAX_COUNT = 2_000_000
    private const val MAX_STRING_BYTES = 1024 * 1024

    sealed interface Decoded {
        data class Ok(val payload: SharedPayload) : Decoded

        /** Format d'une autre version de l'application. */
        data class OtherVersion(val version: Int) : Decoded

        /** Octets abimes, coupes ou etrangers. */
        data object Corrupted : Decoded
    }

    fun encode(payload: SharedPayload): ByteArray {
        val body = ByteArrayOutputStream()
        DataOutputStream(DeflaterOutputStream(body, Deflater(Deflater.BEST_COMPRESSION))).use { out ->
            when (payload) {
                is SharedPayload.Folder -> writeFolder(out, payload.folder)
                is SharedPayload.Comparison -> writeComparison(out, payload.comparison)
            }
        }
        val compressed = body.toByteArray()
        val crc = CRC32().apply { update(compressed) }.value.toInt()

        val all = ByteArrayOutputStream(compressed.size + 14)
        DataOutputStream(all).use { out ->
            out.write(MAGIC)
            out.writeByte(FORMAT_VERSION)
            out.writeByte(
                when (payload) {
                    is SharedPayload.Folder -> FOLDER.toInt()
                    is SharedPayload.Comparison -> COMPARISON.toInt()
                },
            )
            out.writeInt(crc)
            out.writeInt(compressed.size)
            out.write(compressed)
        }
        return all.toByteArray()
    }

    fun decode(bytes: ByteArray): Decoded {
        if (bytes.size < 14 || !bytes.copyOfRange(0, 4).contentEquals(MAGIC)) return Decoded.Corrupted
        val version = bytes[4].toInt() and 0xFF
        if (version != FORMAT_VERSION) return Decoded.OtherVersion(version)
        val kind = bytes[5]
        val header = DataInputStream(ByteArrayInputStream(bytes, 6, 8))
        val crc = header.readInt()
        val length = header.readInt()
        if (length < 0 || length != bytes.size - 14) return Decoded.Corrupted
        val compressed = bytes.copyOfRange(14, bytes.size)
        if (CRC32().apply { update(compressed) }.value.toInt() != crc) return Decoded.Corrupted

        val inflated = inflate(compressed) ?: return Decoded.Corrupted
        return try {
            DataInputStream(ByteArrayInputStream(inflated)).use { input ->
                val payload = when (kind) {
                    FOLDER -> SharedPayload.Folder(readFolder(input))
                    COMPARISON -> SharedPayload.Comparison(readComparison(input))
                    else -> return Decoded.Corrupted
                }
                // Un reste apres la fin annoncee : ce n'est pas un bloc de cette version.
                if (input.available() != 0) Decoded.Corrupted else Decoded.Ok(payload)
            }
        } catch (e: IOException) {
            Decoded.Corrupted
        } catch (e: IllegalArgumentException) {
            Decoded.Corrupted
        }
    }

    private fun inflate(compressed: ByteArray): ByteArray? {
        val inflater = Inflater()
        return try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream(compressed.size * 4)
            val buffer = ByteArray(16 * 1024)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) return null
                out.write(buffer, 0, n)
                if (out.size() > MAX_INFLATED_BYTES) return null
            }
            out.toByteArray()
        } catch (e: DataFormatException) {
            null
        } finally {
            inflater.end()
        }
    }

    // ------------------------------------------------------------------ dossier

    private fun writeFolder(out: DataOutputStream, folder: SharedFolder) {
        out.writeText(folder.name)
        out.writeText(folder.kind.name)
        out.writeText(folder.defaultScanMode.name)
        out.writeLong(folder.createdAt)
        out.writeOptional(folder.ocrPattern)
        out.writeInt(folder.ocrGroupIndex)
        out.writeOptional(folder.qrPattern)
        out.writeOptional(folder.barcodePattern)
        out.writeInt(folder.items.size)
        folder.items.forEach { item ->
            out.writeText(item.value)
            out.writeText(item.rawValue)
            out.writeText(item.mode.name)
            out.writeOptional(item.symbology)
            out.writeLong(item.scannedAt)
            out.writeOptional(item.assignedName)
        }
        out.writeInt(folder.movements.size)
        folder.movements.forEach { movement ->
            out.writeText(movement.value)
            out.writeText(movement.kind.name)
            out.writeText(movement.name)
            out.writeLong(movement.movedAt)
            out.writeText(movement.origin.name)
        }
    }

    private fun readFolder(input: DataInputStream): SharedFolder {
        val name = input.readText()
        val kind = enumOf<FolderKind>(input.readText())
        val mode = enumOf<ScanMode>(input.readText())
        val createdAt = input.readLong()
        val ocrPattern = input.readOptional()
        val ocrGroupIndex = input.readInt()
        val qrPattern = input.readOptional()
        val barcodePattern = input.readOptional()
        val items = List(input.readCount()) {
            SharedItem(
                value = input.readText(),
                rawValue = input.readText(),
                mode = enumOf(input.readText()),
                symbology = input.readOptional(),
                scannedAt = input.readLong(),
                assignedName = input.readOptional(),
            )
        }
        val movements = List(input.readCount()) {
            SharedMovement(
                value = input.readText(),
                kind = enumOf<MovementKind>(input.readText()),
                name = input.readText(),
                movedAt = input.readLong(),
                origin = enumOf<MovementOrigin>(input.readText()),
            )
        }
        return SharedFolder(
            name = name,
            kind = kind,
            defaultScanMode = mode,
            createdAt = createdAt,
            ocrPattern = ocrPattern,
            ocrGroupIndex = ocrGroupIndex,
            qrPattern = qrPattern,
            barcodePattern = barcodePattern,
            items = items,
            movements = movements,
        )
    }

    // ------------------------------------------------------------------ comparaison

    private fun writeComparison(out: DataOutputStream, comparison: SharedComparison) {
        out.writeText(comparison.name)
        out.writeLong(comparison.createdAt)
        out.writeOptional(comparison.scanMode?.name)
        out.writeOptional(comparison.ocrPattern)
        out.writeInt(comparison.ocrGroupIndex)
        out.writeInt(comparison.references.size)
        comparison.references.forEach { reference ->
            out.writeText(reference.value)
            out.writeOptional(reference.label)
            out.writeText(reference.state.name)
            out.writeBoolean(reference.matchedAt != null)
            reference.matchedAt?.let(out::writeLong)
        }
    }

    private fun readComparison(input: DataInputStream): SharedComparison {
        val name = input.readText()
        val createdAt = input.readLong()
        val scanMode = input.readOptional()?.let { enumOf<ScanMode>(it) }
        val ocrPattern = input.readOptional()
        val ocrGroupIndex = input.readInt()
        val references = List(input.readCount()) {
            SharedReference(
                value = input.readText(),
                label = input.readOptional(),
                state = enumOf<ReferenceState>(input.readText()),
                matchedAt = if (input.readBoolean()) input.readLong() else null,
            )
        }
        return SharedComparison(name, createdAt, scanMode, ocrPattern, ocrGroupIndex, references)
    }

    // ------------------------------------------------------------------ briques

    /** Longueur puis octets UTF-8 : writeUTF s'arrete a 64 Ko et deforme certains caracteres. */
    private fun DataOutputStream.writeText(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataOutputStream.writeOptional(text: String?) {
        writeBoolean(text != null)
        if (text != null) writeText(text)
    }

    private fun DataInputStream.readText(): String {
        val size = readInt()
        if (size < 0 || size > MAX_STRING_BYTES) throw IOException("texte hors limites")
        val bytes = ByteArray(size)
        readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun DataInputStream.readOptional(): String? = if (readBoolean()) readText() else null

    private fun DataInputStream.readCount(): Int {
        val count = readInt()
        if (count < 0 || count > MAX_COUNT) throw IOException("nombre hors limites")
        return count
    }

    private inline fun <reified E : Enum<E>> enumOf(name: String): E = enumValueOf(name)
}
