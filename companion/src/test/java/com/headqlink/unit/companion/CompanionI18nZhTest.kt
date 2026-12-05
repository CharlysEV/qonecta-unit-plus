package com.headqlink.unit.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CompanionI18nZhTest {
    @Test
    fun acceptLanguageDetectsSimplifiedChinese() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.ENGLISH)
            val fromQuery = CompanionI18n.fromAcceptLanguageOrCurrent("en-US,en;q=0.9", "zh")
            assertEquals(CompanionI18n.Lang.ZH, fromQuery)

            val fromHeader = CompanionI18n.fromAcceptLanguageOrCurrent("zh-CN,zh;q=0.9,en;q=0.8", null)
            assertEquals(CompanionI18n.Lang.ZH, fromHeader)
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun systemLocaleDetectsSimplifiedChinese() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
            assertEquals(CompanionI18n.Lang.ZH, CompanionI18n.systemLang())
            assertEquals("🇨🇳", CompanionI18n.Lang.ZH.flag)
            assertEquals("简体中文", CompanionI18n.Lang.ZH.nativeName)
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun trForTranslatesStaticAndDynamicStringsToChinese() {
        val navConnect = CompanionI18n.trFor(CompanionI18n.Lang.ZH, "Conexión", "Connect", "Verbindung", "Ligação")
        assertEquals("连接", navConnect)

        val liveBatt = CompanionI18n.trFor(
            CompanionI18n.Lang.ZH,
            "🟢 Batería real del C10: 82% (340 km) · Envía cualquier destino al planificador EV del coche o ábrelo en Google Maps.",
            "🟢 Real C10 battery: 82% (340 km) · Send any destination to the car's EV planner or open it in Google Maps.",
            "🟢 Echte C10-Batterie: 82% (340 km)",
            "🟢 Bateria real do C10: 82% (340 km)",
        )
        assertTrue(liveBatt.contains("82%") && liveBatt.contains("340 km") && (liveBatt.contains("零跑") || liveBatt.contains("C10")))
        assertTrue(liveBatt.contains("真实电量"))

        val transfer = CompanionI18n.trFor(
            CompanionI18n.Lang.ZH,
            "🚀 Enviando al coche por Wi-Fi Directo: 45% (12.3 / 27.4 MB)…",
            "🚀 Sending to car via Wi-Fi Direct: 45% (12.3 / 27.4 MB)…",
            "...",
            "...",
        )
        assertTrue(transfer.contains("45%") && transfer.contains("12.3 / 27.4 MB") && transfer.contains("正在通过"))

        val agoMin = CompanionI18n.trFor(CompanionI18n.Lang.ZH, "hace 5 min", "5 min ago", "vor 5 Min", "há 5 min")
        assertEquals("5 分钟前", agoMin)
    }
}
