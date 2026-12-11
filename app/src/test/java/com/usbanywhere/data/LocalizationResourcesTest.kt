package com.usbanywhere.data

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Checks that every supported UI language ships a complete strings.xml with the same keys
 * as the English default, no empty values and the same format specifiers.
 */
class LocalizationResourcesTest {

    private val resDir: File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private val folders = mapOf(
        "es" to "values-es", "zh-CN" to "values-zh-rCN", "ja" to "values-ja", "ko" to "values-ko",
        "de" to "values-de", "fr" to "values-fr", "pt" to "values-pt", "hi" to "values-hi",
        "ar" to "values-ar", "ru" to "values-ru", "it" to "values-it", "id" to "values-in",
        "tr" to "values-tr", "pl" to "values-pl"
    )

    private val formatSpec = Regex("%\\d+\\$[-#+ 0,(]*\\d*(\\.\\d+)?[a-zA-Z]|%%")

    private fun load(folder: String): Map<String, String> {
        val file = File(resDir, "$folder/strings.xml")
        assertTrue("missing ${file.path}", file.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate {
            val e = nodes.item(it) as Element
            e.getAttribute("name") to e.textContent
        }
    }

    private fun specs(s: String) = formatSpec.findAll(s).map { it.value }.sorted().toList()

    @Test
    fun everySupportedLanguageHasAFolder() {
        assertEquals(AppLanguage.SUPPORTED.toSet() - "en", folders.keys)
    }

    @Test
    fun everyLanguageHasExactlyTheEnglishKeysWithMatchingFormats() {
        val en = load("values")
        val problems = mutableListOf<String>()
        for ((lang, folder) in folders) {
            val tr = load(folder)
            (en.keys - "app_name" - tr.keys).forEach { problems += "$lang missing $it" }
            (tr.keys - en.keys).forEach { problems += "$lang extra $it" }
            for ((k, v) in tr) {
                if (v.isBlank()) problems += "$lang empty $k"
                val src = en[k] ?: continue
                if (specs(src) != specs(v)) problems += "$lang format mismatch $k"
            }
            val translated = tr.count { (k, v) -> en[k] != v }
            if (translated * 2 < tr.size) problems += "$lang looks untranslated ($translated/${tr.size})"
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun normalizeMapsSystemTags() {
        assertEquals("es", AppLanguage.normalize("es-ES"))
        assertEquals("en", AppLanguage.normalize("en-US"))
        assertEquals("pt", AppLanguage.normalize("pt-BR"))
        assertEquals("zh-CN", AppLanguage.normalize("zh-Hans-CN"))
        assertEquals("zh-CN", AppLanguage.normalize("zh_TW"))
        assertEquals("id", AppLanguage.normalize("in-ID"))
        assertEquals("ar", AppLanguage.normalize("ar-SA"))
        assertEquals("", AppLanguage.normalize("nl-NL"))
        assertEquals("", AppLanguage.normalize(null))
    }

    @Test
    fun toggleSwitchesBetweenEnglishAndSystem() {
        assertEquals("en", AppLanguage.effectiveLanguage(true, "ja-JP"))
        assertEquals("ja", AppLanguage.effectiveLanguage(false, "ja-JP"))
        assertEquals("en", AppLanguage.effectiveLanguage(false, "nl-NL"))
    }

    @Test
    fun arabicIsRightToLeft() {
        assertTrue(AppLanguage.isRightToLeft("ar"))
        assertTrue(AppLanguage.isRightToLeft("ar-EG"))
        assertFalse(AppLanguage.isRightToLeft("es"))
        assertEquals("🌐 ZH", AppLanguage.badge("zh-CN"))
    }

    @Test
    fun manifestDeclaresRtlSupport() {
        val manifest = File(resDir.parentFile, "AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:supportsRtl=\"true\""))
    }
}
