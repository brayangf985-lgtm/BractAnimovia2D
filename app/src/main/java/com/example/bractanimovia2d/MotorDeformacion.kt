package com.example.bractanimovia2d

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** Hueso que influye en una capa: segmento, padre y matriz inversa capturados al vincular. */
internal data class InfluenciaRig(val id: String, val x: Float, val y: Float, val fx: Float, val fy: Float,
                                  val inversa: AfinHueso, val padre: String? = null)

/** Vínculo de una capa con el esqueleto. [fotograma] es la pose en la que se capturó el dibujo. */
internal data class EnlaceRig(val huesos: List<InfluenciaRig>, val fotograma: Int)

/** Pose de malla para un fotograma: una matriz por influencia, en el mismo orden. */
internal data class PoseMallaRig(val enlace: EnlaceRig, val matrices: List<AfinHueso>) {
    val identidad: Boolean = matrices.all { m ->
        abs(m.a-1f)<0.00001f && abs(m.d-1f)<0.00001f && abs(m.b)<0.00001f && abs(m.c)<0.00001f &&
            abs(m.tx)<0.001f && abs(m.ty)<0.001f
    }
}

/**
 * Deforma capas completas con el esqueleto mediante una malla.
 * Independiente del raster y de las claves: solo guarda los vínculos.
 * Una capa puede recibir huesos nuevos sin rehacer su vínculo.
 */
internal class MotorDeformacion {
    private val enlaces = LinkedHashMap<String, EnlaceRig>()

    fun contiene(capa: String) = capa in enlaces
    fun afecta(id: String) = enlaces.values.any { e -> e.huesos.any { it.id == id } }
    fun capas(): Set<String> = enlaces.keys.toSet()
    fun vacio() = enlaces.isEmpty()
    fun ids(capa: String): List<String> = enlaces[capa]?.huesos?.map { it.id } ?: emptyList()
    fun idsInfluyentes(): Set<String> = enlaces.values.flatMapTo(HashSet()) { e -> e.huesos.map { it.id } }
    fun limpiar() = enlaces.clear()
    fun quitar(capa: String) { enlaces.remove(capa) }

    private fun influencia(motor: MotorHuesos, id: String, n: Int): InfluenciaRig? {
        val h = motor.huesos[id] ?: return null
        if (h.tipo != TipoHueso.CUERPO) return null
        val m = motor.matriz(id, n)
        val inv = invertir(m) ?: return null
        return InfluenciaRig(id, m.x(h.x,h.y), m.y(h.x,h.y), m.x(h.finX,h.finY), m.y(h.finX,h.finY), inv, h.padre)
    }

    /** Vincula la capa con todos los huesos corporales en la pose del fotograma [n]. */
    fun vincular(motor: MotorHuesos, capa: String, n: Int): Boolean {
        val lista = motor.huesos.keys.mapNotNull { influencia(motor, it, n) }
        if (lista.isEmpty()) return false
        enlaces[capa] = EnlaceRig(lista, n)
        return true
    }

    /** Huesos corporales del esqueleto que aún no influyen en la capa. */
    fun nuevosDisponibles(motor: MotorHuesos, capa: String): List<String> {
        val e = enlaces[capa] ?: return emptyList()
        val actuales = e.huesos.map { it.id }.toSet()
        return motor.huesos.values.filter { it.tipo == TipoHueso.CUERPO && it.id !in actuales }.map { it.id }
    }

    /**
     * Suma huesos nuevos al vínculo existente, conservando las influencias y la animación.
     * Se capturan en la misma pose en que se vinculó el dibujo.
     */
    fun agregarNuevos(motor: MotorHuesos, capa: String): Int {
        val e = enlaces[capa] ?: return 0
        val nuevos = nuevosDisponibles(motor, capa).mapNotNull { influencia(motor, it, e.fotograma) }
        if (nuevos.isEmpty()) return 0
        enlaces[capa] = e.copy(huesos = e.huesos + nuevos)
        return nuevos.size
    }

    /** Quita huesos eliminados. Devuelve las capas que se quedaron sin ninguna influencia. */
    fun quitarHuesos(ids: Set<String>): Set<String> {
        val vacias = HashSet<String>()
        for ((capa, e) in enlaces.entries.toList()) {
            val restantes = e.huesos.filter { it.id !in ids }
            if (restantes.size == e.huesos.size) continue
            if (restantes.isEmpty()) { enlaces.remove(capa); vacias.add(capa) }
            else enlaces[capa] = e.copy(huesos = restantes)
        }
        return vacias
    }

    /** Insertar o eliminar fotogramas mueve la pose de vínculo. */
    fun desplazar(n: Int, eliminar: Boolean) {
        for ((capa, e) in enlaces.entries.toList()) {
            val f = e.fotograma
            val nuevo = if (f >= n) (f + if (eliminar) -1 else 1).coerceAtLeast(0) else f
            if (nuevo != f) enlaces[capa] = e.copy(fotograma = nuevo)
        }
    }

    fun pose(capa: String, motor: MotorHuesos, n: Int): PoseMallaRig? {
        val e = enlaces[capa] ?: return null
        return PoseMallaRig(e, e.huesos.map { motor.matriz(it.id, n).unir(it.inversa) })
    }

    fun json(): JSONArray = JSONArray().apply {
        for ((capa, e) in enlaces) put(JSONObject().put("c", capa).put("n", e.fotograma).put("h", JSONArray().apply {
            for (h in e.huesos) put(JSONObject().put("id", h.id).put("p", h.padre ?: "").put("v", JSONArray().apply {
                for (v in floatArrayOf(h.x,h.y,h.fx,h.fy,h.inversa.a,h.inversa.b,h.inversa.c,h.inversa.d,h.inversa.tx,h.inversa.ty))
                    put(v.toDouble())
            }))
        }))
    }

    fun cargar(a: JSONArray?, motor: MotorHuesos) {
        enlaces.clear()
        if (a == null) return
        for (i in 0 until minOf(a.length(), 256)) {
            val o = a.optJSONObject(i) ?: continue
            val capa = o.optString("c")
            val hs = o.optJSONArray("h") ?: continue
            val lista = ArrayList<InfluenciaRig>()
            for (j in 0 until minOf(hs.length(), 64)) {
                val h = hs.optJSONObject(j) ?: continue
                val id = h.optString("id")
                val v = h.optJSONArray("v") ?: continue
                if (motor.huesos[id]?.tipo != TipoHueso.CUERPO || v.length() != 10) continue
                val f = FloatArray(10) { v.optDouble(it).toFloat() }
                if (f.any { !it.isFinite() }) continue
                // Proyectos anteriores no guardaban el padre: se toma del esqueleto.
                val padre = h.optString("p").takeIf { it.isNotBlank() } ?: motor.huesos[id]?.padre
                lista.add(InfluenciaRig(id, f[0], f[1], f[2], f[3], AfinHueso(f[4], f[5], f[6], f[7], f[8], f[9]), padre))
            }
            // Si un hueso ya no existe, la capa conserva el resto de influencias.
            if (capa.isNotBlank() && lista.isNotEmpty()) enlaces[capa] = EnlaceRig(lista, o.optInt("n", 0).coerceAtLeast(0))
        }
    }

    companion object {
        private const val RESOLUCION = 40
        private const val MAX_INFLUENCIAS = 4

        fun invertir(m: AfinHueso): AfinHueso? {
            val det = m.a*m.d - m.b*m.c
            if (!det.isFinite() || abs(det) < 0.00001f) return null
            return AfinHueso(m.d/det, -m.b/det, -m.c/det, m.a/det,
                (m.c*m.ty - m.d*m.tx)/det, (m.b*m.tx - m.a*m.ty)/det)
        }

        private fun distancia(x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
            val dx = bx-ax; val dy = by-ay
            val t = (((x-ax)*dx + (y-ay)*dy) / (dx*dx + dy*dy).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val a = x-ax-t*dx; val b = y-ay-t*dy
            return kotlin.math.sqrt(a*a + b*b)
        }

        /** Índice del padre de cada influencia dentro del vínculo (-1 si no está). */
        private fun padres(e: EnlaceRig): IntArray {
            val indice = HashMap<String, Int>()
            for ((j, h) in e.huesos.withIndex()) indice[h.id] = j
            return IntArray(e.huesos.size) { j -> e.huesos[j].padre?.let { indice[it] } ?: -1 }
        }

        /** Dos huesos se mezclan solo si están unidos: padre, hijo o hermanos de la misma articulación. */
        private fun conectados(i: Int, j: Int, padre: IntArray): Boolean =
            padre[i] == j || padre[j] == i || (padre[i] >= 0 && padre[i] == padre[j])

        /**
         * Cada punto sigue a su hueso más cercano. Cerca de una articulación se mezcla
         * suavemente con los huesos conectados; nunca con huesos separados (brazo y torso).
         */
        private fun pesos(x: Float, y: Float, segmentos: FloatArray, padre: IntArray, indices: IntArray, valores: FloatArray): Int {
            val cuenta = segmentos.size / 4
            if (cuenta == 0) return 0
            var cercano = -1; var menor = Float.POSITIVE_INFINITY
            for (j in 0 until cuenta) {
                val k = j*4
                val d = distancia(x, y, segmentos[k], segmentos[k+1], segmentos[k+2], segmentos[k+3])
                if (d < menor) { menor = d; cercano = j }
            }
            val k0 = cercano*4
            val largo = kotlin.math.hypot(segmentos[k0+2]-segmentos[k0], segmentos[k0+3]-segmentos[k0+1])
            val ancho = maxOf(6f, largo*0.35f)
            indices[0] = cercano; valores[0] = 1f
            var usados = 1
            for (j in 0 until cuenta) {
                if (j == cercano || !conectados(cercano, j, padre)) continue
                val k = j*4
                val d = distancia(x, y, segmentos[k], segmentos[k+1], segmentos[k+2], segmentos[k+3])
                val t = (1f - (d-menor)/ancho).coerceIn(0f, 1f)
                val w = t*t
                if (w <= 0.001f) continue
                // Conservar solo las influencias más fuertes.
                var pos = usados
                while (pos > 1 && valores[pos-1] < w) pos--
                if (pos >= MAX_INFLUENCIAS) continue
                val fin = minOf(usados, MAX_INFLUENCIAS-1)
                for (q in fin downTo pos+1) { valores[q] = valores[q-1]; indices[q] = indices[q-1] }
                valores[pos] = w; indices[pos] = j
                if (usados < MAX_INFLUENCIAS) usados++
            }
            var suma = 0f
            for (q in 0 until usados) suma += valores[q]
            for (q in 0 until usados) valores[q] /= suma
            return usados
        }

        private fun segmentosVinculo(e: EnlaceRig): FloatArray {
            val s = FloatArray(e.huesos.size*4)
            for ((j, h) in e.huesos.withIndex()) { s[j*4]=h.x; s[j*4+1]=h.y; s[j*4+2]=h.fx; s[j*4+3]=h.fy }
            return s
        }

        /** Pesos de la malla en caché: dependen solo del vínculo y de la cuadrícula, no de la pose. */
        private class MallaPesos(val base: FloatArray, val indices: IntArray, val valores: FloatArray, val cuenta: ByteArray)
        private data class ClaveMalla(val enlace: EnlaceRig, val area: List<Float>, val base: List<Float>, val resolucion: Int)
        private val cacheMallas = object : LinkedHashMap<ClaveMalla, MallaPesos>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ClaveMalla, MallaPesos>?) = size > 6
        }

        private fun malla(e: EnlaceRig, area: RectF, base: Matrix?, resolucion: Int): MallaPesos {
            val valoresBase = FloatArray(9).also { (base ?: Matrix()).getValues(it) }
            val clave = ClaveMalla(e, listOf(area.left, area.top, area.right, area.bottom), valoresBase.toList(), resolucion)
            synchronized(cacheMallas) { cacheMallas[clave]?.let { return it } }
            val nx = resolucion; val ny = resolucion
            val puntos = FloatArray((nx+1)*(ny+1)*2)
            var k = 0
            for (j in 0..ny) for (i in 0..nx) {
                puntos[k++] = area.left + area.width()*i/nx
                puntos[k++] = area.top + area.height()*j/ny
            }
            base?.mapPoints(puntos)
            val total = puntos.size/2
            val indices = IntArray(total*MAX_INFLUENCIAS)
            val valores = FloatArray(total*MAX_INFLUENCIAS)
            val cuenta = ByteArray(total)
            val seg = segmentosVinculo(e)
            val padre = padres(e)
            val ti = IntArray(MAX_INFLUENCIAS); val tv = FloatArray(MAX_INFLUENCIAS)
            for (v in 0 until total) {
                val c = pesos(puntos[v*2], puntos[v*2+1], seg, padre, ti, tv)
                cuenta[v] = c.toByte()
                for (q in 0 until c) { indices[v*MAX_INFLUENCIAS+q] = ti[q]; valores[v*MAX_INFLUENCIAS+q] = tv[q] }
            }
            val resultado = MallaPesos(puntos, indices, valores, cuenta)
            synchronized(cacheMallas) { cacheMallas[clave] = resultado }
            return resultado
        }

        private fun vertices(area: RectF, pose: PoseMallaRig, base: Matrix?, resolucion: Int = RESOLUCION): FloatArray {
            val m = malla(pose.enlace, area, base, resolucion)
            val v = m.base.copyOf()
            for (i in 0 until v.size/2) {
                val c = m.cuenta[i].toInt()
                if (c == 0) continue
                val x = m.base[i*2]; val y = m.base[i*2+1]
                var sx = 0f; var sy = 0f
                for (q in 0 until c) {
                    val w = m.valores[i*MAX_INFLUENCIAS+q]
                    val t = pose.matrices[m.indices[i*MAX_INFLUENCIAS+q]]
                    sx += t.x(x,y)*w; sy += t.y(x,y)*w
                }
                v[i*2] = sx; v[i*2+1] = sy
            }
            return v
        }

        /** Dibuja el bitmap deformado. [base] lleva la cuadrícula del bitmap al documento. */
        fun dibujar(c: Canvas, b: Bitmap, area: RectF, p: Paint, pose: PoseMallaRig, base: Matrix? = null) {
            if (pose.identidad) {
                val estado = c.save()
                base?.let { c.concat(it) }
                c.drawBitmap(b, null, area, p)
                c.restoreToCount(estado)
                return
            }
            c.drawBitmapMesh(b, RESOLUCION, RESOLUCION, vertices(area, pose, base), 0, null, 0, p)
        }

        private const val RESOLUCION_GUIA = 16
        // Diferidas: solo se crean al dibujar la guía (no al cargar el motor ni en pruebas JVM).
        private val pinturaGuia by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }
        private val pinturaBorde by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }

        /** Zona del dibujo que cubre la malla: los huesos vinculados con un margen. */
        fun zonaGuia(e: EnlaceRig): RectF {
            val r = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for (h in e.huesos) {
                r.left = minOf(r.left, h.x, h.fx); r.top = minOf(r.top, h.y, h.fy)
                r.right = maxOf(r.right, h.x, h.fx); r.bottom = maxOf(r.bottom, h.y, h.fy)
            }
            val margen = maxOf(r.width(), r.height())*0.18f + 12f
            r.inset(-margen, -margen)
            return r
        }

        /** Guía de edición: la cuadrícula deformada sobre la capa. Nunca entra en el dibujo ni en el MP4. */
        fun dibujarGuia(c: Canvas, pose: PoseMallaRig, vista: Matrix, densidad: Float) {
            val n = RESOLUCION_GUIA
            val area = zonaGuia(pose.enlace)
            val v = vertices(area, pose, null, n)
            vista.mapPoints(v)
            val lineas = FloatArray(2*n*(n+1)*4)
            var k = 0
            for (j in 0..n) for (i in 0..n) {
                val a = (j*(n+1)+i)*2
                if (i < n) { val b = a+2; lineas[k++]=v[a]; lineas[k++]=v[a+1]; lineas[k++]=v[b]; lineas[k++]=v[b+1] }
                if (j < n) { val b = a+(n+1)*2; lineas[k++]=v[a]; lineas[k++]=v[a+1]; lineas[k++]=v[b]; lineas[k++]=v[b+1] }
            }
            pinturaGuia.color = 0x8055DCCB.toInt(); pinturaGuia.strokeWidth = densidad
            c.drawLines(lineas, 0, k, pinturaGuia)
            // Contorno más visible para distinguir la zona vinculada.
            pinturaBorde.color = 0xD055DCCB.toInt(); pinturaBorde.strokeWidth = 1.6f*densidad
            val borde = FloatArray(n*4*4); var q = 0
            fun segmento(a: Int, b: Int) { borde[q++]=v[a*2]; borde[q++]=v[a*2+1]; borde[q++]=v[b*2]; borde[q++]=v[b*2+1] }
            for (i in 0 until n) {
                segmento(i, i+1)
                segmento(n*(n+1)+i, n*(n+1)+i+1)
                segmento(i*(n+1), (i+1)*(n+1))
                segmento(i*(n+1)+n, (i+1)*(n+1)+n)
            }
            c.drawLines(borde, 0, q, pinturaBorde)
        }

        /** Lleva un punto del dibujo vinculado a su posición en la pose. */
        fun deformar(pose: PoseMallaRig, x: Float, y: Float, salida: FloatArray) {
            salida[0] = x; salida[1] = y
            if (pose.identidad) return
            val ti = IntArray(MAX_INFLUENCIAS); val tv = FloatArray(MAX_INFLUENCIAS)
            val c = pesos(x, y, segmentosVinculo(pose.enlace), padres(pose.enlace), ti, tv)
            if (c == 0) return
            var sx = 0f; var sy = 0f
            for (q in 0 until c) { val t = pose.matrices[ti[q]]; sx += t.x(x,y)*tv[q]; sy += t.y(x,y)*tv[q] }
            salida[0] = sx; salida[1] = sy
        }

        /**
         * Inversa aproximada: lleva un punto de la pantalla (pose) al dibujo vinculado.
         * Así lo que se dibuja sobre una pose queda pegado al hueso correcto.
         */
        fun invertirPunto(pose: PoseMallaRig, x: Float, y: Float, salida: FloatArray) {
            salida[0] = x; salida[1] = y
            if (pose.identidad) return
            val hs = pose.enlace.huesos
            val seg = FloatArray(hs.size*4)
            for ((j, h) in hs.withIndex()) {
                val t = pose.matrices[j]
                seg[j*4] = t.x(h.x,h.y); seg[j*4+1] = t.y(h.x,h.y); seg[j*4+2] = t.x(h.fx,h.fy); seg[j*4+3] = t.y(h.fx,h.fy)
            }
            val ti = IntArray(MAX_INFLUENCIAS); val tv = FloatArray(MAX_INFLUENCIAS)
            val c = pesos(x, y, seg, padres(pose.enlace), ti, tv)
            if (c == 0) return
            var sx = 0f; var sy = 0f; var suma = 0f
            for (q in 0 until c) {
                val inv = invertir(pose.matrices[ti[q]]) ?: continue
                sx += inv.x(x,y)*tv[q]; sy += inv.y(x,y)*tv[q]; suma += tv[q]
            }
            if (suma > 0f) { salida[0] = sx/suma; salida[1] = sy/suma }
        }
    }
}
