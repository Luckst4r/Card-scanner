package com.luckst4r.cardscanner.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val cardSightApiKey: String = "",
    /** "auto" lets the service detect the sport; otherwise e.g. "baseball", "football". */
    val segment: String = "auto",
    /** Storage box that new scans go into. Slots number up from 1 inside each box. */
    val boxNumber: Int = 1,
    /** Photograph the back too: the next steady picture after a front is that card's back. */
    val captureBacks: Boolean = false,
    /** Hands-free: take a photo whenever a new card settles under the camera. */
    val autoCapture: Boolean = true,
    /** How long the picture must be still before an automatic capture, in ms. */
    val settleMillis: Long = 600,
)

/** Small SharedPreferences store, exposed as a StateFlow for Compose. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = state.asStateFlow()

    private fun load() = AppSettings(
        cardSightApiKey = prefs.getString("apiKey", "") ?: "",
        segment = prefs.getString("segment", "auto") ?: "auto",
        boxNumber = prefs.getInt("boxNumber", 1),
        captureBacks = prefs.getBoolean("captureBacks", false),
        autoCapture = prefs.getBoolean("autoCapture", true),
        settleMillis = prefs.getLong("settleMillis", 600),
    )

    fun update(transform: (AppSettings) -> AppSettings) {
        val s = transform(state.value)
        prefs.edit()
            .putString("apiKey", s.cardSightApiKey.trim())
            .putString("segment", s.segment)
            .putInt("boxNumber", s.boxNumber)
            .putBoolean("captureBacks", s.captureBacks)
            .putBoolean("autoCapture", s.autoCapture)
            .putLong("settleMillis", s.settleMillis)
            .apply()
        state.value = s
    }
}
