package com.anglemusic.angleknob

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.content.Intent
import android.net.Uri
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.RectF
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlin.concurrent.thread
import kotlin.math.*

class MainActivity : ComponentActivity() {
    private lateinit var amountLabel: TextView
    private lateinit var status: TextView
    private lateinit var knob: KnobView
    private val engine = AudioEngine()
    private var selectedUri: Uri? = null

    private val openAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri
            status.text = "已选择音频：${uri.lastPathSegment ?: "音频文件"}"
            Toast.makeText(this, "文件已选中；音频 DSP 尚待移植", Toast.LENGTH_LONG).show()
        }
    }
    private val exportAudio = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        if (uri != null) {
            Toast.makeText(this, "导出接口已就绪，等待 DSP/文件处理模块接入", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(8, 13, 28)
        window.navigationBarColor = Color.rgb(8, 13, 28)
        buildUi()
    }

    private fun buildUi() {
        val bg = Color.rgb(8, 13, 28)
        val panel = Color.rgb(16, 24, 43)
        val white = Color.rgb(232, 239, 250)
        val muted = Color.rgb(137, 155, 181)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(22, 22, 22, 18)
            setBackgroundColor(bg)
        }
        val brand = TextView(this).apply {
            text = "ANGLE KNOB"
            textSize = 24f; letterSpacing = .18f; setTextColor(white)
            gravity = Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        root.addView(brand, lp(-1, 54))
        val subtitle = TextView(this).apply {
            text = "ANDROID AUDIO EFFECT  ·  PREVIEW"
            textSize = 10f; letterSpacing = .16f; setTextColor(muted); gravity = Gravity.CENTER
        }
        root.addView(subtitle, lp(-1, 26))
        knob = KnobView(this) { v ->
            engine.amount = v
            amountLabel.text = v.roundToInt().toString()
        }
        root.addView(knob, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = 8; bottomMargin = 2 })
        amountLabel = TextView(this).apply {
            text = "60"; textSize = 22f; setTextColor(white); gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.MONOSPACE
        }
        root.addView(amountLabel, lp(-1, 34))
        val presets = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        listOf("A", "B", "C", "D").forEachIndexed { i, name ->
            val b = Button(this).apply {
                text = name; textSize = 13f; setTextColor(white)
                setOnClickListener {
                    engine.preset = i
                    val values = listOf(60f, 35f, 75f, 90f)
                    engine.amount = values[i]; knob.value = values[i]
                    amountLabel.text = values[i].roundToInt().toString()
                    knob.invalidate()
                }
            }
            presets.addView(b, LinearLayout.LayoutParams(62, 48).apply { setMargins(6, 8, 6, 8) })
        }
        root.addView(presets)
        val meters = TextView(this).apply {
            text = "IN   — dB                 OUT   — dB                 GR   0 dB"
            textSize = 11f; setTextColor(muted); gravity = Gravity.CENTER
            setBackgroundColor(panel)
        }
        root.addView(meters, lp(-1, 48))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        actions.addView(actionButton("导入音频") { openAudio.launch(arrayOf("audio/*")) })
        actions.addView(actionButton("导出 WAV") { exportAudio.launch("AngleKnob-processed.wav") })
        root.addView(actions, lp(-1, 62))
        val live = actionButton("启动 / 停止实时监听") {
            if (engine.isRunning) engine.stop() else {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 42)
                } else {
                    val ok = engine.start()
                    status.text = if (ok) "实时监听已启动（当前为直通测试）" else "无法启动麦克风，请检查权限或设备"
                }
            }
        }
        root.addView(live, lp(-1, 54))
        status = TextView(this).apply {
            text = "移植工程骨架：界面交互已搭建；原版 DSP 尚未复现"
            textSize = 11f; setTextColor(muted); gravity = Gravity.CENTER
        }
        root.addView(status, lp(-1, 44))
        setContentView(root)
    }

    private fun actionButton(label: String, click: () -> Unit) = Button(this).apply {
        text = label; textSize = 12f; setOnClickListener { click() }
    }
    private fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)
    override fun onDestroy() { engine.stop(); super.onDestroy() }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 42 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            val ok = engine.start()
            status.text = if (ok) "实时监听已启动（当前为直通测试）" else "启动失败"
        }
    }
}

private class KnobView(ctx: android.content.Context, val changed: (Float) -> Unit) : View(ctx) {
    var value = 60f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val s = min(width, height).toFloat()
        val r = s * .34f
        val cx = width / 2f; val cy = height / 2f
        p.color = Color.rgb(22, 34, 57); c.drawCircle(cx, cy, r * 1.22f, p)
        p.color = Color.rgb(185, 204, 231); c.drawCircle(cx, cy, r, p)
        p.color = Color.rgb(113, 137, 171); c.drawCircle(cx, cy, r * .88f, p)
        p.color = Color.rgb(208, 222, 240); c.drawCircle(cx, cy, r * .82f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = max(5f, s * .018f)
        p.color = Color.rgb(50, 104, 190); rect.set(cx-r*1.12f, cy-r*1.12f, cx+r*1.12f, cy+r*1.12f)
        c.drawArc(rect, 135f, 270f, false, p)
        p.color = Color.rgb(27, 83, 166)
        c.drawArc(rect, 135f, 270f * value / 100f, false, p)
        p.style = Paint.Style.FILL
        val a = Math.toRadians(( -135.0 + 270.0 * value / 100.0))
        p.color = Color.rgb(15, 44, 83)
        c.drawCircle(cx + cos(a).toFloat()*r*.58f, cy + sin(a).toFloat()*r*.58f, r*.07f, p)
        p.color = Color.rgb(34, 62, 101); p.textSize = s*.055f; p.textAlign = Paint.Align.CENTER
        c.drawText("AMOUNT", cx, cy+r*1.52f, p)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE) {
            val dx = e.x - width/2f; val dy = e.y - height/2f
            var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
            if (deg < -135) deg += 360.0
            value = (((deg + 135.0) / 270.0) * 100.0).coerceIn(0.0, 100.0).toFloat()
            changed(value); invalidate(); return true
        }
        return true
    }
}

private class AudioEngine {
    @Volatile var amount = 60f
    @Volatile var preset = 0
    @Volatile var isRunning = false
        private set
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    private var worker: Thread? = null

    fun start(): Boolean {
        if (isRunning) return true
        val rate = 48000
        val minIn = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val minOut = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minIn <= 0 || minOut <= 0) return false
        return try {
            recorder = AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, max(minIn, 4096) * 2)
            player = AudioTrack.Builder().setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            ).setBufferSizeInBytes(max(minOut, 4096) * 2)
                .setTransferMode(AudioTrack.MODE_STREAM).build()
            if (recorder?.state != AudioRecord.STATE_INITIALIZED || player?.state != AudioTrack.STATE_INITIALIZED) return false
            isRunning = true
            recorder?.startRecording(); player?.play()
            worker = thread(name = "AngleKnobAudioIO") {
                val buffer = ShortArray(1024)
                while (isRunning) {
                    val n = recorder?.read(buffer, 0, buffer.size) ?: -1
                    if (n > 0) {
                        player?.write(buffer, 0, n)
                    }
                }
            }
            true
        } catch (_: Exception) { stop(); false }
    }
    fun stop() {
        isRunning = false
        try { recorder?.stop() } catch (_: Exception) {}
        try { player?.pause(); player?.flush(); player?.stop() } catch (_: Exception) {}
        recorder?.release(); player?.release()
        recorder = null; player = null
        worker?.join(250); worker = null
    }
}
