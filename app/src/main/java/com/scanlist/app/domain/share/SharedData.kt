package com.scanlist.app.domain.share

import com.scanlist.app.domain.model.FolderKind
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ReferenceState
import com.scanlist.app.domain.model.ScanMode

/**
 * Ce qui passe d'un telephone a l'autre (decisions 44 a 46) : un dossier entier, ou une
 * comparaison partagee depuis Comparer.
 *
 * Pas d'identifiant de base de donnees ici : ceux d'un telephone ne veulent rien dire
 * sur l'autre. Un article se designe par sa valeur, comme dans le journal.
 */
sealed interface SharedPayload {
    val name: String

    data class Folder(val folder: SharedFolder) : SharedPayload {
        override val name: String get() = folder.name
    }

    data class Comparison(val comparison: SharedComparison) : SharedPayload {
        override val name: String get() = comparison.name
    }
}

/** Un dossier entier : ses numeros, leurs noms, son journal, son mode et ses formules. */
data class SharedFolder(
    val name: String,
    val kind: FolderKind,
    val defaultScanMode: ScanMode,
    val createdAt: Long,
    val ocrPattern: String?,
    val ocrGroupIndex: Int,
    val qrPattern: String?,
    val barcodePattern: String?,
    val items: List<SharedItem>,
    val movements: List<SharedMovement>,
) {
    /** La formule retenue pour le mode du dossier, celle que le resume annonce. */
    val hasFormulaForMode: Boolean
        get() = when (defaultScanMode) {
            ScanMode.OCR -> ocrPattern != null
            ScanMode.QR_CODE -> qrPattern != null
            ScanMode.BARCODE -> barcodePattern != null
            ScanMode.NFC -> false
        }
}

data class SharedItem(
    val value: String,
    val rawValue: String,
    val mode: ScanMode,
    val symbology: String?,
    val scannedAt: Long,
    val assignedName: String?,
)

data class SharedMovement(
    val value: String,
    val kind: MovementKind,
    val name: String,
    val movedAt: Long,
    val origin: MovementOrigin,
)

/** Une comparaison : sa liste, avec ses rouges et ses verts, son mode et sa formule. */
data class SharedComparison(
    val name: String,
    val createdAt: Long,
    val scanMode: ScanMode?,
    val ocrPattern: String?,
    val ocrGroupIndex: Int,
    val references: List<SharedReference>,
) {
    val foundCount: Int get() = references.count { it.state == ReferenceState.FOUND }
}

data class SharedReference(
    val value: String,
    val label: String?,
    val state: ReferenceState,
    val matchedAt: Long?,
)
