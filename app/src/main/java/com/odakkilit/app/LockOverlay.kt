package com.odakkilit.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Her şeyin üstünde duran kilit ekranı: kalan süre, telefon düğmesi ve izinli uygulamalar. */
class LockOverlay(private val service: Context, private val onAlarmOff: () -> Unit) {
    /** Seçili dildeki bağlam; kilit ekranı her açıldığında yenilenir. */
    private var ctx = Lang.wrap(service)
    private val wm = service.getSystemService(WindowManager::class.java)
    private var root: View? = null
    private var countdown: TextView? = null
    private var ends: TextView? = null
    private var alarmButton: View? = null
    private var shownUntil = 0L

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    /** [ringing] iken "Alarmı kapat" düğmesi de görünür. */
    fun show(until: Long, ringing: Boolean) {
        if (root == null) attach()
        val shown = if (ringing) View.VISIBLE else View.GONE
        alarmButton?.let { if (it.visibility != shown) it.visibility = shown }
        val left = Format.remaining(ctx, until - System.currentTimeMillis())
        countdown?.let { if (it.text.toString() != left) it.text = left }
        if (shownUntil != until) {
            shownUntil = until
            ends?.text = ctx.getString(R.string.overlay_ends, Format.moment(ctx, until))
        }
    }

    fun hide() {
        root?.let { runCatching { wm.removeViewImmediate(it) } }
        root = null
        shownUntil = 0
    }

    private fun text(size: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun attach() {
        ctx = Lang.wrap(service)
        val muted = Color.rgb(168, 184, 196)
        val accent = Color.rgb(94, 214, 180)
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        fun add(v: View, top: Int, width: Int = LayoutParams.WRAP_CONTENT) =
            content.addView(v, LinearLayout.LayoutParams(width, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })

        add(ImageView(ctx).apply { setImageResource(R.drawable.ic_lock); setColorFilter(accent) }.also { it.minimumWidth = dp(40); it.minimumHeight = dp(40) }, 40)
        add(text(18f, Color.WHITE, true).apply { text = ctx.getString(R.string.overlay_title) }, 12)
        add(text(52f, Color.WHITE, true).apply { fontFeatureSettings = "tnum" }.also { countdown = it }, 8)
        add(text(15f, muted).also { ends = it }, 4)
        add(text(17f, Color.WHITE, true).apply {
            text = ctx.getString(R.string.alarm_off)
            setPadding(dp(40), dp(15), dp(40), dp(15))
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(Color.rgb(190, 50, 50)) }
            isClickable = true
            visibility = View.GONE
            setOnClickListener { onAlarmOff() }
        }.also { alarmButton = it }, 24)
        add(text(17f, Color.rgb(8, 38, 32), true).apply {
            text = ctx.getString(R.string.phone)
            setPadding(dp(40), dp(15), dp(40), dp(15))
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(accent) }
            isClickable = true
            setOnClickListener { launch { Apps.openDialer(ctx) } }
        }, 28)

        val pm = ctx.packageManager
        val chosen = Apps.effectiveAllowed(ctx, Store.get(ctx).allowed)
        val apps = Apps.selectable(ctx).filter { it.pkg in chosen && it.pkg in Store.get(ctx).allowed }
        if (apps.isNotEmpty()) add(text(14f, muted).apply { text = ctx.getString(R.string.allowed_apps) }, 32)
        apps.chunked(4).forEach { row ->
            val line = LinearLayout(ctx)
            row.forEach { app ->
                line.addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                    addView(ImageView(ctx).apply { setImageDrawable(app.icon) }, LinearLayout.LayoutParams(dp(52), dp(52)))
                    addView(text(12f, Color.WHITE).apply { text = app.label; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(6), 0, 0) })
                    setOnClickListener {
                        launch { ctx.startActivity(pm.getLaunchIntentForPackage(app.pkg)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            repeat(4 - row.size) { line.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f)) }
            add(line, 8, LayoutParams.MATCH_PARENT)
        }

        val frame = object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent) = event.keyCode == KeyEvent.KEYCODE_BACK || super.dispatchKeyEvent(event)
        }.apply {
            setBackgroundColor(Color.rgb(14, 27, 38))
            layoutDirection = ctx.resources.configuration.layoutDirection
            addView(ScrollView(ctx).apply { addView(content); isVerticalScrollBarEnabled = false })
            setPadding(dp(20), dp(24), dp(20), dp(24))
            setOnApplyWindowInsetsListener { v, i ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(dp(20) + b.left, b.top, dp(20) + b.right, b.bottom)
                }
                i
            }
        }
        val lp = LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS or LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.OPAQUE,
        ).apply {
            title = "OdakKilitEkrani"
            if (Build.VERSION.SDK_INT >= 30) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        wm.addView(frame, lp)
        root = frame
    }

    private fun launch(block: () -> Unit) {
        runCatching(block).onFailure { Toast.makeText(ctx, ctx.getString(R.string.toast_app), Toast.LENGTH_SHORT).show() }
    }
}
