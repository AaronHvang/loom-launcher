package com.leslie.tvhome

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import java.util.concurrent.Executors

/** 首次使用引导。纯本地绘制的蓝天与品牌字，不依赖视频解码或网络。 */
internal class Welcome(
    context: Context,
    private val onContinue: () -> Unit,
    private val onCancel: () -> Unit,
) : FrameLayout(context), Choreographer.FrameCallback {
    companion object {
        const val EXTRA_PREVIEW = "com.leslie.tvhome.WELCOME_PREVIEW"
        private const val END_MS = 5_600L
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val artwork = SkyLogo(context)
    private val next = context.text(17f, weight = 500).apply {
        text = I18n.text(R.string.welcome_continue)
        gravity = Gravity.CENTER
        setTextColor(0xff315576.toInt())
        setPadding(context.dp(24), context.dp(12), context.dp(24), context.dp(12))
        visibility = View.INVISIBLE
        isFocusable = true; isClickable = true
        setOnClickListener { complete() }
        setOnFocusChangeListener { _, focused ->
            setTextColor(if (focused) 0xff254563.toInt() else 0xff315576.toInt())
            tweenScale(if (focused) 1.035f else 1f, 220)
        }
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private var loaded = false
    private var active = false
    private var closed = false
    private var ready = false
    private var elapsed = 0L
    private var startTime = 0L

    init {
        setBackgroundColor(0xff3687ce.toInt())
        translationZ = context.dp(402).toFloat()
        isFocusable = true
        // While writing, one confirmation finishes the ink; another confirmation continues.
        contentDescription = I18n.text(R.string.welcome_writing)
        addView(artwork, LayoutParams(-1, -1))
        addView(next, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = (context.resources.displayMetrics.heightPixels * .105f).toInt()
        })
        worker.execute {
            val result = runCatching { SkyLogo.load() }.getOrNull()
            post {
                if (!closed) {
                    artwork.sky = result
                    loaded = true
                    if (active) schedule()
                }
            }
        }
        requestFocus()
    }

    fun resume() {
        if (closed || active) return
        active = true
        if (loaded) schedule()
    }

    fun pause() {
        if (!active) return
        if (startTime != 0L) elapsed += SystemClock.uptimeMillis() - startTime
        startTime = 0L
        active = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    private fun schedule() {
        if (elapsed >= END_MS) { render(elapsed); return }
        startTime = SystemClock.uptimeMillis()
        Choreographer.getInstance().removeFrameCallback(this)
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (closed || !active) return
        val now = elapsed + SystemClock.uptimeMillis() - startTime
        render(now)
        if (now < END_MS) Choreographer.getInstance().postFrameCallback(this)
        else { elapsed = END_MS; startTime = 0L }
    }

    private fun render(time: Long) {
        artwork.progress = ((time - 300) / 4_300f).coerceIn(0f, 1f)
        val hint = ((time - 4_950) / 650f).coerceIn(0f, 1f)
        if (hint > 0f && !ready) {
            ready = true
            contentDescription = null
            next.visibility = View.VISIBLE
            next.requestFocus()
        }
        next.alpha = hint
        next.translationY = context.dp(8) * (1 - hint)
    }

    /** Consume navigation so the covered Home grid never responds to the remote. */
    fun key(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_UP || event.isCanceled) return true
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (ready) complete() else finishWriting()
            }
            KeyEvent.KEYCODE_BACK -> { close(); onCancel() }
        }
        return true
    }

    private fun finishWriting() {
        elapsed = END_MS
        startTime = 0L
        Choreographer.getInstance().removeFrameCallback(this)
        render(END_MS)
    }

    private fun complete() {
        if (closed || !ready) return
        close()
        onContinue()
    }

    fun close() {
        if (closed) return
        closed = true
        active = false
        Choreographer.getInstance().removeFrameCallback(this)
        (next.getTag(R.id.motion_focus) as? Tween)?.cancel()
        worker.shutdownNow()
    }

    override fun onDetachedFromWindow() { close(); super.onDetachedFromWindow() }

    /**
     * 首次使用引导的品牌字：整词淡入，不再逐笔书写。
     *
     * @author aaronhuang — 2026-11-16
     */
    private class SkyLogo(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = runCatching { Typeface.createFromAsset(context.assets, "welcome/Pacifico.ttf") }
                .getOrDefault(Typeface.create("cursive", Typeface.NORMAL))
        }
        private val frame = RectF()
        private var laidOutFor = 0
        private var baseline = 0f

        var sky: Bitmap? = null
            set(value) { field = value; invalidate() }
        var progress = 0f
            set(value) { field = value; invalidate() }

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            laidOutFor = 0
        }

        override fun onDraw(canvas: Canvas) {
            val art = sky
            if (art != null) {
                frame.set(0f, 0f, width.toFloat(), height.toFloat())
                canvas.drawBitmap(art, null, frame, paint)
            }
            // 开头约 1.3 秒淡入，之后保持到用户确认
            val alpha = (progress / .3f).coerceIn(0f, 1f)
            if (alpha <= 0f) return
            if (laidOutFor != width) layOut()
            paint.alpha = (alpha * 255).toInt()
            canvas.drawText(WORDMARK, width * .5f, baseline, paint)
            paint.alpha = 255
        }

        private fun layOut() {
            laidOutFor = width
            paint.textSize = 100f
            val measured = paint.measureText(WORDMARK)
            if (measured <= 0f) return
            paint.textSize = width * .34f / measured * 100f
            baseline = height * .5f - (paint.ascent() + paint.descent()) / 2f
        }

        companion object {
            /** 引导画面写入的品牌名。 */
            const val WORDMARK = "Loom"

            fun load(): Bitmap? = runCatching { sky() }.getOrNull()

            /** Soft white cloud banks on the same blue sky as the approved first variant. */
            private fun sky(): Bitmap {
                val image = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
                val c = Canvas(image)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.shader = LinearGradient(0f, 0f, 0f, 360f,
                    intArrayOf(0xff3284ca.toInt(), 0xff7db3df.toInt(), 0xffcee4f6.toInt()),
                    floatArrayOf(0f, .56f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, 640f, 360f, p)
                fun cloud(x: Float, y: Float, rx: Float, ry: Float, opacity: Int) {
                    val saved = c.save()
                    c.translate(x * 640, y * 360)
                    c.scale(rx * 640, ry * 360)
                    p.shader = RadialGradient(0f, 0f, 1f,
                        intArrayOf(Color.argb(opacity, 255, 255, 255), Color.argb(opacity * 3 / 4, 255, 255, 255), Color.TRANSPARENT),
                        floatArrayOf(0f, .35f, 1f), Shader.TileMode.CLAMP)
                    c.drawRect(-1f, -1f, 1f, 1f, p)
                    c.restoreToCount(saved)
                }
                cloud(.15f, 1.04f, .39f, .45f, 210)
                cloud(.40f, 1.08f, .24f, .51f, 225)
                cloud(.76f, 1.06f, .30f, .49f, 235)
                cloud(.97f, 1.01f, .22f, .31f, 190)
                cloud(.61f, 1.2f, .68f, .45f, 195)
                return image
            }
        }
    }
}
