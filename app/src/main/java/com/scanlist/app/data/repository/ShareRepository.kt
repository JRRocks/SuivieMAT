package com.scanlist.app.data.repository

import com.scanlist.app.data.csv.FolderCsv
import com.scanlist.app.data.db.dao.ComparisonDao
import com.scanlist.app.data.db.dao.FolderDao
import com.scanlist.app.data.db.dao.MovementDao
import com.scanlist.app.data.db.dao.ScanItemDao
import com.scanlist.app.data.db.dao.ShareDao
import com.scanlist.app.data.db.entity.ComparisonSessionEntity
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ReferenceEntryEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.domain.model.CompareSourceKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.model.ScanValue
import com.scanlist.app.domain.names.AssignedName
import com.scanlist.app.domain.share.ComparisonMerge
import com.scanlist.app.domain.share.ComparisonMergePlan
import com.scanlist.app.domain.share.FolderMerge
import com.scanlist.app.domain.share.FolderMergePlan
import com.scanlist.app.domain.share.LocalItem
import com.scanlist.app.domain.share.LocalReference
import com.scanlist.app.domain.share.SharedComparison
import com.scanlist.app.domain.share.SharedFolder
import com.scanlist.app.domain.share.SharedItem
import com.scanlist.app.domain.share.SharedMovement
import com.scanlist.app.domain.share.SharedPayload
import com.scanlist.app.domain.share.SharedReference
import com.scanlist.app.domain.tracking.NameChangeMovements
import javax.inject.Inject
import javax.inject.Singleton

/** Ou s'ouvre ce qui vient d'arriver : la fiche d'un dossier, ou une comparaison. */
sealed interface ShareDestination {
    data class Folder(val folderId: Long) : ShareDestination
    data class Comparison(val sessionId: Long) : ShareDestination
}

/**
 * Ce que le telephone qui recoit montre avant d'ecrire (decision 44) : le contenu recu,
 * et, si le nom existe deja, ce que donnerait une fusion.
 */
sealed interface ShareArrival {
    data class Folder(
        val folder: SharedFolder,
        /** Le dossier du meme nom, s'il existe. */
        val existingId: Long?,
        /** Le nom que prendrait le nouveau dossier : « Batteries (2) » si le nom est pris. */
        val newName: String,
        val merge: FolderMergePlan?,
    ) : ShareArrival

    data class Comparison(
        val comparison: SharedComparison,
        val existingId: Long?,
        val newName: String,
        val merge: ComparisonMergePlan?,
    ) : ShareArrival
}

/** Le resume d'un fichier .csv avant de l'importer comme dossier. */
data class FolderImportReview(
    val fileName: String,
    val folderName: String,
    val rows: List<FolderCsv.Row>,
    val itemCount: Int,
    val namedCount: Int,
)

/**
 * Le dossier ou la comparaison qui part, et ce qui arrive : d'un autre telephone
 * (decisions 44 a 46) ou d'un fichier .csv importe dans l'onglet Dossiers.
 *
 * Toute ecriture passe par [ShareDao], d'un seul tenant. Les noms y sont poses avec les
 * lignes de journal qui les expliquent, comme partout ailleurs.
 */
@Singleton
class ShareRepository @Inject constructor(
    private val folderDao: FolderDao,
    private val scanItemDao: ScanItemDao,
    private val movementDao: MovementDao,
    private val comparisonDao: ComparisonDao,
    private val shareDao: ShareDao,
    private val folderRepository: FolderRepository,
) {

    // ------------------------------------------------------------------ ce qui part

    suspend fun outgoingFolder(folderId: Long): SharedPayload.Folder? {
        val folder = folderDao.getById(folderId) ?: return null
        val items = scanItemDao.getByFolder(folderId).sortedBy { it.id }
        val movements = movementDao.getByFolder(folderId)
        return SharedPayload.Folder(
            SharedFolder(
                name = folder.name,
                kind = folder.kind,
                defaultScanMode = folder.defaultScanMode,
                createdAt = folder.createdAt,
                ocrPattern = folder.ocrPattern,
                ocrGroupIndex = folder.ocrGroupIndex,
                qrPattern = folder.qrPattern,
                barcodePattern = folder.barcodePattern,
                items = items.map { item ->
                    SharedItem(item.value, item.rawValue, item.mode, item.symbology, item.scannedAt, item.assignedName)
                },
                movements = movements.map { move ->
                    SharedMovement(move.value, move.kind, move.name, move.movedAt, move.origin)
                },
            ),
        )
    }

    suspend fun outgoingComparison(sessionId: Long): SharedPayload.Comparison? {
        val session = comparisonDao.getSession(sessionId) ?: return null
        val references = comparisonDao.getReferences(sessionId)
        return SharedPayload.Comparison(
            SharedComparison(
                name = session.name,
                createdAt = session.createdAt,
                scanMode = session.scanMode,
                ocrPattern = session.ocrPattern,
                ocrGroupIndex = session.ocrGroupIndex,
                references = references.map { ref -> SharedReference(ref.value, ref.label, ref.state, ref.matchedAt) },
            ),
        )
    }

    // ------------------------------------------------------------------ ce qui arrive

    /** Le resume a montrer avant d'ecrire : rien n'est encore touche. */
    suspend fun arrival(payload: SharedPayload): ShareArrival = when (payload) {
        is SharedPayload.Folder -> {
            val incoming = payload.folder
            val existingId = shareDao.findFolderId(incoming.name)
            val merge = existingId?.let { id ->
                FolderMerge.plan(
                    localItems = scanItemDao.getByFolder(id).map { LocalItem(it.id, it.value, it.assignedName) },
                    localMovements = movementDao.getByFolder(id).map {
                        SharedMovement(it.value, it.kind, it.name, it.movedAt, it.origin)
                    },
                    incoming = incoming,
                )
            }
            ShareArrival.Folder(incoming, existingId, folderRepository.uniqueName(incoming.name), merge)
        }

        is SharedPayload.Comparison -> {
            val incoming = payload.comparison
            val existingId = shareDao.findSessionId(incoming.name)
            val merge = existingId?.let { id ->
                ComparisonMerge.plan(
                    comparisonDao.getReferences(id).map { LocalReference(it.value, it.state) },
                    incoming,
                )
            }
            ShareArrival.Comparison(incoming, existingId, uniqueSessionName(incoming.name), merge)
        }
    }

    /** « Nouveau dossier » (ou nouvelle comparaison) : une copie a cote, rien d'existant n'est touche. */
    suspend fun receiveAsNew(arrival: ShareArrival): ShareDestination {
        val now = System.currentTimeMillis()
        return when (arrival) {
            is ShareArrival.Folder -> {
                val incoming = arrival.folder
                val folderId = shareDao.createFolder(
                    folder = FolderEntity(
                        name = folderRepository.uniqueName(incoming.name),
                        kind = incoming.kind,
                        defaultScanMode = incoming.defaultScanMode,
                        createdAt = incoming.createdAt,
                        // Il vient d'arriver : il monte en tete des listes par date.
                        updatedAt = now,
                        ocrPattern = incoming.ocrPattern,
                        ocrGroupIndex = incoming.ocrGroupIndex,
                        qrPattern = incoming.qrPattern,
                        barcodePattern = incoming.barcodePattern,
                    ),
                    items = incoming.items.map { it.toEntity() },
                    movements = incoming.movements.map { it.toEntity() },
                )
                ShareDestination.Folder(folderId)
            }

            is ShareArrival.Comparison -> {
                val incoming = arrival.comparison
                val sessionId = shareDao.createComparison(
                    session = ComparisonSessionEntity(
                        name = uniqueSessionName(incoming.name),
                        // Sans dossier sur ce telephone : elle s'affiche seule dans
                        // Comparer, comme une comparaison dont le dossier a disparu.
                        sourceKind = CompareSourceKind.LOCAL_FOLDER,
                        sourceRef = "",
                        createdAt = now,
                        scanMode = incoming.scanMode,
                        ocrPattern = incoming.ocrPattern,
                        ocrGroupIndex = incoming.ocrGroupIndex,
                    ),
                    references = incoming.references.map { ref ->
                        ReferenceEntryEntity(
                            sessionId = 0,
                            value = ScanValue.normalize(ref.value),
                            label = ref.label,
                            state = ref.state,
                            matchedAt = ref.matchedAt,
                        )
                    },
                )
                ShareDestination.Comparison(sessionId)
            }
        }
    }

    /** « Fusionner » : le plan deja montre, ecrit d'un seul tenant dans l'existant. */
    suspend fun merge(arrival: ShareArrival): ShareDestination? {
        val now = System.currentTimeMillis()
        return when (arrival) {
            is ShareArrival.Folder -> {
                val folderId = arrival.existingId ?: return null
                val plan = arrival.merge ?: return null
                shareDao.mergeFolder(
                    folderId = folderId,
                    items = plan.newItems.map { it.toEntity() },
                    movements = plan.newMovements.map { it.toEntity() },
                    holders = plan.holderUpdates.map { it.itemId to it.holder },
                    at = now,
                )
                ShareDestination.Folder(folderId)
            }

            is ShareArrival.Comparison -> {
                val sessionId = arrival.existingId ?: return null
                val plan = arrival.merge ?: return null
                shareDao.mergeComparison(sessionId, plan.turnedGreen.map { it.value to it.matchedAt })
                ShareDestination.Comparison(sessionId)
            }
        }
    }

    // ------------------------------------------------------------------ fichier .csv

    /** Le resume d'un fichier lu, avant d'ecrire : le nom que prendra le dossier, ses comptes. */
    suspend fun reviewCsv(fileName: String, rows: List<FolderCsv.Row>): FolderImportReview {
        val distinct = rows.distinctBy { ScanValue.normalize(it.value) }.filter { ScanValue.normalize(it.value).isNotEmpty() }
        return FolderImportReview(
            fileName = fileName,
            folderName = folderRepository.uniqueName(folderNameOf(fileName)),
            rows = rows,
            itemCount = distinct.size,
            namedCount = distinct.count { AssignedName.normalize(it.name) != null },
        )
    }

    /**
     * Le fichier devient un nouveau dossier (decision 44, Q1) : ses numeros, et ses noms
     * poses avec leur ligne de journal, comme « Importer des noms ». Le mode est celui que
     * le fichier porte le plus souvent, sinon Code 2D, que la pastille changera.
     */
    suspend fun importCsv(review: FolderImportReview): Long {
        val now = System.currentTimeMillis()
        val mode = review.rows.mapNotNull { it.mode }
            .groupingBy { it }.eachCount()
            .maxByOrNull { it.value }?.key ?: ScanMode.QR_CODE
        val seen = HashSet<String>()
        val items = review.rows.mapNotNull { row ->
            val value = ScanValue.normalize(row.value)
            if (value.isEmpty() || !seen.add(value)) {
                null
            } else {
                ScanItemEntity(
                    folderId = 0,
                    value = value,
                    rawValue = row.value.trim(),
                    mode = row.mode ?: mode,
                    symbology = row.symbology,
                    scannedAt = row.scannedAt ?: now,
                    assignedName = AssignedName.normalize(row.name),
                )
            }
        }
        val movements = items.flatMap { item ->
            NameChangeMovements.of(null, item.assignedName).map { draft ->
                MovementEntity(
                    folderId = 0,
                    value = item.value,
                    kind = draft.kind,
                    name = draft.name,
                    movedAt = now,
                    origin = MovementOrigin.IMPORT,
                )
            }
        }
        return shareDao.createFolder(
            folder = FolderEntity(
                name = folderRepository.uniqueName(folderNameOf(review.fileName)),
                defaultScanMode = mode,
                createdAt = now,
                updatedAt = now,
            ),
            items = items,
            movements = movements,
        )
    }

    private suspend fun uniqueSessionName(base: String): String {
        if (shareDao.findSessionId(base) == null) return base
        var suffix = 2
        while (shareDao.findSessionId("$base ($suffix)") != null) suffix++
        return "$base ($suffix)"
    }

    private fun SharedItem.toEntity() = ScanItemEntity(
        folderId = 0,
        value = ScanValue.normalize(value),
        rawValue = rawValue,
        mode = mode,
        symbology = symbology,
        scannedAt = scannedAt,
        assignedName = assignedName,
    )

    private fun SharedMovement.toEntity() = MovementEntity(
        folderId = 0,
        value = value,
        kind = kind,
        name = name,
        movedAt = movedAt,
        origin = origin,
    )

    companion object {
        /** « inventaire-magasin.csv » donne « inventaire-magasin ». */
        fun folderNameOf(fileName: String): String =
            fileName.trim().replace(Regex("\\.(csv|txt)$", RegexOption.IGNORE_CASE), "").trim().ifEmpty { "Import" }
    }
}
