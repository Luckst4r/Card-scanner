package com.luckst4r.cardscanner.identify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardSightParseTest {
    @Test
    fun picksCardClosestToCamera() {
        val body = """
        {"success":true,"requestId":"r1","detectedCount":2,"identifiedCount":2,"detections":[
          {"confidence":"Low","zIndex":-1,"card":{"id":"c2","name":"Back Card","year":"1990"}},
          {"confidence":"High","zIndex":0,"card":{"id":"c1","segmentId":"s1","year":"2023",
            "manufacturer":"Topps","releaseName":"Topps Chrome","setName":"Base Set","name":"Shohei Ohtani",
            "number":"17","attributes":["Rookie"],"parallelSuggestions":[{"id":"p","name":"Gold Refractor","numberedTo":50}],
            "unknownField":123}}
        ]}
        """.trimIndent()
        val result = CardSightIdentifier.parse(body)
        assertTrue(result is IdentifyResult.Found)
        val card = (result as IdentifyResult.Found).card
        assertEquals("Shohei Ohtani", card.playerName)
        assertEquals("Topps Chrome", card.setName)
        assertEquals("", card.subsetInsert)
        assertEquals("Gold Refractor", card.parallel)
        assertEquals(50, card.numberedTo)
        assertTrue(card.rookie)
        assertTrue(card.exactMatch)
        assertEquals("s1", card.segmentId)
    }

    @Test
    fun emptyStandIsNoCard() {
        assertEquals(IdentifyResult.NoCard, CardSightIdentifier.parse("""{"success":true,"requestId":"r","detections":[],"detectedCount":0}"""))
    }

    @Test
    fun seenButUnmatchedIsNoMatch() {
        assertEquals(
            IdentifyResult.NoMatch,
            CardSightIdentifier.parse("""{"success":false,"requestId":"r","detections":[{"confidence":"Low","card":{}}],"detectedCount":1}"""),
        )
    }
}
