package com.brutalistcam.data

import androidx.compose.ui.graphics.Color

/**
 * Settings-driven global accent palette. The ordering matches the swatch row
 * shown under "UI COLOUR" in the settings panel (white → lime → yellow →
 * red → pink → blue → purple).
 */
enum class AccentColor(val key: String, val swatch: Color) {
    WHITE("white", Color(0xFFFFFFFF)),
    LIME("lime", Color(0xFFC6F23E)),
    YELLOW("yellow", Color(0xFFFFD400)),
    RED("red", Color(0xFFFF2D16)),
    PINK("pink", Color(0xFFFF9ED8)),
    BLUE("blue", Color(0xFF2E9BFF)),
    PURPLE("purple", Color(0xFF7A3BFF));

    companion object {
        fun fromKey(key: String?): AccentColor =
            entries.firstOrNull { it.key == key } ?: LIME
    }
}

/**
 * Capture aspect ratios offered by the ratio strip / pill. Internally stored as
 * long-edge:short-edge ([w] >= [h]); the label shown flips with orientation
 * (e.g. landscape "3:2" vs portrait "2:3").
 */
enum class AspectRatioOption(
    val landscapeLabel: String,
    val portraitLabel: String,
    val w: Int,
    val h: Int,
) {
    TWO_ONE("2:1", "1:2", 2, 1),
    SIXTEEN_NINE("16:9", "9:16", 16, 9),
    THREE_TWO("3:2", "2:3", 3, 2),
    FOUR_THREE("4:3", "3:4", 4, 3),
    SEVEN_SIX("7:6", "6:7", 7, 6),
    ONE_ONE("1:1", "1:1", 1, 1);

    /** Ratio of the long edge to the short edge (always >= 1). */
    val ratio: Float get() = w.toFloat() / h.toFloat()

    fun label(portrait: Boolean): String = if (portrait) portraitLabel else landscapeLabel

    companion object {
        fun fromName(name: String?): AspectRatioOption =
            entries.firstOrNull { it.name == name } ?: THREE_TWO
    }
}
