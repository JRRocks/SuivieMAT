package com.scanlist.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.scanlist.app.data.db.entity.HolderChange
import com.scanlist.app.data.db.entity.MovementEntity
import kotlinx.coroutines.flow.Flow

/**
 * Le journal du suivi. Aucune requete ne modifie ni ne supprime une ligne : le journal
 * s'allonge, c'est tout. Il ne disparait qu'avec son dossier, par la cle etrangere.
 */
@Dao
interface MovementDao {

    /** Le plus recent en tete : l'ordre de l'ecran Historique. */
    @Query("SELECT * FROM movements WHERE folderId = :folderId ORDER BY movedAt DESC, id DESC")
    fun observeByFolder(folderId: Long): Flow<List<MovementEntity>>

    /** Ordre chronologique : celui du fichier du journal, qui se relit comme il s'est ecrit. */
    @Query("SELECT * FROM movements WHERE folderId = :folderId ORDER BY movedAt ASC, id ASC")
    suspend fun getByFolder(folderId: Long): List<MovementEntity>

    @Query("SELECT COUNT(*) FROM movements WHERE folderId = :folderId")
    fun observeCount(folderId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM movements WHERE folderId = :folderId")
    suspend fun count(folderId: Long): Int

    /** Tous les noms du journal : celui qui a rendu son materiel reste propose a la saisie. */
    @Query("SELECT DISTINCT name FROM movements")
    fun observeNames(): Flow<List<String>>

    @Insert
    suspend fun insertAll(movements: List<MovementEntity>)

    /** [holder] nul remet l'article en stock. Renvoie le nombre de lignes touchees (0 ou 1). */
    @Query("UPDATE scan_items SET assignedName = :holder WHERE id = :itemId")
    suspend fun setHolder(itemId: Long, holder: String?): Int

    /**
     * Pose le detenteur et ecrit le journal d'un seul tenant : l'etat du stock et son
     * historique ne doivent jamais se contredire, meme si l'application est coupee
     * entre les deux ecritures.
     */
    @Transaction
    suspend fun move(change: HolderChange) {
        setHolder(change.itemId, change.holder)
        insertAll(change.movements)
    }

    /** Plusieurs articles a la fois (import de noms) : tout, ou rien. */
    @Transaction
    suspend fun moveAll(changes: List<HolderChange>) {
        changes.forEach { change ->
            setHolder(change.itemId, change.holder)
            insertAll(change.movements)
        }
    }
}
