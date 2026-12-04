package com.scanlist.app

import com.scanlist.app.domain.regex.RegexRuleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegexRuleEngineTest {

    @Test
    fun `une formule correcte est validee`() {
        assertTrue(RegexRuleEngine.validate("BAT-\\d{4}") is RegexRuleEngine.Validation.Valid)
    }

    @Test
    fun `une formule vide est refusee`() {
        assertTrue(RegexRuleEngine.validate("   ") is RegexRuleEngine.Validation.Invalid)
    }

    @Test
    fun `une formule syntaxiquement invalide est refusee sans lever d exception`() {
        assertTrue(RegexRuleEngine.validate("BAT-[0-9") is RegexRuleEngine.Validation.Invalid)
        assertNull(RegexRuleEngine.compileOrNull("BAT-[0-9"))
    }

    // ------------------------------------- Messages d'erreur en francais

    private fun messageFor(pattern: String): String =
        (RegexRuleEngine.validate(pattern) as RegexRuleEngine.Validation.Invalid).message

    @Test
    fun `un crochet non ferme est signale en francais avec sa position`() {
        val message = messageFor("BAT-[0-9")

        assertEquals("Erreur : crochet ] manquant (position 7)", message)
    }

    @Test
    fun `une parenthese non fermee est signalee en francais`() {
        assertTrue(messageFor("(BAT").contains("parenthèse ) manquante"))
    }

    @Test
    fun `une parenthese en trop est signalee en francais`() {
        assertTrue(messageFor("BAT)").contains("parenthèse ) en trop"))
    }

    @Test
    fun `un quantificateur en tete de formule est signale en francais`() {
        // La JVM classe ce cas en "Dangling meta character", pas en repetition.
        assertTrue(messageFor("*BAT").contains("caractère spécial mal placé"))
    }

    @Test
    fun `une accolade non fermee est signalee en francais`() {
        assertTrue(messageFor("BAT{2").contains("accolade } manquante"))
    }

    @Test
    fun `aucun message d erreur ne contient de texte anglais de la JVM`() {
        val formulesCassees = listOf("BAT-[0-9", "(BAT", "BAT)", "*BAT", "BAT{2", "\\p{Inconnu}")

        formulesCassees.forEach { formule ->
            val message = messageFor(formule)
            assertTrue(
                "Message non traduit pour \"$formule\" : $message",
                message.startsWith("Erreur : "),
            )
            listOf("Unclosed", "Unmatched", "Missing", "Illegal", "Dangling", "Unknown")
                .forEach { motAnglais ->
                    assertTrue(
                        "Anglais residuel dans : $message",
                        !message.contains(motAnglais),
                    )
                }
        }
    }

    @Test
    fun `une formule vide a son propre message`() {
        assertEquals("Formule vide", messageFor("   "))
    }

    @Test
    fun `chaque correspondance produit une valeur distincte`() {
        val texte = "Etiquette BAT-0001 puis BAT-0002 et enfin BAT-0003"

        val valeurs = RegexRuleEngine.extract(texte, "BAT-\\d{4}")

        assertEquals(listOf("BAT-0001", "BAT-0002", "BAT-0003"), valeurs)
    }

    @Test
    fun `le groupe capturant demande est extrait`() {
        val valeurs = RegexRuleEngine.extract("SN: AB1234 / SN: CD5678", "SN:\\s*(\\w+)", groupIndex = 1)

        assertEquals(listOf("AB1234", "CD5678"), valeurs)
    }

    // ------------------------------- Les parentheses gardent leur contenu (decision 42)

    private val formuleLettreChiffres = """\b(M)\s*(\d{4})\b"""

    @Test
    fun `Tout garde ce qui est entre parentheses, mis bout a bout`() {
        val valeurs = RegexRuleEngine.extract("CARTE M 4821 et CARTE M7305", formuleLettreChiffres)

        assertEquals(listOf("M4821", "M7305"), valeurs)
    }

    @Test
    fun `la meme etiquette lue avec et sans espace ne donne qu une ligne`() {
        val valeurs = RegexRuleEngine.extract("M 4821 ... M4821", formuleLettreChiffres)

        assertEquals(listOf("M4821"), valeurs)
    }

    @Test
    fun `sans parenthese, Tout garde toute la correspondance, espace compris`() {
        assertEquals(listOf("M 4821"), RegexRuleEngine.extract("CARTE M 4821", """\bM\s*\d{4}\b"""))
    }

    @Test
    fun `un groupe non capturant ne compte pas comme des parentheses a garder`() {
        val valeurs = RegexRuleEngine.extract("M 4821 / P7305", """\b(?:M|P)\s*\d{4}\b""")

        assertEquals(listOf("M 4821", "P7305"), valeurs)
    }

    @Test
    fun `un groupe choisi garde son seul morceau, comme avant`() {
        val texte = "CARTE M 4821 et CARTE M7305"

        assertEquals(listOf("M"), RegexRuleEngine.extract(texte, formuleLettreChiffres, groupIndex = 1))
        assertEquals(listOf("4821", "7305"), RegexRuleEngine.extract(texte, formuleLettreChiffres, groupIndex = 2))
    }

    @Test
    fun `des parentheses imbriquees ne comptent qu une fois`() {
        // Le groupe 1 contient les deux autres : lui seul est garde, sans rien doubler.
        val valeurs = RegexRuleEngine.extract("M 4821 / M7305", """\b((M)\s*(\d{4}))\b""")

        assertEquals(listOf("M 4821", "M7305"), valeurs)
    }

    @Test
    fun `des groupes voisins apres un groupe imbrique sont gardes`() {
        val valeurs = RegexRuleEngine.extract("REF AB-12 / 345", """((A)B)-(\d{2})\s*/\s*(\d{3})""")

        assertEquals(listOf("AB12345"), valeurs)
    }

    @Test
    fun `une partie facultative qui n a rien capture est sautee`() {
        val valeurs = RegexRuleEngine.extract("4821 puis M7305", """\b(M)?\s*(\d{4})\b""")

        assertEquals(listOf("4821", "M7305"), valeurs)
    }

    @Test
    fun `une lecture dont aucune parenthese n a rien capture ne donne rien`() {
        // Regle du projet : sur erreur, ne rien faire. Rien a garder, rien d'enregistre.
        assertEquals(emptyList<String>(), RegexRuleEngine.extract("CARTE 4821", """\b(M|P)?\d{4}\b"""))
    }

    @Test
    fun `des parentheses posees pour un ou ne gardent que leur contenu`() {
        // Le revers accepte par l'utilisateur avec la decision 42 : un « ou » qui ne doit
        // pas compter s'ecrit (?:...).
        assertEquals(listOf("M"), RegexRuleEngine.extract("M4821", """\b(M|P)\d{4}\b"""))
        assertEquals(listOf("M4821"), RegexRuleEngine.extract("M4821", """\b(?:M|P)\d{4}\b"""))
    }

    @Test
    fun `une meme valeur lue deux fois dans l image ne cree qu une ligne`() {
        val valeurs = RegexRuleEngine.extract("BAT-0001 ... BAT-0001", "BAT-\\d{4}")

        assertEquals(listOf("BAT-0001"), valeurs)
    }

    @Test
    fun `les espaces parasites de l OCR sont normalises`() {
        val valeurs = RegexRuleEngine.extract("  BAT   0001  ", "BAT\\s+\\d{4}")

        assertEquals(listOf("BAT 0001"), valeurs)
    }

    @Test
    fun `une formule invalide ne remonte aucune erreur et ne capture rien`() {
        assertEquals(emptyList<String>(), RegexRuleEngine.extract("BAT-0001", "BAT-[0-9"))
    }

    @Test
    fun `un texte vide ne capture rien`() {
        assertEquals(emptyList<String>(), RegexRuleEngine.extract("   ", "\\w+"))
    }

    @Test
    fun `une formule trop large est neutralisee par le garde-fou`() {
        val texte = "a ".repeat(RegexRuleEngine.MAX_MATCHES_PER_FRAME + 10)

        assertEquals(emptyList<String>(), RegexRuleEngine.extract(texte, "a"))
    }

    @Test
    fun `un groupe absent d une correspondance ne bloque pas les suivantes`() {
        // Le groupe 1 n'est capture que pour la seconde correspondance.
        val valeurs = RegexRuleEngine.extract("REF / REF-9", "REF(?:-(\\d))?", groupIndex = 1)

        assertEquals(listOf("9"), valeurs)
    }

    @Test
    fun `capturingGroupCount compte les groupes de la formule`() {
        assertEquals(2, RegexRuleEngine.capturingGroupCount("(\\w+)-(\\d+)"))
        assertEquals(0, RegexRuleEngine.capturingGroupCount("BAT-[0-9"))
    }

    @Test
    fun `capturingGroupCount ignore les groupes non capturants`() {
        assertEquals(1, RegexRuleEngine.capturingGroupCount("(?:REF-)?(\\d+)"))
    }

    // ---------------------------------------------------------- Texte reel d'OCR

    /**
     * ML Kit restitue le texte bloc par bloc, separes par des retours a la ligne.
     * C'est la forme exacte de ce qui arrive dans [RegexRuleEngine.extract] en phase 5.
     */
    private val etiquetteLue = """
        ACME POWER SYSTEMS
        Batterie Li-Ion 48V
        S/N: BAT-2024-0117
        Fabrication 03/2024
        CE  RoHS
    """.trimIndent()

    @Test
    fun `une formule ciblee extrait le marquage au milieu du bruit de l etiquette`() {
        val valeurs = RegexRuleEngine.extract(etiquetteLue, "BAT-\\d{4}-\\d{4}")

        assertEquals(listOf("BAT-2024-0117"), valeurs)
    }

    @Test
    fun `un groupe capturant isole le numero de serie sans son prefixe`() {
        val valeurs = RegexRuleEngine.extract(etiquetteLue, "S/N:\\s*(\\S+)", groupIndex = 1)

        assertEquals(listOf("BAT-2024-0117"), valeurs)
    }

    @Test
    fun `une formule trop large ramene aussi le bruit, ce que l apercu doit montrer`() {
        val valeurs = RegexRuleEngine.extract(etiquetteLue, "\\d{4}")

        // L'annee de fabrication passe au filtre, et le 2024 du numero de serie est
        // dedoublonne. C'est precisement ce que l'utilisateur doit voir dans l'apercu
        // avant d'armer la capture.
        assertEquals(listOf("2024", "0117"), valeurs)
    }

    @Test
    fun `le point ne traverse pas les retours a la ligne des blocs OCR`() {
        val valeurs = RegexRuleEngine.extract(etiquetteLue, "SYSTEMS.*Batterie")

        assertEquals(emptyList<String>(), valeurs)
    }

    @Test
    fun `plusieurs etiquettes dans la meme image donnent une valeur chacune`() {
        val deuxEtiquettes = "S/N: BAT-2024-0117\nS/N: BAT-2024-0118"

        val valeurs = RegexRuleEngine.extract(deuxEtiquettes, "BAT-\\d{4}-\\d{4}")

        assertEquals(listOf("BAT-2024-0117", "BAT-2024-0118"), valeurs)
    }

    // ---------------------------------------- Conformite (QR Code, code-barres)

    @Test
    fun `l absence de formule accepte n importe quelle valeur`() {
        assertTrue(RegexRuleEngine.conforms("BAT-0001", regex = null))
        assertTrue(RegexRuleEngine.conforms("", regex = null))
    }

    @Test
    fun `une valeur qui correspond en totalite est conforme`() {
        assertTrue(RegexRuleEngine.conforms("8412345678901", RegexRuleEngine.compileOrNull("\\d{13}")))
    }

    @Test
    fun `une valeur qui ne correspond qu en partie n est pas conforme`() {
        // A la difference de extract, conforms exige la correspondance totale : un
        // code-barres plus long que la formule n'est pas un fragment valide.
        assertFalse(
            RegexRuleEngine.conforms("8412345678901X", RegexRuleEngine.compileOrNull("\\d{13}")),
        )
    }

    @Test
    fun `la conformite est verifiee sur la valeur normalisee`() {
        assertTrue(
            RegexRuleEngine.conforms("  BAT-0001  ", RegexRuleEngine.compileOrNull("BAT-\\d{4}")),
        )
    }
}
