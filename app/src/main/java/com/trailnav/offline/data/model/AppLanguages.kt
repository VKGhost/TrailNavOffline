package com.trailnav.offline.data.model

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

data class AppLanguage(
    val code: String,          // "system", "en", "fr", "pt-BR", "zh-CN", etc.
    val nativeName: String,    // Displayed in native script (e.g. "Français", "日本語")
    val englishName: String,   // Displayed for searchability (e.g. "French", "Japanese")
    val valhallaTag: String,   // BCP-47 tag sent to Valhalla routing API
    val localeTag: String      // BCP-47 tag used for java.util.Locale.forLanguageTag
) {
    fun toLocale(systemLocale: Locale = Locale.getDefault()): Locale {
        if (code == AppLanguages.SYSTEM_CODE) return systemLocale
        return Locale.forLanguageTag(localeTag)
    }

    val displayLabel: String
        get() = if (nativeName.equals(englishName, ignoreCase = true)) {
            nativeName
        } else {
            "$nativeName ($englishName)"
        }
}

object AppLanguages {
    const val SYSTEM_CODE = "system"
    const val FOLLOW_APP_CODE = "app"

    val systemDefault = AppLanguage(
        code = SYSTEM_CODE,
        nativeName = "System Default",
        englishName = "System Default",
        valhallaTag = "en-US",
        localeTag = "en-US"
    )

    /**
     * 30 widely spoken languages supported across both app UI resources and offline
     * turn-by-turn voice navigation + Valhalla routing instructions.
     */
    val supported: List<AppLanguage> = listOf(
        AppLanguage("en", "English", "English", "en-US", "en-US"),
        AppLanguage("fr", "Français", "French", "fr-FR", "fr-FR"),
        AppLanguage("es", "Español", "Spanish", "es-ES", "es-ES"),
        AppLanguage("de", "Deutsch", "German", "de-DE", "de-DE"),
        AppLanguage("it", "Italiano", "Italian", "it-IT", "it-IT"),
        AppLanguage("pt", "Português", "Portuguese", "pt-PT", "pt-PT"),
        AppLanguage("pt-BR", "Português (Brasil)", "Portuguese (Brazil)", "pt-BR", "pt-BR"),
        AppLanguage("nl", "Nederlands", "Dutch", "nl-NL", "nl-NL"),
        AppLanguage("pl", "Polski", "Polish", "pl-PL", "pl-PL"),
        AppLanguage("sv", "Svenska", "Swedish", "sv-SE", "sv-SE"),
        AppLanguage("nb", "Norsk (Bokmål)", "Norwegian", "nb-NO", "nb-NO"),
        AppLanguage("da", "Dansk", "Danish", "da-DK", "da-DK"),
        AppLanguage("fi", "Suomi", "Finnish", "fi-FI", "fi-FI"),
        AppLanguage("cs", "Čeština", "Czech", "cs-CZ", "cs-CZ"),
        AppLanguage("sk", "Slovenčina", "Slovak", "sk-SK", "sk-SK"),
        AppLanguage("hu", "Magyar", "Hungarian", "hu-HU", "hu-HU"),
        AppLanguage("ro", "Română", "Romanian", "ro-RO", "ro-RO"),
        AppLanguage("el", "Ελληνικά", "Greek", "el-GR", "el-GR"),
        AppLanguage("tr", "Türkçe", "Turkish", "tr-TR", "tr-TR"),
        AppLanguage("ru", "Русский", "Russian", "ru-RU", "ru-RU"),
        AppLanguage("uk", "Українська", "Ukrainian", "uk-UA", "uk-UA"),
        AppLanguage("ar", "العربية", "Arabic", "ar-SA", "ar-SA"),
        AppLanguage("hi", "हिन्दी", "Hindi", "hi-IN", "hi-IN"),
        AppLanguage("ja", "日本語", "Japanese", "ja-JP", "ja-JP"),
        AppLanguage("ko", "한국어", "Korean", "ko-KR", "ko-KR"),
        AppLanguage("zh-CN", "中文 (简体)", "Chinese (Simplified)", "zh-CN", "zh-Hans-CN"),
        AppLanguage("zh-TW", "中文 (繁體)", "Chinese (Traditional)", "zh-TW", "zh-Hant-TW"),
        AppLanguage("id", "Bahasa Indonesia", "Indonesian", "id-ID", "id-ID"),
        AppLanguage("vi", "Tiếng Việt", "Vietnamese", "vi-VN", "vi-VN"),
        AppLanguage("th", "ไทย", "Thai", "th-TH", "th-TH")
    )

    val allAppOptions: List<AppLanguage> = listOf(systemDefault) + supported

    fun findByCode(code: String?): AppLanguage? {
        if (code.isNullOrBlank()) return null
        if (code.equals(SYSTEM_CODE, ignoreCase = true)) return systemDefault
        return supported.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }

    /**
     * Resolves an explicit language code (or `"system"`) into one of the 30 concrete
     * [supported] languages, matching the device [systemLocale] when `"system"` is selected.
     */
    fun resolveEffective(
        code: String?,
        systemLocale: Locale = Locale.getDefault()
    ): AppLanguage {
        if (!code.isNullOrBlank() && !code.equals(SYSTEM_CODE, ignoreCase = true) && !code.equals(FOLLOW_APP_CODE, ignoreCase = true)) {
            findByCode(code)?.let { return it }
        }
        return matchLocale(systemLocale)
    }

    /**
     * Resolves the active navigation voice language given both the app language setting
     * and the optional independent voice language setting (`"app"` follows app language).
     */
    fun resolveEffectiveVoice(
        appLanguageCode: String?,
        voiceLanguageCode: String?,
        systemLocale: Locale = Locale.getDefault()
    ): AppLanguage {
        val targetCode = if (voiceLanguageCode.isNullOrBlank() || voiceLanguageCode.equals(FOLLOW_APP_CODE, ignoreCase = true)) {
            appLanguageCode
        } else {
            voiceLanguageCode
        }
        return resolveEffective(targetCode, systemLocale)
    }

    fun matchLocale(locale: Locale): AppLanguage {
        val lang = locale.language.lowercase(Locale.US)
        val country = locale.country.uppercase(Locale.US)
        val script = locale.script.lowercase(Locale.US)

        if (lang == "pt" && country == "BR") {
            return supported.first { it.code == "pt-BR" }
        }
        if (lang == "zh") {
            return if (script == "hant" || country in setOf("TW", "HK", "MO")) {
                supported.first { it.code == "zh-TW" }
            } else {
                supported.first { it.code == "zh-CN" }
            }
        }
        if (lang == "no" || lang == "nn" || lang == "nb") {
            return supported.first { it.code == "nb" }
        }
        if (lang == "in" || lang == "id") {
            return supported.first { it.code == "id" }
        }
        return supported.firstOrNull { it.code.equals(lang, ignoreCase = true) }
            ?: supported.first() // Default to English
    }
}

object AppLocaleHelper {
    /**
     * Creates a lightweight localized [Context] configured with the user's selected
     * language so Android resources (`getString(...)`) immediately reflect language
     * changes on Phone, Tablet, and Android Auto without restarting the app.
     */
    fun localizedContext(base: Context, languageCode: String): Context {
        val effective = AppLanguages.resolveEffective(languageCode)
        val targetLocale = effective.toLocale()
        val config = Configuration(base.resources.configuration)
        config.setLocale(targetLocale)
        config.setLocales(LocaleList(targetLocale))
        return base.createConfigurationContext(config)
    }
}

val LocalAppContext = compositionLocalOf<Context?> { null }

@Composable
fun tr(@StringRes resId: Int, vararg formatArgs: Any): String {
    val ctx = LocalAppContext.current ?: LocalContext.current
    return if (formatArgs.isEmpty()) {
        ctx.getString(resId)
    } else {
        ctx.getString(resId, *formatArgs)
    }
}
