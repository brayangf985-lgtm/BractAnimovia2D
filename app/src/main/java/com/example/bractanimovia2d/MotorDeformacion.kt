package com.example.bractanimovia2d

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** Datos de enlace independientes del raster y de las claves de animación. */
internal data class InfluenciaRig(val id:String,val x:Float,val y:Float,val fx:Float,val fy:Float,val inversa:AfinHueso)
internal data class EnlaceRig(val huesos:List<InfluenciaRig>)
internal data class PoseMallaRig(val enlace:EnlaceRig,val matrices:List<AfinHueso>)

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
    fun vincular(capa:String,enlace:EnlaceRig) { enlaces[capa]=enlace }
    fun pose(capa:String,motor:MotorHuesos,n:Int):PoseMallaRig? {
        val e=enlaces[capa] ?: return null
        return PoseMallaRig(e,e.huesos.map { motor.matriz(it.id,n).unir(it.inversa) })
    }
    fun json():JSONArray=JSONArray().apply {
        for((capa,e) in enlaces) put(JSONObject().put("c",capa).put("h",JSONArray().apply {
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
            if(capa.isNotBlank() && lista.isNotEmpty() && lista.size==hs.length()) enlaces[capa]=EnlaceRig(lista)
        }
    }
    companion object {
        // Ajustes de sesión compartidos por la guía y el render.
        @Volatile var suavidadControl = 50
        @Volatile var rigidezControl = 50
        @Volatile var alcanceControl = 50

        private fun distancia(x:Float,y:Float,h:InfluenciaRig):Float {
            val dx=h.fx-h.x; val dy=h.fy-h.y
            val t=(((x-h.x)*dx+(y-h.y)*dy)/(dx*dx+dy*dy).coerceAtLeast(1f)).coerceIn(0f,1f)
            val a=x-h.x-t*dx; val b=y-h.y-t*dy
            return a*a+b*b
        }
        private fun vertices(area:RectF,pose:PoseMallaRig,base:Matrix?,nx:Int,ny:Int):FloatArray {
            val v=FloatArray((nx+1)*(ny+1)*2)
            var k=0
            for(j in 0..ny) for(i in 0..nx) {
                v[k++]=area.left+area.width()*i/nx
                v[k++]=area.top+area.height()*j/ny
            }
            base?.mapPoints(v)
            val hs=pose.enlace.huesos
            // Radio proporcional al tamaño del esqueleto, no a un píxel fijo.
            val escala=hs.map { hypot(it.fx-it.x,it.fy-it.y) }.filter { it>1f }.sorted()
            val suavidad=(escala.getOrElse(escala.size/2){ 20f }*(.08f+.28f*suavidadControl/100f)).coerceAtLeast(2f)
            val alcance=.25f+.8f*alcanceControl/100f
            val exponente=.5f+rigidezControl/100f
            val dist=FloatArray(hs.size)
            for(i in v.indices step 2) {
                val x=v[i]; val y=v[i+1]
                var menor=Float.POSITIVE_INFINITY
                for(j in hs.indices) {
                    dist[j]=sqrt(distancia(x,y,hs[j]))
                    menor=minOf(menor,dist[j])
                }
                val radio=maxOf(suavidad,menor*alcance)
                var sx=0f; var sy=0f; var suma=0f
                for(j in hs.indices) {
                    val t=(1f-(dist[j]-menor)/radio).coerceIn(0f,1f)
                    if(t<=0f) continue
                    val w=(t*t*(3f-2f*t)).pow(exponente)
                    val m=pose.matrices[j]
                    sx+=m.x(x,y)*w; sy+=m.y(x,y)*w; suma+=w
                }
                if(suma>0f && suma.isFinite()) { v[i]=sx/suma; v[i+1]=sy/suma }
            }
            return v
        }
        fun dibujarGuia(c:Canvas,area:RectF,pose:PoseMallaRig,base:Matrix?,vista:Matrix,limites:RectF) {
            val nx=64; val ny=64
            val v=vertices(area,pose,base,nx,ny)
            vista.mapPoints(v)
            val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xB055DCCB.toInt(); strokeWidth=1.3f }
            fun segmento(i:Int,j:Int,k:Int,l:Int) {
                val x=area.left+area.width()*(i+k)/(2f*nx)
                val y=area.top+area.height()*(j+l)/(2f*ny)
                if(!limites.contains(x,y)) return
                val a=2*(j*(nx+1)+i); val b=2*(l*(nx+1)+k)
                c.drawLine(v[a],v[a+1],v[b],v[b+1],p)
            }
            for(j in 0..ny) for(i in 0..nx) {
                if(i<nx) segmento(i,j,i+1,j)
                if(j<ny) segmento(i,j,i,j+1)
            }
        }
        /** Malla acotada; influencia local continua, sin crear bitmaps adicionales. */
        fun dibujar(c:Canvas,b:Bitmap,area:RectF,p:Paint,pose:PoseMallaRig,base:Matrix?=null) {
            if(pose.matrices.all { m -> abs(m.a-1f)<0.00001f && abs(m.d-1f)<0.00001f &&
                        abs(m.b)<0.00001f && abs(m.c)<0.00001f && abs(m.tx)<0.001f && abs(m.ty)<0.001f }) {
                val estado=c.save()
                base?.let { c.concat(it) }
                c.drawBitmap(b,null,area,p)
                c.restoreToCount(estado)
                return
            }
            val nx=64; val ny=64
            val v=vertices(area,pose,base,nx,ny)
            c.drawBitmapMesh(b,nx,ny,v,0,null,0,p)
        }
    }
}
