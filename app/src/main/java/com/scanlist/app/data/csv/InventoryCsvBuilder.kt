package com.scanlist.app.data.csv

import com.scanlist.app.data.db.entity.ScanItemEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * L'inventaire d'un dossier suivi : une ligne par article, en stock ou percu, par qui et
 * depuis quand (decision 38). C'est « l'etat des comptes » demande par l'utilisateur,
 * et le fichier qu'il a nomme « inventaire ».
 *
 * Les deux premieres informations utiles a la relecture, le numero et le nom, gardent
 * les en-tetes `valeur` et `nom` de l'export simple : ce fichier se reimporte donc lui
 * aussi par « Importer des noms ».
 */
object InventoryCsvBuilder {

    val HEADER = listOf("valeur", "etat", "nom", "date")

    const val IN_STOCK = "EN STOCK"

    /** Sans accent, comme TROUVE et MANQUANT : le fichier doit survivre a tout tableur. */
    const val OUT = "PERCU"

    private val TIMESTAMP = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE)

    /**
     * Ordre chronologique du scan, comme l'export simple : l'inventaire se relit dans
     * l'ordre ou la liste a ete relevee.
     *
     * [lastMovementAt] donne, par numero, la date du dernier mouvement ; la case reste
     * vide pour un article qui n'a jamais bouge, ou dont le nom date d'avant le journal.
     */
    fun rows(
        items: List<ScanItemEntity>,
        lastMovementAt: Map<String, Long>,
    ): List<List<String>> =
        listOf(HEADER) + items.sortedBy { it.scannedAt }.map { item ->
            listOf(
                item.value,
                if (item.assignedName == null) IN_STOCK else OUT,
                item.assignedName.orEmpty(),
                lastMovementAt[item.value]?.let { TIMESTAMP.format(Date(it)) }.orEmpty(),
            )
        }

    fun build(items: List<ScanItemEntity>, lastMovementAt: Map<String, Long>): String =
        CsvCodec.encode(rows(items, lastMovementAt))
}
