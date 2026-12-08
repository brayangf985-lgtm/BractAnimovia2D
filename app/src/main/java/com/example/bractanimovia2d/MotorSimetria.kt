package com.example.bractanimovia2d

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.DashPathEffect

internal class MotorSimetria(private val ancho: Int, private val alto: Int) {
    private var modo = 0
    private val ejeX = 50
    private val ejeY = 50

    fun marcar(pincel: String): String =
        if (modo == 0) pincel else "$pincel~sim:$modo:$ejeX:$ejeY:$ancho:$alto"

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(40, 175, 190)
        strokeWidth = 0f
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }

    fun guias(canvas: Canvas) {
        if (modo == 0) return
        val x = ancho * ejeX / 100f
        val y = alto * ejeY / 100f
        if (modo and 1 != 0) canvas.drawLine(x, 0f, x, alto.toFloat(), p)
        if (modo and 2 != 0) canvas.drawLine(0f, y, ancho.toFloat(), y, p)
    }

    private var desplegado = false
    private var pulsado = -1
    private var capturando = false
    private val menuPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = android.graphics.RectF()
    private val icono = android.graphics.Path()
    private val lineaEje = DashPathEffect(floatArrayOf(3f, 3f), 0f)

    private fun triangulo(canvas: Canvas, ax: Float, ay: Float,
                          bx: Float, by: Float, cx: Float, cy: Float) {
        icono.reset()
        icono.moveTo(ax, ay)
        icono.lineTo(bx, by)
        icono.lineTo(cx, cy)
        icono.close()
        canvas.drawPath(icono, menuPaint)
    }

    // Coordenadas de pantalla: no se desplaza con el zoom ni la rotación.
    fun dibujarMenu(canvas: Canvas, densidad: Float, anchoVista: Int) {
        val lado = minOf(48f * densidad, (anchoVista - 12f * densidad) / 5f)
        if (lado <= 0f) return
        val margen = 6f * densidad
        val cantidad = if (desplegado) 5 else 1
        for (i in 0 until cantidad) {
            val x = margen + i * lado
            rect.set(x + 2*densidad, margen + 2*densidad,
                x + lado - 2*densidad, margen + lado - 2*densidad)
            menuPaint.style = Paint.Style.FILL
            menuPaint.color = if ((i == 0 && modo != 0) || (i > 0 && i - 1 == modo))
                Color.rgb(66, 110, 105) else Color.argb(225, 37, 43, 49)
            canvas.drawRoundRect(rect, 7*densidad, 7*densidad, menuPaint)
            val cx = rect.centerX(); val cy = rect.centerY(); val r = lado * 0.23f
            menuPaint.style = Paint.Style.STROKE
            menuPaint.color = Color.rgb(232, 234, 237)
            menuPaint.strokeWidth = 1.7f * densidad
            menuPaint.strokeCap = Paint.Cap.ROUND
            val tipo = if (i == 0) -1 else i - 1
            // Ejes discontinuos y figuras reflejadas; sin texto ni recursos externos.
            val hueco = r * 0.30f
            if (tipo == -1 || tipo == 1 || tipo == 3) {
                menuPaint.pathEffect = lineaEje
                canvas.drawLine(cx, cy-r*1.15f, cx, cy+r*1.15f, menuPaint)
                menuPaint.pathEffect = null
            }
            if (tipo == 2 || tipo == 3) {
                menuPaint.pathEffect = lineaEje
                canvas.drawLine(cx-r*1.15f, cy, cx+r*1.15f, cy, menuPaint)
                menuPaint.pathEffect = null
            }
            when (tipo) {
                -1, 1 -> {
                    triangulo(canvas, cx-hueco, cy-r, cx-r, cy+r, cx-hueco, cy+r)
                    triangulo(canvas, cx+hueco, cy-r, cx+r, cy+r, cx+hueco, cy+r)
                }
                0 -> {
                    canvas.drawCircle(cx, cy, r, menuPaint)
                    canvas.drawLine(cx-r*0.7f, cy+r*0.7f, cx+r*0.7f, cy-r*0.7f, menuPaint)
                }
                2 -> {
                    triangulo(canvas, cx, cy-r, cx-r, cy-hueco, cx+r, cy-hueco)
                    triangulo(canvas, cx, cy+r, cx-r, cy+hueco, cx+r, cy+hueco)
                }
                3 -> {
                    for (sx in -1..1 step 2) for (sy in -1..1 step 2) {
                        val x1 = cx + sx*hueco
                        val y1 = cy + sy*hueco
                        val x2 = cx + sx*r
                        val y2 = cy + sy*r
                        rect.set(minOf(x1,x2), minOf(y1,y2), maxOf(x1,x2), maxOf(y1,y2))
                        canvas.drawRect(rect, menuPaint)
                    }
                }
            }
            if (i == 0) {
                // Pequeño indicador de apertura hacia la derecha.
                val flechaX = x + lado - 5f*densidad
                val d = 2f*densidad
                if (desplegado) {
                    canvas.drawLine(flechaX+d, cy-d, flechaX-d, cy, menuPaint)
                    canvas.drawLine(flechaX-d, cy, flechaX+d, cy+d, menuPaint)
                } else {
                    canvas.drawLine(flechaX-d, cy-d, flechaX+d, cy, menuPaint)
                    canvas.drawLine(flechaX+d, cy, flechaX-d, cy+d, menuPaint)
                }
            }
        }
    }

    fun tocar(e: android.view.MotionEvent, densidad: Float, anchoVista: Int, visible: Boolean, actualizar: () -> Unit): Boolean {
        val margen = 6f * densidad
        val lado = minOf(48f * densidad, (anchoVista - 12f * densidad) / 5f)
        fun indice(): Int {
            if (lado <= 0f || e.x < margen || e.y < margen || e.y >= margen + lado) return -1
            val i = ((e.x - margen) / lado).toInt()
            return if (i in 0 until (if (desplegado) 5 else 1)) i else -1
        }
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                pulsado = if (visible) indice() else -1
                capturando = pulsado >= 0
                if (!capturando && desplegado) { desplegado = false; actualizar() }
                return capturando
            }
            android.view.MotionEvent.ACTION_POINTER_DOWN -> if (capturando) pulsado = -1
            android.view.MotionEvent.ACTION_UP -> if (capturando) {
                if (visible && pulsado >= 0 && indice() == pulsado) {
                    if (pulsado == 0) desplegado = !desplegado
                    else { modo = pulsado - 1; desplegado = false }
                    actualizar()
                }
                capturando = false; pulsado = -1
                return true
            }
            android.view.MotionEvent.ACTION_CANCEL -> if (capturando) {
                capturando = false; pulsado = -1
                return true
            }
        }
        return capturando
    }

    companion object {
        fun base(clave: String): String = clave.substringBefore("~sim:")

        // La simetría queda persistida en la clave de cada trazo, no en el estado del editor.
        fun pintar(canvas: Canvas, clave: String, original: () -> Unit) {
            original()
            val partes = clave.substringAfter("~sim:", "").split(':')
            if (partes.size != 5) return
            val modo = partes[0].toIntOrNull() ?: return
            val x = partes[1].toIntOrNull() ?: return
            val y = partes[2].toIntOrNull() ?: return
            val w = partes[3].toIntOrNull() ?: return
            val h = partes[4].toIntOrNull() ?: return
            if (modo !in 1..3 || x !in 0..100 || y !in 0..100 || w <= 0 || h <= 0) return
            for (mascara in 1..3) {
                if ((mascara and modo) != mascara) continue
                val estado = canvas.save()
                try {
                    canvas.scale(if (mascara and 1 != 0) -1f else 1f,
                        if (mascara and 2 != 0) -1f else 1f,
                        w * x / 100f, h * y / 100f)
                    original()
                } finally { canvas.restoreToCount(estado) }
            }
        }
    }
}



