package com.example.bractanimovia2d

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.widget.ScrollView
import kotlin.math.roundToInt

/** Barra arrastrable sobre el margen derecho de la lista, sin cambiar su altura. */
internal class DesplazamientoCapas(contexto: Context, color: Int) : ScrollView(contexto) {
    var alContacto: ((Boolean) -> Unit)? = null
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val escala = resources.displayMetrics.density
    private var arrastrandoBarra = false
    private var desfaseBarra = 0f
    private var punteroBarra = MotionEvent.INVALID_POINTER_ID
    private val anchoVisible = 3f * escala
    private val anchoTactil = 14f * escala
    private val altoMinimo = 24f * escala

    init {
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
        setPadding(0, 0, anchoTactil.roundToInt(), 0)
    }

    private fun recorrido() = ((getChildAt(0)?.height ?: 0) - height).coerceAtLeast(0)
    private fun altoBarra(recorrido: Int) = (height.toFloat() * height / (height + recorrido))
        .coerceAtLeast(altoMinimo).coerceAtMost(height.toFloat())

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val recorrido = recorrido()
        if (recorrido == 0) return
        val alto = altoBarra(recorrido)
        val arriba = scrollY + (height - alto) * scrollY / recorrido
        val derecha = width - 2f * escala
        pintura.alpha = if (arrastrandoBarra) 220 else 135
        canvas.drawRoundRect(derecha - anchoVisible, arriba, derecha, arriba + alto, anchoVisible, anchoVisible, pintura)
    }

    override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> alContacto?.invoke(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> alContacto?.invoke(false)
        }
        if (evento.actionMasked == MotionEvent.ACTION_DOWN && evento.x >= width - anchoTactil && recorrido() > 0) {
            val recorrido = recorrido()
            val alto = altoBarra(recorrido)
            val arriba = (height - alto) * scrollY / recorrido
            desfaseBarra = if (evento.y in arriba..(arriba + alto)) evento.y - arriba else alto / 2
            arrastrandoBarra = true
            punteroBarra = evento.getPointerId(0)
            // Interrumpir la inercia existente al empezar a usar la barra.
            fling(0)
            parent?.requestDisallowInterceptTouchEvent(true)
            moverBarra(evento.y)
            invalidate()
            return true
        }
        if (!arrastrandoBarra) {
            val manejado = super.dispatchTouchEvent(evento)
            if (!manejado && evento.actionMasked == MotionEvent.ACTION_DOWN) alContacto?.invoke(false)
            return manejado
        }
        when (evento.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val indice = evento.findPointerIndex(punteroBarra)
                if (indice >= 0) moverBarra(evento.getY(indice))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> soltarBarra()
            MotionEvent.ACTION_POINTER_UP -> if (evento.getPointerId(evento.actionIndex) == punteroBarra) soltarBarra()
        }
        return true
    }

    private fun moverBarra(y: Float) {
        val recorrido = recorrido()
        val espacio = height - altoBarra(recorrido)
        if (espacio <= 0f) return
        scrollTo(0, (((y - desfaseBarra) / espacio).coerceIn(0f, 1f) * recorrido).roundToInt())
    }

    private fun soltarBarra() {
        arrastrandoBarra = false
        punteroBarra = MotionEvent.INVALID_POINTER_ID
        parent?.requestDisallowInterceptTouchEvent(false)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        if (arrastrandoBarra) soltarBarra()
        alContacto?.invoke(false)
        super.onDetachedFromWindow()
    }
}
