package com.luckst4r.cardscanner.pricing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Ungraded eBay prices from CardSight (/v1/pricing). Base cards go 100 at a time through
 * the bulk endpoint; cards with a parallel need their own call because the parallel
 * filter applies to the whole request.
 */
class CardSightPricing(
    private val apiKey: () -> String,
    private val baseUrl: String = "https://api.cardsight.ai",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    /** Base-card prices for up to 100 catalog card ids. Missing ids had no data. */
    suspend fun baseCards(cardIds: List<String>): Map<String, MarketPrice> = withContext(Dispatchers.IO) {
        require(cardIds.size <= 100)
        val body = buildJsonObject {
            putJsonArray("card_ids") { cardIds.forEach { add(JsonPrimitive(it)) } }
            put("parallel_id", JsonNull)   // base card only
            put("grade_id", JsonNull)      // ungraded only
            put("period", PERIOD)
            put("listing_type", "both")
            put("limit", 50)
        }.toString()
        val request = Request.Builder()
            .url("$baseUrl/v1/pricing/")
            .header("X-API-Key", key())
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        parseBulk(execute(request))
    }

    /** Prices for one card's parallel. */
    suspend fun parallelCard(cardId: String, parallelId: String): MarketPrice = withContext(Dispatchers.IO) {
        val url = "$baseUrl/v1/pricing/$cardId".toHttpUrl().newBuilder()
            .addQueryParameter("parallel_id", parallelId)
            .addQueryParameter("grade_id", "null")
            .addQueryParameter("period", PERIOD)
            .addQueryParameter("listing_type", "both")
            .addQueryParameter("limit", "50")
            .build()
        val request = Request.Builder().url(url).header("X-API-Key", key()).get().build()
        parseSingle(execute(request), parallelId)
    }

    private fun key(): String = apiKey().also {
        if (it.isBlank()) throw IOException("Add your CardSight API key in Settings")
    }

    private fun execute(request: Request): String = client.newCall(request).execute().use { r ->
        val text = r.body?.string().orEmpty()
        if (!r.isSuccessful) throw IOException("Pricing failed (HTTP ${r.code}) ${text.take(200)}")
        text
    }

    companion object {
        /** Look back one year of eBay listings. */
        const val PERIOD = "1y"

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        @Serializable
        data class Record(
            val price: Double = 0.0,
            val listing_type: String? = null,
            val parallel_id: String? = null,
        )

        @Serializable
        data class Raw(val records: List<Record> = emptyList())

        @Serializable
        data class Pricing(val raw: Raw = Raw())

        @Serializable
        data class BulkResult(val card_id: String = "", val success: Boolean = false, val data: Pricing? = null)

        @Serializable
        data class Bulk(val results: List<BulkResult> = emptyList())

        private fun Raw.toRecords() = records.map {
            PriceRecord(price = it.price, sold = it.listing_type == "auction", parallelId = it.parallel_id)
        }

        /** Public for tests. */
        fun parseBulk(body: String): Map<String, MarketPrice> =
            json.decodeFromString(Bulk.serializer(), body).results
                .filter { it.success && it.data != null }
                .associate { it.card_id to PriceRules.market(it.data!!.raw.toRecords(), null) }

        /** Public for tests. */
        fun parseSingle(body: String, parallelId: String): MarketPrice =
            PriceRules.market(json.decodeFromString(Pricing.serializer(), body).raw.toRecords(), parallelId)
    }
}
