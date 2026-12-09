package com.luckst4r.cardscanner.pricing

import android.util.Log
import com.luckst4r.cardscanner.data.CardDao
import com.luckst4r.cardscanner.data.ScannedCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Looks up prices for identified cards in the background, 100 cards per call. */
class PriceRepository(
    private val dao: CardDao,
    private val pricing: CardSightPricing,
    private val scope: CoroutineScope,
) {
    private val lock = Mutex()
    private var running = false

    private val _lastError = MutableStateFlow<String?>(null)
    /** Last pricing failure, shown on the Cards tab. Cleared by the next success. */
    val lastError: StateFlow<String?> = _lastError

    fun run() {
        scope.launch {
            lock.withLock {
                if (running) return@launch
                running = true
            }
            try {
                while (true) {
                    val batch = dao.unpriced(100)
                    if (batch.isEmpty()) break
                    priceBatch(batch)
                }
                _lastError.value = null
            } catch (e: Exception) {
                Log.w("PriceRepository", "Pricing stopped", e)
                _lastError.value = e.message ?: e.javaClass.simpleName
            } finally {
                lock.withLock { running = false }
            }
        }
    }

    /** Looks every price up again, e.g. a month later. */
    fun refreshAll() {
        scope.launch {
            dao.clearPrices()
            run()
        }
    }

    private suspend fun priceBatch(batch: List<ScannedCard>) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val (parallels, base) = batch.partition { it.parallelId.isNotBlank() }
        val prices = HashMap<Long, MarketPrice>()
        if (base.isNotEmpty()) {
            val byId = pricing.baseCards(base.map { it.catalogCardId }.distinct())
            base.forEach { prices[it.id] = byId[it.catalogCardId] ?: MarketPrice(null, 0, "CardSight: no price data") }
        }
        for (card in parallels) {
            prices[card.id] = pricing.parallelCard(card.catalogCardId, card.parallelId)
        }
        for (card in batch) {
            val p = prices[card.id] ?: continue
            // Re-read so an edit made while we waited is not overwritten.
            val current = dao.get(card.id) ?: continue
            if (current.catalogCardId != card.catalogCardId || current.parallelId != card.parallelId) continue
            dao.update(
                current.copy(
                    marketValue = p.value?.let { Math.round(it * 100) / 100.0 },
                    priceSales = p.sampleSize,
                    priceSource = p.source,
                    priceDate = today,
                ),
            )
        }
    }
}
