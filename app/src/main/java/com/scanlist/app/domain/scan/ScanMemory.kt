package com.scanlist.app.domain.scan

import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.regex.RegexRuleEngine

/**
 * Une formule retenue : formule d'extraction en OCR, filtre de conformite pour les
 * codes. [groupIndex] ne sert qu'a l'extraction : 0 = correspondance entiere.
 */
data class RememberedFormula(val pattern: String, val groupIndex: Int = 0)

/**
 * Ce qu'un dossier, ou une comparaison, a retenu de ses utilisations (decision 40) : son
 * dernier mode de scan, et pour chaque mode qui a une formule, la derniere qui y a servi.
 *
 * Une formule par mode, et non une seule : celle d'un dossier lu en OCR n'a aucun sens
 * comme filtre de codes-barres, et changer de mode par megarde ne doit rien faire
 * perdre. [mode] est null pour une comparaison qui n'a encore jamais ete scannee.
 */
data class ScanMemory(
    val mode: ScanMode?,
    val formulas: Map<ScanMode, RememberedFormula> = emptyMap(),
)

/**
 * Les deux memoires d'une comparaison : la sienne, et celle du dossier dont elle vient
 * quand elle a ete faite a partir d'un dossier.
 */
data class ComparisonScanMemory(val own: ScanMemory?, val sourceFolder: ScanMemory?)

/**
 * Regles de la memoire du scan, sans Android : quel mode rouvrir, quelle formule
 * remettre, quelle formule merite d'etre retenue.
 */
object ScanMemoryResolver {

    /**
     * La formule a remettre pour un scan ouvert en [mode].
     *
     * [own] est ce que la cible a retenu ; [inherited], ce qu'a retenu le dossier
     * d'origine d'une comparaison : il sert tant que la comparaison n'a pas sa propre
     * formule pour ce mode. Une formule vide ne se remet pas en OCR, ou rien ne se lit
     * sans formule : l'ecran repart alors de la derniere formule enregistree, comme
     * pour un dossier neuf.
     */
    fun formulaFor(mode: ScanMode, own: ScanMemory?, inherited: ScanMemory? = null): RememberedFormula? {
        val formula = own?.formulas?.get(mode) ?: inherited?.formulas?.get(mode) ?: return null
        if (formula.pattern.isEmpty() && mode == ScanMode.OCR) return null
        return formula
    }

    /**
     * Le mode dans lequel « Lancer le scan » ouvre une comparaison : le sien si elle a
     * deja ete scannee, sinon celui de son dossier d'origine. Null pour un fichier
     * importe jamais scanne : il n'y a rien a reprendre, le mode se demande.
     */
    fun compareLaunchMode(session: ScanMemory?, sourceFolder: ScanMemory?): ScanMode? =
        session?.mode ?: sourceFolder?.mode

    /**
     * Vrai si la formule en service a l'ouverture doit etre retenue par la cible : elle
     * vient d'ailleurs (derniere formule enregistree, dossier d'origine d'une
     * comparaison) et la cible ne l'a pas encore. Un champ vide ne s'ecrit pas a
     * l'ouverture : il n'y a rien a retenir, et rien a effacer.
     */
    fun toRememberAtOpening(current: RememberedFormula, own: RememberedFormula?): Boolean =
        current.pattern.isNotEmpty() && current != own

    /**
     * Une formule en cours de frappe et encore fausse ne se retient pas : la cible
     * garde la derniere qui marchait.
     */
    fun worthRemembering(pattern: String): Boolean =
        pattern.isEmpty() || RegexRuleEngine.compileOrNull(pattern) != null
}
