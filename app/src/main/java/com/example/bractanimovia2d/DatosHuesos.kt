package com.example.bractanimovia2d

import org.json.JSONArray
import org.json.JSONObject
import java.util.TreeMap
import kotlin.math.*

internal enum class TipoHueso { CUERPO, OJO, PARPADO, BOCA }
internal data class EstadoHueso(val giro: Float = 0f, val x: Float = 0f,
                                val y: Float = 0f, val apertura: Float = 1f) {
    fun mezclar(b: EstadoHueso, t: Float): EstadoHueso {
        val delta = ((b.giro-giro+540f)%360f+360f)%360f-180f
        return EstadoHueso(giro+delta*t, x+(b.x-x)*t, y+(b.y-y)*t, apertura+(b.apertura-apertura)*t)
    }
    fun json() = JSONObject().put("g",giro.toDouble()).put("x",x.toDouble())
        .put("y",y.toDouble()).put("a",apertura.toDouble())
    companion object {
        fun leer(o: JSONObject) = EstadoHueso(o.optDouble("g",0.0).toFloat(),
            o.optDouble("x",0.0).toFloat(),o.optDouble("y",0.0).toFloat(),
            o.optDouble("a",1.0).toFloat().coerceIn(0.05f,1f))
    }
}
internal data class HuesoBract(val id: String, val tipo: TipoHueso,
                               val x: Float, val y: Float, val finX: Float, val finY: Float,
                               var padre: String? = null, var capa: String? = null,
                               val claves: TreeMap<Int,EstadoHueso> = TreeMap()) {
    fun estado(n: Int): EstadoHueso {
        val a = claves.floorEntry(n) ?: return EstadoHueso()
        val b = claves.higherEntry(n) ?: return a.value
        return a.value.mezclar(b.value,(n-a.key).toFloat()/(b.key-a.key))
    }
}
/** Matriz afín pequeña: sin raster ni bitmaps. */
internal data class AfinHueso(val a: Float=1f,val b: Float=0f,val c: Float=0f,
                              val d: Float=1f,val tx: Float=0f,val ty: Float=0f) {
    fun x(x: Float,y: Float) = a*x+c*y+tx
    fun y(x: Float,y: Float) = b*x+d*y+ty
    fun unir(o: AfinHueso) = AfinHueso(a*o.a+c*o.b,b*o.a+d*o.b,
        a*o.c+c*o.d,b*o.c+d*o.d,x(o.tx,o.ty),y(o.tx,o.ty))
    companion object {
        fun local(h: HuesoBract,e: EstadoHueso): AfinHueso {
            val rad = e.giro * PI / 180.0
            val co=cos(rad).toFloat(); val si=sin(rad).toFloat()
            val sy=if(h.tipo==TipoHueso.PARPADO || h.tipo==TipoHueso.BOCA) e.apertura else 1f
            return AfinHueso(co,si,-si*sy,co*sy,
                h.x-co*h.x+si*sy*h.y+e.x,h.y-si*h.x-co*sy*h.y+e.y)
        }
    }
}



