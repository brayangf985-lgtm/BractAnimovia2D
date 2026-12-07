package com.example.bractanimovia2d

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import kotlin.math.abs

/** Control de pantalla: no se incluye en las capas ni en el vídeo. */
internal class ControlPaletaFlotante {
    private val rect = RectF()
    private val ajustes = RectF()
    private var objetivo = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var posicion = 0.46f
    private var capturando = false
    private var arrastrando = false
    private var inicioX = 0f
    private var inicioY = 0f
    private var inicioPos = 0f
    private var modo = 0 // 1 desplazar, 2 grosor, 3 opacidad
    private var inicioTiempo = 0L
    private var inicioGrosor = 0f
    private var inicioOpacidad = 100

    private fun calcular(w: Int, h: Int, d: Float): Float {
        val lado = minOf(44f*d, w.toFloat(), (h-18f*d).coerceAtLeast(0f)/2).coerceAtLeast(0f)
        val margen = 6f*d
        val recorrido = (h - 2*lado - margen*3).coerceAtLeast(0f)
        val x = (w - lado - margen).coerceAtLeast(0f)
        val y = (margen + posicion * recorrido).coerceIn(0f, (h-2*lado-margen).coerceAtLeast(0f))
        rect.set(x, y, x+lado, y+lado)
        ajustes.set(x, y+lado+margen, x+lado, y+2*lado+margen)
        return recorrido
    }

    fun dibujar(canvas: Canvas, w: Int, h: Int, d: Float, color: Int, grosor: Float, opacidad: Int) {
        calcular(w,h,d)
        if (rect.isEmpty) return
        val cx = rect.centerX()
        val cy = rect.centerY()
        val r = rect.width()*0.12f
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(48,56,64)
        canvas.drawRoundRect(rect, 8f*d, 8f*d, paint)
        canvas.drawRoundRect(ajustes, 8f*d, 8f*d, paint)
        paint.color = Color.RED
        canvas.drawCircle(cx-6f*d, cy-8f*d, r, paint)
        paint.color = Color.YELLOW
        canvas.drawCircle(cx+6f*d, cy-8f*d, r, paint)
        paint.color = Color.CYAN
        canvas.drawCircle(cx-6f*d, cy+4f*d, r, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(cx+6f*d, cy+4f*d, r+1f*d, paint)
        paint.color = color
        canvas.drawCircle(cx+6f*d, cy+4f*d, r, paint)
        paint.color = Color.WHITE
        paint.strokeWidth = 1.5f*d
        val ay = ajustes.centerY()
        for (i in -1..1) {
            val yy = ay + i*7f*d
            canvas.drawLine(cx-10f*d, yy, cx+10f*d, yy, paint)
            canvas.drawCircle(cx+i*5f*d, yy, 2.5f*d, paint)
        }
        paint.color = Color.rgb(165,173,181)
        for (i in -1..1) canvas.drawCircle(cx+i*4f*d, rect.bottom-5f*d, 0.9f*d, paint)
        if (modo == 2 || modo == 3) {
            val texto = if (modo == 2) "${grosor.toInt()} px" else "$opacidad%"
            paint.textSize = 12f*d
            paint.textAlign = Paint.Align.CENTER
            val ancho = paint.measureText(texto) + 16f*d
            val x = (ajustes.left - ancho - 6f*d).coerceAtLeast(0f)
            paint.color = Color.rgb(48,56,64)
            canvas.drawRoundRect(x, ajustes.centerY()-13f*d, x+ancho, ajustes.centerY()+13f*d, 6f*d, 6f*d, paint)
            paint.color = Color.WHITE
            canvas.drawText(texto, x+ancho/2, ajustes.centerY()+4f*d, paint)
        }

    }

    fun tocar(e: MotionEvent, w: Int, h: Int, d: Float, visible: Boolean,
              actualizar: () -> Unit, abrir: () -> Unit, abrirAjustes: () -> Unit,
              grosor: Float, opacidad: Int, cambiarGrosor: (Float) -> Unit, cambiarOpacidad: (Int) -> Unit): Boolean {
        val recorrido = calcular(w,h,d)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                objetivo = if (rect.contains(e.x,e.y)) 1 else if (ajustes.contains(e.x,e.y)) 2 else 0
                capturando = visible && objetivo != 0
                arrastrando = false
                inicioX = e.x
                inicioY = e.y
                inicioPos = posicion
                inicioTiempo = e.eventTime
                inicioGrosor = grosor
                inicioOpacidad = opacidad
                modo = 0
                return capturando
            }
            MotionEvent.ACTION_MOVE -> if (capturando) {
                val dx = e.x-inicioX
                val dy = e.y-inicioY
                if (!arrastrando && (abs(dy)>6f*d || abs(dx)>6f*d)) {
                    arrastrando = true
                    modo = if (objetivo == 2 && e.eventTime-inicioTiempo >= 350L) {
                        if (abs(dy) >= abs(dx)) 2 else 3
                    } else 1
                }
                if (visible && arrastrando) {
                    when (modo) {
                        1 -> if (recorrido>0f) posicion = (inicioPos+dy/recorrido).coerceIn(0f,1f)
                        2 -> cambiarGrosor((inicioGrosor-dy/(2f*d)).coerceIn(1f,80f))
                        3 -> cambiarOpacidad((inicioOpacidad+dx/d).toInt().coerceIn(1,100))
                    }
                    actualizar()
                }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (capturando) { arrastrando = true; modo = 0; actualizar() }
            MotionEvent.ACTION_UP -> if (capturando) {
                val abrirAhora = visible && !arrastrando && (if (objetivo == 1) rect else ajustes).contains(e.x,e.y)
                capturando = false
                arrastrando = false
                modo = 0
                actualizar()
                if (abrirAhora) { if (objetivo == 1) abrir() else abrirAjustes() }
                return true
            }
            MotionEvent.ACTION_CANCEL -> if (capturando) {
                capturando = false
                arrastrando = false
                modo = 0
                actualizar()
                return true
            }
        }
        return capturando
    }
}



