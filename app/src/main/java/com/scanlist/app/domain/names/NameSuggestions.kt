package com.scanlist.app.domain.names

import com.scanlist.app.domain.search.FolderSearch
import java.text.Collator
import java.util.Locale

/**
 * Noms proposes pendant la saisie d'un nom : ceux deja saisis, pour qu'une personne qui
 * detient plusieurs materiels se designe d'un appui au lieu d'etre retapee — et retapee
 * differemment.
 */
object NameSuggestions {

    /** Nombre de noms proposes : au-dela, taper une lettre va plus vite que chercher. */
    const val LIMIT = 8

    /**
     * Les noms connus qui contiennent [typed], sans tenir compte de la casse ni des
     * accents. Ceux qui commencent par la saisie passent devant ; ordre alphabetique
     * ensuite. Le nom deja ecrit a l'identique n'est pas repropose.
     */
    fun suggest(known: List<String>, typed: String, limit: Int = LIMIT): List<String> {
        val current = AssignedName.normalize(typed)
        // Force primaire : ni la casse ni les accents ne comptent dans le classement.
        val collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }
        return known.asSequence()
            .filter { it != current }
            .filter { FolderSearch.matches(it, typed) }
            .distinct()
            .sortedWith(
                compareBy<String> { !startsWith(it, current) }
                    .thenComparator { a, b -> collator.compare(a, b) }
                    .thenBy { it },
            )
            .take(limit)
            .toList()
    }

    private fun startsWith(name: String, typed: String?): Boolean =
        typed != null && FolderSearch.matches(name.take(typed.length), typed)
}
