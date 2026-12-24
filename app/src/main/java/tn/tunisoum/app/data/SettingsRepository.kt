package tn.tunisoum.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import tn.tunisoum.app.ui.theme.ThemePreset
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class Profile(
    val id: String = "", val name: String = "", val shop: String = "", val about: String = "", val phone: String = "", val whatsapp: String = "",
    val governorate: String = "", val city: String = "", val hours: String = "",
) { val displayName get() = shop.ifBlank { name } }

data class Settings(
    val theme: ThemePreset = ThemePreset.SYSTEM, val showDemo: Boolean = true, val onboarded: Boolean = false,
    val secondCurrency: String? = null, val history: List<String> = emptyList(), val profile: Profile = Profile(), val seedVersion: Int = 0,
)

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext context: Context) {
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("settings") }

    private object K {
        val theme = stringPreferencesKey("theme"); val demo = booleanPreferencesKey("demo"); val onboarded = booleanPreferencesKey("onboarded")
        val currency = stringPreferencesKey("currency2"); val history = stringPreferencesKey("history"); val seed = intPreferencesKey("seed")
        val uid = stringPreferencesKey("uid"); val name = stringPreferencesKey("name"); val shop = stringPreferencesKey("shop"); val about = stringPreferencesKey("about")
        val phone = stringPreferencesKey("phone"); val whatsapp = stringPreferencesKey("whatsapp"); val gov = stringPreferencesKey("gov")
        val city = stringPreferencesKey("city"); val hours = stringPreferencesKey("hours")
    }

    val settings: Flow<Settings> = store.data.map { p ->
        Settings(
            theme = ThemePreset.entries.find { it.name == p[K.theme] } ?: ThemePreset.SYSTEM,
            showDemo = p[K.demo] ?: true, onboarded = p[K.onboarded] ?: false, secondCurrency = p[K.currency],
            history = p[K.history]?.split('\n')?.filter { it.isNotBlank() }.orEmpty(), seedVersion = p[K.seed] ?: 0,
            profile = Profile(p[K.uid].orEmpty(), p[K.name].orEmpty(), p[K.shop].orEmpty(), p[K.about].orEmpty(), p[K.phone].orEmpty(),
                p[K.whatsapp].orEmpty(), p[K.gov].orEmpty(), p[K.city].orEmpty(), p[K.hours].orEmpty()),
        )
    }

    suspend fun current() = settings.first()
    suspend fun setTheme(t: ThemePreset) { store.edit { it[K.theme] = t.name } }
    suspend fun setShowDemo(v: Boolean) { store.edit { it[K.demo] = v } }
    suspend fun setOnboarded() { store.edit { it[K.onboarded] = true } }
    suspend fun setSeedVersion(v: Int) { store.edit { it[K.seed] = v } }
    suspend fun setSecondCurrency(code: String?) { store.edit { if (code == null) it.remove(K.currency) else it[K.currency] = code } }
    suspend fun addHistory(q: String) {
        val clean = q.trim().replace('\n', ' ')
        if (clean.length >= 2) store.edit { p -> p[K.history] = (listOf(clean) + p[K.history].orEmpty().split('\n').filter { it.isNotBlank() && !it.equals(clean, true) }).take(8).joinToString("\n") }
    }
    suspend fun clearHistory() { store.edit { it.remove(K.history) } }
    suspend fun saveProfile(v: Profile) { store.edit { p ->
        if (p[K.uid].isNullOrEmpty()) p[K.uid] = UUID.randomUUID().toString()
        p[K.name] = v.name.trim(); p[K.shop] = v.shop.trim(); p[K.about] = v.about.trim(); p[K.phone] = v.phone.trim(); p[K.whatsapp] = v.whatsapp.trim()
        p[K.gov] = v.governorate; p[K.city] = v.city.trim(); p[K.hours] = v.hours.trim()
    } }
}
