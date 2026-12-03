package br.com.luismedia.legendas.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import br.com.luismedia.legendas.core.Caption
import br.com.luismedia.legendas.core.CaptionStyle
import br.com.luismedia.legendas.render.CaptionRenderer
import kotlin.math.abs

/** Previa ao vivo: desenha a legenda do instante atual do player por cima do video. */
@SuppressLint("ViewConstructor")
class CaptionOverlayView(context: Context, private val renderer: CaptionRenderer) : View(context) {
    var captions: List<Caption> = emptyList()
    var style: CaptionStyle = CaptionStyle()
    var keywords: Set<String> = emptySet()
    var emojiPlan: Map<Int, String> = emptyMap()
    var time: () -> Double = { 0.0 }
    var onTap: () -> Unit = {}
    var onMove: (Float, Float, Boolean) -> Unit = { _, _, _ -> }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        renderer.draw(canvas, width, height, time(), captions, style, keywords, emojiPlan)
        postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && (abs(e.x - downX) > slop || abs(e.y - downY) > slop)) dragging = true
                if (dragging) onMove(pct(e.x, width), pct(e.y, height), false)
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) onMove(pct(e.x, width), pct(e.y, height), true) else onTap()
                dragging = false
            }
        }
        return true
    }

    private fun pct(v: Float, size: Int) = (v / size.coerceAtLeast(1) * 100f).coerceIn(2f, 98f)
}
