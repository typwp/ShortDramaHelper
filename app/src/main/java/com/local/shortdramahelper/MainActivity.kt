package com.local.shortdramahelper

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: AppPrefs

    private lateinit var badgeStatus: TextView
    private lateinit var tvServiceHint: TextView
    private lateinit var btnOpenAccessibility: TextView
    private lateinit var switchOverlay: Switch
    private lateinit var tvOverlaySwitchDesc: TextView
    private lateinit var btnOpenWechat: TextView
    private lateinit var btnAppDetails: TextView
    private var updatingOverlaySwitch = false

    private lateinit var tvAdDelayValue: TextView
    private lateinit var seekAdMin: SeekBar
    private lateinit var seekAdMax: SeekBar

    private lateinit var tvEndDelayValue: TextView
    private lateinit var seekEndMin: SeekBar
    private lateinit var seekEndMax: SeekBar

    private lateinit var tvSwipeMode: TextView
    private lateinit var btnRecordSwipe: TextView
    private lateinit var btnResetSwipe: TextView
    private lateinit var scrollSwipeList: android.view.View
    private lateinit var layoutSwipeList: android.widget.LinearLayout

    private lateinit var tvLoadingTimeoutDesc: TextView
    private lateinit var switchLoadingGuard: Switch
    private lateinit var seekLoadingTimeout: SeekBar

    private lateinit var switchWechatOnly: Switch
    private lateinit var switchUseOcr: Switch

    private lateinit var tvLog: TextView
    private lateinit var btnClearLog: TextView

    private val logListener: () -> Unit = {
        tvLog.text = AppLog.dump()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = AppPrefs(this)

        val content = findViewById<android.view.View>(R.id.mainContent)
        val baseLeft = content.paddingLeft
        val baseTop = content.paddingTop
        val baseRight = content.paddingRight
        val baseBottom = content.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom
            )
            insets
        }

        bindViews()
        loadPrefsIntoUi()
        bindActions()

        AutoDramaService.stateListener = { updateServiceUi() }
        AppLog.addListener(logListener)
        tvLog.text = AppLog.dump()
    }

    override fun onResume() {
        super.onResume()
        AutoDramaService.instance?.ensureOverlayVisible()
        updateSwipeModeUi()
        updateOverlaySwitchUi()
        updateServiceUi()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (AutoDramaService.stateListener != null) {
            AutoDramaService.stateListener = null
        }
        AppLog.removeListener(logListener)
    }

    private fun bindViews() {
        badgeStatus = findViewById(R.id.badgeStatus)
        tvServiceHint = findViewById(R.id.tvServiceHint)
        btnOpenAccessibility = findViewById(R.id.btnOpenAccessibility)
        switchOverlay = findViewById(R.id.switchOverlay)
        tvOverlaySwitchDesc = findViewById(R.id.tvOverlaySwitchDesc)
        btnOpenWechat = findViewById(R.id.btnOpenWechat)
        btnAppDetails = findViewById(R.id.btnAppDetails)

        tvAdDelayValue = findViewById(R.id.tvAdDelayValue)
        seekAdMin = findViewById(R.id.seekAdMin)
        seekAdMax = findViewById(R.id.seekAdMax)

        tvEndDelayValue = findViewById(R.id.tvEndDelayValue)
        seekEndMin = findViewById(R.id.seekEndMin)
        seekEndMax = findViewById(R.id.seekEndMax)

        tvSwipeMode = findViewById(R.id.tvSwipeMode)
        btnRecordSwipe = findViewById(R.id.btnRecordSwipe)
        btnResetSwipe = findViewById(R.id.btnResetSwipe)
        scrollSwipeList = findViewById(R.id.scrollSwipeList)
        layoutSwipeList = findViewById(R.id.layoutSwipeList)

        tvLoadingTimeoutDesc = findViewById(R.id.tvLoadingTimeoutDesc)
        switchLoadingGuard = findViewById(R.id.switchLoadingGuard)
        seekLoadingTimeout = findViewById(R.id.seekLoadingTimeout)

        switchWechatOnly = findViewById(R.id.switchWechatOnly)
        switchUseOcr = findViewById(R.id.switchUseOcr)

        tvLog = findViewById(R.id.tvLog)
        btnClearLog = findViewById(R.id.btnClearLog)
    }

    private fun loadPrefsIntoUi() {
        seekAdMin.progress = (prefs.adDelayMinSec.toInt() - 1).coerceIn(0, seekAdMin.max)
        seekAdMax.progress = (prefs.adDelayMaxSec.toInt() - 1).coerceIn(0, seekAdMax.max)
        updateAdDelayLabel()

        seekEndMin.progress = ((prefs.endDelayMinSec - 0.5f) / 0.5f).toInt().coerceIn(0, seekEndMin.max)
        seekEndMax.progress = ((prefs.endDelayMaxSec - 0.5f) / 0.5f).toInt().coerceIn(0, seekEndMax.max)
        updateEndDelayLabel()

        updateSwipeModeUi()

        switchLoadingGuard.isChecked = prefs.loadingGuardEnabled
        seekLoadingTimeout.progress = ((prefs.loadingTimeoutSec - 30) / 10).coerceIn(0, seekLoadingTimeout.max)
        seekLoadingTimeout.isEnabled = prefs.loadingGuardEnabled
        updateLoadingTimeoutLabel()

        switchWechatOnly.isChecked = prefs.wechatOnly
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            switchUseOcr.isChecked = false
            switchUseOcr.isEnabled = false
            switchLoadingGuard.isChecked = false
            switchLoadingGuard.isEnabled = false
            seekLoadingTimeout.isEnabled = false
        } else {
            switchUseOcr.isChecked = prefs.useOcrFallback
        }
    }

    private fun bindActions() {
        btnOpenAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        switchOverlay.setOnCheckedChangeListener { _, isChecked ->
            if (updatingOverlaySwitch) return@setOnCheckedChangeListener
            val svc = AutoDramaService.instance
            if (isChecked && svc == null) {
                prefs.overlayEnabled = true
                updateOverlaySwitchUi()
                Toast.makeText(this, "请先开启无障碍服务，开启后悬浮球会自动显示", Toast.LENGTH_SHORT).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } else {
                prefs.overlayEnabled = isChecked
                svc?.setOverlayEnabled(isChecked)
                updateOverlaySwitchUi()
                updateServiceUi()
            }
        }

        btnOpenWechat.setOnClickListener {
            val intent = packageManager.getLaunchIntentForPackage(AutoDramaService.WECHAT_PACKAGE)
            if (intent != null) {
                startActivity(intent)
            } else {
                Toast.makeText(this, "未找到微信，请手动切换", Toast.LENGTH_SHORT).show()
            }
        }

        btnAppDetails.setOnClickListener {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            startActivity(intent)
        }

        seekAdMin.setOnSeekBarChangeListener(simpleSeekListener { progress ->
            val minVal = (progress + 1).toFloat()
            prefs.adDelayMinSec = minVal
            if (prefs.adDelayMaxSec < minVal) {
                prefs.adDelayMaxSec = minVal
                seekAdMax.progress = (minVal.toInt() - 1).coerceIn(0, seekAdMax.max)
            }
            updateAdDelayLabel()
        })

        seekAdMax.setOnSeekBarChangeListener(simpleSeekListener { progress ->
            val maxVal = (progress + 1).toFloat()
            if (maxVal < prefs.adDelayMinSec) {
                prefs.adDelayMinSec = maxVal
                seekAdMin.progress = (maxVal.toInt() - 1).coerceIn(0, seekAdMin.max)
            }
            prefs.adDelayMaxSec = maxVal
            updateAdDelayLabel()
        })

        seekEndMin.setOnSeekBarChangeListener(simpleSeekListener { progress ->
            val minVal = 0.5f + progress * 0.5f
            prefs.endDelayMinSec = minVal
            if (prefs.endDelayMaxSec < minVal) {
                prefs.endDelayMaxSec = minVal
                seekEndMax.progress = ((minVal - 0.5f) / 0.5f).toInt().coerceIn(0, seekEndMax.max)
            }
            updateEndDelayLabel()
        })

        seekEndMax.setOnSeekBarChangeListener(simpleSeekListener { progress ->
            val maxVal = 0.5f + progress * 0.5f
            if (maxVal < prefs.endDelayMinSec) {
                prefs.endDelayMinSec = maxVal
                seekEndMin.progress = ((maxVal - 0.5f) / 0.5f).toInt().coerceIn(0, seekEndMin.max)
            }
            prefs.endDelayMaxSec = maxVal
            updateEndDelayLabel()
        })

        btnRecordSwipe.setOnClickListener {
            if (prefs.getRecordedSwipes().size >= RecordedSwipeBank.MAX_COUNT) {
                Toast.makeText(this, "最多保存 ${RecordedSwipeBank.MAX_COUNT} 条手势，请先删除部分后再录", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            startActivity(Intent(this, SwipeRecorderActivity::class.java))
        }

        btnResetSwipe.setOnClickListener {
            prefs.clearRecordedSwipes()
            updateSwipeModeUi()
            AppLog.add("已清空录制手势，恢复默认仿真快滑")
            Toast.makeText(this, "已清空，恢复默认仿真快滑", Toast.LENGTH_SHORT).show()
        }

        switchLoadingGuard.setOnCheckedChangeListener { _, isChecked ->
            prefs.loadingGuardEnabled = isChecked
            seekLoadingTimeout.isEnabled = isChecked
            updateLoadingTimeoutLabel()
        }

        seekLoadingTimeout.setOnSeekBarChangeListener(simpleSeekListener { progress ->
            prefs.loadingTimeoutSec = 30 + progress * 10
            updateLoadingTimeoutLabel()
        })

        switchWechatOnly.setOnCheckedChangeListener { _, isChecked ->
            prefs.wechatOnly = isChecked
        }

        switchUseOcr.setOnCheckedChangeListener { _, isChecked ->
            prefs.useOcrFallback = isChecked
        }

        btnClearLog.setOnClickListener {
            AppLog.clear()
        }
    }

    private fun updateOverlaySwitchUi() {
        val enabled = prefs.overlayEnabled
        updatingOverlaySwitch = true
        switchOverlay.isChecked = enabled
        updatingOverlaySwitch = false
        tvOverlaySwitchDesc.text = when {
            !enabled -> "已关闭悬浮窗与自动刷"
            AutoDramaService.instance == null -> "已开启偏好，启用无障碍服务后显示"
            else -> "已显示悬浮球；关闭将隐藏悬浮球并暂停自动刷"
        }
    }

    private fun updateSwipeModeUi() {
        val list = prefs.getRecordedSwipes()
        layoutSwipeList.removeAllViews()
        if (list.isEmpty()) {
            tvSwipeMode.text = "默认仿真快滑（145-235ms · 变速）"
            btnResetSwipe.visibility = android.view.View.GONE
            scrollSwipeList.visibility = android.view.View.GONE
        } else {
            tvSwipeMode.text = if (list.size == 1) {
                "已录 1 条（可继续添加，每次随机抽取）"
            } else {
                "已录 ${list.size} 条（每次随机抽取并微调速率）"
            }
            btnResetSwipe.visibility = android.view.View.VISIBLE
            scrollSwipeList.visibility = android.view.View.VISIBLE

            val density = resources.displayMetrics.density
            val padH = (10 * density).toInt()
            val padV = (5 * density).toInt()
            val gap = (6 * density).toInt()

            list.forEachIndexed { idx, swipe ->
                val chip = TextView(this).apply {
                    text = "#${idx + 1} · ${swipe.totalDurationMs}ms  ×"
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    setBackgroundResource(R.drawable.bg_btn_secondary)
                    setPadding(padH, padV, padH, padV)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        prefs.removeRecordedSwipeAt(idx)
                        AppLog.add("已删除手势 #${idx + 1}")
                        updateSwipeModeUi()
                    }
                }
                val lp = android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = gap
                }
                layoutSwipeList.addView(chip, lp)
            }
        }
    }

    private fun updateLoadingTimeoutLabel() {
        if (prefs.loadingGuardEnabled) {
            tvLoadingTimeoutDesc.text = "持续转圈超过 ${prefs.loadingTimeoutSec} 秒后自动上滑跳过"
        } else {
            tvLoadingTimeoutDesc.text = "已关闭加载超时检测"
        }
    }

    private fun updateAdDelayLabel() {
        val min = prefs.adDelayMinSec.toInt()
        val max = prefs.adDelayMaxSec.toInt()
        tvAdDelayValue.text = if (min == max) "$min 秒" else "$min - $max 秒"
    }

    private fun updateEndDelayLabel() {
        val min = formatHalfSec(prefs.endDelayMinSec)
        val max = formatHalfSec(prefs.endDelayMaxSec)
        tvEndDelayValue.text = if (min == max) "$min 秒" else "$min - $max 秒"
    }

    private fun formatHalfSec(value: Float): String {
        val rounded = (value * 2).toInt() / 2f
        return if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
    }

    private fun updateServiceUi() {
        val svc = AutoDramaService.instance
        updateOverlaySwitchUi()
        when {
            svc == null -> {
                badgeStatus.text = "未启用服务"
                badgeStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                tvServiceHint.text = "第 1 步：点下方按钮在系统设置中开启「短剧助手」无障碍服务。开启后悬浮球会自动出现在屏幕右侧。"
                btnOpenAccessibility.text = "去开启无障碍服务"
                btnOpenAccessibility.setBackgroundResource(R.drawable.bg_btn_primary)
            }

            svc.isAutoRunning -> {
                badgeStatus.text = "自动运行中"
                badgeStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
                tvServiceHint.text = "服务运行中。切回微信短剧即可自动处理广告和剧终；轻点屏幕悬浮球可弹窗确认关闭。"
                btnOpenAccessibility.text = "无障碍设置（已启用）"
                btnOpenAccessibility.setBackgroundResource(R.drawable.bg_btn_secondary)
            }

            else -> {
                badgeStatus.text = "已就绪 · 待机"
                badgeStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
                tvServiceHint.text = "悬浮球已就绪！打开微信进入短剧后，轻点屏幕右侧悬浮球，弹窗确认即可开始自动刷。"
                btnOpenAccessibility.text = "无障碍设置（已启用）"
                btnOpenAccessibility.setBackgroundResource(R.drawable.bg_btn_secondary)
            }
        }
    }

    private fun simpleSeekListener(onChanged: (Int) -> Unit): SeekBar.OnSeekBarChangeListener {
        return object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) onChanged(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        }
    }
}
