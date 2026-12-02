package com.scanlist.app.data.repository

import com.scanlist.app.data.db.dao.FolderDao
import com.scanlist.app.data.db.dao.MovementDao
import com.scanlist.app.data.db.dao.ScanItemDao
import com.scanlist.app.data.db.entity.HolderChange
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.tracking.StockArticle
import com.scanlist.app.domain.tracking.StockEngine
import com.scanlist.app.domain.tracking.StockOutcome
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Le suivi d'un dossier : qui detient quoi, et le journal des mouvements (decision 38).
 *
 * L'etat du stock n'a pas de table a lui : c'est le nom porte par chaque numero du
 * dossier (`scan_items.assignedName`), la meme donnee que « qui a quoi ». Ce depot y
 * ajoute le journal, et garantit que les deux s'ecrivent ensemble.
 */
@Singleton
class TrackingRepository @Inject constructor(
    private val movementDao: MovementDao,
    private val scanItemDao: ScanItemDao,
    private val folderDao: FolderDao,
) {

    /** Le journal du dossier, le plus recent en tete. */
    fun observeMovements(folderId: Long): Flow<List<MovementEntity>> =
        movementDao.observeByFolder(folderId)

    fun observeMovementCount(folderId: Long): Flow<Int> = movementDao.observeCount(folderId)

    /** Le journal du dossier dans l'ordre ou il s'est ecrit, pour l'export. */
    suspend fun getMovements(folderId: Long): List<MovementEntity> =
        movementDao.getByFolder(folderId)

    suspend fun movementCount(folderId: Long): Int = movementDao.count(folderId)

    /**
     * Charge l'etat du stock du dossier pour un scan. Lu une fois : pendant le scan,
     * c'est le moteur qui tranche, sans requete entre deux lectures.
     */
    suspend fun loadEngine(folderId: Long): StockEngine =
        StockEngine(
            scanItemDao.getByFolder(folderId).map { StockArticle(it.id, it.value, it.assignedName) },
        )

    /**
     * Ecrit un verdict du moteur : le detenteur de l'article et la ligne du journal.
     * Seules une perception et une reintegration laissent une trace ; un refus ou un
     * numero inconnu n'ecrivent rien. Renvoie vrai si quelque chose a ete ecrit.
     */
    suspend fun persist(
        folderId: Long,
        outcome: StockOutcome,
        origin: MovementOrigin = MovementOrigin.SCAN,
        at: Long = System.currentTimeMillis(),
    ): Boolean {
        val change = when (outcome) {
            is StockOutcome.Perceived -> HolderChange(
                itemId = outcome.itemId,
                holder = outcome.name,
                movements = listOf(
                    MovementEntity(
                        folderId = folderId,
                        value = outcome.value,
                        kind = MovementKind.PERCEPTION,
                        name = outcome.name,
                        movedAt = at,
                        origin = origin,
                    ),
                ),
            )

            is StockOutcome.Reintegrated -> HolderChange(
                itemId = outcome.itemId,
                holder = null,
                movements = listOf(
                    MovementEntity(
                        folderId = folderId,
                        value = outcome.value,
                        kind = MovementKind.REINTEGRATION,
                        name = outcome.name,
                        movedAt = at,
                        origin = origin,
                    ),
                ),
            )

            else -> return false
        }
        movementDao.move(change)
        folderDao.touch(folderId, at)
        return true
    }
}
