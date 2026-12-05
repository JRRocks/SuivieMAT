package com.scanlist.app.domain.share

import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.ReferenceState

/** Un numero deja dans le dossier du telephone qui recoit. */
data class LocalItem(val id: Long, val value: String, val assignedName: String?)

/** Un article dont le detenteur change, parce qu'un mouvement recu est plus recent. */
data class HolderUpdate(val itemId: Long, val value: String, val holder: String?)

/**
 * Ce qu'une fusion ferait au dossier, sans rien ecrire : c'est ce que le resume montre
 * avant « Valider ».
 */
data class FolderMergePlan(
    /** Numeros absents du dossier, avec le detenteur qu'ils auront en arrivant. */
    val newItems: List<SharedItem>,
    /** Lignes du journal recu que le dossier n'a pas encore. */
    val newMovements: List<SharedMovement>,
    /** Articles deja la qui changent de main. */
    val holderUpdates: List<HolderUpdate>,
) {
    val hasChanges: Boolean get() = newItems.isNotEmpty() || newMovements.isNotEmpty() || holderUpdates.isNotEmpty()
}

/**
 * Fusion d'un dossier recu dans un dossier du meme nom (decision 44, Q6 : « le dernier
 * mouvement gagne »).
 *
 * - Les numeros nouveaux entrent ; ceux qui y sont deja restent tels quels.
 * - Les deux journaux sont reunis : une ligne recue qui existe deja (meme numero, meme
 *   sens, meme nom, meme instant) n'est pas recopiee — recevoir deux fois le meme dossier
 *   ne double rien.
 * - Chaque article suit son mouvement le plus recent. A instants egaux, celui du
 *   telephone qui recoit l'emporte : une fusion ne defait rien sur un ex aequo.
 * - Un article qu'aucun mouvement recu ne touche garde son detenteur, meme si son nom
 *   date d'avant le journal (1.13).
 *
 * Le journal ne fait que s'allonger : rien n'y est corrige ni efface.
 */
object FolderMerge {

    fun plan(
        localItems: List<LocalItem>,
        localMovements: List<SharedMovement>,
        incoming: SharedFolder,
    ): FolderMergePlan {
        val localByValue = localItems.associateBy { it.value }
        val known = localMovements.mapTo(HashSet()) { it.key }
        val newMovements = incoming.movements
            .filter { it.key !in known }
            .distinctBy { it.key }
        val received = newMovements.mapTo(HashSet()) { it.key }

        // Le plus recent par numero ; maxByOrNull garde le premier ex aequo, et le
        // journal local vient en tete.
        val latest = (localMovements + newMovements)
            .groupBy { it.value }
            .mapValues { (_, moves) -> moves.maxByOrNull { it.movedAt }!! }

        val newItems = incoming.items
            .filter { it.value !in localByValue }
            .distinctBy { it.value }
            .map { item ->
                val last = latest[item.value]
                if (last == null) item else item.copy(assignedName = last.holderAfter)
            }

        val holderUpdates = localItems.mapNotNull { item ->
            val last = latest[item.value] ?: return@mapNotNull null
            if (last.key !in received) return@mapNotNull null
            val holder = last.holderAfter
            if (holder == item.assignedName) null else HolderUpdate(item.id, item.value, holder)
        }

        return FolderMergePlan(newItems, newMovements, holderUpdates)
    }

    private val SharedMovement.key: MovementKey get() = MovementKey(value, kind, name, movedAt)

    private val SharedMovement.holderAfter: String?
        get() = if (kind == MovementKind.PERCEPTION) name else null

    private data class MovementKey(val value: String, val kind: MovementKind, val name: String, val movedAt: Long)
}

/** Une entree de la liste du telephone qui recoit. */
data class LocalReference(val value: String, val state: ReferenceState)

data class ComparisonMergePlan(
    /** Entrees rouges ici, vertes sur l'autre telephone : elles passent au vert. */
    val turnedGreen: List<SharedReference>,
    /** Ce qui restera a valider apres la fusion. */
    val remainingMissing: Int,
    /** Numeros recus qui ne sont pas dans la liste d'ici : ignores. */
    val ignored: Int,
)

/**
 * Fusion d'une comparaison recue (decision 44, Q7 : « verts additionnes ») : ce qui est
 * vert sur l'un des deux telephones passe au vert. Rien ne repasse au rouge, et la liste
 * d'ici ne s'allonge pas — un numero recu qui n'y est pas est ignore et compte.
 */
object ComparisonMerge {

    fun plan(local: List<LocalReference>, incoming: SharedComparison): ComparisonMergePlan {
        val localByValue = local.associateBy { it.value }
        val incomingValues = incoming.references.mapTo(HashSet()) { it.value }
        val turnedGreen = incoming.references
            .filter { it.state == ReferenceState.FOUND && localByValue[it.value]?.state == ReferenceState.MISSING }
            .distinctBy { it.value }
        val missingHere = local.count { it.state == ReferenceState.MISSING }
        return ComparisonMergePlan(
            turnedGreen = turnedGreen,
            remainingMissing = missingHere - turnedGreen.size,
            ignored = incomingValues.count { it !in localByValue },
        )
    }
}
