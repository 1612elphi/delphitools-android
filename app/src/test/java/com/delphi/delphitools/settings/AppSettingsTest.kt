package com.delphi.delphitools.settings

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    @Test
    fun base45MatchesRfc9285() {
        assertEquals("BB8", SettingsQrPayload.base45("AB".toByteArray()))
        assertEquals("QED8WEX0", SettingsQrPayload.base45("ietf!".toByteArray()))
        assertEquals("ietf!", SettingsQrPayload.bytes("QED8WEX0")!!.decodeToString())
        listOf("GGW", "abc", "A").forEach { assertNull(it, SettingsQrPayload.bytes(it)) }
    }

    @Test
    fun readsTheWebsCodeAndItsOwn() {
        // from the web's settingsPayload, as in dt-ios SettingsTransfer.selfCheck
        val web = "DTS1:8 90A8WOOP221FU99RPGT4SM9D007F\$JC13LPAJ4NTVGAE-K47J9DHTCQTAOHKC9L7YP5MG158E6LA4XBJZ1O1VKV5:\$0DCEERKD2TBP4XQBQSCJN1 4A XGP/2XLM71I4UAGFQTSE R421KPYL733+-I2YT6BKK-GI/9.6D1ZNZ+FBRBN/3APQP 01PIGQQP*GH7OU56.08.MV0BCR1N"
        val json = SettingsQrPayload.decode(web)
        assertNotNull(json)
        assertEquals(80, JSONObject(json!!).getJSONObject("values").getInt("output.imageQuality"))
        val sample = """{"v":1,"values":{"home.greatestHits":false}}"""
        assertEquals(sample, SettingsQrPayload.decode(SettingsQrPayload.encode(sample)))
        assertNull(SettingsQrPayload.decode("https://delphi.tools"))
    }

    @Test
    fun decodersAreStrict() {
        assertNull(AppSettings.greatestHits.decode(1))
        assertEquals(false, AppSettings.greatestHits.decode(false)?.value)
        listOf(11, true).forEach { assertNull(AppSettings.recentsCount.decode(it)) }
        assertEquals(10, AppSettings.recentsCount.decode(10)?.value)
        assertNotNull(AppSettings.imageQuality.decode("auto"))
        assertNull(AppSettings.imageQuality.decode("auto")!!.value)
        assertEquals(80, AppSettings.imageQuality.decode(80)?.value)
        assertNull(AppSettings.imageQuality.decode(0))
        assertNull(AppSettings.saveOrShare.decode("open"))
        assertNull(AppSettings.unitFavourites.decode(JSONArray(listOf(1))))
    }

    @Test
    fun structuredValuesRoundTrip() {
        val style = QrStyle("dots", "leaf", "dot")
        assertEquals(style, QrStyle.fromJson(style.toJson()))
        assertNull(QrStyle.fromJson(JSONObject().put("dotType", "dots")))
        val password = PasswordDefaults(phrase = true, words = 7)
        assertEquals(password, PasswordDefaults.fromJson(JSONObject(password.toJson().toString())))
    }

    @Test
    fun idsAreUniqueAndWebNamesReverse() {
        assertEquals(AppSettings.all.size, AppSettings.all.map { it.id }.toSet().size)
        assertEquals("matte-generator", WebNames.localTool(WebNames.tool("matte-generator")))
        assertEquals("img-assets", WebNames.category("images"))
    }

    @Test
    fun chimeIsThreeNotesAndQuiet() {
        val samples = chimeSamples()
        assertEquals(10_584, samples.size)
        assertTrue(samples.all { it in -2000..2000 } && samples.any { it > 1000 })
    }
}
