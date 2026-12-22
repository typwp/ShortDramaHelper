package com.local.shortdramahelper

import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt

class SwipeRecorderActivity : AppCompatActivity() {

    private lateinit var prefs: AppPrefs
    private lateinit var recorderView: SwipeRecorderView
    private lateinit var tvStatus: TextView
    private lateinit var btnSave: TextView

    private var capturedSwipe: RecordedSwipe? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_swipe_recorder)
        prefs = AppPrefs(this)

        val topBar = findViewById<android.view.View>(R.id.recorderTopBar)
        val bottomBar = findViewById<android.view.View>(R.id.recorderBottomBar)
        val baseTop = topBar.paddingTop
        val baseBottom = bottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.recorderRoot)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topBar.setPadding(topBar.paddingLeft, baseTop + bars.top, topBar.paddingRight, topBar.paddingBottom)
            bottomBar.setPadding(bottomBar.paddingLeft, bottomBar.paddingTop, bottomBar.paddingRight, baseBottom + bars.bottom)
            insets
        }

        recorderView = findViewById(R.id.recorderView)
        tvStatus = findViewById(R.id.tvRecorderStatus)
        btnSave = findViewById(R.id.btnRecorderSave)
        val existingCount = prefs.getRecordedSwipes().size
        tvStatus.text = if (existingCount == 0) {
            "录制后每次复用都会自动微调速率与轨迹"
        } else {
            "当前已录制 $existingCount 条 · 保存后加入随机池"
        }

        recorderView.onSwipeCaptured = { result ->
            result.onSuccess { swipe ->
                capturedSwipe = swipe
                val spanPct = (swipe.upwardSpanRatio * 100f).roundToInt()
                val segs = (swipe.points.size - 1).coerceAtLeast(1)
                tvStatus.text = "已录制：耗时 ${swipe.totalDurationMs}ms · 幅度 ${spanPct}% · ${segs}段变速（黄点预览）"
                btnSave.isEnabled = true
                btnSave.alpha = 1.0f
            }.onFailure { err ->
                capturedSwipe = null
                tvStatus.text = err.message ?: "滑动无效，请重试"
                btnSave.isEnabled = false
                btnSave.alpha = 0.45f
            }
        }

        findViewById<TextView>(R.id.btnRecorderCancel).setOnClickListener {
            finish()
        }

        findViewById<TextView>(R.id.btnRecorderRetry).setOnClickListener {
            capturedSwipe = null
            recorderView.clearRecording()
            tvStatus.text = "请重新快速上滑一次"
            btnSave.isEnabled = false
            btnSave.alpha = 0.45f
        }

        btnSave.setOnClickListener {
            val swipe = capturedSwipe ?: return@setOnClickListener
            val updated = prefs.addRecordedSwipe(swipe)
            AppLog.add("已新增上滑手势 #${updated.size}（${swipe.totalDurationMs}ms），当前共 ${updated.size} 条")
            Toast.makeText(this, "已加入随机池（共 ${updated.size} 条）", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
