package br.com.tvlauncher

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Um item da lista de apps (a "pílula" com o logo). */
class PillView(c: Context) : View(c) {
    private val u = resources.displayMetrics.widthPixels / 100f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rf = RectF()
    private val m = Matrix()
    private var sh: BitmapShader? = null

    var bmp: Bitmap? = null
        set(v) {
            field = v
            sh = v?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            invalidate()
        }
    var accent: Int = Color.WHITE
        set(v) { field = v; invalidate() }
    var sel: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        rf.set(w * 0.07f, h * 0.13f, w * 0.93f, h * 0.87f)
        val r = rf.height() * 0.34f
        val b = bmp
        val s = sh
        p.style = Paint.Style.FILL
        if (b != null && s != null) {
            val sFit = min(rf.width() / b.width, rf.height() / b.height)
            val sCover = max(rf.width() / b.width, rf.height() / b.height)
            val k = (rf.height() * 1.45f / b.height).coerceIn(sFit, sCover)
            m.setScale(k, k)
            m.postTranslate(rf.centerX() - b.width * k / 2f, rf.centerY() - b.height * k / 2f)
            s.setLocalMatrix(m)
            p.shader = s
            cv.drawRoundRect(rf, r, r, p)
            p.shader = null
        } else {
            p.color = 0xFF222A30.toInt()
            cv.drawRoundRect(rf, r, r, p)
        }
        p.style = Paint.Style.STROKE
        if (sel) {
            for (i in 4 downTo 1) {
                val g = i * 0.32f * u
                p.strokeWidth = 0.5f * u
                p.color = ColorUtils.setAlphaComponent(accent, 70 / i)
                cv.drawRoundRect(rf.left - g, rf.top - g, rf.right + g, rf.bottom + g, r + g, r + g, p)
            }
            p.strokeWidth = 0.3f * u
            p.color = accent
        } else {
            p.strokeWidth = 0.12f * u
            p.color = 0x26FFFFFF
        }
        cv.drawRoundRect(rf, r, r, p)
    }
}

class RailAdapter(
    private val list: List<AppEntry>,
    private val u: Float,
    private val isSel: (Int) -> Boolean
) : RecyclerView.Adapter<RailAdapter.VH>() {
    class VH(val v: PillView) : RecyclerView.ViewHolder(v)

    override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
        val v = PillView(p.context)
        v.layoutParams = RecyclerView.LayoutParams((23.5f * u).toInt(), (6.7f * u).toInt())
        return VH(v)
    }

    override fun getItemCount() = list.size

    override fun onBindViewHolder(h: VH, i: Int) {
        val e = list[i]
        h.v.bmp = e.bmp
        h.v.accent = e.accent
        h.v.sel = isSel(i)
    }
}

/** Lista vertical que centraliza o item selecionado e curva os vizinhos, como na foto. */
class RailLM(c: Context, private val u: Float) : LinearLayoutManager(c, RecyclerView.VERTICAL, false) {

    private class Center(c: Context) : LinearSmoothScroller(c) {
        override fun calculateDtToFit(viewStart: Int, viewEnd: Int, boxStart: Int, boxEnd: Int, snapPreference: Int): Int =
            (boxStart + (boxEnd - boxStart) / 2) - (viewStart + (viewEnd - viewStart) / 2)

        override fun calculateSpeedPerPixel(displayMetrics: DisplayMetrics): Float = 12f / displayMetrics.densityDpi
    }

    override fun smoothScrollToPosition(recyclerView: RecyclerView, state: RecyclerView.State?, position: Int) {
        val s = Center(recyclerView.context)
        s.targetPosition = position
        startSmoothScroll(s)
    }

    override fun scrollVerticallyBy(dy: Int, recycler: RecyclerView.Recycler, state: RecyclerView.State): Int {
        val r = super.scrollVerticallyBy(dy, recycler, state)
        curve()
        return r
    }

    override fun onLayoutCompleted(state: RecyclerView.State?) {
        super.onLayoutCompleted(state)
        curve()
    }

    private fun curve() {
        val mid = height / 2f
        for (i in 0 until childCount) {
            val v = getChildAt(i) ?: continue
            val d = abs((v.top + v.bottom) / 2f - mid) / max(1, v.height)
            v.translationX = -(min(d, 4f).pow(1.4f)) * u * 0.55f
            val sc = 1f + 0.1f * (1f - min(d, 1f))
            v.scaleX = sc
            v.scaleY = sc
            v.alpha = (1f - 0.12f * d).coerceAtLeast(0.45f)
        }
    }
}

/** Fundo animado: brilho na cor do app, luz ambiente nas bordas, cartões flutuando e onda de áudio. */
class Backdrop(c: Context) : View(c) {
    private val u = resources.displayMetrics.widthPixels / 100f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rf = RectF()
    private var cur = 0xFF8FA3B8.toInt()
    private var built = 0
    private var blob: RadialGradient? = null
    private var vign: RadialGradient? = null
    private var anim: ValueAnimator? = null
    private var popAt = 0L
    private val cardCol = IntArray(6)
    private val phase = FloatArray(46) { (it * 1.7f) % 6.28f }
    private val speed = FloatArray(46) { 0.004f + ((it * 37) % 11) * 0.0006f }
    private val cards = arrayOf(
        floatArrayOf(66f, 12f, -8f), floatArrayOf(78f, 10f, 6f), floatArrayOf(90f, 14f, -4f),
        floatArrayOf(70f, 31f, 9f), floatArrayOf(83f, 32f, -6f), floatArrayOf(95f, 29f, 5f)
    )

    var waves = false
    var ambient = true
    var running = true
        set(v) { field = v; if (v) invalidate() }

    fun setAccent(c: Int) {
        popAt = SystemClock.uptimeMillis()
        if (c == cur) return
        anim?.cancel()
        anim = ValueAnimator.ofObject(ArgbEvaluator(), cur, c).apply {
            duration = 550
            addUpdateListener { cur = it.animatedValue as Int }
            start()
        }
    }

    private fun rebuild() {
        built = cur
        val rgb = cur and 0x00FFFFFF
        blob = RadialGradient(0f, 0f, 1f, (150 shl 24) or rgb, rgb, Shader.TileMode.CLAMP)
        vign = RadialGradient(
            width / 2f, height / 2f, hypot(width.toFloat(), height.toFloat()) / 2f,
            intArrayOf(rgb, rgb, (120 shl 24) or rgb), floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP
        )
        val hsv = FloatArray(3)
        Color.colorToHSV(cur, hsv)
        for (i in 0 until 6) {
            cardCol[i] = Color.HSVToColor(floatArrayOf((hsv[0] + i * 22f) % 360f, 0.25f + 0.5f * hsv[1], 0.30f + 0.05f * (i % 3)))
        }
    }

    private fun blob(cv: Canvas, x: Float, y: Float, r: Float) {
        cv.save()
        cv.translate(x, y)
        cv.scale(r, r)
        cv.drawCircle(0f, 0f, 1f, p)
        cv.restore()
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (built != cur || blob == null) rebuild()
        val t = SystemClock.uptimeMillis()

        cv.drawColor(ColorUtils.blendARGB(cur, 0xFF040807.toInt(), 0.86f))

        p.style = Paint.Style.FILL
        p.shader = blob
        p.alpha = 255
        blob(cv, 70f * u + sin(t * 0.00031f) * 6f * u, 26f * u + cos(t * 0.00023f) * 4f * u, 68f * u)
        p.alpha = 90
        blob(cv, 22f * u + cos(t * 0.00027f) * 5f * u, 52f * u + sin(t * 0.0002f) * 3f * u, 40f * u)

        if (ambient) {
            p.shader = vign
            p.alpha = 255
            cv.drawRect(0f, 0f, w, h, p)
        }
        p.shader = null

        val k = (t - popAt) / 700f
        for (i in cards.indices) {
            val cd = cards[i]
            val kk = ((k - i * 0.09f) * 1.6f).coerceIn(0f, 1f)
            val e = 1f - (1f - kk) * (1f - kk)
            val bob = sin(t * 0.0009f + i * 1.3f) * 0.6f * u
            p.color = cardCol[i]
            p.alpha = (255 * e).toInt()
            cv.save()
            cv.translate(cd[0] * u, cd[1] * u + bob + (1f - e) * 2f * u)
            cv.rotate(cd[2] + sin(t * 0.0005f + i) * 1.2f)
            val s = 5.5f * u * (0.85f + 0.15f * e)
            rf.set(-s, -s, s, s)
            cv.drawRoundRect(rf, u, u, p)
            cv.restore()
        }

        if (waves) {
            p.color = ColorUtils.blendARGB(cur, Color.WHITE, 0.15f)
            val n = 46
            val x0 = 51f * u
            val bw = 47f * u / n
            val cy = 25.5f * u
            for (i in 0 until n) {
                val hh = 7f * u * (0.18f + 0.82f * abs(sin(t * speed[i] + phase[i])))
                rf.set(x0 + i * bw + bw * 0.2f, cy - hh / 2f, x0 + (i + 1) * bw - bw * 0.2f, cy + hh / 2f)
                cv.drawRoundRect(rf, bw * 0.4f, bw * 0.4f, p)
            }
        }
        if (running) postInvalidateDelayed(33)
    }
}
