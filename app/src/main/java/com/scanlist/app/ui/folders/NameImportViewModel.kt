package com.scanlist.app.ui.folders

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanlist.app.R
import com.scanlist.app.data.csv.NameCsv
import com.scanlist.app.data.repository.ScanRepository
import com.scanlist.app.domain.names.NameImportPlan
import com.scanlist.app.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

/** Le resume montre avant d'ecrire : le fichier choisi, et ce qu'il changerait. */
data class NameImportReview(val fileName: String, val plan: NameImportPlan)

/**
 * Import des noms d'un dossier depuis un .csv complete dans un tableur (decision 36).
 *
 * Deux temps, volontairement : le fichier est lu et rapproche du dossier, le resultat
 * est montre, et rien n'est ecrit avant l'appui sur « Importer ». Un mauvais fichier se
 * voit donc avant d'avoir fait le moindre degat.
 */
@HiltViewModel
class NameImportViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val scanRepository: ScanRepository,
) : ViewModel() {

    private val folderId: Long = savedStateHandle.get<Long>(Routes.ARG_FOLDER_ID) ?: Routes.NO_ID

    private val reviewState = MutableStateFlow<NameImportReview?>(null)
    val review: StateFlow<NameImportReview?> = reviewState.asStateFlow()

    private val errorState = MutableStateFlow<Int?>(null)

    /** Raison du refus d'un fichier, en attente d'affichage, sous forme de ressource. */
    val error: StateFlow<Int?> = errorState.asStateFlow()

    private val importedState = MutableStateFlow<Int?>(null)

    /** Nombre de noms qui viennent d'etre ecrits, en attente d'affichage. */
    val imported: StateFlow<Int?> = importedState.asStateFlow()

    /**
     * Lit le fichier choisi via le Storage Access Framework. L'URI est ouvert tout de
     * suite : la permission accordee par le selecteur ne vaut que pour cet aller-retour.
     */
    fun open(uri: Uri) = viewModelScope.launch {
        val bytes = withContext(Dispatchers.IO) { read(uri) }
        val result = if (bytes == null) NameCsv.Result.Empty else NameCsv.read(bytes)
        when (result) {
            is NameCsv.Result.Rows -> reviewState.value = NameImportReview(
                fileName = displayName(uri),
                plan = scanRepository.planNameImport(folderId, result.rows),
            )
            NameCsv.Result.NoNameColumn -> report(R.string.names_import_no_column)
            NameCsv.Result.Spreadsheet -> report(R.string.names_import_spreadsheet)
            NameCsv.Result.Empty -> report(R.string.names_import_unreadable)
        }
    }

    /** Ecrit les noms du resume affiche, puis le referme. */
    fun confirm() = viewModelScope.launch {
        val review = reviewState.value ?: return@launch
        reviewState.value = null
        val count = scanRepository.applyNameImport(folderId, review.plan)
        if (count > 0) importedState.value = count
    }

    fun dismiss() {
        reviewState.value = null
    }

    fun consumeError() {
        errorState.value = null
    }

    fun consumeImported() {
        importedState.value = null
    }

    private fun report(@StringRes message: Int) {
        errorState.value = message
    }

    /** Les octets du fichier, ou `null` s'il est illisible ou hors de proportion. */
    private fun read(uri: Uri): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                // Une liste de noms pese quelques kilo-octets. Un fichier enorme est une
                // erreur de selection (video, archive) : inutile de le charger en memoire.
                if (out.size() > MAX_FILE_BYTES) return@use null
            }
            out.toByteArray()
        }
    }.getOrNull()

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: FALLBACK_NAME

    private companion object {
        const val MAX_FILE_BYTES = 4 * 1024 * 1024
        const val FALLBACK_NAME = "noms.csv"
    }
}
