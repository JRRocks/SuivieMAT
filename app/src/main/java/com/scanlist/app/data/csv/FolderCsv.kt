package com.scanlist.app.data.csv

import com.scanlist.app.domain.model.ScanMode
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Lecture d'un .csv comme un dossier (decision 44, Q1) : ses numeros, et ses noms s'il
 * en a.
 *
 * Trois formes reconnues, par leurs en-tetes plutot que par le rang des colonnes :
 * l'export d'un dossier (`valeur;nom;mode;symbologie;date_scan`), l'inventaire d'un
 * dossier suivi (`valeur;etat;nom;date`), et une simple liste de numeros. Sans en-tete :
 * le numero en premiere colonne, le nom en deuxieme, comme pour « Importer des noms ».
 * L'encodage est celui que le tableur a choisi (`CsvText`).
 */
object FolderCsv {

    data class Row(
        val value: String,
        val name: String?,
        val mode: ScanMode?,
        val symbology: String?,
        val scannedAt: Long?,
    )

    sealed interface Result {
        data class Rows(val rows: List<Row>) : Result

        /** Classeur Excel et non .csv : a enregistrer en .csv avant d'importer. */
        data object Spreadsheet : Result

        /** Fichier vide, binaire, ou sans aucun numero. */
        data object Empty : Result
    }

    private val VALUE_HEADERS = setOf(
        "valeur", "value", "numero", "code", "reference", "ref", "identifiant", "id", "serie", "sn",
    )
    private val NAME_HEADERS = setOf("name", "detenteur", "titulaire", "personne")
    private val NAME_HEADER_PATTERN = Regex("^noms?(\\W.*)?$")
    private val MODE_HEADERS = setOf("mode")
    private val SYMBOLOGY_HEADERS = setOf("symbologie", "symbology")
    private val DATE_HEADERS = setOf("date_scan", "date scan")

    /** Le format de l'export (`ScanCsvBuilder`) : heure du telephone, a la seconde. */
    private const val DATE_PATTERN = "yyyy-MM-dd HH:mm:ss"

    fun read(bytes: ByteArray): Result = when (val decoded = CsvText.decode(bytes)) {
        is CsvText.Decoded.Text -> parse(decoded.content)
        CsvText.Decoded.Spreadsheet -> Result.Spreadsheet
        CsvText.Decoded.Unreadable -> Result.Empty
    }

    fun parse(text: String): Result {
        val rows = CsvCodec.parse(text)
        if (rows.isEmpty()) return Result.Empty

        val header = rows.first().map(CsvCodec::headerKey)
        val known = header.map { key ->
            key in VALUE_HEADERS || isNameHeader(key) || key in MODE_HEADERS ||
                key in SYMBOLOGY_HEADERS || key in DATE_HEADERS || key == "etat" || key == "date"
        }
        val hasHeader = known.any { it } || CsvCodec.isLikelyHeader(rows.first())

        val valueColumn: Int
        val nameColumn: Int?
        val modeColumn: Int?
        val symbologyColumn: Int?
        val dateColumn: Int?
        if (hasHeader) {
            nameColumn = header.indexOfFirst(::isNameHeader).takeIf { it >= 0 }
            valueColumn = header.indexOfFirst { it in VALUE_HEADERS }.takeIf { it >= 0 }
                ?: header.indices.firstOrNull { it != nameColumn }
                ?: 0
            modeColumn = header.indexOfFirst { it in MODE_HEADERS }.takeIf { it >= 0 }
            symbologyColumn = header.indexOfFirst { it in SYMBOLOGY_HEADERS }.takeIf { it >= 0 }
            dateColumn = header.indexOfFirst { it in DATE_HEADERS }.takeIf { it >= 0 }
        } else {
            valueColumn = 0
            nameColumn = 1
            modeColumn = null
            symbologyColumn = null
            dateColumn = null
        }

        // Un format par lecture : SimpleDateFormat n'est pas sur d'un fil a l'autre.
        val dates = SimpleDateFormat(DATE_PATTERN, Locale.FRANCE).apply { isLenient = false }
        val body = if (hasHeader) rows.drop(1) else rows
        val parsed = body.mapNotNull { cells ->
            val value = cells.getOrNull(valueColumn)?.trim().orEmpty()
            if (value.isEmpty()) return@mapNotNull null
            Row(
                value = value,
                name = nameColumn?.let(cells::getOrNull)?.trim()?.takeIf { it.isNotEmpty() },
                mode = modeColumn?.let(cells::getOrNull)?.let(::modeOf),
                symbology = symbologyColumn?.let(cells::getOrNull)?.trim()?.takeIf { it.isNotEmpty() },
                scannedAt = dateColumn?.let(cells::getOrNull)?.trim()?.let { text ->
                    try {
                        dates.parse(text)?.time
                    } catch (e: ParseException) {
                        null
                    }
                },
            )
        }
        return if (parsed.isEmpty()) Result.Empty else Result.Rows(parsed)
    }

    /** « Code 2D », « Code-barres »… comme l'export les ecrit, ou le nom de la constante. */
    private fun modeOf(text: String): ScanMode? {
        val key = CsvCodec.headerKey(text)
        return ScanMode.entries.firstOrNull { CsvCodec.headerKey(it.label) == key || it.name.lowercase() == key }
    }

    private fun isNameHeader(key: String): Boolean =
        key in NAME_HEADERS || NAME_HEADER_PATTERN.matches(key)
}
