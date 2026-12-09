package com.luckst4r.cardscanner.pricing

import com.luckst4r.cardscanner.data.ScanStatus
import com.luckst4r.cardscanner.data.ScannedCard
import com.luckst4r.cardscanner.export.SpreadsheetExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PricingTest {
    @Test
    fun marketUsesSoldPricesForTheRightVariant() {
        val records = listOf(
            PriceRecord(2.0, sold = true, parallelId = null),
            PriceRecord(4.0, sold = true, parallelId = null),
            PriceRecord(100.0, sold = true, parallelId = null),
            PriceRecord(50.0, sold = true, parallelId = "gold"),
            PriceRecord(9.0, sold = false, parallelId = null),
        )
        assertEquals(MarketPrice(4.0, 3, "CardSight eBay sold"), PriceRules.market(records, null))
        assertEquals(50.0, PriceRules.market(records, "gold").value!!, 0.001)
        assertEquals(0, PriceRules.market(listOf(PriceRecord(9.0, false, null)), null).sampleSize)
        assertNull(PriceRules.market(emptyList(), null).value)
    }

    @Test
    fun listPriceAndTier() {
        assertEquals(0.99, PriceRules.listPrice(0.30), 0.001)
        assertEquals(3.99, PriceRules.listPrice(4.37), 0.001)
        assertEquals(4.99, PriceRules.listPrice(4.60), 0.001)
        assertEquals("grade", PriceRules.tier(60.0, "Near Mint"))
        assertEquals("single", PriceRules.tier(60.0, "Excellent"))
        assertEquals("lot", PriceRules.tier(1.5, "Excellent"))
        assertEquals("bulk", PriceRules.tier(0.4, "Excellent"))
        assertEquals(6.0, PriceRules.estimatedValue(10.0, "Excellent"), 0.001)
    }

    @Test
    fun parsesBulkAndSingleResponses() {
        val bulk = """{"results":[
            {"card_id":"a","success":true,"data":{"card":{},"query":{},"meta":{"sources":[],"total_records":3},
              "graded":[],"raw":{"period_days":365,"count":3,"records":[
                {"price":1.5,"listing_type":"auction","source":"ebay","parallel_id":null},
                {"price":2.5,"listing_type":"auction","source":"ebay"},
                {"price":9.0,"listing_type":"fixed","source":"ebay"}]}}},
            {"card_id":"b","success":false,"error":{"code":"x","message":"y"}}],
            "meta":{"requested":2,"successful":1,"failed":1}}"""
        val prices = CardSightPricing.parseBulk(bulk)
        assertEquals(2.0, prices.getValue("a").value!!, 0.001)
        assertEquals(2, prices.getValue("a").sampleSize)
        assertEquals(false, prices.containsKey("b"))

        val single = """{"raw":{"count":1,"records":[{"price":40,"listing_type":"auction","parallel_id":"p1","source":"ebay"}]},"graded":[]}"""
        assertEquals(40.0, CardSightPricing.parseSingle(single, "p1").value!!, 0.001)
    }

    @Test
    fun exportFillsPriceColumns() {
        val card = ScannedCard(
            sku = "B001-0002", boxNumber = 1, slot = 2, frontImage = "f.jpg", status = ScanStatus.IDENTIFIED,
            confidence = "High", catalogCardId = "cid", condition = "Excellent",
            marketValue = 10.0, priceSales = 2, priceSource = "CardSight eBay sold", priceDate = "2026-12-09",
        )
        val row = SpreadsheetExporter.row(card)
        fun col(n: String) = row[SpreadsheetExporter.COLUMNS.indexOf(n)]
        assertEquals(SpreadsheetExporter.COLUMNS.size, row.size)
        assertEquals(10.0, col("market_value"))
        assertEquals(6.0, col("est_value"))
        assertEquals(5.99, col("list_price"))
        assertEquals("single", col("tier"))
        assertEquals("cid", col("price_guide_id"))
        assertEquals("Y", col("needs_review")) // only 2 sales
        assertEquals(null, col("lot_id"))
    }
}
