package com.scanlist.app.domain.tracking

import com.scanlist.app.domain.model.ScanValue
import com.scanlist.app.domain.names.AssignedName

/** Un article du dossier, vu par le suivi : son numero, et celui qui le detient. */
data class StockArticle(
    val itemId: Long,
    val value: String,
    /** null : l'article est en stock. */
    val holder: String?,
)

/** Verdict d'une lecture faite depuis l'ecran Suivi. */
sealed interface StockOutcome {

    /** L'article etait en stock : il part au nom de [name]. */
    data class Perceived(val itemId: Long, val value: String, val name: String) : StockOutcome

    /** L'article etait percu : il rentre en stock. [name] est celui qui le rend. */
    data class Reintegrated(val itemId: Long, val value: String, val name: String) : StockOutcome

    /** Refus en perception : l'article est deja au nom de [holder]. */
    data class AlreadyOut(val value: String, val holder: String) : StockOutcome

    /** Refus en reintegration : l'article est deja en stock. */
    data class AlreadyIn(val value: String) : StockOutcome

    /** Numero absent du dossier. */
    data class Unknown(val value: String) : StockOutcome

    /** Valeur vide ou illisible, ou perception sans nom : ne rien faire. */
    data object Ignored : StockOutcome
}

/**
 * L'etat du stock d'un dossier, charge en memoire pour la duree d'un scan.
 *
 * Meme raison d'etre que le moteur de comparaison : le verdict est rendu tout de suite,
 * sans aller-retour en base, et l'ecriture suit. Le moteur tient son propre etat a jour
 * a chaque verdict, pour que deux lectures coup sur coup du meme article ne donnent pas
 * deux perceptions.
 *
 * Regles posees par l'utilisateur (decision 38) : une perception attribue un article en
 * stock a quelqu'un, et le nom est obligatoire ; une reintegration ne vaut que pour un
 * article percu ; un article deja percu ne change pas de main sans etre d'abord rentre.
 */
class StockEngine(articles: Collection<StockArticle>) {

    /** Numero tel qu'il est ecrit dans le dossier -> article. */
    private val byValue = LinkedHashMap<String, StockArticle>()

    /**
     * Numero a la casse pres -> numeros du dossier qui y correspondent. Une lecture OCR
     * ne restitue pas toujours la casse d'origine (decision 9) ; mais si deux numeros
     * du dossier ne different que par la casse, seule l'ecriture exacte les departage.
     */
    private val byKey = HashMap<String, MutableList<String>>()

    init {
        articles.forEach(::add)
    }

    val outCount: Int get() = byValue.values.count { it.holder != null }

    val inStockCount: Int get() = byValue.size - outCount

    /** Ajoute un article au stock connu : un numero tout juste entre dans le dossier. */
    fun add(article: StockArticle) {
        if (article.value in byValue) return
        byValue[article.value] = article
        byKey.getOrPut(ScanValue.key(article.value)) { mutableListOf() }.add(article.value)
    }

    fun perceive(rawValue: String, rawName: String?): StockOutcome {
        if (!ScanValue.isUsable(rawValue)) return StockOutcome.Ignored
        val name = AssignedName.normalize(rawName) ?: return StockOutcome.Ignored
        val article = find(rawValue) ?: return StockOutcome.Unknown(ScanValue.normalize(rawValue))
        val holder = article.holder
        if (holder != null) return StockOutcome.AlreadyOut(article.value, holder)

        byValue[article.value] = article.copy(holder = name)
        return StockOutcome.Perceived(article.itemId, article.value, name)
    }

    fun reintegrate(rawValue: String): StockOutcome {
        if (!ScanValue.isUsable(rawValue)) return StockOutcome.Ignored
        val article = find(rawValue) ?: return StockOutcome.Unknown(ScanValue.normalize(rawValue))
        val holder = article.holder ?: return StockOutcome.AlreadyIn(article.value)

        byValue[article.value] = article.copy(holder = null)
        return StockOutcome.Reintegrated(article.itemId, article.value, holder)
    }

    private fun find(rawValue: String): StockArticle? {
        val value = ScanValue.normalize(rawValue)
        byValue[value]?.let { return it }
        // A la casse pres, seulement si un seul numero du dossier s'y reconnait : mieux
        // vaut ne rien faire que poser un mouvement sur le mauvais materiel.
        return byKey[ScanValue.key(value)]?.singleOrNull()?.let(byValue::get)
    }
}
