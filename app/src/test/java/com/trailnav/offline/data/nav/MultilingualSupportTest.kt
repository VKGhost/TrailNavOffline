package com.trailnav.offline.data.nav

import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.AppLanguages
import com.trailnav.offline.data.model.LiveNavigationState
import com.trailnav.offline.data.model.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class MultilingualSupportTest {

    @Test
    fun allThirtySupportedLanguagesHaveCompleteVoiceTemplates() {
        assertEquals(30, AppLanguages.supported.size)
        val seenCodes = mutableSetOf<String>()

        AppLanguages.supported.forEach { lang ->
            assertTrue("Duplicate language code: ${lang.code}", seenCodes.add(lang.code))
            assertTrue("Blank native name for ${lang.code}", lang.nativeName.isNotBlank())
            assertTrue("Blank english name for ${lang.code}", lang.englishName.isNotBlank())
            assertTrue("Invalid Valhalla tag for ${lang.code}", lang.valhallaTag.contains("-"))

            val strings = LocalizedVoiceTemplates.forLanguage(lang.code)
            assertTrue(strings.startNav("Lake").isNotBlank())
            assertTrue(strings.recalculated.isNotBlank())
            assertTrue(strings.directOffRoad("2 km").isNotBlank())
            assertTrue(strings.arrivedAt("Lake").isNotBlank())
            assertTrue(strings.turnNow("Turn right").isNotBlank())
            assertTrue(strings.inDistance("200 m", "Turn right").isNotBlank())
            assertTrue(strings.sampleTest(UnitSystem.METRIC).isNotBlank())
            assertTrue(strings.sampleTest(UnitSystem.IMPERIAL).isNotBlank())

            assertTrue(LocalizedVoiceTemplates.formatSpokenDistance(250.0, UnitSystem.METRIC, lang.code).isNotBlank())
            assertTrue(LocalizedVoiceTemplates.formatSpokenDistance(1000.0, UnitSystem.METRIC, lang.code).isNotBlank())
            assertTrue(LocalizedVoiceTemplates.formatSpokenDistance(2500.0, UnitSystem.METRIC, lang.code).isNotBlank())
            assertTrue(LocalizedVoiceTemplates.formatSpokenDistance(150.0, UnitSystem.IMPERIAL, lang.code).isNotBlank())
            assertTrue(LocalizedVoiceTemplates.formatSpokenDistance(805.0, UnitSystem.IMPERIAL, lang.code).isNotBlank())
            assertTrue(LocalizedVoiceTemplates.formatSpokenDistance(1610.0, UnitSystem.IMPERIAL, lang.code).isNotBlank())
            assertTrue(LocalizedVoiceTemplates.formatSpokenDistance(4000.0, UnitSystem.IMPERIAL, lang.code).isNotBlank())
        }
    }

    @Test
    fun systemLocaleAndIndependentVoiceResolutionWorkCorrectly() {
        assertEquals("fr", AppLanguages.resolveEffective("system", Locale.CANADA_FRENCH).code)
        assertEquals("pt-BR", AppLanguages.resolveEffective("system", Locale("pt", "BR")).code)
        assertEquals("pt", AppLanguages.resolveEffective("system", Locale("pt", "PT")).code)
        assertEquals("zh-TW", AppLanguages.resolveEffective("system", Locale.TRADITIONAL_CHINESE).code)
        assertEquals("zh-CN", AppLanguages.resolveEffective("system", Locale.SIMPLIFIED_CHINESE).code)
        assertEquals("nb", AppLanguages.resolveEffective("system", Locale("no", "NO")).code)
        assertEquals("id", AppLanguages.resolveEffective("system", Locale("in", "ID")).code)
        assertEquals("en", AppLanguages.resolveEffective("system", Locale("zz", "ZZ")).code)

        // Voice follows app when set to "app", or overrides independently when explicit
        assertEquals("de", AppLanguages.resolveEffectiveVoice("de", AppLanguages.FOLLOW_APP_CODE).code)
        assertEquals("ja", AppLanguages.resolveEffectiveVoice("en", "ja").code)
    }

    @Test
    fun voicePromptPlannerSpeaksLocalizedNavigationPrompts() {
        val dest = ActiveDestination("Mont-Tremblant", 46.1185, -74.5962)
        val nav = LiveNavigationState(
            isRoadRoute = true,
            distanceToNextTurnMeters = 300.0,
            nextInstruction = "Tournez à droite sur Rue Principale",
            nextStreetName = "Rue Principale",
            nextManeuverType = NavigationGuidance.MANEUVER_RIGHT,
            followingInstruction = null,
            remainingDistanceMeters = 1200.0,
            remainingDurationSeconds = 90.0,
            targetBearingDegrees = 90f,
            relativeBearingDegrees = 0f,
            upcomingManeuverIndex = 1
        )

        val frPlanner = VoicePromptPlanner()
        val frPrompt = frPlanner.nextSpokenPrompt("r_fr", dest, nav, UnitSystem.METRIC, "fr")
        assertNotNull(frPrompt)
        assertTrue("Expected French prompt, got: $frPrompt", frPrompt!!.startsWith("Dans 300 mètres"))

        val frStart = frPlanner.buildRouteStartAnnouncement(dest, nav, UnitSystem.METRIC, isRecalculated = true, languageCode = "fr")
        assertTrue("Expected French recalculated prefix, got: $frStart", frStart.startsWith("Itinéraire recalculé."))

        val esPlanner = VoicePromptPlanner()
        val esPrompt = esPlanner.nextSpokenPrompt("r_es", dest, nav.copy(nextInstruction = "Gira a la derecha"), UnitSystem.METRIC, "es")
        assertNotNull(esPrompt)
        assertTrue("Expected Spanish prompt, got: $esPrompt", esPrompt!!.startsWith("En 300 metros"))

        val jaPlanner = VoicePromptPlanner()
        val jaStart = jaPlanner.buildRouteStartAnnouncement(dest, nav.copy(nextInstruction = "右折"), UnitSystem.METRIC, isRecalculated = false, languageCode = "ja")
        assertTrue("Expected Japanese start prompt, got: $jaStart", jaStart.contains("ナビゲーションを開始します"))
    }
}
