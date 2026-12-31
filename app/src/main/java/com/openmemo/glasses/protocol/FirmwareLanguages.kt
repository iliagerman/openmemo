package com.openmemo.glasses.protocol

/** One of the glasses' menu languages, labelled the way MemoMind lists it ("简体中文 (Simplified Chinese)"). */
data class FirmwareLanguage(val nativeLabel: String, val englishLabel: String) {
    val label: String get() = if (nativeLabel == englishLabel) nativeLabel else "$nativeLabel ($englishLabel)"
}

/**
 * The glasses' menu languages, in the official MemoMind app's order (firmware 1.0.4.127). The glasses know
 * each by its position here, from 0: [MemoProtocol.setMenuLanguage] (0x01/0x08) sets it and the 0x01/0x06
 * reply reports it as `lang`. A capture of the official app confirmed Español = 7, English = 2, Deutsch = 5.
 */
object FirmwareLanguages {
    val LIST: List<FirmwareLanguage> = listOf(
        FirmwareLanguage("简体中文", "Simplified Chinese"),
        FirmwareLanguage("繁體中文", "Traditional Chinese"),
        FirmwareLanguage("English", "English"),
        FirmwareLanguage("日本語", "Japanese"),
        FirmwareLanguage("한국어", "Korean"),
        FirmwareLanguage("Deutsch", "German"),
        FirmwareLanguage("Français", "French"),
        FirmwareLanguage("Español", "Spanish"),
        FirmwareLanguage("Italiano", "Italian"),
        FirmwareLanguage("Русский", "Russian"),
        FirmwareLanguage("Português", "Portuguese")
    )
}
