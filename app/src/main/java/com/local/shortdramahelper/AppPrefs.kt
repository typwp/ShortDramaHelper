package com.local.shortdramahelper

import android.content.Context
import android.content.SharedPreferences

class AppPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("short_drama_prefs", Context.MODE_PRIVATE)

    var adDelayMinSec: Float
        get() = prefs.getFloat(KEY_AD_DELAY_MIN, 2.0f).coerceIn(1.0f, 10.0f)
        set(value) = prefs.edit().putFloat(KEY_AD_DELAY_MIN, value.coerceIn(1.0f, 10.0f)).apply()

    var adDelayMaxSec: Float
        get() = prefs.getFloat(KEY_AD_DELAY_MAX, 5.0f).coerceIn(adDelayMinSec, 12.0f)
        set(value) = prefs.edit().putFloat(KEY_AD_DELAY_MAX, value.coerceIn(1.0f, 12.0f)).apply()

    var endDelayMinSec: Float
        get() = prefs.getFloat(KEY_END_DELAY_MIN, 1.5f).coerceIn(0.5f, 9.0f)
        set(value) = prefs.edit().putFloat(KEY_END_DELAY_MIN, value.coerceIn(0.5f, 9.0f)).apply()

    var endDelayMaxSec: Float
        get() = prefs.getFloat(KEY_END_DELAY_MAX, 3.5f).coerceIn(endDelayMinSec, 11.0f)
        set(value) = prefs.edit().putFloat(KEY_END_DELAY_MAX, value.coerceIn(0.5f, 11.0f)).apply()

    var wechatOnly: Boolean
        get() = prefs.getBoolean(KEY_WECHAT_ONLY, true)
        set(value) = prefs.edit().putBoolean(KEY_WECHAT_ONLY, value).apply()

    var useOcrFallback: Boolean
        get() = prefs.getBoolean(KEY_USE_OCR, true)
        set(value) = prefs.edit().putBoolean(KEY_USE_OCR, value).apply()

    var ballOnRight: Boolean
        get() = prefs.getBoolean(KEY_BALL_RIGHT, true)
        set(value) = prefs.edit().putBoolean(KEY_BALL_RIGHT, value).apply()

    var ballYRatio: Float
        get() = prefs.getFloat(KEY_BALL_Y_RATIO, 0.44f).coerceIn(0.12f, 0.80f)
        set(value) = prefs.edit().putFloat(KEY_BALL_Y_RATIO, value.coerceIn(0.12f, 0.80f)).apply()

    var overlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_OVERLAY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_OVERLAY_ENABLED, value).apply()

    fun getRecordedSwipes(): List<RecordedSwipe> {
        val bankRaw = prefs.getString(KEY_RECORDED_SWIPES_BANK, null)
        if (!bankRaw.isNullOrBlank()) {
            return RecordedSwipeBank.decodeAll(bankRaw)
        }
        // Migrate legacy single swipe automatically
        val legacy = prefs.getString(KEY_RECORDED_SWIPE, null)
        if (!legacy.isNullOrBlank()) {
            val single = RecordedSwipe.decode(legacy)
            if (single != null) {
                val list = listOf(single)
                saveRecordedSwipes(list)
                return list
            }
        }
        return emptyList()
    }

    fun addRecordedSwipe(swipe: RecordedSwipe): List<RecordedSwipe> {
        val updated = (getRecordedSwipes() + swipe).takeLast(RecordedSwipeBank.MAX_COUNT)
        saveRecordedSwipes(updated)
        return updated
    }

    fun removeRecordedSwipeAt(index: Int): List<RecordedSwipe> {
        val current = getRecordedSwipes().toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            saveRecordedSwipes(current)
        }
        return current
    }

    fun clearRecordedSwipes() {
        prefs.edit()
            .remove(KEY_RECORDED_SWIPES_BANK)
            .remove(KEY_RECORDED_SWIPE)
            .apply()
    }

    private fun saveRecordedSwipes(list: List<RecordedSwipe>) {
        val encoded = RecordedSwipeBank.encodeAll(list)
        val editor = prefs.edit().remove(KEY_RECORDED_SWIPE)
        if (encoded == null) {
            editor.remove(KEY_RECORDED_SWIPES_BANK)
        } else {
            editor.putString(KEY_RECORDED_SWIPES_BANK, encoded)
        }
        editor.apply()
    }

    var loadingGuardEnabled: Boolean
        get() = prefs.getBoolean(KEY_LOADING_GUARD, true)
        set(value) = prefs.edit().putBoolean(KEY_LOADING_GUARD, value).apply()

    var loadingTimeoutSec: Int
        get() = prefs.getInt(KEY_LOADING_TIMEOUT_SEC, 60).coerceIn(20, 180)
        set(value) = prefs.edit().putInt(KEY_LOADING_TIMEOUT_SEC, value.coerceIn(20, 180)).apply()

    companion object {
        private const val KEY_AD_DELAY_MIN = "ad_delay_min"
        private const val KEY_AD_DELAY_MAX = "ad_delay_max"
        private const val KEY_END_DELAY_MIN = "end_delay_min"
        private const val KEY_END_DELAY_MAX = "end_delay_max"
        private const val KEY_WECHAT_ONLY = "wechat_only"
        private const val KEY_USE_OCR = "use_ocr"
        private const val KEY_BALL_RIGHT = "ball_right"
        private const val KEY_BALL_Y_RATIO = "ball_y_ratio"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_RECORDED_SWIPE = "recorded_swipe_v1"
        private const val KEY_RECORDED_SWIPES_BANK = "recorded_swipes_bank_v1"
        private const val KEY_LOADING_GUARD = "loading_guard_enabled"
        private const val KEY_LOADING_TIMEOUT_SEC = "loading_timeout_sec"
    }
}
