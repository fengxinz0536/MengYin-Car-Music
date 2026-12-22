package com.chiyin.carmusic.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.chiyin.carmusic.playback.AudioSettings
import com.chiyin.carmusic.playback.EqPreset
import com.chiyin.carmusic.playback.PlaybackCore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "mengyin_settings")

class SettingsRepository(private val context: Context) {
    private val skinKey = stringPreferencesKey("skin_id")
    private val musicFoldersKey = stringSetPreferencesKey("music_folder_uris")
    private val playbackStateKey = stringPreferencesKey("playback_state")
    private val darkDefaultAppliedKey = booleanPreferencesKey("skin_default_dark_v1")
    private val floatingLyricsEnabledKey = booleanPreferencesKey("floating_lyrics_enabled")
    private val playbackSpeedKey = floatPreferencesKey("playback_speed")
    private val sleepTimerEndKey = longPreferencesKey("sleep_timer_end_ms")
    private val sleepTimerMinutesKey = intPreferencesKey("sleep_timer_minutes")
    private val audioCoreKey = stringPreferencesKey("audio_core")
    private val audioDspEnabledKey = booleanPreferencesKey("audio_dsp_enabled")
    private val audioEqEnabledKey = booleanPreferencesKey("audio_eq_enabled")
    private val audioEqPresetKey = stringPreferencesKey("audio_eq_preset")
    private val audioEqBandsKey = stringPreferencesKey("audio_eq_bands")
    private val audioBassBoostKey = intPreferencesKey("audio_bass_boost")
    private val audioSurroundKey = intPreferencesKey("audio_surround")
    private val audioPreampKey = floatPreferencesKey("audio_preamp_db")
    private val audioLimiterKey = booleanPreferencesKey("audio_limiter_enabled")

    val skinId: Flow<String> = context.dataStore.data.map { it[skinKey] ?: SKIN_DARK }

    /** 首次运行新版本时把默认外观切到暗色（此后用户手动切换浅色仍会被记住）。 */
    suspend fun ensureDarkDefault() {
        context.dataStore.edit { prefs ->
            if (prefs[darkDefaultAppliedKey] != true) {
                prefs[skinKey] = SKIN_DARK
                prefs[darkDefaultAppliedKey] = true
            }
        }
    }

    val musicFolders: Flow<List<String>> = context.dataStore.data.map {
        it[musicFoldersKey]?.sorted().orEmpty()
    }

    val playbackState: Flow<String?> = context.dataStore.data.map {
        it[playbackStateKey]
    }

    val floatingLyricsEnabled: Flow<Boolean> = context.dataStore.data.map {
        it[floatingLyricsEnabledKey] ?: false
    }

    val playbackSpeed: Flow<Float> = context.dataStore.data.map {
        it[playbackSpeedKey] ?: 1.0f
    }

    val sleepTimerEndMs: Flow<Long> = context.dataStore.data.map {
        it[sleepTimerEndKey] ?: 0L
    }

    val sleepTimerMinutes: Flow<Int> = context.dataStore.data.map {
        it[sleepTimerMinutesKey] ?: 0
    }

    /** 播放内核与 DSP 音效的统一设置流；旧版本没有这些 key 时使用安全默认值。 */
    val audioSettings: Flow<AudioSettings> = context.dataStore.data.map { prefs ->
        val preset = EqPreset.fromId(prefs[audioEqPresetKey])
        val fallbackBands = if (preset == EqPreset.CUSTOM) EqPreset.FLAT.gainsDb else preset.gainsDb
        AudioSettings(
            core = PlaybackCore.fromId(prefs[audioCoreKey]),
            dspEnabled = prefs[audioDspEnabledKey] ?: false,
            eqEnabled = prefs[audioEqEnabledKey] ?: true,
            eqPreset = preset,
            bandGainsDb = AudioSettings.decodeBands(prefs[audioEqBandsKey], fallbackBands),
            bassBoost = prefs[audioBassBoostKey] ?: 0,
            surround = prefs[audioSurroundKey] ?: 0,
            preampDb = prefs[audioPreampKey] ?: 0f,
            limiterEnabled = prefs[audioLimiterKey] ?: true,
        ).normalized()
    }

    suspend fun setSkin(id: String) {
        context.dataStore.edit { it[skinKey] = id }
    }

    suspend fun addMusicFolder(uri: String) {
        context.dataStore.edit { prefs ->
            prefs[musicFoldersKey] = prefs[musicFoldersKey].orEmpty() + uri
        }
    }

    suspend fun clearMusicFolders() {
        context.dataStore.edit { it.remove(musicFoldersKey) }
    }

    suspend fun removeMusicFolder(uri: String) {
        context.dataStore.edit { prefs ->
            prefs[musicFoldersKey] = prefs[musicFoldersKey].orEmpty().filterNot { it == uri }.toSet()
        }
    }

    suspend fun savePlaybackState(json: String) {
        context.dataStore.edit { it[playbackStateKey] = json }
    }

    suspend fun setFloatingLyricsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[floatingLyricsEnabledKey] = enabled }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        context.dataStore.edit { it[playbackSpeedKey] = speed }
    }

    suspend fun saveSleepTimer(minutes: Int, endMs: Long) {
        context.dataStore.edit {
            it[sleepTimerMinutesKey] = minutes
            it[sleepTimerEndKey] = endMs
        }
    }

    suspend fun clearSleepTimer() {
        context.dataStore.edit {
            it[sleepTimerMinutesKey] = 0
            it[sleepTimerEndKey] = 0L
        }
    }

    /** 整包写入音效设置，供界面拖动滑块时防抖保存；一次事务落盘，避免高频 DataStore 写入。 */
    suspend fun saveAudioSettings(settings: AudioSettings) {
        val safe = settings.normalized()
        context.dataStore.edit { prefs ->
            prefs[audioCoreKey] = safe.core.id
            prefs[audioDspEnabledKey] = safe.dspEnabled
            prefs[audioEqEnabledKey] = safe.eqEnabled
            prefs[audioEqPresetKey] = safe.eqPreset.id
            prefs[audioEqBandsKey] = AudioSettings.encodeBands(safe.bandGainsDb)
            prefs[audioBassBoostKey] = safe.bassBoost
            prefs[audioSurroundKey] = safe.surround
            prefs[audioPreampKey] = safe.preampDb
            prefs[audioLimiterKey] = safe.limiterEnabled
        }
    }

    suspend fun setPlaybackCore(core: PlaybackCore) {
        context.dataStore.edit { it[audioCoreKey] = core.id }
    }

    suspend fun setDspEnabled(enabled: Boolean) {
        context.dataStore.edit { it[audioDspEnabledKey] = enabled }
    }

    suspend fun setEqEnabled(enabled: Boolean) {
        context.dataStore.edit { it[audioEqEnabledKey] = enabled }
    }

    /** 选择预设时同时把对应频段写入，避免预设与曲线展示不一致。 */
    suspend fun setEqPreset(preset: EqPreset) {
        context.dataStore.edit { prefs ->
            prefs[audioEqPresetKey] = preset.id
            prefs[audioEqBandsKey] = AudioSettings.encodeBands(
                if (preset == EqPreset.CUSTOM) {
                    val currentPreset = EqPreset.fromId(prefs[audioEqPresetKey])
                    val fallback = if (currentPreset == EqPreset.CUSTOM) EqPreset.FLAT.gainsDb else currentPreset.gainsDb
                    AudioSettings.decodeBands(prefs[audioEqBandsKey], fallback)
                } else {
                    preset.gainsDb
                }
            )
        }
    }

    suspend fun setEqBand(index: Int, gainDb: Float) {
        if (index !in 0 until AudioSettings.EQ_BAND_COUNT) return
        context.dataStore.edit { prefs ->
            val preset = EqPreset.fromId(prefs[audioEqPresetKey])
            val fallback = if (preset == EqPreset.CUSTOM) EqPreset.FLAT.gainsDb else preset.gainsDb
            val bands = AudioSettings.decodeBands(prefs[audioEqBandsKey], fallback).toMutableList()
            bands[index] = gainDb.coerceIn(AudioSettings.MIN_BAND_DB, AudioSettings.MAX_BAND_DB)
            prefs[audioEqPresetKey] = EqPreset.CUSTOM.id
            prefs[audioEqBandsKey] = AudioSettings.encodeBands(bands)
        }
    }

    suspend fun setBassBoost(value: Int) {
        context.dataStore.edit { it[audioBassBoostKey] = value.coerceIn(0, 100) }
    }

    suspend fun setSurround(value: Int) {
        context.dataStore.edit { it[audioSurroundKey] = value.coerceIn(0, 100) }
    }

    suspend fun setPreampDb(value: Float) {
        val safe = value.takeIf { it.isFinite() } ?: 0f
        context.dataStore.edit {
            it[audioPreampKey] = safe.coerceIn(AudioSettings.MIN_PREAMP_DB, AudioSettings.MAX_PREAMP_DB)
        }
    }

    suspend fun setLimiterEnabled(enabled: Boolean) {
        context.dataStore.edit { it[audioLimiterKey] = enabled }
    }


    companion object {
        const val SKIN_LIGHT = "smartisan_light"
        const val SKIN_DARK = "smartisan_dark"
        const val SKIN_SAKURA = "sakura_pink"
        const val SKIN_OCEAN = "ocean_blue"
        const val SKIN_FOREST = "forest_green"
    }
}