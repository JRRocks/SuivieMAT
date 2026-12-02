package com.scanlist.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.scanlist.app.domain.model.CompareSourceKind
import com.scanlist.app.domain.model.FolderKind
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ReferenceState
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.scan.RememberedFormula
import com.scanlist.app.domain.scan.ScanMemory

/**
 * Les entites Room servent directement de modeles metier.
 *
 * Choix assume pour un projet de cette taille : une couche de mapping
 * entite <-> modele ajouterait plusieurs centaines de lignes sans benefice,
 * la logique metier etant isolee dans domain/ (CompareEngine, RegexRuleEngine).
 */

@Entity(
    tableName = "folders",
    indices = [Index(value = ["name"], unique = true)],
)
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: FolderKind = FolderKind.SCAN,
    /** Dernier mode utilise : celui dans lequel le dossier se rouvre (decision 40). */
    val defaultScanMode: ScanMode = ScanMode.QR_CODE,
    val createdAt: Long,
    val updatedAt: Long,
    /**
     * Derniere formule utilisee dans ce dossier, mode par mode (decision 40) : la
     * formule d'extraction de l'OCR et son groupe capture, puis le filtre de
     * conformite des codes 2D et celui des codes-barres. Null tant que rien n'a ete
     * retenu pour ce mode. Une colonne par mode : changer de mode ne fait rien perdre.
     */
    val ocrPattern: String? = null,
    @ColumnInfo(defaultValue = "0") val ocrGroupIndex: Int = 0,
    val qrPattern: String? = null,
    val barcodePattern: String? = null,
) {
    /** Ce que le dossier a retenu : son dernier mode, et sa derniere formule dans chaque mode. */
    fun scanMemory(): ScanMemory = ScanMemory(
        mode = defaultScanMode,
        formulas = buildMap {
            ocrPattern?.let { put(ScanMode.OCR, RememberedFormula(it, ocrGroupIndex)) }
            qrPattern?.let { put(ScanMode.QR_CODE, RememberedFormula(it)) }
            barcodePattern?.let { put(ScanMode.BARCODE, RememberedFormula(it)) }
        },
    )
}

/**
 * Une ligne = un code.
 *
 * L'index unique (folderId, value) applique la regle "pas de doublon, par dossier"
 * au niveau du moteur SQL, pas du code applicatif.
 */
@Entity(
    tableName = "scan_items",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["folderId", "value"], unique = true),
        Index(value = ["folderId"]),
    ],
)
data class ScanItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val folderId: Long,
    /** Valeur normalisee : c'est la cle de deduplication et de comparaison. */
    val value: String,
    /** Texte brut avant application de la regex, pour tracer une lecture OCR. */
    val rawValue: String,
    val mode: ScanMode,
    /** EAN_13, CODE_128, QR_CODE... null en OCR. */
    val symbology: String? = null,
    /** Regex ayant produit la valeur, en mode OCR. */
    val regexRuleId: Long? = null,
    val scannedAt: Long,
    /**
     * Nom attribue a ce numero : qui detient le materiel (decision 36). Saisi a la main
     * ou importe d'un .csv, jamais par le scan ; null tant que personne n'est designe.
     */
    val assignedName: String? = null,
)

/** Formule regex saisie a la volee puis enregistree pour un futur scan OCR. */
@Entity(
    tableName = "regex_rules",
    indices = [Index(value = ["name"], unique = true)],
)
data class RegexRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val pattern: String,
    /** 0 = match complet, n = n-ieme groupe capturant. */
    val groupIndex: Int = 0,
    val createdAt: Long,
    val lastUsedAt: Long,
)

@Entity(tableName = "comparison_sessions")
data class ComparisonSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sourceKind: CompareSourceKind,
    /** Id du dossier local, ou nom du fichier .csv importe. */
    val sourceRef: String,
    /** Dossier unique ou la session a ete enregistree, null tant qu'elle ne l'est pas. */
    val resultFolderId: Long? = null,
    val createdAt: Long,
    /**
     * Dernier mode utilise pour scanner cette comparaison (decision 40). Null tant
     * qu'elle n'a pas ete scannee : le mode vient alors de son dossier d'origine, ou se
     * demande pour un fichier importe.
     */
    val scanMode: ScanMode? = null,
    /**
     * Derniere formule OCR de cette comparaison ; null tant qu'elle n'a pas la sienne,
     * celle de son dossier d'origine sert alors. Les codes s'y lisent sans filtre.
     */
    val ocrPattern: String? = null,
    @ColumnInfo(defaultValue = "0") val ocrGroupIndex: Int = 0,
) {
    /** Ce que la comparaison a retenu : son dernier mode, s'il y en a un, et sa formule OCR. */
    fun scanMemory(): ScanMemory = ScanMemory(
        mode = scanMode,
        formulas = buildMap {
            ocrPattern?.let { put(ScanMode.OCR, RememberedFormula(it, ocrGroupIndex)) }
        },
    )
}

@Entity(
    tableName = "reference_entries",
    foreignKeys = [
        ForeignKey(
            entity = ComparisonSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["sessionId", "value"], unique = true),
        Index(value = ["sessionId"]),
    ],
)
data class ReferenceEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val value: String,
    /** Colonne libre du CSV de reference (description du materiel). */
    val label: String? = null,
    val state: ReferenceState = ReferenceState.MISSING,
    val matchedAt: Long? = null,
)

/**
 * Une ligne du journal du suivi : un article est parti au nom de quelqu'un, ou est
 * rentre en stock (decision 38).
 *
 * Le journal ne se corrige pas et ne s'efface pas : une erreur se rattrape par le
 * mouvement inverse, et les deux lignes restent. L'article est designe par sa valeur et
 * non par l'identifiant de sa ligne : supprimer un numero du dossier ne doit pas
 * effacer ce qui lui est arrive. Le journal part seulement avec le dossier lui-meme.
 */
@Entity(
    tableName = "movements",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["folderId", "value"]),
        Index(value = ["folderId"]),
    ],
)
data class MovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val folderId: Long,
    /** Numero de l'article, tel qu'il est ecrit dans le dossier. */
    val value: String,
    val kind: MovementKind,
    /** La personne : celle qui percoit, ou celle qui rend. */
    val name: String,
    val movedAt: Long,
    val origin: MovementOrigin,
)

/** Ce qu'un mouvement change a une ligne du dossier, et les lignes de journal qui vont avec. */
data class HolderChange(
    val itemId: Long,
    /** Le nouveau detenteur ; null remet l'article en stock. */
    val holder: String?,
    val movements: List<MovementEntity>,
)

/** Projection d'un dossier enrichie de son nombre d'elements, pour la liste deroulante. */
data class FolderSummary(
    val id: Long,
    val name: String,
    val kind: FolderKind,
    val defaultScanMode: ScanMode,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(name = "itemCount") val itemCount: Int,
)
