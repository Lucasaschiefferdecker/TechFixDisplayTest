package br.com.techfix.displaytest

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout

/** Mapa dos toques registrados: desenho da tela com pontos e trajetos, com zoom (pinça) e arraste. */
class TouchMapActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val s = Store.load(this, intent.getStringExtra("id") ?: "")
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(MapView(this, s), FrameLayout.LayoutParams(-1, -1))
        val info = text(
            "Contatos: ${s.contacts}  |  Eventos: ${s.touches.size}\n" +
                "Ponto vermelho = toque  |  Linha azul = trajeto  |  Amarelo = fim\n" +
                "Pinça: zoom  |  Arrastar: mover  |  Toque duplo: reiniciar", 12f
        ).apply { setBackgroundColor(Color.parseColor("#B3000000")); setPadding(dp(8), dp(8), dp(8), dp(8)) }
        root.addView(info, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        root.addView(button("FECHAR", Color.parseColor("#333333")).apply { setOnClickListener { finish() } },
            FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
    }
}

class MapView(c: Context, s: Summary) : View(c) {
    private val sw: Float
    private val sh: Float
    private val lines: FloatArray
    private val downs: FloatArray
    private val ups: FloatArray

    private var fit = 1f
    private var scale = 1f
    private var ox = 0f
    private var oy = 0f

    private val fill = Paint().apply { color = Color.parseColor("#151515"); style = Paint.Style.FILL }
    private val frame = Paint().apply { color = Color.WHITE; style = Paint.Style.STROKE; isAntiAlias = true }
    private val grid = Paint().apply { color = Color.parseColor("#2A2A2A"); style = Paint.Style.STROKE }
    private val linePaint = Paint().apply { color = Color.parseColor("#3DA5FF"); style = Paint.Style.STROKE; isAntiAlias = true }
    private val downPaint = Paint().apply { color = Color.RED; style = Paint.Style.FILL; isAntiAlias = true }
    private val ring = Paint().apply { color = Color.WHITE; style = Paint.Style.STROKE; isAntiAlias = true }
    private val upPaint = Paint().apply { color = Color.YELLOW; style = Paint.Style.FILL; isAntiAlias = true }

    init {
        val maxX = s.touches.maxOfOrNull { it.x } ?: 0f
        val maxY = s.touches.maxOfOrNull { it.y } ?: 0f
        sw = maxOf(if (s.screenW > 0) s.screenW.toFloat() else 0f, maxX + 1f, 100f)
        sh = maxOf(if (s.screenH > 0) s.screenH.toFloat() else 0f, maxY + 1f, 100f)

        val l = ArrayList<Float>(); val d = ArrayList<Float>(); val u = ArrayList<Float>()
        val last = HashMap<Int, Pair<Float, Float>>()
        for (t in s.touches) {
            when (t.act) {
                "DOWN" -> { last[t.pid] = t.x to t.y; d.add(t.x); d.add(t.y) }
                "MOVE" -> {
                    last[t.pid]?.let { l.add(it.first); l.add(it.second); l.add(t.x); l.add(t.y) }
                    last[t.pid] = t.x to t.y
                }
                "UP" -> {
                    last[t.pid]?.let { if (it.first != t.x || it.second != t.y) { l.add(it.first); l.add(it.second); l.add(t.x); l.add(t.y) } }
                    u.add(t.x); u.add(t.y); last.remove(t.pid)
                }
                "CANCEL" -> last.remove(t.pid)
            }
        }
        lines = l.toFloatArray(); downs = d.toFloatArray(); ups = u.toFloatArray()
    }

    private fun reset() {
        fit = minOf(width / sw, height / sh) * 0.88f
        scale = fit
        ox = (width - sw * scale) / 2f
        oy = (height - sh * scale) / 2f
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { reset() }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(scale, scale)
        canvas.drawRect(0f, 0f, sw, sh, fill)
        grid.strokeWidth = 1f / scale
        for (k in 1..9) {
            canvas.drawLine(sw * k / 10f, 0f, sw * k / 10f, sh, grid)
            canvas.drawLine(0f, sh * k / 10f, sw, sh * k / 10f, grid)
        }
        frame.strokeWidth = 2f / scale
        canvas.drawRect(0f, 0f, sw, sh, frame)
        linePaint.strokeWidth = 2.5f / scale
        canvas.drawLines(lines, linePaint)
        val r = 7f / scale
        ring.strokeWidth = 1.5f / scale
        var i = 0
        while (i < ups.size) { canvas.drawCircle(ups[i], ups[i + 1], r * 0.6f, upPaint); i += 2 }
        i = 0
        while (i < downs.size) {
            canvas.drawCircle(downs[i], downs[i + 1], r, downPaint)
            canvas.drawCircle(downs[i], downs[i + 1], r, ring)
            i += 2
        }
        canvas.restore()
    }

    private val scaleDetector = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val ns = (scale * d.scaleFactor).coerceIn(fit * 0.5f, fit * 40f)
            val f = ns / scale
            ox = d.focusX - (d.focusX - ox) * f
            oy = d.focusY - (d.focusY - oy) * f
            scale = ns
            invalidate()
            return true
        }
    })

    private val gestures = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onDoubleTap(e: MotionEvent): Boolean { reset(); return true }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (!scaleDetector.isInProgress) { ox -= dx; oy -= dy; invalidate() }
            return true
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(e)
        gestures.onTouchEvent(e)
        return true
    }
}
