package com.luckst4r.cardscanner.export

import com.luckst4r.cardscanner.data.ScanStatus
import com.luckst4r.cardscanner.data.ScannedCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class XlsxWriterTest {
    private fun entries(bytes: ByteArray): Map<String, String> {
        val out = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                out[e.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        return out
    }

    @Test
    fun columnNames() {
        assertEquals("A", XlsxWriter.columnName(0))
        assertEquals("Z", XlsxWriter.columnName(25))
        assertEquals("AA", XlsxWriter.columnName(26))
        assertEquals("AN", XlsxWriter.columnName(39))
    }

    @Test
    fun escapesXml() {
        assertEquals("Ken Griffey Jr. &amp; &lt;b&gt; &quot;x&quot;", XlsxWriter.escape("Ken Griffey Jr. & <b> \"x\"\u0001"))
    }

    @Test
    fun writesWorkbookWithAllParts() {
        val bytes = ByteArrayOutputStream().also {
            val n = XlsxWriter("Cards", listOf("a", "b")).write(it, sequenceOf(listOf("x", 1.5), listOf(null, "y")))
            assertEquals(2, n)
        }.toByteArray()
        val files = entries(bytes)
        assertTrue(files.keys.containsAll(listOf(
            "[Content_Types].xml", "_rels/.rels", "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml",
        )))
        val sheet = files.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("<c r=\"A2\" t=\"inlineStr\"><is><t xml:space=\"preserve\">x</t></is></c>"))
        assertTrue(sheet.contains("<c r=\"B2\"><v>1.5</v></c>"))
        assertTrue(sheet.contains("<autoFilter ref=\"A1:B3\"/>"))
        assertTrue(files.getValue("xl/workbook.xml").contains("<sheet name=\"Cards\""))
    }

    @Test
    fun cardsSheetMatchesListingPlanColumns() {
        val card = ScannedCard(
            sku = ScannedCard.sku(3, 147), boxNumber = 3, slot = 147, frontImage = "B003-0147_front.jpg",
            status = ScanStatus.IDENTIFIED, confidence = "High", year = "1989", manufacturer = "Upper Deck",
            setName = "Upper Deck", playerName = "Ken Griffey Jr.", cardNumber = "1", rookie = true,
            sport = "Baseball",
        )
        val row = SpreadsheetExporter.row(card)
        assertEquals(SpreadsheetExporter.COLUMNS.size, row.size)
        fun col(name: String) = row[SpreadsheetExporter.COLUMNS.indexOf(name)]
        assertEquals("B003-0147", col("sku"))
        assertEquals("Y", col("rookie"))
        assertEquals("N", col("needs_review"))
        assertEquals(0.95, col("id_confidence"))
        assertEquals("1989 Upper Deck Ken Griffey Jr. #1 RC", col("suggested_title"))
        assertEquals(null, col("est_value"))
    }

    @Test
    fun pokemonRowAndTitle() {
        val card = ScannedCard(
            sku = "B001-0001", boxNumber = 1, slot = 1, frontImage = "B001-0001_front.jpg",
            status = ScanStatus.IDENTIFIED, confidence = "High", category = "Pokemon", sport = "Pokémon",
            playerName = "Charizard", cardNumber = "4/102", setName = "Base Set", year = "1999",
            parallel = "Shadowless", rarity = "Holo Rare", language = "ja",
        )
        assertEquals("Charizard 4/102 Base Set Shadowless Holo Rare Pokemon Japanese", card.suggestedTitle())
        val row = SpreadsheetExporter.row(card)
        assertEquals(SpreadsheetExporter.COLUMNS.size, row.size)
        assertEquals("Holo Rare", row[SpreadsheetExporter.COLUMNS.indexOf("rarity")])
        assertEquals("Pokemon", row[SpreadsheetExporter.COLUMNS.indexOf("category")])
        assertEquals("Pokemon", com.luckst4r.cardscanner.data.CardCategory.fromSegment("Pokémon"))
    }
}
