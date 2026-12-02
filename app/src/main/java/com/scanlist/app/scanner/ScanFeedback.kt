package com.scanlist.app.scanner

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Retour haptique et sonore du scan a la chaine.
 *
 * En usage terrain l'utilisateur ne regarde pas l'ecran entre deux codes : le signal
 * doit passer par la main et l'oreille.
 *
 * Il n'existe qu'un signal, celui du scan reussi : une impulsion et un bip veulent
 * toujours dire "pris en compte". Le son etait deja reserve a la reussite (decision
 * 33) ; depuis la decision 39, une lecture sans effet (doublon, deja valide, hors
 * liste, refus du suivi) ne vibre plus non plus. Regle de l'utilisateur : une lecture
 * qui ne change rien ne fait rien. Ne pas rajouter de signal pour ces cas sans demande.
 */
class ScanFeedback @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(VibratorManager::class.java)
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    /**
     * Cree a la demande : un ToneGenerator retient une piste audio, inutile de la
     * reserver tant qu'aucun scan n'a reussi.
     */
    private var toneGenerator: ToneGenerator? = null

    private fun tones(): ToneGenerator? {
        if (toneGenerator == null) {
            toneGenerator = runCatching {
                ToneGenerator(AudioManager.STREAM_MUSIC, TONE_VOLUME)
            }.getOrNull()
        }
        return toneGenerator
    }

    /** Nouvelle valeur enregistree : une impulsion courte et un bip bref. */
    fun success() {
        vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
        tones()?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
    }

    private fun vibrate(effect: VibrationEffect) {
        val device = vibrator ?: return
        if (!device.hasVibrator()) return
        runCatching { device.vibrate(effect) }
    }

    /** A appeler quand l'ecran de scan est quitte. */
    fun release() {
        runCatching { toneGenerator?.release() }
        toneGenerator = null
    }

    private companion object {
        /** Volume relatif du bip, sur 100. Audible en atelier sans etre agressif. */
        const val TONE_VOLUME = 85
    }
}
