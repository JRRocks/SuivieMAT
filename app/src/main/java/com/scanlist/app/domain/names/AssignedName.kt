package com.scanlist.app.domain.names

/**
 * Nom attribue a un numero : la personne qui detient le materiel (decision 36).
 *
 * Une seule mise en forme, partagee par la saisie et par l'import : deux ecritures du
 * meme nom doivent donner la meme chaine. C'est ce qui permet de le reproposer d'un
 * appui, et de constater a l'import qu'il n'a pas change.
 */
object AssignedName {

    /** Au-dela, ce n'est plus un nom : la ligne de la liste ne le montrerait pas. */
    const val MAX_LENGTH = 60

    // L'espace insecable est traite comme un espace : un tableur en glisse volontiers
    // dans une cellule, et il ne se voit pas a l'ecran.
    private val WHITESPACE = Regex("[\\s\\u00A0]+")

    /**
     * Espaces de bord retires, espaces internes reduits a un seul. Un nom vide n'est
     * pas un nom : il vaut `null`, « personne n'est designe ».
     */
    fun normalize(raw: String?): String? {
        if (raw == null) return null
        return raw.replace(WHITESPACE, " ")
            .trim()
            .take(MAX_LENGTH)
            .trim()
            .ifEmpty { null }
    }
}
