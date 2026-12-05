package com.scanlist.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.scanlist.app.data.db.entity.ComparisonSessionEntity
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ReferenceEntryEntity
import com.scanlist.app.data.db.entity.ScanItemEntity

/**
 * Ce qui arrive d'un autre telephone ou d'un fichier, ecrit d'un seul tenant
 * (decisions 44 a 46) : un dossier ne doit jamais rester a moitie recu.
 *
 * Comme [MovementDao], rien ici ne corrige ni n'efface une ligne du journal ; un nom
 * n'est pose qu'avec les mouvements qui l'expliquent, dans la meme transaction.
 */
@Dao
interface ShareDao {

    @Insert
    suspend fun insertFolder(folder: FolderEntity): Long

    /** La regle « pas de doublon par dossier » reste celle de l'index unique. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItems(items: List<ScanItemEntity>): List<Long>

    @Insert
    suspend fun insertMovements(movements: List<MovementEntity>)

    @Query("UPDATE scan_items SET assignedName = :holder WHERE id = :itemId")
    suspend fun setHolder(itemId: Long, holder: String?): Int

    @Query("UPDATE folders SET updatedAt = :at WHERE id = :folderId")
    suspend fun touch(folderId: Long, at: Long)

    @Query("SELECT id FROM folders WHERE name = :name LIMIT 1")
    suspend fun findFolderId(name: String): Long?

    /** La plus recente des comparaisons de ce nom : c'est celle qu'on reprendrait. */
    @Query("SELECT id FROM comparison_sessions WHERE name = :name ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun findSessionId(name: String): Long?

    @Insert
    suspend fun insertSession(session: ComparisonSessionEntity): Long

    @Insert
    suspend fun insertReferences(entries: List<ReferenceEntryEntity>)

    /** Les etats sont ranges sous leur nom (`Converters`). */
    @Query(
        """
        UPDATE reference_entries SET state = 'FOUND', matchedAt = :matchedAt
        WHERE sessionId = :sessionId AND value = :value AND state = 'MISSING'
        """,
    )
    suspend fun markFound(sessionId: Long, value: String, matchedAt: Long?): Int

    /** Un dossier neuf, ses numeros, leurs noms et le journal qui les explique : tout ou rien. */
    @Transaction
    suspend fun createFolder(
        folder: FolderEntity,
        items: List<ScanItemEntity>,
        movements: List<MovementEntity>,
    ): Long {
        val folderId = insertFolder(folder)
        insertItems(items.map { it.copy(id = 0, folderId = folderId) })
        if (movements.isNotEmpty()) insertMovements(movements.map { it.copy(id = 0, folderId = folderId) })
        return folderId
    }

    /**
     * Une fusion deja montree a l'utilisateur : numeros nouveaux, lignes de journal
     * recues, et detenteurs que ces lignes changent, ensemble ou pas du tout.
     */
    @Transaction
    suspend fun mergeFolder(
        folderId: Long,
        items: List<ScanItemEntity>,
        movements: List<MovementEntity>,
        holders: List<Pair<Long, String?>>,
        at: Long,
    ) {
        if (items.isNotEmpty()) insertItems(items.map { it.copy(id = 0, folderId = folderId) })
        if (movements.isNotEmpty()) insertMovements(movements.map { it.copy(id = 0, folderId = folderId) })
        holders.forEach { (itemId, holder) -> setHolder(itemId, holder) }
        touch(folderId, at)
    }

    @Transaction
    suspend fun createComparison(session: ComparisonSessionEntity, references: List<ReferenceEntryEntity>): Long {
        val sessionId = insertSession(session)
        insertReferences(references.map { it.copy(id = 0, sessionId = sessionId) })
        return sessionId
    }

    /** Les verts recus passent au vert ici ; rien ne repasse au rouge. */
    @Transaction
    suspend fun mergeComparison(sessionId: Long, found: List<Pair<String, Long?>>) {
        found.forEach { (value, matchedAt) -> markFound(sessionId, value, matchedAt) }
    }
}
