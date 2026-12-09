package com.luckst4r.cardscanner.export

import com.luckst4r.cardscanner.data.ScannedCard
import com.luckst4r.cardscanner.pricing.PriceRules
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The "Cards" sheet: one row per physical card. Column names match the eBay listing
 * plan so the listing script can read the file directly. The pricing and listing
 * columns are left blank here; later steps fill them in.
 */
object SpreadsheetExporter {
    const val SHEET = "Cards"

    /** Columns the scanner fills. */
    val SCANNER_COLUMNS = listOf(
        "sku", "storage_location", "category", "sport", "year", "manufacturer", "set_name",
        "card_number", "player_name", "team", "subset_insert", "parallel_variation",
        "serial_number", "rookie", "autograph", "relic", "condition", "grading_company", "grade",
        "rarity", "language",
        "front_image", "back_image", "id_confidence", "needs_review", "scan_status",
        "suggested_title", "catalog_card_id", "scanned_at", "notes",
    )

    /**
     * Pricing columns. The app fills these from CardSight's eBay data using the listing
     * plan's rules (see PriceRules). market_value is before the condition adjustment;
     * est_value is after it. lot_id is left for the listing step.
     */
    val PRICE_COLUMNS = listOf(
        "price_source", "price_guide_id", "market_value", "price_sales", "est_value",
        "price_date", "list_price", "tier", "lot_id",
    )

    /** Columns for the listing step, exported blank. */
    val LATER_COLUMNS = listOf(
        "ebay_offer_id", "ebay_listing_id", "listing_status", "listed_date", "sold_date",
        "sold_price", "ebay_error",
    )

    val COLUMNS = SCANNER_COLUMNS + PRICE_COLUMNS + LATER_COLUMNS

    fun row(card: ScannedCard): List<Any?> {
        fun yn(b: Boolean) = if (b) "Y" else "N"
        val serial = card.serialNumber.ifBlank { card.numberedTo?.let { "/$it" } ?: "" }
        val scanner = listOf(
            card.sku, card.storageLocation, card.category, card.sport, card.year, card.manufacturer,
            card.setName, card.cardNumber, card.playerName, card.team, card.subsetInsert, card.parallel,
            serial, yn(card.rookie), yn(card.autograph), yn(card.relic), card.condition,
            card.gradingCompany, card.grade, card.rarity, card.language, card.frontImage, card.backImage, card.idConfidence,
            yn(card.needsReview || card.priceNeedsReview), card.status.name, card.suggestedTitle(), card.catalogCardId,
            timestamp(card.scannedAt), listOfNotNull(card.notes.ifBlank { null }, card.errorMessage).joinToString("; "),
        )
        val est = card.estimatedValue
        val priced = card.priceDate.isNotBlank()
        val price = listOf(
            card.priceSource.ifBlank { null },
            if (priced) card.catalogCardId else null,
            card.marketValue,
            if (priced) card.priceSales else null,
            est,
            card.priceDate.ifBlank { null },
            est?.let { PriceRules.listPrice(it) },
            est?.let { PriceRules.tier(it, card.condition) },
            null,
        )
        return scanner + price + List(LATER_COLUMNS.size) { null }
    }

    /** Writes the Cards sheet. Returns the number of cards written. */
    fun writeXlsx(cards: Sequence<ScannedCard>, out: OutputStream): Int =
        XlsxWriter(SHEET, COLUMNS).write(out, cards.map { row(it) })

    /** Zips every card photo, named by SKU, for upload alongside the spreadsheet. */
    fun writePhotosZip(cards: Sequence<ScannedCard>, photoDir: File, out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            zip.setLevel(0) // JPEGs are already compressed.
            for (card in cards) {
                for (name in listOf(card.frontImage, card.backImage)) {
                    val file = File(photoDir, name)
                    if (name.isBlank() || !file.exists()) continue
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    private fun timestamp(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getDefault() }
            .format(Date(millis))
}
