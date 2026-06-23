package com.brutalistcam.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "brutalistcam_settings",
)

/** Immutable snapshot of all persisted user settings. */
data class AppSettings(
    val accent: AccentColor = AccentColor.LIME,
    val ownerName: String = "EREN DOĞU",
    val aspect: AspectRatioOption = AspectRatioOption.THREE_TWO,
)

/**
 * Thin wrapper over Preferences DataStore. Exposes settings as a cold [Flow]
 * and offers suspend setters for each individually persisted field.
 */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val ACCENT = stringPreferencesKey("accent_color")
        val OWNER = stringPreferencesKey("owner_name")
        val ASPECT = stringPreferencesKey("aspect_ratio")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            accent = AccentColor.fromKey(prefs[Keys.ACCENT]),
            ownerName = prefs[Keys.OWNER] ?: "EREN DOĞU",
            aspect = AspectRatioOption.fromName(prefs[Keys.ASPECT]),
        )
    }

    suspend fun setAccent(accent: AccentColor) {
        context.dataStore.edit { it[Keys.ACCENT] = accent.key }
    }

    suspend fun setOwnerName(name: String) {
        context.dataStore.edit { it[Keys.OWNER] = name }
    }

    suspend fun setAspect(aspect: AspectRatioOption) {
        context.dataStore.edit { it[Keys.ASPECT] = aspect.name }
    }
}
