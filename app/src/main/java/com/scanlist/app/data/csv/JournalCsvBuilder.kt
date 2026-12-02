package com.scanlist.app.data.csv

import com.scanlist.app.data.db.entity.MovementEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Le journal d'un dossier suivi : une ligne par mouvement, du premier au dernier
 * (decision 38). Le nom est celui qui percoit, ou celui qui rend.
 */
object JournalCsvBuilder {

    val HEADER = listOf("date", "mouvement", "valeur", "nom")

    private val TIMESTAMP = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE)

    /**
     * Ordre chronologique. A date egale, l'ordre d'ecriture : un nom remplace a la main
     * ecrit sa reintegration puis sa perception dans la meme milliseconde, et elles
     * doivent se relire dans ce sens.
     */
    fun rows(movements: List<MovementEntity>): List<List<String>> =
        listOf(HEADER) + movements.sortedWith(compareBy({ it.movedAt }, { it.id })).map { movement ->
            listOf(
                TIMESTAMP.format(Date(movement.movedAt)),
                movement.kind.csvValue,
                movement.value,
                movement.name,
            )
        }

    fun build(movements: List<MovementEntity>): String = CsvCodec.encode(rows(movements))
}
