package com.example.bractanimovia2d

import android.graphics.*
import kotlin.math.*

internal class LupaCuentagotas {
    private val pinturaLupa = Paint(Paint.ANTI_ALIAS_FLAG)
    private val caminoLupa = Path()

    fun dibujar(
        canvas: Canvas, width: Int, height: Int, lupaX: Float, lupaY: Float,
        lupaDocX: Float, lupaDocY: Float, matriz: Matrix, giro: Float,
        area: RectF, pinturaFondo: Paint, dp: (Int) -> Int,
        dibujarCapas: (Canvas) -> Unit, colorEn: (Int, Int) -> Int
    ) {

        val radio = min(
            dp(58).toFloat(),
            min(width, height) / 2f - dp(5)
        )

        if (radio <= 0f) return

        val cx = lupaX.coerceIn(
            radio,
            width - radio
        )

        var cy =
            lupaY - radio - dp(34)

        if (cy - radio < 0f) {

            cy = lupaY + radio + dp(34)
        }

        cy = cy.coerceIn(
            radio,
            height - radio
        )

        val ampliacion = max(
            2f,
            matriz.mapRadius(1f) * 3f
        )

        pinturaLupa.reset()

        pinturaLupa.isAntiAlias = true

        pinturaLupa.color =
            Color.argb(100, 0, 0, 0)

        canvas.drawCircle(
            cx + dp(2),
            cy + dp(3),
            radio + dp(3),
            pinturaLupa
        )

        caminoLupa.reset()

        caminoLupa.addCircle(
            cx,
            cy,
            radio,
            Path.Direction.CW
        )

        val estado = canvas.save()

        canvas.clipPath(caminoLupa)

        canvas.drawColor(
            Color.parseColor("#C7C7C7")
        )

        canvas.translate(cx, cy)

        canvas.scale(
            ampliacion,
            ampliacion
        )

        canvas.rotate(giro)

        canvas.translate(
            -lupaDocX,
            -lupaDocY
        )

        canvas.clipRect(area)

        canvas.drawRect(
            area,
            pinturaFondo
        )

        dibujarCapas(canvas)

        canvas.restoreToCount(estado)

        pinturaLupa.style =
            Paint.Style.STROKE

        pinturaLupa.strokeWidth =
            dp(3).toFloat()

        pinturaLupa.color =
            Color.WHITE

        canvas.drawCircle(
            cx,
            cy,
            radio,
            pinturaLupa
        )

        pinturaLupa.strokeWidth =
            dp(1).toFloat()

        pinturaLupa.color =
            Color.BLACK

        canvas.drawCircle(
            cx,
            cy,
            radio + dp(2),
            pinturaLupa
        )

        // CRUZ DE PRECISION

        for (
        c in intArrayOf(
            Color.WHITE,
            Color.BLACK
        )
        ) {

            pinturaLupa.color = c

            pinturaLupa.strokeWidth =
                if (c == Color.WHITE)
                    dp(3).toFloat()
                else
                    dp(1).toFloat()

            canvas.drawLine(
                cx - dp(8),
                cy,
                cx + dp(8),
                cy,
                pinturaLupa
            )

            canvas.drawLine(
                cx,
                cy - dp(8),
                cx,
                cy + dp(8),
                pinturaLupa
            )
        }

        val seleccionado = colorEn(
            lupaDocX.toInt(),
            lupaDocY.toInt()
        )

        val muestraX =
            cx + radio * 0.70f

        val muestraY =
            cy + radio * 0.70f

        pinturaLupa.style =
            Paint.Style.FILL

        pinturaLupa.color =
            Color.WHITE

        canvas.drawCircle(
            muestraX,
            muestraY,
            dp(13).toFloat(),
            pinturaLupa
        )

        pinturaLupa.color =
            seleccionado

        canvas.drawCircle(
            muestraX,
            muestraY,
            dp(10).toFloat(),
            pinturaLupa
        )
    }

}



