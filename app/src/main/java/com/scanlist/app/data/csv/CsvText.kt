package com.scanlist.app.data.csv

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Des octets d'un fichier importe a son texte.
 *
 * Un .csv qui revient d'un tableur n'est pas forcement en UTF-8. Excel l'enregistre en
 * Windows-1252 (« CSV separateur point-virgule »), en UTF-8 avec BOM (« CSV UTF-8 ») ou
 * en UTF-16 (« Texte Unicode ») selon le type choisi. Lue en UTF-8 sans precaution, une
 * lettre accentuee en Windows-1252 devient un caractere de remplacement : le nom importe
 * serait faux sans que rien ne le signale.
 */
object CsvText {

    sealed interface Decoded {
        data class Text(val content: String) : Decoded

        /** Classeur (.xlsx, .xls, .ods) : une archive ou un format binaire, pas du texte. */
        data object Spreadsheet : Decoded

        /** Fichier vide, ou binaire sans rapport avec un tableau. */
        data object Unreadable : Decoded
    }

    private val WINDOWS_1252: Charset = Charset.forName("windows-1252")

    fun decode(bytes: ByteArray): Decoded {
        if (bytes.isEmpty()) return Decoded.Unreadable
        if (startsWith(bytes, ZIP) || startsWith(bytes, OLE)) return Decoded.Spreadsheet

        val text = when {
            startsWith(bytes, BOM_UTF8) -> String(bytes, BOM_UTF8.size, bytes.size - BOM_UTF8.size, Charsets.UTF_8)
            startsWith(bytes, BOM_UTF16_LE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            startsWith(bytes, BOM_UTF16_BE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> strictUtf8(bytes) ?: String(bytes, WINDOWS_1252)
        }
        // Un caractere de controle hors tabulation et fins de ligne trahit un binaire
        // (image, PDF) : rien d'exploitable, autant le dire tout de suite.
        if (text.any { it < ' ' && it != '\t' && it != '\n' && it != '\r' }) return Decoded.Unreadable
        return if (text.isBlank()) Decoded.Unreadable else Decoded.Text(text)
    }

    /** Le texte si les octets sont de l'UTF-8 valide de bout en bout, sinon `null`. */
    private fun strictUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean =
        bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it] }

    private fun bytesOf(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private val BOM_UTF8 = bytesOf(0xEF, 0xBB, 0xBF)
    private val BOM_UTF16_LE = bytesOf(0xFF, 0xFE)
    private val BOM_UTF16_BE = bytesOf(0xFE, 0xFF)

    /** Signature d'une archive ZIP : .xlsx, .ods, .docx. */
    private val ZIP = bytesOf(0x50, 0x4B, 0x03, 0x04)

    /** Signature des anciens fichiers Office : .xls. */
    private val OLE = bytesOf(0xD0, 0xCF, 0x11, 0xE0)
}
