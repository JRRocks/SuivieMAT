package com.scanlist.app.domain.tracking

/**
 * La date du dernier mouvement de chaque article : « percu depuis quand », « rentre
 * quand ». Un numero absent de la table n'a jamais bouge depuis que le journal existe.
 */
object StockDates {

    /** [movements] : des couples (numero de l'article, instant du mouvement), sans ordre impose. */
    fun lastMovementAt(movements: Iterable<Pair<String, Long>>): Map<String, Long> {
        val last = HashMap<String, Long>()
        movements.forEach { (value, at) ->
            val known = last[value]
            if (known == null || at > known) last[value] = at
        }
        return last
    }
}
