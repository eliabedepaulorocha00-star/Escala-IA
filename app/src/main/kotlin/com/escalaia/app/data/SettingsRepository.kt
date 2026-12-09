package com.escalaia.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.escalaia.core.AppSettings
import com.escalaia.core.SettingsCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** Uma única string JSON, no mesmo formato da exportação. Compartilhado entre app e overlay. */
class SettingsRepository(context: Context) {
    private val store = context.applicationContext.dataStore
    private val key = stringPreferencesKey("settings_json")

    val settings: Flow<AppSettings> = store.data
        .map { prefs -> decode(prefs[key]) }
        .distinctUntilChanged()

    suspend fun update(change: (AppSettings) -> AppSettings) {
        store.edit { prefs -> prefs[key] = SettingsCodec.encode(change(decode(prefs[key]))) }
    }

    private fun decode(json: String?) = json?.let { SettingsCodec.decode(it).getOrNull() } ?: AppSettings()
}
