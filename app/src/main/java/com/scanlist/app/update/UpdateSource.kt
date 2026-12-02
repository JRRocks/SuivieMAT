package com.scanlist.app.update

import android.content.Intent
import com.scanlist.app.domain.update.ReleaseAsset
import java.io.File

/**
 * Ce que l'ecran de mise a jour attend de GitHub et d'Android.
 *
 * Une interface pour une seule raison : le moment ou l'application cherche sa mise a
 * jour (decision 41) se verifie avec le vrai ViewModel et sa vraie fenetre, sans
 * reseau, en leur donnant une source qui repond ce qu'on veut. [UpdateRepository] en
 * est la seule mise en oeuvre dans l'application.
 */
interface UpdateSource {

    /** `versionName` de l'application installee, tel qu'Android le connait. */
    val installedVersionName: String

    /** Demande a GitHub sa derniere release. */
    suspend fun check(): UpdateCheck

    suspend fun download(asset: ReleaseAsset, onProgress: (Float?) -> Unit): UpdateDownload

    fun installIntent(apk: File): Intent

    suspend fun purgeDownloads()
}
