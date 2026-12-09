package com.luckst4r.cardscanner.pricing

import kotlin.math.floor

/** One eBay listing from the price source. */
data class PriceRecord(
    val price: Double,
    /** true = completed auction sale; false = Buy It Now asking price (not necessarily sold). */
    val sold: Boolean,
    /** Parallel UUID, or null for the base card. */
    val parallelId: String?,
)

/** A card's market value before the condition adjustment. */
data class MarketPrice(
    val value: Double?,
    /** Number of listings the value is based on. */
    val sampleSize: Int,
    val source: String,
)

/**
 * The pricing rules from the eBay listing plan (section 3 and 5). All numbers are starting
 * guesses to tune after the pilot.
 */
object PriceRules {
    /** Fewer sales than this and the price is flagged for a person to check. */
    const val MIN_SALES = 3

    /** Condition multipliers applied to the market value. */
    val CONDITION_FACTOR = mapOf(
        "Near Mint" to 1.0,
        "Excellent" to 0.6,
        "Very Good" to 0.35,
        "Poor" to 0.15,
    )

    /**
     * Median of recent sold prices for this exact card and parallel (null = base card).
     * Falls back to asking prices, clearly labelled, when there are no sales.
     */
    fun market(records: List<PriceRecord>, parallelId: String?): MarketPrice {
        val matching = records.filter { it.parallelId == parallelId && it.price > 0 }
        val sold = matching.filter { it.sold }
        if (sold.isNotEmpty()) {
            return MarketPrice(median(sold.map { it.price }), sold.size, "CardSight eBay sold")
        }
        val asks = matching.filter { !it.sold }
        if (asks.isNotEmpty()) {
            return MarketPrice(median(asks.map { it.price }), 0, "CardSight eBay asking (no sales)")
        }
        return MarketPrice(null, 0, "CardSight: no sales found")
    }

    fun median(values: List<Double>): Double {
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2
    }

    /** Market value adjusted for condition. */
    fun estimatedValue(market: Double, condition: String): Double =
        round2(market * (CONDITION_FACTOR[condition] ?: CONDITION_FACTOR.getValue("Excellent")))

    /** Rounds to the nearest .99, never below 0.99. */
    fun listPrice(estimated: Double): Double {
        val whole = floor(estimated + 0.5)
        return round2((whole - 0.01).coerceAtLeast(0.99))
    }

    /** grade: $50+ and Near Mint; single: $3+; lot: $1 to $3; bulk: under $1. */
    fun tier(estimated: Double, condition: String): String = when {
        estimated >= 50 && condition == "Near Mint" -> "grade"
        estimated >= 3 -> "single"
        estimated >= 1 -> "lot"
        else -> "bulk"
    }

    private fun round2(v: Double) = Math.round(v * 100) / 100.0
}
