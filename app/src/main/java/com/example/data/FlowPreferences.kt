package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.flowDataStore: DataStore<Preferences> by preferencesDataStore(name = "flowframe_prefs")

class FlowPreferences(private val context: Context) {

    private val keyAllow144 = booleanPreferencesKey("allow_144_any_device")
    private val keyBurnWatermark = booleanPreferencesKey("burn_watermark")

    val allow144AnyDevice: Flow<Boolean> = context.flowDataStore.data.map { prefs ->
        prefs[keyAllow144] ?: false
    }

    val burnWatermark: Flow<Boolean> = context.flowDataStore.data.map { prefs ->
        prefs[keyBurnWatermark] ?: false
    }

    suspend fun setAllow144AnyDevice(enabled: Boolean) {
        context.flowDataStore.edit { prefs ->
            prefs[keyAllow144] = enabled
        }
    }

    suspend fun setBurnWatermark(enabled: Boolean) {
        context.flowDataStore.edit { prefs ->
            prefs[keyBurnWatermark] = enabled
        }
    }
}
