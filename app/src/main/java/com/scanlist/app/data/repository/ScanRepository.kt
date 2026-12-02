package com.scanlist.app.data.repository

import com.scanlist.app.data.db.dao.FolderDao
import com.scanlist.app.data.db.dao.MovementDao
import com.scanlist.app.data.db.dao.ScanItemDao
import com.scanlist.app.data.db.entity.HolderChange
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.model.ScanValue
import com.scanlist.app.domain.names.AssignedName
import com.scanlist.app.domain.names.NameImport
import com.scanlist.app.domain.names.NameImportPlan
import com.scanlist.app.domain.names.NameRow
import com.scanlist.app.domain.names.NamedItem
import com.scanlist.app.domain.tracking.NameChangeMovements
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

/** Issue de l'enregistrement d'une capture. */
sealed interface ScanRecordResult {

    /** Nouvelle ligne creee. */
    data class Saved(val id: Long, val value: String) : ScanRecordResult

    /** Deja present dans ce dossier : rien n'est ecrit, l'utilisateur est prevenu. */
    data class Duplicate(val value: String) : ScanRecordResult

    /** Valeur vide ou illisible : ne rien faire. */
    data object Ignored : ScanRecordResult
}

@Singleton
class ScanRepository @Inject constructor(
    private val scanItemDao: ScanItemDao,
    private val folderDao: FolderDao,
    private val movementDao: MovementDao,
) {

    fun observeItems(folderId: Long): Flow<List<ScanItemEntity>> =
        scanItemDao.observeByFolder(folderId)

    fun observeCount(folderId: Long): Flow<Int> = scanItemDao.observeCount(folderId)

    suspend fun getItems(folderId: Long): List<ScanItemEntity> = scanItemDao.getByFolder(folderId)

    suspend fun getValues(folderId: Long): List<String> = scanItemDao.getValues(folderId)

    /**
     * Enregistre une capture.
     *
     * La deduplication n'est pas testee avant insertion : l'index unique
     * (folderId, value) tranche en une seule requete, ce qui evite toute course entre
     * deux frames analysees coup sur coup. Une collision renvoie -1.
     */
    suspend fun record(
        folderId: Long,
        rawValue: String,
        mode: ScanMode,
        symbology: String? = null,
        regexRuleId: Long? = null,
        scannedAt: Long = System.currentTimeMillis(),
    ): ScanRecordResult {
        val value = ScanValue.normalize(rawValue)
        if (value.isEmpty()) return ScanRecordResult.Ignored

        val id = scanItemDao.insertIgnore(
            ScanItemEntity(
                folderId = folderId,
                value = value,
                rawValue = rawValue,
                mode = mode,
                symbology = symbology,
                regexRuleId = regexRuleId,
                scannedAt = scannedAt,
            ),
        )
        return if (id == -1L) {
            ScanRecordResult.Duplicate(value)
        } else {
            folderDao.touch(folderId, scannedAt)
            ScanRecordResult.Saved(id, value)
        }
    }

    /**
     * Enregistre toutes les valeurs detectees dans une meme image.
     *
     * Chaque code produit sa propre ligne ; l'ordre des resultats suit celui des
     * valeurs fournies, pour que l'appelant sache lesquelles etaient des doublons.
     */
    suspend fun recordAll(
        folderId: Long,
        rawValues: List<String>,
        mode: ScanMode,
        symbologies: List<String?> = emptyList(),
        regexRuleId: Long? = null,
        scannedAt: Long = System.currentTimeMillis(),
    ): List<ScanRecordResult> = rawValues.mapIndexed { index, raw ->
        record(
            folderId = folderId,
            rawValue = raw,
            mode = mode,
            symbology = symbologies.getOrNull(index),
            regexRuleId = regexRuleId,
            scannedAt = scannedAt,
        )
    }

    suspend fun delete(item: ScanItemEntity) {
        scanItemDao.delete(item)
        folderDao.touch(item.folderId, System.currentTimeMillis())
    }

    /**
     * Remet en base une ligne tout juste supprimee, pour l'annulation.
     *
     * L'identifiant d'origine est conserve : la ligne reprend sa place exacte plutot
     * que de reapparaitre en fin de liste. Si la valeur a ete rescannee entre-temps,
     * l'index unique la refuse et l'annulation ne fait rien — le doublon reste exclu.
     */
    suspend fun restore(item: ScanItemEntity): Boolean {
        val id = scanItemDao.insertIgnore(item)
        if (id != -1L) folderDao.touch(item.folderId, System.currentTimeMillis())
        return id != -1L
    }

    /**
     * Attribue un nom a une ligne ; un nom vide le retire. Le nom est mis en forme ici,
     * a l'ecriture, comme les valeurs : la saisie et l'import produisent la meme chaine.
     *
     * Depuis la decision 38, ce nom est celui qui detient l'article : le poser ou le
     * retirer a la main est un mouvement, ecrit au journal avec lui.
     */
    suspend fun assignName(item: ScanItemEntity, rawName: String?) {
        val name = AssignedName.normalize(rawName)
        if (name == item.assignedName) return
        val now = System.currentTimeMillis()
        movementDao.move(
            holderChange(
                folderId = item.folderId,
                itemId = item.id,
                value = item.value,
                oldName = item.assignedName,
                newName = name,
                origin = MovementOrigin.MANUAL,
                at = now,
            ),
        )
        folderDao.touch(item.folderId, now)
    }

    /**
     * Les noms deja saisis, tous dossiers confondus : ceux qui detiennent un article, et
     * ceux du journal — une personne qui a tout rendu reste proposee a la saisie.
     */
    fun observeAssignedNames(): Flow<List<String>> =
        combine(scanItemDao.observeAssignedNames(), movementDao.observeNames()) { held, logged ->
            (held + logged).distinct()
        }

    /** Ce qu'un import de noms ferait a ce dossier, sans rien ecrire. */
    suspend fun planNameImport(folderId: Long, rows: List<NameRow>): NameImportPlan =
        NameImport.plan(
            scanItemDao.getByFolder(folderId).map { NamedItem(it.id, it.value, it.assignedName) },
            rows,
        )

    /**
     * Ecrit les noms d'un plan deja montre a l'utilisateur, et leurs mouvements au
     * journal, d'un seul tenant. Renvoie le nombre de noms poses.
     */
    suspend fun applyNameImport(folderId: Long, plan: NameImportPlan): Int {
        if (!plan.hasChanges) return 0
        val now = System.currentTimeMillis()
        val changes = plan.changes.map { change ->
            holderChange(
                folderId = folderId,
                itemId = change.itemId,
                value = change.value,
                oldName = change.oldName,
                newName = change.newName,
                origin = MovementOrigin.IMPORT,
                at = now,
            )
        }
        movementDao.moveAll(changes)
        folderDao.touch(folderId, now)
        return changes.size
    }

    private fun holderChange(
        folderId: Long,
        itemId: Long,
        value: String,
        oldName: String?,
        newName: String?,
        origin: MovementOrigin,
        at: Long,
    ) = HolderChange(
        itemId = itemId,
        holder = newName,
        movements = NameChangeMovements.of(oldName, newName).map { draft ->
            MovementEntity(
                folderId = folderId,
                value = value,
                kind = draft.kind,
                name = draft.name,
                movedAt = at,
                origin = origin,
            )
        },
    )

    suspend fun clearFolder(folderId: Long) {
        scanItemDao.deleteByFolder(folderId)
        folderDao.touch(folderId, System.currentTimeMillis())
    }
}
