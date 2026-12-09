package com.luckst4r.cardscanner.scan

import android.util.Log
import com.luckst4r.cardscanner.data.CardCategory
import com.luckst4r.cardscanner.data.CardDao
import com.luckst4r.cardscanner.data.ScanStatus
import com.luckst4r.cardscanner.data.ScannedCard
import com.luckst4r.cardscanner.data.SettingsStore
import com.luckst4r.cardscanner.identify.CardIdentifier
import com.luckst4r.cardscanner.identify.IdentifiedCard
import com.luckst4r.cardscanner.identify.IdentifyResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.Serializable
import java.io.File

/** A simplified alternative match the review screen can apply to a card. */
@Serializable
data class Suggestion(
    val playerName: String = "",
    val year: String = "",
    val manufacturer: String = "",
    val setName: String = "",
    val subsetInsert: String = "",
    val cardNumber: String = "",
    val catalogCardId: String = "",
) {
    fun label() = listOf(year, setName, subsetInsert, playerName, if (cardNumber.isBlank()) "" else "#$cardNumber")
        .filter { it.isNotBlank() }.joinToString(" ")
}

/**
 * Saves captured photos as cards and runs them through identification in the background.
 * Captures never wait on the network, so scanning speed is limited only by the stand.
 */
class ScanRepository(
    private val dao: CardDao,
    private val settings: SettingsStore,
    private val identifier: CardIdentifier,
    val photoDir: File,
    private val scope: CoroutineScope,
    private val concurrency: Int = 3,
    /** Called when every waiting card has been identified (used to start pricing). */
    private val onQueueEmpty: () -> Unit = {},
) {
    private val captureLock = Mutex()
    private val queueLock = Mutex()
    private var queueRunning = false

    /** When photographing backs, true while the next capture is the back of the last card. */
    private val _expectingBack = MutableStateFlow(false)
    val expectingBack: StateFlow<Boolean> = _expectingBack

    /**
     * Files a freshly captured photo. It becomes a new card (front), or the back of the
     * last card when backs are on. Returns the card it belongs to.
     */
    suspend fun onPhotoCaptured(tempFile: File): ScannedCard = captureLock.withLock {
        val s = settings.settings.value
        if (s.captureBacks && _expectingBack.value) {
            val card = dao.latestWithoutBack()
            if (card != null) {
                val name = "${card.sku}_back.jpg"
                tempFile.renameTo(File(photoDir, name))
                val updated = card.copy(backImage = name)
                dao.update(updated)
                _expectingBack.value = false
                return@withLock updated
            }
        }
        val slot = (dao.maxSlot(s.boxNumber) ?: 0) + 1
        val sku = ScannedCard.sku(s.boxNumber, slot)
        val name = "${sku}_front.jpg"
        tempFile.renameTo(File(photoDir, name))
        val card = ScannedCard(sku = sku, boxNumber = s.boxNumber, slot = slot, frontImage = name)
        val id = dao.insert(card)
        _expectingBack.value = s.captureBacks
        processQueue()
        card.copy(id = id)
    }

    /** Removes the last scanned card and its photos (for a misfire or a double capture). */
    suspend fun undoLast() = captureLock.withLock {
        val card = dao.latest() ?: return@withLock
        delete(card)
        _expectingBack.value = false
    }

    suspend fun delete(card: ScannedCard) {
        dao.delete(card.id)
        File(photoDir, card.frontImage).delete()
        if (card.backImage.isNotBlank()) File(photoDir, card.backImage).delete()
    }

    fun skipBack() { _expectingBack.value = false }

    fun retryErrors() = scope.launch {
        dao.retryErrors()
        processQueue()
    }

    /** Starts the background identify loop if it is not already running. */
    fun processQueue() {
        scope.launch {
            queueLock.withLock {
                if (queueRunning) return@launch
                queueRunning = true
            }
            try {
                while (true) {
                    val batch = dao.nextPending(concurrency)
                    if (batch.isEmpty()) {
                        onQueueEmpty()
                        break
                    }
                    batch.map { card -> scope.async { identify(card) } }.awaitAll()
                }
            } finally {
                queueLock.withLock { queueRunning = false }
            }
        }
    }

    private suspend fun identify(card: ScannedCard) {
        val updated = try {
            val jpeg = ImageUtils.uploadJpeg(File(photoDir, card.frontImage))
            when (val result = identifier.identify(jpeg, settings.settings.value.segment)) {
                is IdentifyResult.Found -> card.applyMatch(result.card)
                IdentifyResult.NoMatch -> card.copy(status = ScanStatus.NO_MATCH, errorMessage = null)
                IdentifyResult.NoCard -> card.copy(
                    status = ScanStatus.NO_MATCH,
                    errorMessage = "No card seen in the photo",
                )
            }
        } catch (e: Exception) {
            Log.w("ScanRepository", "Identify failed for ${card.sku}", e)
            card.copy(status = ScanStatus.ERROR, errorMessage = e.message ?: e.javaClass.simpleName)
        }
        // The card may have been edited or deleted while we waited.
        val current = dao.get(card.id) ?: return
        if (current.status == ScanStatus.PENDING) dao.update(updated.copy(backImage = current.backImage))
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decodeSuggestions(raw: String): List<Suggestion> =
            if (raw.isBlank()) emptyList()
            else runCatching { json.decodeFromString(ListSerializer(Suggestion.serializer()), raw) }.getOrDefault(emptyList())

        fun ScannedCard.applyMatch(m: IdentifiedCard): ScannedCard {
            val status = if (m.exactMatch && m.confidence.equals("High", true)) ScanStatus.IDENTIFIED
            else ScanStatus.NEEDS_REVIEW
            val suggestions = m.suggestions.map {
                Suggestion(it.playerName, it.year, it.manufacturer, it.setName, it.subsetInsert, it.cardNumber, it.catalogCardId)
            }
            return copy(
                status = status,
                errorMessage = null,
                confidence = m.confidence,
                catalogCardId = m.catalogCardId,
                sport = m.sport,
                category = CardCategory.fromSegment(m.sport),
                rarity = m.rarity,
                language = m.language,
                playerName = m.playerName,
                year = m.year,
                manufacturer = m.manufacturer,
                setName = m.setName,
                subsetInsert = m.subsetInsert,
                cardNumber = m.cardNumber,
                parallel = m.parallel,
                parallelId = m.parallelId,
                numberedTo = m.numberedTo,
                rookie = m.rookie,
                autograph = m.autograph,
                relic = m.relic,
                gradingCompany = m.gradingCompany,
                grade = m.grade,
                suggestionsJson = if (suggestions.isEmpty()) "" else
                    json.encodeToString(ListSerializer(Suggestion.serializer()), suggestions),
            )
        }
    }
}
