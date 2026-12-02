package com.scanlist.app.data.prefs

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.scanlist.app.R
import com.scanlist.app.domain.model.ScanMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "scanlist_settings")

/**
 * Preferences locales.
 *
 * Contient uniquement des reglages d'usage : destinataire et objet par defaut de
 * l'export, dernier mode de scan, derniere formule regex, date de la derniere recherche
 * de mise a jour. Aucun identifiant de messagerie n'y est stocke, l'envoi passant par un
 * Intent vers le client mail.
 */
@Singleton
class SettingsDataStore @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context,
) {

    private object Keys {
        val EMAIL_RECIPIENT = stringPreferencesKey("email_recipient")
        val EMAIL_SUBJECT = stringPreferencesKey("email_subject")
        val EMAIL_BODY = stringPreferencesKey("email_body")
        val LAST_SCAN_MODE = stringPreferencesKey("last_scan_mode")
        val LAST_REGEX_RULE_ID = longPreferencesKey("last_regex_rule_id")
        val REGEX_DEFAULTS_SEEDED = booleanPreferencesKey("regex_defaults_seeded")
        val LAST_UPDATE_CHECK_AT = longPreferencesKey("last_update_check_at")
    }

    val emailPrefs: Flow<EmailPrefs> = context.dataStore.data.map { prefs ->
        EmailPrefs(
            recipient = prefs[Keys.EMAIL_RECIPIENT].orEmpty(),
            subject = prefs[Keys.EMAIL_SUBJECT].orDefault(
                legacy = LEGACY_SUBJECT,
                default = R.string.export_default_subject,
            ),
            body = prefs[Keys.EMAIL_BODY].orDefault(
                legacy = LEGACY_BODY,
                default = R.string.export_default_body,
            ),
        )
    }

    /**
     * Valeur enregistree, ou celle par defaut. L'ancien defaut (au nom de ScanList, une
     * autre application) est traite comme absent : il a ete enregistre tel quel par
     * quiconque a valide l'ecran Preferences sans y toucher, et ne doit pas survivre au
     * changement de nom.
     */
    private fun String?.orDefault(legacy: String, @StringRes default: Int): String =
        this?.takeUnless { it == legacy } ?: context.getString(default)

    val lastScanMode: Flow<ScanMode> = context.dataStore.data.map { prefs ->
        ScanMode.fromNameOrNull(prefs[Keys.LAST_SCAN_MODE]) ?: ScanMode.QR_CODE
    }

    val lastRegexRuleId: Flow<Long?> = context.dataStore.data.map { prefs ->
        prefs[Keys.LAST_REGEX_RULE_ID]
    }

    /** Vrai des que les formules d'exemple (HK416, ARVA) ont ete inserees une premiere fois. */
    val regexDefaultsSeeded: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.REGEX_DEFAULTS_SEEDED] ?: false
    }

    /** Date (epoch ms) de la derniere recherche de mise a jour aboutie, ou 0 si aucune. */
    val lastUpdateCheckAt: Flow<Long> = context.dataStore.data.map { prefs ->
        prefs[Keys.LAST_UPDATE_CHECK_AT] ?: 0L
    }

    /**
     * Toute ecriture part sur le fil des entrees-sorties. DataStore execute sa
     * transformation dans le contexte de l'appelant, presque toujours le fil
     * principal, et traite les ecritures une par une : une transformation restee en
     * attente d'un fil principal qui ne tourne plus bloquait toutes les suivantes
     * derriere elle. Constate dans les tests, ou le fil principal s'arrete a la fin de
     * chacun : l'ouverture de l'ecran de scan n'aboutissait plus.
     */
    private suspend fun write(transform: (MutablePreferences) -> Unit) {
        withContext(Dispatchers.IO) { context.dataStore.edit { transform(it) } }
    }

    suspend fun setEmailPrefs(prefs: EmailPrefs) = write { store ->
        store[Keys.EMAIL_RECIPIENT] = prefs.recipient
        store[Keys.EMAIL_SUBJECT] = prefs.subject
        store[Keys.EMAIL_BODY] = prefs.body
    }

    suspend fun setLastScanMode(mode: ScanMode) = write { it[Keys.LAST_SCAN_MODE] = mode.name }

    suspend fun setLastRegexRuleId(id: Long?) = write { store ->
        if (id == null) store.remove(Keys.LAST_REGEX_RULE_ID) else store[Keys.LAST_REGEX_RULE_ID] = id
    }

    suspend fun markRegexDefaultsSeeded() = write { it[Keys.REGEX_DEFAULTS_SEEDED] = true }

    suspend fun setLastUpdateCheckAt(at: Long) = write { it[Keys.LAST_UPDATE_CHECK_AT] = at }

    private companion object {
        // Defauts des premieres versions, du temps du nom d'origine (decision 23).
        const val LEGACY_SUBJECT = "Export ScanList"
        const val LEGACY_BODY = "Liste exportee depuis ScanList."
    }
}

/**
 * Valeurs pre-remplies dans l'Intent d'envoi de l'export .csv. Les defauts reels
 * viennent des ressources, via [SettingsDataStore.emailPrefs] ; ceux-ci ne servent que
 * de valeur d'attente, le temps d'une lecture.
 */
data class EmailPrefs(
    val recipient: String = "",
    val subject: String = "",
    val body: String = "",
)
