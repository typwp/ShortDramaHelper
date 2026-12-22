package com.local.shortdramahelper

enum class ScreenState {
    /** Normal playback or unrecognized screen — do nothing. */
    NONE,

    /** Ad is still counting down (e.g. "3秒后可上滑看短剧") — wait, do NOT swipe. */
    AD_COUNTDOWN,

    /** Ad finished countdown ("上滑继续播放剧集") — wait random delay then swipe up. */
    AD_READY,

    /** Drama ended ("本剧已结束，可观看更多免费好剧") — wait random delay then tap center card. */
    DRAMA_ENDED
}

/**
 * Pure text classifier shared by both Accessibility-node scanning and OCR fallback.
 * Tuned specifically against the WeChat short-drama mini-program screenshots.
 */
object ScreenMatcher {
    private val noiseRegex = Regex("[\\s\\p{P}\\p{S}↑↓←→<>·•,，.。!！?？:：;；/\\\\|_—\\-]+")
    private val countdownRegex = Regex("(\\d+|[一二两三四五六七八九十])秒后")

    fun normalize(raw: String): String {
        return raw.replace(noiseRegex, "")
    }

    fun classifyBottom(rawBottom: String): ScreenState {
        val text = normalize(rawBottom)
        if (text.isEmpty()) return ScreenState.NONE

        // Drama-ended bottom footer ("有好剧提醒我 >")
        if (text.contains("有好剧提醒我") || text.contains("好剧提醒我")) {
            return ScreenState.DRAMA_ENDED
        }

        // Ad countdown guard MUST come before AD_READY so we never swipe early
        if (countdownRegex.containsMatchIn(text) &&
            (text.contains("上滑") || text.contains("短剧") || text.contains("剧集") || text.contains("继续"))
        ) {
            return ScreenState.AD_COUNTDOWN
        }

        // Ad finished ("上滑继续播放剧集 ↑")
        val hasAdReadyPhrase =
            text.contains("上滑继续播放剧集") ||
                text.contains("上滑继续播放") ||
                text.contains("滑继续播放剧集") ||
                text.contains("继续播放剧集") ||
                text.contains("上滑继续看剧集") ||
                (text.contains("上滑") && text.contains("继续") && (text.contains("播放") || text.contains("剧集")))

        if (hasAdReadyPhrase) {
            return ScreenState.AD_READY
        }

        return ScreenState.NONE
    }

    fun classifyHeader(rawHeader: String): ScreenState {
        val text = normalize(rawHeader)
        if (text.isEmpty()) return ScreenState.NONE

        // Drama ended screen ("本剧已结束，可观看更多免费好剧" / "绿泡泡短剧 免费泡不停")
        val hasDramaEndedPhrase =
            text.contains("本剧已结束") ||
                text.contains("剧已结束") ||
                text.contains("已结束可观看") ||
                text.contains("可观看更多免费好剧") ||
                text.contains("观看更多免费好剧") ||
                text.contains("更多免费好剧") ||
                (text.contains("已结束") && (text.contains("免费") || text.contains("好剧") || text.contains("绿泡泡")))

        return if (hasDramaEndedPhrase) ScreenState.DRAMA_ENDED else ScreenState.NONE
    }

    /**
     * Checks whether the text clearly shows an ad label/CTA ("广告", "打开游戏", "立即下载", etc.)
     * so white-themed ads are never misclassified as a stuck loading spinner.
     */
    fun hasAdMarker(rawText: String): Boolean {
        val text = normalize(rawText)
        if (text.isEmpty()) return false
        return text.contains("广告") ||
            text.contains("秒后可上滑") ||
            text.contains("可上滑看短剧") ||
            text.contains("打开游戏") ||
            text.contains("点击即玩") ||
            text.contains("无需下载") ||
            text.contains("立即下载") ||
            text.contains("查看详情") ||
            text.contains("了解详情")
    }

    /**
     * Classifies full text collected from AccessibilityNodeInfo tree (when available).
     */
    fun classifyCombined(rawText: String): ScreenState {
        val bottomState = classifyBottom(rawText)
        if (bottomState != ScreenState.NONE) return bottomState
        return classifyHeader(rawText)
    }
}
