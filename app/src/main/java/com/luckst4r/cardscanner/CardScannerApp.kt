package com.luckst4r.cardscanner

import android.app.Application
import com.luckst4r.cardscanner.data.AppDatabase
import com.luckst4r.cardscanner.data.SettingsStore
import com.luckst4r.cardscanner.identify.CardSightIdentifier
import com.luckst4r.cardscanner.pricing.CardSightPricing
import com.luckst4r.cardscanner.pricing.PriceRepository
import com.luckst4r.cardscanner.scan.ScanRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import java.io.File

/** Holds the app-wide objects. Small enough that a DI framework is not worth it. */
class CardScannerApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var database: AppDatabase
    lateinit var settings: SettingsStore
    lateinit var scans: ScanRepository
    lateinit var prices: PriceRepository

    /** Volume buttons act as a shutter; the scan screen listens here. */
    val shutterPresses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.create(this)
        settings = SettingsStore(this)
        val apiKey = { settings.settings.value.cardSightApiKey }
        prices = PriceRepository(database.cards(), CardSightPricing(apiKey), scope)
        val photoDir = File(getExternalFilesDir(null) ?: filesDir, "photos").apply { mkdirs() }
        scans = ScanRepository(
            dao = database.cards(),
            settings = settings,
            identifier = CardSightIdentifier(apiKey = apiKey),
            photoDir = photoDir,
            scope = scope,
            onQueueEmpty = { prices.run() },
        )
        // Pick up any cards that were waiting when the app was last closed.
        scans.processQueue()
        prices.run()
    }
}
