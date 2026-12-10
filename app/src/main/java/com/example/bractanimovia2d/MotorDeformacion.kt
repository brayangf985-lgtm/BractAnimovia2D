
package com.example.bractanimovia2d

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*
import com.example.bractanimovia2d.mallas.*
import com.example.bractanimovia2d.mallas.RegionesInfluencia

/** Datos de enlace independientes del raster y de las claves de animación. */
internal data class InfluenciaRig(val id:String,val x:Float,val y:Float,val fx:Float,val fy:Float,val inversa:AfinHueso)
internal data class EnlaceRig(val huesos:List<InfluenciaRig>, val mallaActiva:Boolean=true)
internal data class PoseMallaRig(val enlace:EnlaceRig,val matrices:List<AfinHueso>) {
    fun enReposo():Boolean = matrices.all { it.esIdentidadRig() }
}
private fun AfinHueso.esIdentidadRig():Boolean =
    abs(a-1f)<0.0001f && abs(d-1f)<0.0001f && abs(b)<0.0001f && abs(c)<0.0001f && abs(tx)<0.01f && abs(ty)<0.01f

/** Transporta las poses de malla sin cambiar el contrato de los motores antiguos. */
internal class PosesMallaRig<V>(val valores:Map<String,V>,val mallas:Map<String,PoseMallaRig>): Map<String,V> by valores {
    override fun equals(other:Any?):Boolean = valores==other
    override fun hashCode():Int = valores.hashCode()
}
/** Comparación explícita de imágenes y poses: Map.equals solo compara entradas. */
internal fun Map<String,*>.mismaPoseRig(otra:Map<String,*>):Boolean =
    this==otra && (this as? PosesMallaRig<*>)?.mallas.orEmpty()==(otra as? PosesMallaRig<*>)?.mallas.orEmpty()
internal fun Map<String,*>.mallaRig(id:String):PoseMallaRig? = (this as? PosesMallaRig<*>)?.mallas?.get(id)

internal class MotorDeformacion {
    private val enlaces=LinkedHashMap<String,EnlaceRig>()
    fun contiene(id:String)=id in enlaces
    fun tieneMalla(id:String)=enlaces[id]?.mallaActiva==true
    fun activarMalla(id:String, activa:Boolean):Boolean {
        val e=enlaces[id] ?: return false
        enlaces[id]=e.copy(mallaActiva=activa)
        return true
    }
    fun capas():Set<String> = enlaces.keys.toSet()
    fun idsInfluyentes(): Set<String> =
        enlaces.values.flatMap { enlace -> enlace.huesos.map { it.id } }.toSet()
    fun afecta(id:String)=enlaces.values.any { e->e.huesos.any { it.id==id } }
    fun ids(capa:String):List<String> = enlaces[capa]?.huesos?.map { it.id } ?: emptyList()
    fun quitar(id:String) { enlaces.remove(id) }
    fun preparar(motor:MotorHuesos,raiz:String,n:Int):EnlaceRig? {
        val lista=motor.rama(raiz).mapNotNull { id->
            val h=motor.huesos[id] ?: return@mapNotNull null
            if(h.tipo!=TipoHueso.CUERPO) return@mapNotNull null
            val m=motor.matriz(id,n)
            val det=m.a*m.d-m.b*m.c
            if(!det.isFinite() || abs(det)<0.00001f) return null
            val inv=AfinHueso(m.d/det,-m.b/det,-m.c/det,m.a/det,
                (m.c*m.ty-m.d*m.tx)/det,(m.b*m.tx-m.a*m.ty)/det)
            InfluenciaRig(id,m.x(h.x,h.y),m.y(h.x,h.y),m.x(h.finX,h.finY),m.y(h.finX,h.finY),inv)
        }
        return if(lista.isEmpty()) null else EnlaceRig(lista)
    }
    // Solo reajustar enlaces creados en reposo; no reinterpretar fuentes de una pose animada.
    fun permiteAjuste(ids:Set<String>):Boolean = enlaces.values.all { e ->
        e.huesos.none { it.id in ids } || e.huesos.all { it.inversa.esIdentidadRig() }
    }
    fun actualizarReposo(motor:MotorHuesos,ids:Set<String>) {
        for((capa,e) in enlaces.toMap()) {
            if(e.huesos.none { it.id in ids } || !e.huesos.all { it.inversa.esIdentidadRig() }) continue
            enlaces[capa]=e.copy(huesos=e.huesos.map { i ->
                val h=motor.huesos[i.id]
                if(h==null) i else i.copy(x=h.x,y=h.y,fx=h.finX,fy=h.finY)
            })
        }
    }
    fun vincular(capa:String,enlace:EnlaceRig) { enlaces[capa]=enlace }
    fun pose(capa:String,motor:MotorHuesos,n:Int):PoseMallaRig? {
        val e=enlaces[capa] ?: return null
        val matrices=e.huesos.map { motor.matriz(it.id,n).unir(it.inversa) }
        return PoseMallaRig(e,matrices)
    }
    fun json():JSONArray=JSONArray().apply {
        for((capa,e) in enlaces) put(JSONObject().put("c",capa).put("mallaActiva",e.mallaActiva).put("h",JSONArray().apply {
            for(h in e.huesos) put(JSONObject().put("id",h.id).put("v",JSONArray().apply {
                for(v in floatArrayOf(h.x,h.y,h.fx,h.fy,h.inversa.a,h.inversa.b,h.inversa.c,h.inversa.d,h.inversa.tx,h.inversa.ty)) put(v.toDouble())
            }))
        }))
    }
    fun cargar(a:JSONArray?,motor:MotorHuesos) {
        enlaces.clear()
        if(a==null) return
        for(i in 0 until minOf(a.length(),256)) {
            val o=a.optJSONObject(i) ?: continue
            val capa=o.optString("c")
            val hs=o.optJSONArray("h") ?: continue
            val lista=ArrayList<InfluenciaRig>()
            for(j in 0 until minOf(hs.length(),64)) {
                val h=hs.optJSONObject(j) ?: continue
                val id=h.optString("id")
                val v=h.optJSONArray("v") ?: continue
                if(id !in motor.huesos || v.length()!=10) continue
                val f=FloatArray(10){v.optDouble(it).toFloat()}
                if(f.any { !it.isFinite() }) continue
                lista.add(InfluenciaRig(id,f[0],f[1],f[2],f[3],AfinHueso(f[4],f[5],f[6],f[7],f[8],f[9])))
            }
            if(capa.isNotBlank() && lista.isNotEmpty() && lista.size==hs.length()) enlaces[capa]=EnlaceRig(lista,o.optBoolean("mallaActiva",true))
        }
    }
    companion object {
        // Ajustes de sesión compartidos por la guía y el render.
        @Volatile var suavidadControl = 50
        @Volatile var rigidezControl = 50
        @Volatile var alcanceControl = 50

        private data class Clave(val enlace:EnlaceRig,val area:List<Float>,val base:List<Float>,val suavidad:Int,val rigidez:Int,val alcance:Int,val generacion:Int)
        private class Datos(val g:GeometriaMalla,val puntos:FloatArray,val pesos:FloatArray)
        private data class Entrada(val bitmap:Bitmap,val clave:Clave,val datos:Datos)
        private val cache=ArrayList<Entrada>()
        // Solo redistribuye pesos del tren superior; conserva los pesos de pelvis y piernas.
        private fun corregirSuperior(x:Float,y:Float,hs:List<InfluenciaRig>,
                                     nombres:List<String>, distancias:FloatArray,pesos:FloatArray,inicio:Int,radio:Float) {
            fun superior(n:String)=n=="Torso" || n=="Cuello" || n=="Cabeza" ||
                    n.substringBefore(' ') in listOf("Hombro","Brazo","Antebrazo","Mano")
            val candidatos=hs.indices.filter { superior(nombres[it]) }
            val principal=hs.indices.minByOrNull { distancias[it] } ?: return
            if(principal !in candidatos) return
            val masa=candidatos.sumOf { pesos[inicio+it].toDouble() }.toFloat()
            if(masa<=0f) return
            val a=hs[principal]; val na=nombres[principal]
            fun padre(n:String):String? = when(n) {
                "Cabeza" -> "Cuello"
                "Cuello" -> "Torso"
                else -> when(n.substringBefore(' ')) {
                    "Hombro" -> "Torso"
                    "Brazo" -> "Hombro "+n.substringAfter(' ')
                    "Antebrazo" -> "Brazo "+n.substringAfter(' ')
                    "Mano" -> "Antebrazo "+n.substringAfter(' ')
                    else -> null
                }
            }
            var suma=0f
            for(j in candidatos) {
                val b=hs[j]; val nb=nombres[j]
                val factor=if(j==principal) 1f else if(
                    a.id.substringBefore(':')==b.id.substringBefore(':') &&
                    (padre(na)==nb || padre(nb)==na)) {
                    val hijo=if(padre(na)==nb) a else b
                    val padreH=if(hijo===a) b else a
                    val largo=minOf(hypot(hijo.fx-hijo.x,hijo.fy-hijo.y),
                        hypot(padreH.fx-padreH.x,padreH.fy-padreH.y))
                    val zona=minOf(radio,largo*.55f).coerceAtLeast(1f)
                    val t=(1f-hypot(x-hijo.x,y-hijo.y)/zona).coerceIn(0f,1f)
                    t*t*(3f-2f*t)
                } else 0f
                pesos[inicio+j]*=factor
                suma+=pesos[inicio+j]
            }
            if(suma>0f) for(j in candidatos) pesos[inicio+j]*=masa/suma
        }
        private fun datos(b:Bitmap,area:RectF,pose:PoseMallaRig,base:Matrix?):Datos {
            val m=FloatArray(9); (base ?: Matrix()).getValues(m)
            val clave=Clave(pose.enlace,listOf(area.left,area.top,area.right,area.bottom),m.toList(),suavidadControl,rigidezControl,alcanceControl,b.generationId)
            synchronized(cache) {
                val i=cache.indexOfFirst { it.bitmap===b && it.clave==clave }
                if(i>=0) { val e=cache.removeAt(i); cache.add(e); return e.datos }
                val g=GeneradorMalla.crear(b,area,32,32)
                val puntos=g.puntos.copyOf(); base?.mapPoints(puntos)
                val hs=pose.enlace.huesos
                val cantidad=hs.size
                val nombres=hs.map { it.id.substringAfter(':', "") }
                val pesos=FloatArray(puntos.size/2*cantidad)
                val escala=hs.map { hypot(it.fx-it.x,it.fy-it.y) }.filter { it>1f }.sorted()
                val paso=maxOf(area.width(),area.height())/32f
                val radio=maxOf(paso*.85f, escala.getOrElse(escala.size/2){20f} *
                        (if(pose.enlace.mallaActiva) (.10f+.18f*clave.suavidad/100f)*(.5f+clave.alcance/100f)/( .75f+clave.rigidez/100f) else .10f))
                val distancias=FloatArray(cantidad)
                for(k in puntos.indices step 2) {
                    val x=puntos[k]; val y=puntos[k+1]
                    var menor=Float.POSITIVE_INFINITY
                    for(j in hs.indices) {
                        val d=ControlPesos.distancia(x,y,hs[j])
                        distancias[j]=d; menor=minOf(menor,d)
                    }
                    // Transicion continua: nunca cambiar de propietario por un corte duro.
                    val inicio=k/2*cantidad
                    var suma=0f
                    for(j in hs.indices) {
                        val t=(1f-(distancias[j]-menor)/radio).coerceIn(0f,1f)
                        val w=t*t*(3f-2f*t)
                        pesos[inicio+j]=w; suma+=w
                    }
                    if(suma>0f) for(j in hs.indices) pesos[inicio+j]/=suma
                    corregirSuperior(x,y,hs,nombres,distancias,pesos,inicio,radio)
                }
                val d=Datos(g,puntos,pesos); cache.add(Entrada(b,clave,d)); while(cache.size>3) cache.removeAt(0); return d
            }
        }
        private fun deformar(d:Datos,pose:PoseMallaRig):FloatArray {
            val v=d.puntos.copyOf()
            val cantidad=pose.matrices.size
            for(i in v.indices step 2) {
                val x=v[i]; val y=v[i+1]
                var sx=0f; var sy=0f
                val inicio=i/2*cantidad
                for(j in 0 until cantidad) {
                    val w=d.pesos[inicio+j]
                    if(w<=0f) continue
                    val m=pose.matrices[j]
                    sx+=m.x(x,y)*w; sy+=m.y(x,y)*w
                }
                v[i]=sx; v[i+1]=sy
            }
            return v
        }
        fun dibujarGuia(c:Canvas,area:RectF,pose:PoseMallaRig,base:Matrix?,vista:Matrix,limites:RectF,b:Bitmap?=null) {
            if(!pose.enlace.mallaActiva || b==null || b.isRecycled || pose.matrices.isEmpty()) return
            val d=datos(b,area,pose,base); RenderMalla.guia(c,d.g,deformar(d,pose),vista)
        }
        fun dibujar(c:Canvas,b:Bitmap,area:RectF,p:Paint,pose:PoseMallaRig,base:Matrix?=null) {
            if(b.isRecycled || pose.matrices.isEmpty()) return
            if(pose.matrices.all { m -> abs(m.a-1f)<.00001f && abs(m.d-1f)<.00001f && abs(m.b)<.00001f && abs(m.c)<.00001f && abs(m.tx)<.001f && abs(m.ty)<.001f }) {
                val estado=c.save(); base?.let { c.concat(it) }; c.drawBitmap(b,null,area,p); c.restoreToCount(estado); return
            }
            val d=datos(b,area,pose,base); RenderMalla.dibujo(c,b,p,d.g,deformar(d,pose))
        }
    }
}