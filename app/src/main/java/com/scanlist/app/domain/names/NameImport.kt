package com.scanlist.app.domain.names

import com.scanlist.app.domain.model.ScanValue

/** Une ligne d'un dossier, vue par l'import : de quoi la retrouver et la nommer. */
data class NamedItem(val id: Long, val value: String, val name: String?)

/** Une ligne du fichier : un numero, et le nom qui l'accompagne s'il y en a un. */
data class NameRow(val value: String, val name: String?)

/** Un nom que l'import poserait sur une ligne du dossier. */
data class NameChange(
    val itemId: Long,
    val value: String,
    val oldName: String?,
    val newName: String,
)

/**
 * Ce qu'un import de noms ferait a un dossier, calcule avant d'ecrire quoi que ce soit :
 * l'utilisateur lit ce resume, puis decide (rien ne s'ecrit sans un appui).
 *
 * [toAdd] : numeros sans nom qui en recoivent un. [toReplace] : numeros dont le nom
 * differe de celui du fichier — le fichier l'emporte, c'est lui qui vient d'etre
 * complete. [unknownValues] : numeros du fichier absents du dossier, laisses de cote et
 * signales (choix de l'utilisateur, decision 36) : un dossier ne contient que ce qui a
 * ete scanne.
 */
data class NameImportPlan(
    val toAdd: List<NameChange>,
    val toReplace: List<NameChange>,
    val unknownValues: List<String>,
) {
    val changes: List<NameChange> get() = toAdd + toReplace
    val hasChanges: Boolean get() = toAdd.isNotEmpty() || toReplace.isNotEmpty()
}

object NameImport {

    /**
     * Rapproche les lignes du fichier des numeros du dossier.
     *
     * Une case « nom » vide ne retire jamais un nom deja present : le fichier sert a
     * renseigner, pas a effacer, et un tableur vide une cellule plus vite qu'on ne le
     * voit. Quand un numero revient plusieurs fois, la premiere ligne qui porte un nom
     * est retenue.
     */
    fun plan(items: List<NamedItem>, rows: List<NameRow>): NameImportPlan {
        val index = ItemIndex(items)
        val names = LinkedHashMap<Long, String>()
        val unknown = LinkedHashSet<String>()

        rows.forEach { row ->
            val value = ScanValue.normalize(row.value)
            if (value.isEmpty()) return@forEach
            val item = index.find(value)
            if (item == null) {
                unknown += value
                return@forEach
            }
            val name = AssignedName.normalize(row.name) ?: return@forEach
            if (item.id !in names) names[item.id] = name
        }

        val byId = items.associateBy { it.id }
        val toAdd = mutableListOf<NameChange>()
        val toReplace = mutableListOf<NameChange>()
        names.forEach { (id, name) ->
            val item = byId.getValue(id)
            val change = NameChange(id, item.value, item.name, name)
            when (item.name) {
                null -> toAdd += change
                name -> Unit
                else -> toReplace += change
            }
        }
        return NameImportPlan(toAdd, toReplace, unknown.toList())
    }

    /**
     * Retrouve un numero du dossier a partir de ce qu'un tableur en a fait.
     *
     * Trois essais, du plus strict au plus tolerant, et le plus tolerant ne vaut que
     * s'il designe une seule ligne : mieux vaut signaler un numero comme absent que
     * poser un nom sur le mauvais materiel.
     */
    private class ItemIndex(items: List<NamedItem>) {
        private val exact = items.associateBy { it.value }
        private val byCase = items.groupBy { ScanValue.key(it.value) }
        private val byShape = items.groupBy { shapeKey(it.value) }

        fun find(value: String): NamedItem? =
            exact[value]
                ?: byCase[ScanValue.key(value)]?.singleOrNull()
                ?: byShape[shapeKey(value)]?.singleOrNull()
    }

    /**
     * Cle tolerante aux degats d'un tableur : casse et espaces ignores, et zeros de
     * tete retires d'une valeur toute en chiffres — Excel lit `01234` comme le nombre
     * 1234 et le reecrit ainsi.
     */
    private fun shapeKey(value: String): String {
        val compact = value.filterNot { it.isWhitespace() }.uppercase()
        val allDigits = compact.isNotEmpty() && compact.all { it in '0'..'9' }
        return if (allDigits) compact.trimStart('0').ifEmpty { "0" } else compact
    }
}
