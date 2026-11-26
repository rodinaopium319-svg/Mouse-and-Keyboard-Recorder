package com.example.data.db

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.R
import com.example.data.model.KeyShortcutBinding
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.MacroRecording
import com.example.data.model.RsmkExportFile
import com.example.data.model.ShortcutAction
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.recorderDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "keyboard_recorder_prefs"
)

class MacroRepository(
    private val context: Context,
    private val macroDao: MacroDao
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val commandsType = Types.newParameterizedType(List::class.java, KeyboardCommand::class.java)
    private val commandsAdapter = moshi.adapter<List<KeyboardCommand>>(commandsType)
    private val settingsAdapter = moshi.adapter(MacroPlaybackSettings::class.java)
    private val exportAdapter = moshi.adapter(RsmkExportFile::class.java).indent("  ")
    private val shortcutsType = Types.newParameterizedType(
        Map::class.java,
        String::class.java,
        KeyShortcutBinding::class.java
    )
    private val shortcutsAdapter = moshi.adapter<Map<String, KeyShortcutBinding>>(shortcutsType)

    companion object {
        private val KEY_GLOBAL_SETTINGS = stringPreferencesKey("global_playback_settings")
        private val KEY_SHORTCUTS = stringPreferencesKey("keyboard_shortcuts")
    }

    val allRecordings: Flow<List<MacroRecording>> = macroDao.getAllMacros().map { entities ->
        entities.map { it.toModel() }
    }

    suspend fun saveRecording(recording: MacroRecording) {
        val normalized = recording.copy(updatedAt = System.currentTimeMillis())
        macroDao.upsertMacro(normalized.toEntity())
    }

    suspend fun getRecordingById(id: String): MacroRecording? {
        return macroDao.getMacroById(id)?.toModel()
    }

    suspend fun renameRecording(id: String, newName: String, directoryLabel: String) {
        val safeName = newName.trim().ifEmpty { context.getString(R.string.untitled_recording) }
        val newPath = "$directoryLabel/$safeName.rsmk"
        macroDao.renameMacro(id, safeName, newPath, System.currentTimeMillis())
    }

    suspend fun deleteRecording(id: String) {
        macroDao.deleteMacroById(id)
    }

    suspend fun getCount(): Int = macroDao.countMacros()

    fun exportToJson(recording: MacroRecording): String {
        return exportAdapter.toJson(RsmkExportFile(recording = recording))
    }

    fun importFromJson(rawJson: String, fallbackName: String, directoryLabel: String): MacroRecording? {
        return runCatching {
            val parsed = exportAdapter.fromJson(rawJson)?.recording
            if (parsed != null) {
                val cleanName = parsed.name.ifBlank { fallbackName }
                parsed.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    name = cleanName,
                    locationPath = "$directoryLabel/$cleanName.rsmk",
                    updatedAt = System.currentTimeMillis()
                )
            } else null
        }.getOrNull() ?: runCatching {
            val rawRecordingAdapter = moshi.adapter(MacroRecording::class.java)
            rawRecordingAdapter.fromJson(rawJson)?.let { rec ->
                val cleanName = rec.name.ifBlank { fallbackName }
                rec.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    name = cleanName,
                    locationPath = "$directoryLabel/$cleanName.rsmk",
                    updatedAt = System.currentTimeMillis()
                )
            }
        }.getOrNull()
    }

    suspend fun loadGlobalSettings(): MacroPlaybackSettings {
        val prefs = context.recorderDataStore.data.first()
        val json = prefs[KEY_GLOBAL_SETTINGS] ?: return MacroPlaybackSettings()
        return runCatching { settingsAdapter.fromJson(json) }.getOrNull() ?: MacroPlaybackSettings()
    }

    suspend fun saveGlobalSettings(settings: MacroPlaybackSettings) {
        context.recorderDataStore.edit { prefs ->
            prefs[KEY_GLOBAL_SETTINGS] = settingsAdapter.toJson(settings)
        }
    }

    suspend fun loadShortcuts(): Map<ShortcutAction, KeyShortcutBinding>? {
        val prefs = context.recorderDataStore.data.first()
        val json = prefs[KEY_SHORTCUTS] ?: return null
        return runCatching {
            val map = shortcutsAdapter.fromJson(json) ?: return null
            map.mapNotNull { (k, v) ->
                runCatching { ShortcutAction.valueOf(k) to v }.getOrNull()
            }.toMap()
        }.getOrNull()
    }

    suspend fun saveShortcuts(bindings: Map<ShortcutAction, KeyShortcutBinding>) {
        val stringMap = bindings.mapKeys { it.key.name }
        context.recorderDataStore.edit { prefs ->
            prefs[KEY_SHORTCUTS] = shortcutsAdapter.toJson(stringMap)
        }
    }

    private fun MacroEntity.toModel(): MacroRecording {
        val commands = runCatching { commandsAdapter.fromJson(commandsJson) }.getOrNull() ?: emptyList()
        val settings = runCatching { settingsAdapter.fromJson(settingsJson) }.getOrNull() ?: MacroPlaybackSettings()
        return MacroRecording(
            id = id,
            name = name,
            locationPath = locationPath,
            commands = commands,
            settings = settings,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }

    private fun MacroRecording.toEntity(): MacroEntity {
        val totalMs = commands.sumOf { it.delayBeforeMs }
        return MacroEntity(
            id = id,
            name = name,
            locationPath = locationPath,
            commandsJson = commandsAdapter.toJson(commands),
            settingsJson = settingsAdapter.toJson(settings),
            commandCount = commands.size,
            totalDurationMs = totalMs,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }
}
