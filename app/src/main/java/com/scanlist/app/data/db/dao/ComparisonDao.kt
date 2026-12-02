package com.scanlist.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.scanlist.app.data.db.entity.ComparisonSessionEntity
import com.scanlist.app.data.db.entity.ReferenceEntryEntity
import com.scanlist.app.domain.compare.SessionProgress
import com.scanlist.app.domain.model.ReferenceState
import com.scanlist.app.domain.model.ScanMode
import kotlinx.coroutines.flow.Flow

@Dao
interface ComparisonDao {

    // --- Sessions ---

    @Query("SELECT * FROM comparison_sessions ORDER BY createdAt DESC")
    fun observeSessions(): Flow<List<ComparisonSessionEntity>>

    @Query("SELECT * FROM comparison_sessions WHERE id = :id")
    suspend fun getSession(id: Long): ComparisonSessionEntity?

    /**
     * Avancement de chaque session, pour l'onglet Comparer.
     *
     * Compte en SQL plutot qu'en chargeant les listes : une liste de reference fait
     * plusieurs centaines de lignes, l'onglet n'a besoin que de deux nombres. La requete
     * lit reference_entries, donc chaque validation pendant un scan rafraichit l'onglet.
     */
    @Query(
        """
        SELECT s.id AS sessionId, s.name AS name, s.sourceKind AS sourceKind,
               s.sourceRef AS sourceRef,
               CASE WHEN s.sourceKind = 'LOCAL_FOLDER' THEN CAST(s.sourceRef AS INTEGER) END
                   AS sourceFolderId,
               s.createdAt AS createdAt,
               COALESCE(SUM(CASE WHEN r.state = 'FOUND' THEN 1 ELSE 0 END), 0) AS found,
               COUNT(r.id) AS total,
               MAX(s.createdAt, COALESCE(MAX(r.matchedAt), 0)) AS lastActivity
        FROM comparison_sessions s
        LEFT JOIN reference_entries r ON r.sessionId = s.id
        GROUP BY s.id
        ORDER BY s.createdAt DESC
        """,
    )
    fun observeSessionProgress(): Flow<List<SessionProgress>>

    /** Observe la session : le rattachement a un dossier doit se voir sans recharger. */
    @Query("SELECT * FROM comparison_sessions WHERE id = :id")
    fun observeSession(id: Long): Flow<ComparisonSessionEntity?>

    @Insert
    suspend fun insertSession(session: ComparisonSessionEntity): Long

    @Query("UPDATE comparison_sessions SET resultFolderId = :folderId WHERE id = :sessionId")
    suspend fun attachResultFolder(sessionId: Long, folderId: Long)

    /** Le mode du dernier scan de cette comparaison : elle s'y rouvrira (decision 40). */
    @Query("UPDATE comparison_sessions SET scanMode = :mode WHERE id = :sessionId")
    suspend fun rememberMode(sessionId: Long, mode: ScanMode)

    @Query(
        "UPDATE comparison_sessions SET ocrPattern = :pattern, ocrGroupIndex = :groupIndex WHERE id = :sessionId",
    )
    suspend fun rememberOcrFormula(sessionId: Long, pattern: String, groupIndex: Int)

    @Query("DELETE FROM comparison_sessions WHERE id = :id")
    suspend fun deleteSession(id: Long)

    // --- Entrees de reference ---

    @Query("SELECT * FROM reference_entries WHERE sessionId = :sessionId ORDER BY id ASC")
    fun observeReferences(sessionId: Long): Flow<List<ReferenceEntryEntity>>

    @Query("SELECT value FROM reference_entries WHERE sessionId = :sessionId ORDER BY id ASC")
    suspend fun getReferenceValues(sessionId: Long): List<String>

    @Query("SELECT * FROM reference_entries WHERE sessionId = :sessionId ORDER BY id ASC")
    suspend fun getReferences(sessionId: Long): List<ReferenceEntryEntity>

    /** Valeurs deja confirmees : sert a reprendre une session interrompue. */
    @Query(
        """
        SELECT value FROM reference_entries
        WHERE sessionId = :sessionId AND state = 'FOUND'
        ORDER BY matchedAt ASC
        """,
    )
    suspend fun getFoundValues(sessionId: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReferences(entries: List<ReferenceEntryEntity>): List<Long>

    @Query(
        """
        UPDATE reference_entries
        SET state = :state, matchedAt = :matchedAt
        WHERE sessionId = :sessionId AND value = :value
        """,
    )
    suspend fun markReference(
        sessionId: Long,
        value: String,
        state: ReferenceState,
        matchedAt: Long?,
    ): Int

    @Query("SELECT COUNT(*) FROM reference_entries WHERE sessionId = :sessionId")
    fun observeReferenceCount(sessionId: Long): Flow<Int>

    @Query(
        "SELECT COUNT(*) FROM reference_entries WHERE sessionId = :sessionId AND state = 'FOUND'",
    )
    fun observeFoundCount(sessionId: Long): Flow<Int>
}
