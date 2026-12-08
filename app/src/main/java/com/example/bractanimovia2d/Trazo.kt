package com.example.bractanimovia2d



import android.graphics.Path
import android.graphics.PointF
import org.json.JSONArray
import org.json.JSONObject

internal class      Trazo(
    val color: Int,
    val grosor: Float,
    val opacidad: Int,
    val borrar: Boolean,
    val tipo: String = "pincel",
    val pincel: String = "tinta",
    val relleno: Boolean = false
) {

    val puntos = ArrayList<PointF>()

    val camino = Path()

    fun agregar(x: Float, y: Float) {

        if (puntos.isNotEmpty()) {

            val ultimo = puntos.last()

            if (ultimo.x == x && ultimo.y == y) {
                return
            }

            camino.lineTo(x, y)

        } else {

            camino.moveTo(x, y)
        }

        puntos.add(PointF(x, y))
    }

    fun extremo(x: Float, y: Float) {

        if (puntos.size == 1) {

            puntos.add(PointF(x, y))

        } else if (puntos.size > 1) {

            puntos[1].set(x, y)
        }
    }

    fun serializar(): JSONObject {

        val coordenadas = JSONArray()

        for (punto in puntos) {

            coordenadas.put(punto.x.toDouble())
            coordenadas.put(punto.y.toDouble())
        }

        return JSONObject().apply {

            put("color", color)
            put("grosor", grosor.toDouble())
            put("opacidad", opacidad)
            put("borrar", borrar)
            put("puntos", coordenadas)
            put("tipo", tipo)
            put("pincel", pincel)
            put("relleno", relleno)
        }
    }
}
