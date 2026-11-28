package br.com.toquefisico

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("profiles")

class ProfileStore(context: Context) {
    private val data = context.applicationContext.store
    private val key = stringPreferencesKey("config")
    val config = data.data.map { decode(it[key]) }

    private fun decode(raw: String?) = raw?.let { profileJson.decodeFromString<Config>(it) } ?: Config()

    suspend fun update(transform: (Config) -> Config) {
        data.edit { prefs -> prefs[key] = profileJson.encodeToString(transform(decode(prefs[key]))) }
    }

    suspend fun save(profile: Profile, previousPackage: String = profile.packageName) {
        profile.validate()
        update { current ->
            require(previousPackage == profile.packageName || current.profiles.none { it.packageName == profile.packageName }) {
                "Já existe um perfil para esse pacote."
            }
            current.copy(profiles = current.profiles.filterNot { it.packageName == previousPackage } + profile)
        }
    }
}
