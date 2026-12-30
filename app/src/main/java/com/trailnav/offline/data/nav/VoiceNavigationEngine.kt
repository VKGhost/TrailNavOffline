package com.trailnav.offline.data.nav

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.AppLanguages
import com.trailnav.offline.data.model.LiveNavigationState
import com.trailnav.offline.data.model.UnitSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure, JVM-testable turn-by-turn voice prompt planner with per-maneuver distance-tier
 * deduplication (Metric & Imperial).
 */
class VoicePromptPlanner {

    private enum class Tier { FAR, APPROACH, NEAR, NOW, ARRIVED }

    private var activeRouteKey: String? = null
    private var lastManeuverKey: String? = null
    private val announcedTiersForManeuver = mutableSetOf<Tier>()
    private var arrivalAnnounced = false

    fun reset(routeKey: String? = null) {
        activeRouteKey = routeKey
        lastManeuverKey = null
        announcedTiersForManeuver.clear()
        arrivalAnnounced = false
    }

    /**
     * Evaluates a live navigation update and returns a spoken prompt if a new distance tier
     * threshold has been reached, or `null` if nothing new should be spoken right now.
     */
    fun nextSpokenPrompt(
        routeKey: String,
        destination: ActiveDestination,
        liveNav: LiveNavigationState,
        units: UnitSystem,
        languageCode: String = "en"
    ): String? {
        if (activeRouteKey != routeKey) {
            reset(routeKey)
        }
        val strings = LocalizedVoiceTemplates.forLanguage(languageCode)

        if (!liveNav.isRoadRoute) {
            if (liveNav.nextManeuverType == NavigationGuidance.MANEUVER_ARRIVE && !arrivalAnnounced) {
                arrivalAnnounced = true
                return strings.arrivedAt(destination.name)
            }
            return null
        }

        val instruction = cleanInstruction(liveNav.nextInstruction)
        if (instruction.isBlank()) return null

        val isArrivalManeuver = liveNav.nextManeuverType == NavigationGuidance.MANEUVER_ARRIVE ||
            liveNav.nextManeuverType == NavigationGuidance.MANEUVER_ARRIVE_LEFT ||
            liveNav.nextManeuverType == NavigationGuidance.MANEUVER_ARRIVE_RIGHT

        if (isArrivalManeuver && liveNav.distanceToNextTurnMeters <= 45.0) {
            if (!arrivalAnnounced) {
                arrivalAnnounced = true
                return strings.arrivedAt(destination.name)
            }
            return null
        }

        val maneuverKey = "${liveNav.upcomingManeuverIndex}:$instruction"
        val advancedFromPreviousManeuver = lastManeuverKey != null && maneuverKey != lastManeuverKey
        if (maneuverKey != lastManeuverKey) {
            lastManeuverKey = maneuverKey
            announcedTiersForManeuver.clear()
        }

        val dist = liveNav.distanceToNextTurnMeters
        if (!dist.isFinite() || dist < 0.0) return null

        // When a turn was just completed and the next turn is coming up within 600m,
        // give an immediate heads-up and mark its tier so we don't repeat it seconds later.
        if (advancedFromPreviousManeuver && dist in 50.0..600.0) {
            val tier = when {
                dist <= 160.0 -> Tier.NEAR
                dist <= 450.0 -> Tier.APPROACH
                else -> Tier.FAR
            }
            announcedTiersForManeuver.add(tier)
            val distPhrase = formatSpokenDistance(dist, units, languageCode)
            return strings.inDistance(distPhrase, instruction)
        }

        val tierAndPhrase: Pair<Tier, String>? = when (units) {
            UnitSystem.METRIC -> when {
                dist <= 50.0 -> Tier.NOW to strings.turnNow(instruction)
                dist in 50.0..160.0 -> Tier.NEAR to strings.inDistance(formatSpokenDistance(dist, units, languageCode), instruction)
                dist in 200.0..420.0 -> Tier.APPROACH to strings.inDistance(strings.meters(300), instruction)
                dist in 850.0..1200.0 -> Tier.FAR to strings.inDistance(strings.oneKilometer, instruction)
                else -> null
            }
            UnitSystem.IMPERIAL -> when {
                dist <= 50.0 -> Tier.NOW to strings.turnNow(instruction)
                dist in 50.0..150.0 -> Tier.NEAR to strings.inDistance(formatSpokenDistance(dist, units, languageCode), instruction)
                dist in 200.0..380.0 -> Tier.APPROACH to strings.inDistance(strings.feet(1000), instruction)
                dist in 700.0..950.0 -> Tier.FAR to strings.inDistance(strings.halfMile, instruction)
                else -> null
            }
        }

        val (tier, phrase) = tierAndPhrase ?: return null
        if (!announcedTiersForManeuver.add(tier)) return null
        return phrase
    }

    fun buildRouteStartAnnouncement(
        destination: ActiveDestination,
        liveNav: LiveNavigationState?,
        units: UnitSystem,
        isRecalculated: Boolean,
        languageCode: String = "en"
    ): String {
        val strings = LocalizedVoiceTemplates.forLanguage(languageCode)
        val prefix = if (isRecalculated) {
            strings.recalculated
        } else {
            strings.startNav(destination.name)
        }
        if (liveNav == null) return prefix
        if (!liveNav.isRoadRoute) {
            val distPhrase = formatSpokenDistance(liveNav.remainingDistanceMeters, units, languageCode)
            return "$prefix ${strings.directOffRoad(distPhrase)}"
        }
        val cue = cleanInstruction(liveNav.nextInstruction)
        if (cue.isBlank()) return prefix
        val distPhrase = formatSpokenDistance(liveNav.distanceToNextTurnMeters, units, languageCode)
        return if (liveNav.distanceToNextTurnMeters <= 45.0) {
            "$prefix $cue."
        } else {
            "$prefix ${strings.inDistance(distPhrase, cue)}"
        }
    }

    companion object {
        fun formatSpokenDistance(
            meters: Double,
            units: UnitSystem,
            languageCode: String = "en"
        ): String {
            return LocalizedVoiceTemplates.formatSpokenDistance(meters, units, languageCode)
        }

        private fun cleanInstruction(raw: String): String {
            return raw.trim().trimEnd('.', '。')
        }
    }
}

/**
 * Offline voice turn-by-turn guidance engine (Android TextToSpeech + synthesized new-route chime)
 * using AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE and transient ducking audio focus
 * so prompts play cleanly through both phone speakers and Android Auto head unit speakers.
 */
class VoiceNavigationEngine(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val planner = VoicePromptPlanner()
    private val utteranceCounter = AtomicInteger(1)

    @Volatile
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    @Volatile
    private var pendingSpeech: String? = null
    @Volatile
    private var enabled = true
    @Volatile
    private var activeLanguageCode: String = AppLanguages.SYSTEM_CODE

    private val navSpeechAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val navChimeAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
    )
        .setAudioAttributes(navSpeechAudioAttributes)
        .setAcceptsDelayedFocusGain(false)
        .setOnAudioFocusChangeListener { /* transient navigation prompt */ }
        .build()

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts
                    if (engine != null) {
                        engine.setAudioAttributes(navSpeechAudioAttributes)
                        applyTtsLocale(engine, activeLanguageCode)
                        engine.setSpeechRate(1.02f)
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit
                            override fun onDone(utteranceId: String?) {
                                abandonAudioFocus()
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                abandonAudioFocus()
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                abandonAudioFocus()
                            }
                        })
                        ttsReady = true
                        val queued = pendingSpeech
                        pendingSpeech = null
                        if (!queued.isNullOrBlank() && enabled) {
                            speakInternal(queued, flush = true)
                        }
                    }
                } else {
                    Log.w(TAG, "TextToSpeech init failed with status=$status")
                }
            }
        }.onFailure {
            Log.w(TAG, "Unable to initialize TextToSpeech: ${it.message}")
        }
    }

    fun setEnabled(isEnabled: Boolean) {
        enabled = isEnabled
        if (!isEnabled) {
            stopSpeaking()
        }
    }

    /**
     * Switches the offline TextToSpeech voice language dynamically.
     * Returns `true` if the device TTS engine supports the requested locale, or `false`
     * if it fell back to the device default / English voice.
     */
    fun setLanguageCode(languageCode: String): Boolean {
        activeLanguageCode = languageCode
        val engine = tts
        if (!ttsReady || engine == null) return true
        return applyTtsLocale(engine, languageCode)
    }

    private fun applyTtsLocale(engine: TextToSpeech, languageCode: String): Boolean {
        val resolved = AppLanguages.resolveEffective(languageCode)
        val exactLocale = resolved.toLocale()
        val exactResult = runCatching { engine.setLanguage(exactLocale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (exactResult != TextToSpeech.LANG_MISSING_DATA && exactResult != TextToSpeech.LANG_NOT_SUPPORTED) {
            return true
        }
        // Try language-only fallback (e.g. "fr" if "fr-FR" voice isn't installed)
        val langOnly = Locale(exactLocale.language)
        val langOnlyResult = runCatching { engine.setLanguage(langOnly) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (langOnlyResult != TextToSpeech.LANG_MISSING_DATA && langOnlyResult != TextToSpeech.LANG_NOT_SUPPORTED) {
            return true
        }
        // Final fallback to system default or US English
        val defaultResult = runCatching { engine.setLanguage(Locale.getDefault()) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (defaultResult == TextToSpeech.LANG_MISSING_DATA || defaultResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            runCatching { engine.setLanguage(Locale.US) }
        }
        Log.w(TAG, "TTS voice data unavailable for ${resolved.code}; using fallback voice")
        return false
    }

    fun testVoice(units: UnitSystem) {
        val strings = LocalizedVoiceTemplates.forLanguage(activeLanguageCode)
        val phrase = strings.sampleTest(units)
        scope.launch {
            playSynthesizedChimeInternal()
            speak(phrase, flush = true)
        }
    }

    fun resetNavigationState(routeKey: String? = null) {
        planner.reset(routeKey)
    }

    fun stopSpeaking() {
        pendingSpeech = null
        runCatching { tts?.stop() }
        abandonAudioFocus()
    }

    /**
     * Plays a pleasant ascending two-tone chime over the Android navigation guidance audio channel
     * whenever a new route is calculated or recalculated.
     */
    fun playRouteCalculatedChime() {
        if (!enabled) return
        scope.launch {
            playSynthesizedChimeInternal()
        }
    }

    fun announceRouteStarted(
        routeKey: String,
        destination: ActiveDestination,
        liveNav: LiveNavigationState?,
        units: UnitSystem,
        isRecalculated: Boolean,
        playChimeFirst: Boolean = true
    ) {
        planner.reset(routeKey)
        if (!enabled) return
        val phrase = planner.buildRouteStartAnnouncement(
            destination = destination,
            liveNav = liveNav,
            units = units,
            isRecalculated = isRecalculated,
            languageCode = activeLanguageCode
        )
        scope.launch {
            if (playChimeFirst) {
                playSynthesizedChimeInternal()
            }
            speak(phrase, flush = true)
        }
    }

    fun onLiveNavigationUpdate(
        routeKey: String,
        destination: ActiveDestination,
        liveNav: LiveNavigationState,
        units: UnitSystem
    ) {
        if (!enabled) return
        val prompt = planner.nextSpokenPrompt(
            routeKey = routeKey,
            destination = destination,
            liveNav = liveNav,
            units = units,
            languageCode = activeLanguageCode
        ) ?: return
        speak(prompt, flush = true)
    }

    fun speak(text: String, flush: Boolean = true) {
        if (!enabled || text.isBlank()) return
        if (!ttsReady || tts == null) {
            pendingSpeech = text
            return
        }
        speakInternal(text, flush)
    }

    private fun speakInternal(text: String, flush: Boolean) {
        runCatching {
            requestAudioFocus()
            val queueMode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val utteranceId = "trailnav_${utteranceCounter.getAndIncrement()}"
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            tts?.speak(text, queueMode, params, utteranceId)
        }.onFailure {
            Log.w(TAG, "TTS speak failed: ${it.message}")
            abandonAudioFocus()
        }
    }

    private fun playSynthesizedChimeInternal() {
        var track: AudioTrack? = null
        try {
            val sampleRate = 24_000
            val pcm = buildTwoToneChimePcm(sampleRate)
            val byteSize = pcm.size * 2
            requestAudioFocus()

            track = AudioTrack.Builder()
                .setAudioAttributes(navChimeAudioAttributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(byteSize)
                .build()

            track.write(pcm, 0, pcm.size)
            track.play()
            val durationMs = (pcm.size * 1000L) / sampleRate + 60L
            Thread.sleep(durationMs)
        } catch (e: Exception) {
            Log.w(TAG, "Route chime playback failed: ${e.message}")
        } finally {
            runCatching { track?.stop() }
            runCatching { track?.release() }
            abandonAudioFocus()
        }
    }

    private fun buildTwoToneChimePcm(sampleRate: Int): ShortArray {
        val tone1Samples = (sampleRate * 0.13).toInt() // 130 ms
        val gapSamples = (sampleRate * 0.03).toInt()   // 30 ms
        val tone2Samples = (sampleRate * 0.18).toInt() // 180 ms
        val total = tone1Samples + gapSamples + tone2Samples
        val pcm = ShortArray(total)

        fun fillTone(offset: Int, length: Int, freqHz: Double, amplitude: Double) {
            for (i in 0 until length) {
                val progress = i.toDouble() / length.toDouble()
                // Smooth sine attack/decay envelope (no click artifacts)
                val env = sin(PI * progress)
                val t = i.toDouble() / sampleRate.toDouble()
                val wave = sin(2.0 * PI * freqHz * t) + 0.25 * sin(4.0 * PI * freqHz * t)
                val sample = (wave * env * amplitude * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                pcm[offset + i] = sample.toShort()
            }
        }

        // Clean ascending C6 (1046.5 Hz) -> E6 (1318.5 Hz) navigation confirmation chime
        fillTone(0, tone1Samples, 1046.5, 0.34)
        fillTone(tone1Samples + gapSamples, tone2Samples, 1318.5, 0.38)
        return pcm
    }

    private fun requestAudioFocus() {
        runCatching {
            audioManager?.requestAudioFocus(focusRequest)
        }
    }

    private fun abandonAudioFocus() {
        runCatching {
            audioManager?.abandonAudioFocusRequest(focusRequest)
        }
    }

    fun shutdown() {
        stopSpeaking()
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        scope.cancel()
    }

    companion object {
        private const val TAG = "VoiceNavigationEngine"
    }
}
