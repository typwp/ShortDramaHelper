package com.local.shortdramahelper

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenMatcherTest {

    @Test
    fun normalPlayback_returnsNone() {
        val bottom = "笔笔省爆米花 已得3047 > 6.5万热度 稍后看 兄弟危情 第1集·选集 > 177 47 31 4"
        val header = "（腾讯）网微剧备字（2026）第180605号"
        assertEquals(ScreenState.NONE, ScreenMatcher.classifyBottom(bottom))
        assertEquals(ScreenState.NONE, ScreenMatcher.classifyHeader(header))
    }

    @Test
    fun adCountdown_returnsCountdownNotReady() {
        assertEquals(ScreenState.AD_COUNTDOWN, ScreenMatcher.classifyBottom("3秒后可上滑看短剧 ↑"))
        assertEquals(ScreenState.AD_COUNTDOWN, ScreenMatcher.classifyBottom("12 秒后可上滑继续播放剧集"))
        assertEquals(ScreenState.AD_COUNTDOWN, ScreenMatcher.classifyBottom("2秒后可上滑"))
    }

    @Test
    fun adReady_returnsAdReady() {
        assertEquals(ScreenState.AD_READY, ScreenMatcher.classifyBottom("上滑继续播放剧集 ↑"))
        assertEquals(ScreenState.AD_READY, ScreenMatcher.classifyBottom("上滑 继续播放 剧集"))
        assertEquals(ScreenState.AD_READY, ScreenMatcher.classifyBottom("上滑继续播放"))
        assertEquals(ScreenState.AD_READY, ScreenMatcher.classifyBottom("滑继续播放剧集"))
    }

    @Test
    fun dramaEnded_returnsDramaEnded() {
        val header = "绿泡泡短剧 免费泡不停\n本剧已结束，可观看更多免费好剧"
        assertEquals(ScreenState.DRAMA_ENDED, ScreenMatcher.classifyHeader(header))
        assertEquals(ScreenState.DRAMA_ENDED, ScreenMatcher.classifyHeader("剧已结束 可观看更多免费好剧"))
        assertEquals(ScreenState.DRAMA_ENDED, ScreenMatcher.classifyBottom("有好剧提醒我 >"))
    }

    @Test
    fun subtitleMentioningEnded_doesNotFalseTrigger() {
        assertEquals(ScreenState.NONE, ScreenMatcher.classifyHeader("我们的关系已经结束了"))
        assertEquals(ScreenState.NONE, ScreenMatcher.classifyBottom("会议已结束"))
    }

    @Test
    fun adMarker_detectsSmallAdLabelsAndIgnoresNormalDrama() {
        assertEquals(true, ScreenMatcher.hasAdMarker("指尖突围 广告 打开游戏"))
        assertEquals(true, ScreenMatcher.hasAdMarker("广告 解压优选"))
        assertEquals(true, ScreenMatcher.hasAdMarker("无需下载 点击即玩"))
        assertEquals(false, ScreenMatcher.hasAdMarker("兄弟危情 第1集·选集 稍后看"))
        assertEquals(false, ScreenMatcher.hasAdMarker("笔笔省爆米花 已得10201"))
    }
}
