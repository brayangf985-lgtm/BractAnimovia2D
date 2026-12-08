package com.example.bractanimovia2d

import android.graphics.Bitmap
import android.graphics.Color
import java.util.BitSet
import java.util.ArrayDeque
import kotlin.math.abs

internal object RellenoCubo {

    fun aplicar(
        bitmap: Bitmap,
        x: Int,
        y: Int,
        nuevoColor: Int
    ): Int {

        val w = bitmap.width
        val h = bitmap.height

        if (
            x !in 0 until w ||
            y !in 0 until h
        ) return 0

        val inicioColor = bitmap.getPixel(x, y)
        if (inicioColor == nuevoColor) return 0

        val pixeles = IntArray(w * h)

        bitmap.getPixels(
            pixeles,
            0, w,
            0, 0,
            w, h
        )

        val inicio = y * w + x

        val objetivo =
            pixeles[inicio]

        if (objetivo == nuevoColor) {

            return 0
        }

        // Caso frecuente: una capa completamente uniforme.
        if (pixeles.all { it == objetivo }) {
            bitmap.eraseColor(nuevoColor)
            return pixeles.size
        }

        val visitados =
            BitSet(pixeles.size)

        val pendientes =
            ArrayDeque<Int>()

        val tolerancia = 12

        val oa = Color.alpha(objetivo)

        val rojo =
            Color.red(objetivo) * oa / 255

        val verde =
            Color.green(objetivo) * oa / 255

        val azul =
            Color.blue(objetivo) * oa / 255

        fun coincide(i: Int): Boolean {

            if (visitados.get(i)) {

                return false
            }

            val c = pixeles[i]

            if (c == objetivo) {

                return true
            }

            val a = Color.alpha(c)

            return abs(a - oa) <= tolerancia &&

                    abs(
                        Color.red(c) * a / 255 -
                                rojo
                    ) <= tolerancia &&

                    abs(
                        Color.green(c) * a / 255 -
                                verde
                    ) <= tolerancia &&

                    abs(
                        Color.blue(c) * a / 255 -
                                azul
                    ) <= tolerancia
        }

        var cantidad = 0
        var minX = w; var maxX = -1
        var minY = h; var maxY = -1
        pendientes.addLast(inicio)

        while (!pendientes.isEmpty()) {

            val i = pendientes.removeLast()

            if (!coincide(i)) continue

            val fila = i / w

            val base = fila * w

            var izquierda = i % w

            var derecha = izquierda

            while (
                izquierda > 0 &&
                coincide(
                    base + izquierda - 1
                )
            ) {

                izquierda--
            }

            while (
                derecha < w - 1 &&
                coincide(
                    base + derecha + 1
                )
            ) {

                derecha++
            }

            cantidad += derecha - izquierda + 1
            minX = minOf(minX, izquierda); maxX = maxOf(maxX, derecha)
            minY = minOf(minY, fila); maxY = maxOf(maxY, fila)
            visitados.set(base + izquierda, base + derecha + 1)
            java.util.Arrays.fill(pixeles, base + izquierda, base + derecha + 1, nuevoColor)

            for (dy in -1..1 step 2) {

                val otraFila = fila + dy

                if (
                    otraFila !in 0 until h
                ) continue

                val otraBase =
                    otraFila * w

                var col = izquierda

                while (col <= derecha) {

                    if (
                        coincide(otraBase + col)
                    ) {

                        pendientes.addLast(
                            otraBase + col
                        )

                        while (
                            col <= derecha &&
                            coincide(otraBase + col)
                        ) {

                            col++
                        }

                    } else {

                        col++
                    }
                }
            }
        }

        if (cantidad > 0) {
            bitmap.setPixels(
                pixeles, minY * w + minX, w,
                minX, minY, maxX - minX + 1, maxY - minY + 1
            )
        }

        return cantidad
    }
}



