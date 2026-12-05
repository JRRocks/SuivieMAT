package com.scanlist.app.ui.navigation

import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.ScanMode
import java.net.URLEncoder

/**
 * Routes de navigation.
 *
 * Transcription de la hierarchie de menus specifiee par l'utilisateur. Depuis la
 * decision 28, le niveau MENU PRINCIPAL est porte par la barre de navigation du bas :
 * ses trois branches en sont les onglets, et l'application s'ouvre sur Nouveau scan.
 * Depuis la decision 30, l'onglet COMPARER montre directement les dossiers et les
 * imports .csv par date, chacun avec l'avancement de sa derniere comparaison.
 *
 * ```
 * BARRE DE NAVIGATION
 * |- DOSSIERS (liste deroulante)
 * |   |- Consulter -> Lancer la fonction Comparer
 * |   |- Exporter en .csv -> nom du fichier / preferences d'envoi
 * |   |- Reprendre le scan -> la camera, dans le dernier mode du dossier (decision 40)
 * |   |- Suivi (decision 38) -> l'etat du stock du dossier
 * |       |- Perception | Reintegration -> la camera, dans le dernier mode du dossier
 * |       |- Historique (bouton de l'en-tete)
 * |- COMPARER (dossiers et imports .csv ranges par date)
 * |   |- Importer un fichier .csv -> Lancer le scan (OCR | Code 2D | Code-barres | NFC/RFID)
 * |   |- un dossier               -> Lancer le scan (OCR | Code 2D | Code-barres | NFC/RFID)
 * |   |- Reprendre (sous une ligne deja comparee) -> la session, ou elle en etait
 * |- NOUVEAU SCAN (ecran d'ouverture)
 *     |- OCR | Code 2D | Code-barres | NFC/RFID
 * ```
 */
object Routes {

    // --- Branche Dossiers ---
    const val FOLDERS = "folders"
    const val FOLDER_ACTIONS = "folders/{folderId}/actions"
    const val FOLDER_DETAIL = "folders/{folderId}/detail"
    const val FOLDER_EXPORT = "folders/{folderId}/export"
    const val FOLDER_TRACKING = "folders/{folderId}/tracking"
    const val FOLDER_TRACKING_HISTORY = "folders/{folderId}/tracking/history"

    // --- Branche Comparer ---
    const val COMPARE_SOURCE = "compare/source"
    const val COMPARE_SESSION = "compare/{sessionId}/session"
    const val COMPARE_SCAN_MODE = "compare/{sessionId}/mode"

    // --- Branche Nouveau scan ---
    // Surtout pas "scan/..." : Navigation retient le premier ecran dont le modele de
    // route *correspond*, et "scan/new" correspondait a SCAN avec mode = "new". L'appli
    // s'ouvrait alors sur un scan Code 2D sans retour possible (corrige en 1.9). Le
    // test RoutesTest interdit qu'une route en avale une autre.
    const val NEW_SCAN_MODE = "new-scan"

    /**
     * Ecran de scan, unique pour les quatre modes et les trois contextes.
     *
     * [folderId] alimente une liste de scan ; [sessionId] alimente une comparaison.
     * Exactement l'un des deux est renseigne. Avec [tracking], le scan ne remplit pas le
     * dossier : il y deplace des articles, en perception ou en reintegration.
     */
    const val SCAN =
        "scan/{mode}?folderId={folderId}&sessionId={sessionId}&tracking={tracking}&holder={holder}"

    // --- Partage entre deux telephones (decisions 44 a 46) ---
    /** Le telephone qui envoie : un dossier ([folderId]) ou une comparaison ([sessionId]). */
    const val SHARE_SEND = "share/send?folderId={folderId}&sessionId={sessionId}"

    /** Le telephone qui recoit : depuis Dossiers ou Comparer, il accepte l'un ou l'autre. */
    const val SHARE_RECEIVE = "share/receive"

    // --- Reglages ---
    const val EMAIL_PREFS = "settings/email"

    const val ARG_FOLDER_ID = "folderId"
    const val ARG_SESSION_ID = "sessionId"
    const val ARG_MODE = "mode"

    /** Nom d'un [MovementKind], ou absent hors du suivi. */
    const val ARG_TRACKING = "tracking"

    /** Nom en cours d'une perception, quand l'ecran se rouvre dans un autre mode. */
    const val ARG_HOLDER = "holder"

    /** Valeur d'argument signifiant "non renseigne" (les arguments Long ne sont pas nullables). */
    const val NO_ID = -1L

    fun folderActions(folderId: Long) = "folders/$folderId/actions"

    fun folderDetail(folderId: Long) = "folders/$folderId/detail"

    fun folderExport(folderId: Long) = "folders/$folderId/export"

    fun folderTracking(folderId: Long) = "folders/$folderId/tracking"

    fun folderTrackingHistory(folderId: Long) = "folders/$folderId/tracking/history"

    fun shareFolder(folderId: Long) = "share/send?folderId=$folderId&sessionId=$NO_ID"

    fun shareSession(sessionId: Long) = "share/send?folderId=$NO_ID&sessionId=$sessionId"

    fun compareSession(sessionId: Long) = "compare/$sessionId/session"

    fun compareScanMode(sessionId: Long) = "compare/$sessionId/mode"

    /** Scan alimentant un dossier. */
    fun scanIntoFolder(mode: ScanMode, folderId: Long) =
        "scan/${mode.name}?folderId=$folderId&sessionId=$NO_ID"

    /** Scan alimentant une session de comparaison. */
    fun scanIntoSession(mode: ScanMode, sessionId: Long) =
        "scan/${mode.name}?folderId=$NO_ID&sessionId=$sessionId"

    /** Scan du suivi : perception ou reintegration des articles d'un dossier. */
    fun scanTracking(mode: ScanMode, folderId: Long, kind: MovementKind) =
        "scan/${mode.name}?folderId=$folderId&sessionId=$NO_ID&tracking=${kind.name}"

    /** Nouveau scan : le dossier sera cree au premier code capture. */
    fun scanNew(mode: ScanMode) = "scan/${mode.name}?folderId=$NO_ID&sessionId=$NO_ID"

    /**
     * Le meme scan, rouvert dans un autre mode (decision 40) : le dossier, la
     * comparaison et le sens du suivi sont gardes, ainsi que le nom en cours d'une
     * perception.
     */
    fun scanAgain(
        mode: ScanMode,
        folderId: Long,
        sessionId: Long,
        tracking: MovementKind?,
        holder: String?,
    ): String {
        val kind = tracking?.let { "&tracking=${it.name}" }.orEmpty()
        // Encode en pourcentage, espaces compris : Navigation ne lit pas « + » comme
        // un espace, et un nom porte des espaces et des accents.
        val name = holder
            ?.let { "&holder=" + URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
            .orEmpty()
        return "scan/${mode.name}?folderId=$folderId&sessionId=$sessionId$kind$name"
    }
}
