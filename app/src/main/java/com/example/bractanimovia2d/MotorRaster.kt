package com.example.bractanimovia2d

import android.graphics.*
import kotlin.math.*

internal class MotorRaster {
    private val pinceles = MotorPinceles()
    private val pintura = Paint()
    private val figura = Path()

    // MOTOR DE PINCELES Y FIGURAS

    fun pintar(canvas: Canvas, t: Trazo) {
        if ((t.tipo == "pincel" || t.borrar) && t.pincel.contains("~sim:")) {
            MotorSimetria.pintar(canvas, t.pincel) { pintarOriginal(canvas, t) }
        } else pintarOriginal(canvas, t)
    }

    private fun pintarOriginal(
        canvas: Canvas,
        t: Trazo
    ) {
        if (t.puntos.isEmpty()) return

        if (t.tipo == "relleno_cubo") return

        if (
            !t.borrar &&
            t.tipo == "pincel" &&
            pinceles.pintar(canvas, t)
        ) return

        pintura.reset()

        pintura.isAntiAlias = true
        pintura.color = t.color

        pintura.strokeWidth =
            t.grosor.coerceAtLeast(0.5f)

        pintura.strokeCap =
            Paint.Cap.ROUND

        pintura.strokeJoin =
            Paint.Join.ROUND

        pintura.style =
            Paint.Style.STROKE

        pintura.alpha = (
                t.opacidad.coerceIn(0, 100) *
                        255f / 100f
                ).roundToInt()

        if (t.borrar) {

            pintura.alpha = 255

            pintura.xfermode =
                PorterDuffXfermode(
                    PorterDuff.Mode.CLEAR
                )
        }

        if (
            t.borrar ||
            t.tipo == "pincel"
        ) {

            if (t.puntos.size == 1) {

                pintura.style =
                    Paint.Style.FILL

                val p = t.puntos.first()

                canvas.drawCircle(
                    p.x,
                    p.y,
                    t.grosor / 2f,
                    pintura
                )

            } else {

                canvas.drawPath(
                    t.camino,
                    pintura
                )
            }

            return
        }

        if (t.puntos.size < 2) return

        val a = t.puntos[0]
        val b = t.puntos[1]

        var x = b.x
        var y = b.y

        if (
            t.tipo == "circulo" ||
            t.tipo == "cuadrado"
        ) {

            val lado = max(
                abs(b.x - a.x),
                abs(b.y - a.y)
            )

            x = a.x +
                    if (b.x >= a.x)
                        lado
                    else
                        -lado

            y = a.y +
                    if (b.y >= a.y)
                        lado
                    else
                        -lado
        }

        val l = min(a.x, x)
        val r = max(a.x, x)

        val top = min(a.y, y)
        val bot = max(a.y, y)

        pintura.style = if (
            t.relleno &&
            t.tipo != "linea"
        ) {

            Paint.Style.FILL

        } else {

            Paint.Style.STROKE
        }

        when (t.tipo) {

            "linea" -> {

                canvas.drawLine(
                    a.x, a.y,
                    b.x, b.y,
                    pintura
                )
            }

            "circulo", "elipse" -> {

                canvas.drawOval(
                    l, top, r, bot,
                    pintura
                )
            }

            "cuadrado", "rectangulo" -> {

                canvas.drawRect(
                    l, top, r, bot,
                    pintura
                )
            }

            "triangulo" -> {

                figura.reset()

                figura.moveTo(
                    (l + r) / 2f,
                    top
                )

                figura.lineTo(r, bot)

                figura.lineTo(l, bot)

                figura.close()

                canvas.drawPath(
                    figura,
                    pintura
                )
            }

            "pentagono", "estrella" -> {

                figura.reset()

                val n = if (
                    t.tipo == "estrella"
                ) 10 else 5

                for (i in 0 until n) {

                    val ang =
                        -PI / 2 + 2 * PI * i / n

                    val f = if (
                        t.tipo == "estrella" &&
                        i % 2 == 1
                    ) 0.43 else 1.0

                    val px = (
                            (l + r) / 2f +
                                    (r - l) / 2f *
                                    cos(ang) * f
                            ).toFloat()

                    val py = (
                            (top + bot) / 2f +
                                    (bot - top) / 2f *
                                    sin(ang) * f
                            ).toFloat()

                    if (i == 0) {

                        figura.moveTo(px, py)

                    } else {

                        figura.lineTo(px, py)
                    }
                }

                figura.close()

                canvas.drawPath(
                    figura,
                    pintura
                )
            }
        }
    }

}



