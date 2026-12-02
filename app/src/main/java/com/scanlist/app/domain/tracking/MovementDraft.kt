package com.scanlist.app.domain.tracking

import com.scanlist.app.domain.model.MovementKind

/** Un mouvement a ecrire, avant qu'il ait un dossier, un article et une heure. */
data class MovementDraft(val kind: MovementKind, val name: String)

/**
 * Ce que vaut, pour le journal, un nom pose ou retire hors de l'ecran Suivi.
 *
 * Depuis la decision 38, le nom d'un numero est celui qui detient l'article. Le poser a
 * la main ou par un fichier importe est donc un mouvement comme un autre, et le journal
 * doit le garder : sinon l'etat du stock changerait sans que l'historique dise pourquoi.
 */
object NameChangeMovements {

    /**
     * Un nom pose sur un article en stock est une perception ; un nom retire, une
     * reintegration ; un nom remplace par un autre, les deux a la suite — l'article
     * passe par le stock, comme l'exige la regle « rentrer avant de repartir ».
     */
    fun of(oldName: String?, newName: String?): List<MovementDraft> = when {
        oldName == newName -> emptyList()
        oldName == null -> listOf(MovementDraft(MovementKind.PERCEPTION, newName!!))
        newName == null -> listOf(MovementDraft(MovementKind.REINTEGRATION, oldName))
        else -> listOf(
            MovementDraft(MovementKind.REINTEGRATION, oldName),
            MovementDraft(MovementKind.PERCEPTION, newName),
        )
    }
}
