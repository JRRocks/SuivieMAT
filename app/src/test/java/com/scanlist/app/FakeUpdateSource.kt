package com.scanlist.app

import android.content.Intent
import com.scanlist.app.domain.update.AppVersion
import com.scanlist.app.domain.update.ReleaseAsset
import com.scanlist.app.domain.update.UpdateOutcome
import com.scanlist.app.update.UpdateCheck
import com.scanlist.app.update.UpdateDownload
import com.scanlist.app.update.UpdateSource
import java.io.File
import kotlinx.coroutines.CompletableDeferred

/**
 * GitHub, pour les tests : il repond ce que le test lui a dit, et compte les questions
 * qu'on lui pose. C'est ce compte qui dit si l'application a cherche sa mise a jour.
 */
class FakeUpdateSource(var answer: UpdateCheck = UP_TO_DATE) : UpdateSource {

    /** Le nombre de fois ou l'application a interroge GitHub. */
    var checks = 0
        private set

    /** Donne, tient la recherche en attente : de quoi observer une recherche en cours. */
    var checkGate: CompletableDeferred<Unit>? = null

    /** Donne, tient le telechargement en attente. */
    var downloadGate: CompletableDeferred<Unit>? = null

    override val installedVersionName: String = "1.15"

    override suspend fun check(): UpdateCheck {
        checks++
        checkGate?.await()
        return answer
    }

    override suspend fun download(asset: ReleaseAsset, onProgress: (Float?) -> Unit): UpdateDownload {
        downloadGate?.await()
        return UpdateDownload.Failed
    }

    override fun installIntent(apk: File): Intent = error("aucune installation dans ces tests")

    override suspend fun purgeDownloads() = Unit

    companion object {
        val UP_TO_DATE: UpdateCheck = UpdateCheck.Done(UpdateOutcome.UpToDate)

        /** Une release plus recente que la version installee, avec son APK de 20 Mo. */
        fun available(version: String = "1.16"): UpdateCheck = UpdateCheck.Done(
            UpdateOutcome.Available(
                AppVersion.parseOrNull(version)!!,
                ReleaseAsset(
                    name = "SuivieMAT-$version-arm64-v8a.apk",
                    downloadUrl = "https://github.com/x/y/releases/download/v$version/SuivieMAT-$version-arm64-v8a.apk",
                    sizeBytes = 20L * 1024 * 1024,
                    sha256 = null,
                ),
            ),
        )
    }
}
