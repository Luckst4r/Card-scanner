package com.luckst4r.cardscanner.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Where a card is in the identify pipeline. */
enum class ScanStatus {
    /** Photo taken, waiting to be sent for identification. */
    PENDING,
    /** Matched with high confidence. */
    IDENTIFIED,
    /** Matched, but with medium/low confidence or only to a set. A person should check it. */
    NEEDS_REVIEW,
    /** A card was seen but nothing in the catalog matched. */
    NO_MATCH,
    /** The request failed (network, quota, bad key). Can be retried. */
    ERROR,
    /** Checked and corrected by hand. */
    CONFIRMED,
}

/** Top level card category. Sports and Pokemon now; MTG later. */
object CardCategory {
    const val SPORTS = "Sports"
    const val POKEMON = "Pokemon"
    const val MTG = "Magic: The Gathering"

    /** Category from the service's sport/game name, e.g. "Pokémon" -> Pokemon. */
    fun fromSegment(segment: String): String {
        val s = segment.lowercase()
        return when {
            s.contains("pok") -> POKEMON
            s.contains("magic") -> MTG
            else -> SPORTS
        }
    }
}

/**
 * One physical card. This row is also one row of the exported spreadsheet, so the
 * columns are chosen to carry through to eBay listing (title, price, photo, listing status).
 */
@Entity(
    tableName = "cards",
    indices = [Index("status"), Index(value = ["sku"], unique = true)],
)
data class ScannedCard(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Unique stock number that encodes box and slot, e.g. "B003-0147". */
    val sku: String,
    val boxNumber: Int,
    /** Position of the card in its box, in scan order. */
    val slot: Int,
    /** Front photo file name in the app's picture folder, named by SKU. */
    val frontImage: String,
    /** Back photo file name, empty if backs are not being photographed. */
    val backImage: String = "",
    val scannedAt: Long = System.currentTimeMillis(),
    val status: ScanStatus = ScanStatus.PENDING,
    val errorMessage: String? = null,

    // Identification
    val category: String = CardCategory.SPORTS,
    /** Sport (Baseball, Football, ...) or game (Pokemon). */
    val sport: String = "",
    /** Player, or the character for Pokemon cards. */
    val playerName: String = "",
    val team: String = "",
    val year: String = "",
    val manufacturer: String = "",
    /** Product, e.g. "Topps Chrome". */
    val setName: String = "",
    /** Subset or insert, e.g. "Rookie Variations". Empty for the base set. */
    val subsetInsert: String = "",
    val cardNumber: String = "",
    val parallel: String = "",
    /** CardSight parallel id; blank for the base card. Used to price the right variant. */
    val parallelId: String = "",
    /** Print run for numbered cards, e.g. 99 for a /99 card. */
    val numberedTo: Int? = null,
    /** Serial as printed, e.g. "23/99". Filled by hand; the service only knows the print run. */
    val serialNumber: String = "",
    val rookie: Boolean = false,
    val autograph: Boolean = false,
    val relic: Boolean = false,
    /** Trading card games: rarity such as "Holo Rare". */
    val rarity: String = "",
    /** ISO 639-1 language code of the printed card ("en", "ja"); blank if unknown. */
    val language: String = "",
    /** High / Medium / Low from the identification service. */
    val confidence: String = "",
    val catalogCardId: String = "",
    /** Raw JSON list of alternative matches, so the review screen can offer them. */
    val suggestionsJson: String = "",

    // Grading and condition
    val gradingCompany: String = "",
    val grade: String = "",
    /** One of [Conditions.ALL], matching eBay's ungraded card condition descriptor. */
    val condition: String = Conditions.DEFAULT,
    val notes: String = "",

    // Pricing (ungraded market value before the condition adjustment)
    val marketValue: Double? = null,
    /** How many eBay sales the market value is based on. */
    val priceSales: Int = 0,
    val priceSource: String = "",
    /** yyyy-MM-dd of the price lookup; blank means not priced yet. */
    val priceDate: String = "",
) {
    val storageLocation: String get() = "Box $boxNumber, slot $slot"

    val needsReview: Boolean
        get() = status == ScanStatus.NEEDS_REVIEW || status == ScanStatus.NO_MATCH ||
            status == ScanStatus.ERROR || status == ScanStatus.PENDING

    /** Condition-adjusted value, or null if no price. */
    val estimatedValue: Double?
        get() = marketValue?.let { com.luckst4r.cardscanner.pricing.PriceRules.estimatedValue(it, condition) }

    /** Price has too few sales to trust, or the card has no price at all. */
    val priceNeedsReview: Boolean
        get() = priceDate.isNotBlank() && (marketValue == null || priceSales < com.luckst4r.cardscanner.pricing.PriceRules.MIN_SALES)

    /** Confidence as a 0 to 1 number for the spreadsheet. */
    val idConfidence: Double
        get() = when {
            status == ScanStatus.CONFIRMED -> 1.0
            confidence.equals("High", true) -> 0.95
            confidence.equals("Medium", true) -> 0.82
            confidence.equals("Low", true) -> 0.62
            else -> 0.0
        }

    /** A suggested eBay title, within eBay's 80 character limit. */
    fun suggestedTitle(): String {
        val parts = if (category == CardCategory.SPORTS) sportsTitleParts() else tcgTitleParts()
        val title = parts.filter { it.isNotBlank() }.joinToString(" ")
            .replace(Regex("\\s+"), " ").trim()
        return if (title.length <= 80) title else title.take(80).substringBeforeLast(' ')
    }

    /** e.g. "Charizard 4/102 Base Set Holo Rare Pokemon Japanese". */
    private fun tcgTitleParts(): List<String> = buildList {
        if (gradingCompany.isNotBlank() && grade.isNotBlank()) add("$gradingCompany $grade")
        add(playerName)
        add(cardNumber)
        add(setName)
        add(subsetInsert)
        add(parallel)
        if (!parallel.contains(rarity, ignoreCase = true)) add(rarity)
        add(if (category == CardCategory.POKEMON) "Pokemon" else "MTG")
        languageName(language)?.let { add(it) }
        if (year.isNotBlank() && setName.isBlank()) add(year)
    }

    private fun sportsTitleParts(): List<String> = buildList {
            if (gradingCompany.isNotBlank() && grade.isNotBlank()) add("$gradingCompany $grade")
            add(year)
            add(setName.ifBlank { manufacturer })
            add(playerName)
            if (cardNumber.isNotBlank()) add("#$cardNumber")
            add(parallel)
            if (serialNumber.isNotBlank()) add(serialNumber)
            else if (numberedTo != null) add("/$numberedTo")
            if (rookie) add("RC")
            if (autograph) add("Auto")
            if (relic) add("Relic")
    }

    companion object {
        fun sku(box: Int, slot: Int): String = "B%03d-%04d".format(box, slot)

        /** Language name for a title; null for English or unknown, since English is assumed. */
        fun languageName(code: String): String? = when (code.lowercase()) {
            "", "en" -> null
            "ja" -> "Japanese"
            "ko" -> "Korean"
            "zh" -> "Chinese"
            "de" -> "German"
            "fr" -> "French"
            "it" -> "Italian"
            "es" -> "Spanish"
            "pt" -> "Portuguese"
            else -> code.uppercase()
        }
    }
}

object Conditions {
    val ALL = listOf("Near Mint", "Excellent", "Very Good", "Poor")
    /** Guess for bulk ungraded cards; change per card in review. */
    const val DEFAULT = "Excellent"
}
