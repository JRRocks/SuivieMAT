package com.scanlist.app.domain.model

/**
 * Mode de scan, choisi explicitement avant chaque session.
 *
 * Les modes sont mutuellement exclusifs et appliques au decodeur lui-meme
 * (BarcodeScannerOptions), pas au resultat : en mode [QR_CODE] un code-barres
 * present dans le champ n'est meme pas decode. C'est la garantie anti-erreur.
 *
 * [QR_CODE] couvre toute la famille 2D — QR Code, PDF417 (empile), Data Matrix,
 * Aztec — et [BARCODE] reste strictement lineaire : la frontiere 1D / 2D est ce qui
 * empeche une etiquette portant les deux de produire deux lignes pour un seul objet.
 * La constante garde son nom d'origine parce qu'elle est persistee telle quelle en
 * base (`Converters.scanModeToString`) : la renommer imposerait une migration aux
 * dossiers deja scannes. Seul son libelle d'affichage a suivi l'elargissement.
 */
enum class ScanMode(val label: String) {
    OCR("OCR"),
    QR_CODE("Code 2D"),
    BARCODE("Code-barres"),
    NFC("NFC/RFID"),
    ;

    companion object {
        fun fromNameOrNull(value: String?): ScanMode? =
            entries.firstOrNull { it.name == value }
    }
}

/** Nature d'un dossier : liste de scan simple ou resultat d'une session de comparaison. */
enum class FolderKind {
    SCAN,
    COMPARISON,
}

/** Origine de la liste de reference d'une session de comparaison. */
enum class CompareSourceKind {
    LOCAL_FOLDER,
    CSV_IMPORT,
}

/** Etat d'une entree de reference pendant une comparaison. */
enum class ReferenceState {
    MISSING,
    FOUND,
}

/**
 * Resultat de la confrontation d'une valeur scannee a la liste de reference.
 *
 * Code couleur impose par l'utilisateur, a ne pas modifier sans validation :
 * - [FOUND]    -> vert  : present dans la reference ET scanne
 * - [MISSING]  -> rouge : present dans la reference, jamais scanne
 * - [INTRUDER] -> gris  : scanne mais absent de la reference
 */
enum class MatchState(val label: String, val csvValue: String) {
    FOUND("Trouve", "TROUVE"),
    MISSING("Manquant", "MANQUANT"),
    INTRUDER("Intrus", "INTRUS"),
}

/**
 * Sens d'un mouvement du suivi (decision 38) : un article part au nom de quelqu'un, ou
 * rentre en stock. C'est aussi ce que fait un scan lance depuis l'ecran Suivi.
 *
 * Persistee sous son nom ; [csvValue] est ce que porte le fichier du journal.
 */
enum class MovementKind(val csvValue: String) {
    PERCEPTION("PERCEPTION"),
    REINTEGRATION("REINTEGRATION"),
    ;

    companion object {
        fun fromNameOrNull(value: String?): MovementKind? =
            entries.firstOrNull { it.name == value }
    }
}

/**
 * D'ou vient un mouvement : un scan, un nom pose a la main, ou un fichier de noms
 * importe. Garde en base pour pouvoir le dire un jour ; le fichier du journal ne le
 * porte pas.
 */
enum class MovementOrigin {
    SCAN,
    MANUAL,
    IMPORT,
}
