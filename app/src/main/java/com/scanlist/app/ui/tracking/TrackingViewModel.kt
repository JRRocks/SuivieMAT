package com.scanlist.app.ui.tracking

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.repository.FolderRepository
import com.scanlist.app.data.repository.ScanRepository
import com.scanlist.app.data.repository.TrackingRepository
import com.scanlist.app.domain.tracking.StockDates
import com.scanlist.app.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Un article dans l'etat du stock : sa ligne du dossier, et la date de son dernier
 * mouvement. Sans date, il n'a jamais bouge depuis que le journal existe.
 */
data class StockLine(val item: ScanItemEntity, val movedAt: Long?) {
    /** Le nom porte par le numero est celui qui detient l'article (decision 38). */
    val holder: String? get() = item.assignedName
}

/** L'etat du stock d'un dossier, pret a afficher. */
data class StockState(val lines: List<StockLine>) {
    val outCount: Int = lines.count { it.holder != null }
    val inStockCount: Int = lines.size - outCount
}

/**
 * L'ecran Suivi d'un dossier et son historique : qui detient quoi, et ce qui s'est
 * passe. Lecture seule — les mouvements s'ecrivent depuis l'ecran de scan.
 */
@HiltViewModel
class TrackingViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    folderRepository: FolderRepository,
    scanRepository: ScanRepository,
    trackingRepository: TrackingRepository,
) : ViewModel() {

    val folderId: Long = savedStateHandle.get<Long>(Routes.ARG_FOLDER_ID) ?: Routes.NO_ID

    val folder: StateFlow<FolderEntity?> = folderRepository.observeById(folderId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Le journal, le plus recent en tete. Null tant qu'il n'est pas lu. */
    val movements: StateFlow<List<MovementEntity>?> = trackingRepository.observeMovements(folderId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Le stock, dans l'ordre de Consulter. Null tant que la base n'a pas repondu : des
     * compteurs a zero le temps d'une lecture seraient faux.
     */
    val stock: StateFlow<StockState?> =
        combine(
            scanRepository.observeItems(folderId),
            trackingRepository.observeMovements(folderId),
        ) { items, movements ->
            val lastMovementAt = StockDates.lastMovementAt(movements.map { it.value to it.movedAt })
            StockState(items.map { StockLine(it, lastMovementAt[it.value]) })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
