









package com.example.bractanimovia2d

import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

// Modelos autónomos de animación. No acceden a LineaTiempo ni a sus campos privados.

/** Una clave solo contiene números: nunca duplica un dibujo por cada posición. */
internal data class PoseClaveBract(val x: Float = 0f, val y: Float = 0f,
                                   val escalaX: Float = 1f, val escalaY: Float = 1f, val giro: Float = 0f, val opacidad: Int = 100) {
    fun mezclar(b: PoseClaveBract, t: Float, curva: String): PoseClaveBract {
        val u = t.coerceIn(0f, 1f)
        val f = when (curva) { "suave" -> u*u*(3f-2f*u); "instantaneo" -> if (u >= 1f) 1f else 0f; else -> u }
        fun m(a: Float, z: Float) = a+(z-a)*f
        return PoseClaveBract(m(x,b.x),m(y,b.y),m(escalaX,b.escalaX),m(escalaY,b.escalaY),m(giro,b.giro),
            m(opacidad.toFloat(),b.opacidad.toFloat()).roundToInt().coerceIn(0,100))
    }
    fun json() = JSONObject().put("x",x.toDouble()).put("y",y.toDouble())
        .put("escalaX",escalaX.toDouble()).put("escalaY",escalaY.toDouble())
        .put("giro",giro.toDouble()).put("opacidad",opacidad)
    companion object {
        fun leer(o: JSONObject): PoseClaveBract {
            fun valor(k: String, inicial: Double, min: Float, max: Float): Float =
                o.optDouble(k,inicial).takeIf { it.isFinite() }?.toFloat()?.coerceIn(min,max) ?: inicial.toFloat().coerceIn(min,max)
            val anterior = valor("escala",1.0,.05f,10f).toDouble()
            return PoseClaveBract(valor("x",0.0,-100000f,100000f),valor("y",0.0,-100000f,100000f),
                valor("escalaX",anterior,.05f,10f),valor("escalaY",anterior,.05f,10f),
                valor("giro",0.0,-36000f,36000f),o.optInt("opacidad",100).coerceIn(0,100))
        }
    }
}
// Etapa 5: el borrado es una máscara vectorial local a un objeto y un fotograma.
internal class BorradoObjetoBract(val puntos: FloatArray, val grosor: Float, val sx: Float, val sy: Float) {
    fun camino(): android.graphics.Path {
        val p=android.graphics.Path()
        p.moveTo(puntos[0]*sx,puntos[1]*sy)
        for(i in 2 until puntos.size step 2) p.lineTo(puntos[i]*sx,puntos[i+1]*sy)
        val forma=android.graphics.Path()
        if(puntos.size==2) forma.addCircle(puntos[0]*sx,puntos[1]*sy,grosor/2f,android.graphics.Path.Direction.CW)
        else {
            val pincel=android.graphics.Paint().apply {
                style=android.graphics.Paint.Style.STROKE; strokeWidth=grosor
                strokeCap=android.graphics.Paint.Cap.ROUND; strokeJoin=android.graphics.Paint.Join.ROUND
            }
            pincel.getFillPath(p,forma)
        }
        forma.transform(android.graphics.Matrix().apply { setScale(1f/sx,1f/sy) })
        return forma
    }
    fun json(): JSONObject=JSONObject().put("g",grosor.toDouble()).put("sx",sx.toDouble()).put("sy",sy.toDouble())
        .put("p",JSONArray().apply { puntos.forEach { put(it.toDouble()) } })
    companion object {
        fun leer(o: JSONObject): BorradoObjetoBract? {
            val a=o.optJSONArray("p") ?: return null
            if(a.length() !in 2..1024 || a.length()%2!=0) return null
            val p=FloatArray(a.length()) { a.optDouble(it,Double.NaN).toFloat() }
            val g=o.optDouble("g",Double.NaN).toFloat(); val sx=o.optDouble("sx",Double.NaN).toFloat(); val sy=o.optDouble("sy",Double.NaN).toFloat()
            if(p.any { !it.isFinite() || kotlin.math.abs(it)>1000000f } || g !in .5f..2000f || sx !in .05f..10f || sy !in .05f..10f) return null
            return BorradoObjetoBract(p,g,sx,sy)
        }
    }
}
internal data class CambioObjetoBract(val anterior: PoseClaveBract?=null, val siguiente: PoseClaveBract?=null, val borrado: BorradoObjetoBract?=null)
internal data class GuiaObjetoBract(val n: Int,val ids: Set<String>,val alpha: Int,val color: Int?)
// Etapa 3: recurso independiente. No se introduce ningún Trazo en los fotogramas destino.
internal class TramoObjetoBract(val id: String, val capa: String, val nombre: String,
                                var inicio: Int, var fin: Int, val x: Int, val y: Int, val png: String, val imagen: Bitmap) {
    val claves = java.util.TreeMap<Int,PoseClaveBract>().apply { put(inicio,PoseClaveBract()) }
    val borrados=java.util.TreeMap<Int,MutableList<BorradoObjetoBract>>()
    private val recortes=HashMap<Int,android.graphics.Path>()
    val historial=HashMap<Int,java.util.ArrayDeque<CambioObjetoBract>>()
    val repetidos=HashMap<Int,java.util.ArrayDeque<CambioObjetoBract>>()
    fun rect(): android.graphics.RectF=android.graphics.RectF(x.toFloat(),y.toFloat(),(x+imagen.width).toFloat(),(y+imagen.height).toFloat())
    fun recorte(n: Int): android.graphics.Path? = recortes[n]
    fun prepararRecorte(n: Int, lista: List<BorradoObjetoBract>): Boolean {
        if(lista.isEmpty()) { recortes.remove(n); return true }
        return try {
            val p=android.graphics.Path().apply { addRect(rect(),android.graphics.Path.Direction.CW) }
            for(b in lista) if(!p.op(b.camino(),android.graphics.Path.Op.DIFFERENCE)) return false
            recortes[n]=p; true
        } catch(_:OutOfMemoryError) { false } catch(_:Exception) { false }
    }
    fun registrar(n: Int,c: CambioObjetoBract) {
        val h=historial.getOrPut(n) { java.util.ArrayDeque() }; h.addLast(c)
        while(h.size>24) h.removeFirst()
        repetidos.remove(n)
    }
    fun pose(n: Int): PoseClaveBract? = pose(n.toFloat())
    // El último fotograma tiene una exposición completa; el objeto desaparece
    // exactamente al entrar en fin+1. No se crean claves ni bitmaps adicionales.
    fun pose(t: Float): PoseClaveBract? {
        if (!t.isFinite() || t < inicio || t >= fin + 1f) return null
        val n = t.toInt()
        val a = claves.floorEntry(n) ?: return null
        val b = claves.higherEntry(n) ?: return a.value
        return a.value.mezclar(b.value,(t-a.key)/(b.key-a.key),"lineal")
    }
    fun desplazar(n: Int, borrar: Boolean): Boolean {
        if (borrar && n == inicio) return false
        val nuevas = java.util.TreeMap<Int,PoseClaveBract>()
        for ((k,v) in claves) {
            if (borrar && k == n) continue
            nuevas[if (borrar && k > n) k-1 else if (!borrar && k >= n) k+1 else k] = v
        }
        if (borrar) { if (inicio > n) inicio--; if (fin >= n) fin-- }
        else { if (inicio >= n) inicio++; if (fin >= n) fin++ }
        claves.clear(); claves.putAll(nuevas)
        val b=java.util.TreeMap<Int,MutableList<BorradoObjetoBract>>()
        val r=HashMap<Int,android.graphics.Path>()
        for((k,v) in borrados) if(!borrar || k!=n) {
            val nuevo=if(borrar && k>n) k-1 else if(!borrar && k>=n) k+1 else k
            b[nuevo]=v; recortes[k]?.let { r[nuevo]=it }
        }
        borrados.clear(); borrados.putAll(b); recortes.clear(); recortes.putAll(r)
        historial.clear(); repetidos.clear()
        return fin > inicio
    }
    fun json(): JSONObject = JSONObject().put("id",id).put("capa",capa).put("nombre",nombre)
        .put("inicio",inicio).put("fin",fin).put("x",x).put("y",y).put("png",png)
        .put("claves",JSONArray().apply { for ((n,p) in claves) put(JSONObject().put("n",n).put("pose",p.json())) })
        .put("borrados",JSONArray().apply { for((n,lista) in borrados) put(JSONObject().put("n",n).put("trazos",JSONArray().apply { lista.forEach { put(it.json()) } })) })
}

/** Fuente inmutable compartida entre las posiciones vacías de una misma capa. */
internal data class MovimientoCapaBract(val pose: PoseClaveBract, val fuente: Bitmap?,
                                        val malla: PoseMallaRig? = null)

/** Una capa preparada para Play, sin hornear la pose interpolada en sus píxeles. */
internal data class CapaPlayBract(val id: String, val imagen: Bitmap?, val opacidad: Int,
                                  val matrizBase: android.graphics.Matrix?)

// Movimiento por identidad estable de capa. La fuente es un fotograma existente,
// no una copia del dibujo por cada clave. Las claves se guardan aparte del JSON de trazos.
internal data class PistaMovimiento(var origen: Int, var curva: String = "suave",
                                    val claves: java.util.TreeMap<Int, PoseClaveBract> = java.util.TreeMap(),
                                    val tramos: java.util.TreeMap<Int, String> = java.util.TreeMap()) {
    fun origenEn(n: Int): Int = tramos.floorKey(n) ?: origen
    fun origenes(): Set<Int> = (tramos.keys + origen).toSet()
    fun curvaEn(n: Int): String = tramos.floorEntry(n)?.value ?: curva
    fun pose(n: Int): PoseClaveBract? = pose(n.toFloat())
    // La exposición del dibujo sigue siendo entera; la transformación puede
    // evaluarse en tiempos fraccionarios, sin añadir fotogramas al proyecto.
    fun pose(t: Float): PoseClaveBract? {
        if (t < origen) return null
        val n = kotlin.math.floor(t).toInt()
        val inicio = origenEn(n)
        val a = claves.floorEntry(n)?.takeIf { it.key >= inicio } ?: return null
        val b = claves.higherEntry(a.key)?.takeIf { it.key < (tramos.higherKey(inicio) ?: Int.MAX_VALUE) } ?: return a.value
        return a.value.mezclar(b.value, (t-a.key)/(b.key-a.key), curvaEn(n))
    }
}
internal data class FuenteClave(val id: String, val n: Int)




