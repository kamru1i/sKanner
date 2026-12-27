package me.kamrulislam.skanner.ocr

import me.kamrulislam.skanner.update.SemanticVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTitleAndVersionTest {

    @Test
    fun suggestTitle_extractsMeaningfulHeading() {
        val text = "1234\n  Invoice #2026-44 \nTotal Due: 500"
        val title = SmartTitleHelper.suggestTitle(text, 0L)
        assertEquals("Invoice #2026-44", title)
    }

    @Test
    fun suggestTitle_extractsBanglaHeading() {
        val text = "12\nজাতীয় পরিচয়পত্র\nনাম: কামরুল ইসলাম"
        val title = SmartTitleHelper.suggestTitle(text, 0L)
        assertEquals("জাতীয় পরিচয়পত্র", title)
    }

    @Test
    fun suggestTitle_fallsBackToTimestampWhenBlank() {
        val title = SmartTitleHelper.suggestTitle("   \n  123 ", 1_700_000_000_000L)
        assertTrue(title.startsWith("sKanner_"))
    }

    @Test
    fun ocrLineBox_jsonRoundTrip() {
        val boxes = listOf(
            OcrLineBox("Hello \"World\"", 0.1f, 0.2f, 0.8f, 0.28f),
            OcrLineBox("Line Two", 0.1f, 0.35f, 0.6f, 0.42f),
        )
        val json = OcrLineBox.listToJson(boxes)
        val parsed = OcrLineBox.listFromJson(json)
        assertEquals(2, parsed.size)
        assertEquals("Hello \"World\"", parsed[0].text)
        assertEquals(0.35f, parsed[1].top, 1e-4f)
    }

    @Test
    fun semanticVersion_comparesCorrectly() {
        assertTrue(SemanticVersion.compare("1.0.0", "v1.0.1") > 0)
        assertTrue(SemanticVersion.compare("1.0.0", "1.1.0") > 0)
        assertEquals(0, SemanticVersion.compare("1.2.0", "v1.2"))
        assertTrue(SemanticVersion.compare("2.0.0", "1.9.9") < 0)
    }
}
