package com.scanlist.app.ui.folders

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanlist.app.R
import com.scanlist.app.data.csv.FolderCsv
import com.scanlist.app.data.repository.FolderImportReview
import com.scanlist.app.data.repository.ShareRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * « Importer un dossier » › « Fichier .csv » (decision 44, Q1) : le fichier est lu, son
 * resume montre, et rien n'est ecrit avant « Importer ».
 */
@HiltViewModel
class FolderImportViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val shareRepository: ShareRepository,
) : ViewModel() {

    private val _review = MutableStateFlow<FolderImportReview?>(null)
    val review: StateFlow<FolderImportReview?> = _review.asStateFlow()

    private val _error = MutableStateFlow<Int?>(null)
    val error: StateFlow<Int?> = _error.asStateFlow()

    /** Le dossier cree, a ouvrir ; remis a zero une fois ouvert. */
    private val _created = MutableStateFlow<Long?>(null)
    val created: StateFlow<Long?> = _created.asStateFlow()

    /** L'URI du selecteur n'est lisible que pendant cet aller-retour : lu tout de suite. */
    fun open(uri: Uri) = viewModelScope.launch {
        val bytes = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        }
        if (bytes == null) {
            _error.value = R.string.names_import_unreadable
            return@launch
        }
        when (val read = withContext(Dispatchers.Default) { FolderCsv.read(bytes) }) {
            is FolderCsv.Result.Rows -> _review.value = shareRepository.reviewCsv(displayName(uri), read.rows)
            FolderCsv.Result.Spreadsheet -> _error.value = R.string.names_import_spreadsheet
            FolderCsv.Result.Empty -> _error.value = R.string.folder_import_empty
        }
    }

    fun confirm() {
        val review = _review.value ?: return
        _review.value = null
        viewModelScope.launch {
            _created.value = withContext(Dispatchers.IO) { shareRepository.importCsv(review) }
        }
    }

    fun dismiss() {
        _review.value = null
    }

    fun consumeError() {
        _error.value = null
    }

    fun consumeCreated() {
        _created.value = null
    }

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "import.csv"
}
