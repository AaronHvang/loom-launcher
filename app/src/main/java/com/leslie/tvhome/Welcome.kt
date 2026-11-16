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

/** First-use welcome. Offline vector ink on a cached sky; no video decoder or network. */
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
            val result = SkyLogo.load()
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
     * 首次使用引导的标题动画：{{WORDMARK}} 由内置 Inter 字形逐字擦除写出。
     *
     * @author aaronhuang — 2026-11-16
     * 原实现读取 assets/welcome/wordmark.json 里写死的 Tigris 字母轮廓，改名只能重做资源；
     * 现在改为运行时用应用自带字体取字形轮廓，显示的文字与 [WORDMARK] 一致。
     */
    private class SkyLogo(context: Context) : View(context) {
        private data class Glyph(val path: Path, val left: Float, val right: Float, val start: Float, val length: Float)

        private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = Color.WHITE
            typeface = Fonts.inter(context, 600)
            textAlign = Paint.Align.LEFT
        }
        private val frame = RectF()
        private var glyphs: List<Glyph> = emptyList()
        private var laidOutFor = 0
        private var total = 0f

        var sky: Bitmap? = null
            set(value) { field = value; invalidate() }
        var progress = 0f
            set(value) { field = value; invalidate() }

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            glyphs = emptyList()
            laidOutFor = 0
        }

        override fun onDraw(canvas: Canvas) {
            val art = sky
            if (art != null) {
                frame.set(0f, 0f, width.toFloat(), height.toFloat())
                canvas.drawBitmap(art, null, frame, ink)
            }
            if (progress <= 0f || width <= 0) return
            if (glyphs.isEmpty() || laidOutFor != width) layOut()
            if (glyphs.isEmpty()) return
            val distance = progress * total
            for (glyph in glyphs) {
                val drawn = distance - glyph.start
                if (drawn <= 0f) continue
                val saved = canvas.save()
                if (drawn < glyph.length) {
                    val edge = glyph.left + (glyph.right - glyph.left) * (drawn / glyph.length)
                    canvas.clipRect(glyph.left, 0f, edge, height.toFloat())
                }
                canvas.drawPath(glyph.path, ink)
                canvas.restoreToCount(saved)
            }
        }

        /** 逐字排布，让每个字都有自己的揭示区间；空格只推进游标。 */
        private fun layOut() {
            laidOutFor = width
            val probe = Paint(ink).apply { textSize = 100f }
            val reference = probe.measureText(WORDMARK)
            if (reference <= 0f) return
            ink.textSize = width * .62f / reference * 100f
            val baseline = height * .5f - (ink.ascent() + ink.descent()) / 2f
            var pen = (width - ink.measureText(WORDMARK)) / 2f
            var cursor = 0f
            val result = ArrayList<Glyph>(WORDMARK.length)
            for (index in WORDMARK.indices) {
                if (WORDMARK[index] != ' ') {
                    val path = Path()
                    ink.getTextPath(WORDMARK, index, index + 1, pen, baseline, path)
                    val box = RectF()
                    path.computeBounds(box, true)
                    if (box.width() > 0f) {
                        result += Glyph(path, box.left, box.right, cursor, box.width())
                        cursor += box.width() + ink.textSize * .06f
                    }
                }
                pen += ink.measureText(WORDMARK, index, index + 1)
            }
            glyphs = result
            total = cursor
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
