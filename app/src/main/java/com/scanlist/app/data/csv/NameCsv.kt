package com.scanlist.app.data.csv

import com.scanlist.app.domain.names.NameRow

/**
 * Lecture d'un .csv de noms : le fichier exporte d'un dossier, dont la colonne « nom »
 * a ete remplie dans un tableur.
 *
 * Les colonnes sont reperees par leur en-tete et non par leur rang : un tableur laisse
 * deplacer, inserer ou supprimer une colonne, et le fichier d'une version anterieure de
 * l'application n'avait pas de colonne « nom » du tout.
 */
object NameCsv {

    sealed interface Result {
        data class Rows(val rows: List<NameRow>) : Result

        /** Le fichier a un en-tete, mais aucune colonne ne porte les noms. */
        data object NoNameColumn : Result

        /** Classeur Excel et non .csv : a enregistrer en .csv avant de reimporter. */
        data object Spreadsheet : Result

        /** Fichier vide, binaire, ou sans aucune ligne exploitable. */
        data object Empty : Result
    }

    private val VALUE_HEADERS = setOf(
        "valeur", "value", "numero", "code", "reference", "ref", "identifiant", "id", "serie", "sn",
    )
    private val NAME_HEADERS = setOf("name", "detenteur", "titulaire", "personne")

    /** « nom », « Noms », « NOM Prenom », « nom/prenom »... mais pas « nombre ». */
    private val NAME_HEADER_PATTERN = Regex("^noms?(\\W.*)?$")

    /** Du fichier tel qu'il est sur le telephone a ses lignes, encodage compris. */
    fun read(bytes: ByteArray): Result = when (val decoded = CsvText.decode(bytes)) {
        is CsvText.Decoded.Text -> parse(decoded.content)
        CsvText.Decoded.Spreadsheet -> Result.Spreadsheet
        CsvText.Decoded.Unreadable -> Result.Empty
    }

    fun parse(text: String): Result {
        val rows = CsvCodec.parse(text)
        if (rows.isEmpty()) return Result.Empty

        val header = rows.first().map(CsvCodec::headerKey)
        val nameHeader = header.indexOfFirst(::isNameHeader)
        val hasHeader = nameHeader >= 0 || CsvCodec.isLikelyHeader(rows.first())

        val valueColumn: Int
        val nameColumn: Int
        when {
            nameHeader >= 0 -> {
                nameColumn = nameHeader
                valueColumn = header.indices.firstOrNull { it != nameHeader && header[it] in VALUE_HEADERS }
                    ?: if (nameHeader == 0) 1 else 0
            }
            hasHeader -> return Result.NoNameColumn
            // Sans en-tete : la convention de l'import de reference, numero puis libelle.
            else -> {
                valueColumn = 0
                nameColumn = 1
            }
        }

        val body = if (hasHeader) rows.drop(1) else rows
        if (!hasHeader && body.none { it.size > nameColumn }) return Result.NoNameColumn

        val parsed = body.mapNotNull { cells ->
            val value = cells.getOrNull(valueColumn)?.trim().orEmpty()
            if (value.isEmpty()) null else NameRow(value, cells.getOrNull(nameColumn))
        }
        return if (parsed.isEmpty()) Result.Empty else Result.Rows(parsed)
    }

    private fun isNameHeader(key: String): Boolean =
        key in NAME_HEADERS || NAME_HEADER_PATTERN.matches(key)
}
