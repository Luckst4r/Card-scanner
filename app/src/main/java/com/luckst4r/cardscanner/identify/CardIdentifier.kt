package com.luckst4r.cardscanner.identify

/** What an identification service found for one card. */
data class IdentifiedCard(
    val confidence: String,
    /** True when the card itself matched; false when only its set matched. */
    val exactMatch: Boolean,
    val catalogCardId: String = "",
    /** Service-specific id of the sport/game, resolved to [sport] by the identifier. */
    val segmentId: String = "",
    /** Sport or game name, e.g. "Baseball" or "Pokemon". */
    val sport: String = "",
    val playerName: String = "",
    val year: String = "",
    val manufacturer: String = "",
    val setName: String = "",
    val subsetInsert: String = "",
    val cardNumber: String = "",
    val parallel: String = "",
    /** Service id of the parallel, needed to price it. Blank for the base card. */
    val parallelId: String = "",
    val numberedTo: Int? = null,
    val rookie: Boolean = false,
    val autograph: Boolean = false,
    val relic: Boolean = false,
    /** Trading card games: rarity such as "Holo Rare". */
    val rarity: String = "",
    /** ISO 639-1 language of the printed card, e.g. "en" or "ja", when the service reports it. */
    val language: String = "",
    val gradingCompany: String = "",
    val grade: String = "",
    val suggestions: List<IdentifiedCard> = emptyList(),
)

sealed interface IdentifyResult {
    /** The card closest to the camera, if any card was matched. */
    data class Found(val card: IdentifiedCard) : IdentifyResult
    /** A card was seen but nothing matched. */
    data object NoMatch : IdentifyResult
    /** No card in the picture at all (an empty scan stand). */
    data object NoCard : IdentifyResult
}

/**
 * A service that turns a card photo into card details. CardSight is the first
 * implementation; this seam leaves room for others (e.g. a vision LLM fallback).
 */
interface CardIdentifier {
    /** @param segment "auto" or a sport/game name such as "baseball". Throws on network or API errors. */
    suspend fun identify(jpeg: ByteArray, segment: String): IdentifyResult
}
