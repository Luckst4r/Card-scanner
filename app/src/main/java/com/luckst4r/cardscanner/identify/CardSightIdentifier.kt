package com.luckst4r.cardscanner.identify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * CardSight AI (https://cardsight.ai). POST /v1/identify/card with a multipart "image"
 * field and an X-API-Key header. Covers baseball, football, basketball, hockey, MMA,
 * Pokemon and Magic.
 */
class CardSightIdentifier(
    private val apiKey: () -> String,
    private val baseUrl: String = "https://api.cardsight.ai",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build(),
) : CardIdentifier {

    override suspend fun identify(jpeg: ByteArray, segment: String): IdentifyResult =
        withContext(Dispatchers.IO) {
            val key = apiKey()
            if (key.isBlank()) throw IOException("Add your CardSight API key in Settings")
            val path = if (segment.isBlank() || segment == "auto") "/v1/identify/card"
            else "/v1/identify/card/$segment"
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("image", "card.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
                .build()
            val request = Request.Builder()
                .url(baseUrl + path)
                .header("X-API-Key", key)
                .post(body)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val hint = when (response.code) {
                        401, 403 -> "API key was rejected"
                        429 -> "Rate or monthly limit reached"
                        else -> "Server error"
                    }
                    throw IOException("$hint (HTTP ${response.code}) ${text.take(200)}")
                }
                val result = parse(text)
                if (result is IdentifyResult.Found && result.card.sport.isBlank()) {
                    IdentifyResult.Found(result.card.copy(sport = segmentName(result.card.segmentId, segment)))
                } else result
            }
        }

    private var segmentNames: Map<String, String>? = null

    /** Maps a segment UUID to its name ("Baseball"), loading the list once per app run. */
    private fun segmentName(segmentId: String, requested: String): String {
        val fallback = if (requested == "auto") "" else requested.replaceFirstChar { it.uppercase() }
        if (segmentId.isBlank()) return fallback
        val names = segmentNames ?: runCatching {
            val request = Request.Builder()
                .url("$baseUrl/v1/catalog/segments?take=100")
                .header("X-API-Key", apiKey())
                .build()
            client.newCall(request).execute().use { r ->
                json.decodeFromString(Segments.serializer(), r.body?.string().orEmpty())
                    .segments.associate { it.id to it.name }
            }
        }.getOrNull()?.also { segmentNames = it }
        return names?.get(segmentId) ?: fallback
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        @Serializable
        data class Segments(val segments: List<Segment> = emptyList())

        @Serializable
        data class Segment(val id: String = "", val name: String = "")

        @Serializable
        data class Response(
            val success: Boolean = false,
            val detections: List<Detection> = emptyList(),
            val detectedCount: Int? = null,
        )

        @Serializable
        data class Detection(
            val confidence: String = "",
            val card: Card = Card(),
            val grading: Grading? = null,
            val zIndex: Int? = null,
        )

        @Serializable
        data class Card(
            val id: String? = null,
            val segmentId: String? = null,
            val year: String? = null,
            val manufacturer: String? = null,
            val releaseName: String? = null,
            val setName: String? = null,
            val name: String? = null,
            val number: String? = null,
            val numberedTo: Int? = null,
            val attributes: List<String> = emptyList(),
            val fields: List<Field> = emptyList(),
            val parallelSuggestions: List<Parallel> = emptyList(),
            val suggestions: List<Card> = emptyList(),
        )

        @Serializable
        data class Field(val key: String = "", val value: String = "")

        @Serializable
        data class Parallel(val id: String = "", val name: String = "", val numberedTo: Int? = null, val confidence: String? = null)

        @Serializable
        data class Grading(val company: Named? = null, val grade: Grade? = null)

        @Serializable
        data class Named(val name: String = "")

        @Serializable
        data class Grade(val value: String? = null)

        /** Turns a CardSight response body into a result. Public for tests. */
        fun parse(body: String): IdentifyResult {
            val response = json.decodeFromString(Response.serializer(), body)
            val identified = response.detections.filter { it.card.isMatched() }
            if (identified.isEmpty()) {
                val seen = (response.detectedCount ?: response.detections.size) > 0
                return if (seen) IdentifyResult.NoMatch else IdentifyResult.NoCard
            }
            // Several cards can be in frame; take the one closest to the camera.
            val best = identified.maxBy { it.zIndex ?: 0 }
            return IdentifyResult.Found(best.toIdentified())
        }

        private fun Card.field(key: String): String =
            fields.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value.orEmpty()

        private fun Card.isMatched(): Boolean = id != null || !releaseName.isNullOrBlank() || !name.isNullOrBlank()

        private fun Detection.toIdentified(): IdentifiedCard =
            card.toIdentified(confidence).copy(
                gradingCompany = grading?.company?.name.orEmpty(),
                grade = grading?.grade?.value.orEmpty(),
            )

        private fun Card.toIdentified(confidence: String): IdentifiedCard {
            val attrs = attributes.map { it.lowercase() }
            val parallel = parallelSuggestions.firstOrNull()
            val set = setName.orEmpty()
            val isBase = set.isBlank() || set.equals("Base", true) || set.equals("Base Set", true)
            return IdentifiedCard(
                confidence = confidence,
                exactMatch = id != null,
                catalogCardId = id.orEmpty(),
                segmentId = segmentId.orEmpty(),
                playerName = name.orEmpty(),
                year = year.orEmpty(),
                manufacturer = manufacturer.orEmpty(),
                setName = releaseName.orEmpty(),
                subsetInsert = if (isBase) "" else set,
                cardNumber = number.orEmpty(),
                parallel = parallel?.name.orEmpty(),
                parallelId = parallel?.id.orEmpty(),
                numberedTo = parallel?.numberedTo ?: numberedTo,
                rookie = attrs.any { it.contains("rookie") || it == "rc" },
                autograph = attrs.any { it.contains("auto") },
                relic = attrs.any { it.contains("relic") || it.contains("memorabilia") || it.contains("patch") || it.contains("jersey") },
                rarity = field("RARITY"),
                language = field("CARD_LANGUAGE"),
                suggestions = suggestions.map { it.toIdentified("") },
            )
        }
    }
}
