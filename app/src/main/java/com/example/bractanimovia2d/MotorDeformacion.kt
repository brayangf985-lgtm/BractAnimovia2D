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
internal data class InfluenciaRig(val id:String,val x:Float,val y:Float,val fx:Float,val fy:Float,val inversa:AfinHueso,val padre:String?=null)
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
            InfluenciaRig(id,m.x(h.x,h.y),m.y(h.x,h.y),m.x(h.finX,h.finY),m.y(h.finX,h.finY),inv,h.padre)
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
                lista.add(InfluenciaRig(id,f[0],f[1],f[2],f[3],AfinHueso(f[4],f[5],f[6],f[7],f[8],f[9]),motor.huesos[id]?.padre))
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
        private class Datos(val g:GeometriaMalla,val puntos:FloatArray,val pesos:FloatArray,val puntosLibres:FloatArray?) {
            // Lista compacta de influencias: conserva todos los pesos positivos.
            val offsets=IntArray(puntos.size/2+1)
            val huesos:IntArray
            val valores:FloatArray
            val movilidad=FloatArray(puntos.size/2)
            val largos=FloatArray(g.aristas.size/2) { i ->
                val a=g.aristas[i*2]*2; val b=g.aristas[i*2+1]*2
                hypot(puntos[a]-puntos[b],puntos[a+1]-puntos[b+1])
            }
            val flexibles:IntArray
            val verticesFlexibles:IntArray
            init {
                val cantidad=if(puntos.isEmpty()) 0 else pesos.size/(puntos.size/2)
                var total=0
                for(i in 0 until puntos.size/2) {
                    offsets[i]=total
                    var mayor=0f
                    for(j in 0 until cantidad) {
                        val w=pesos[i*cantidad+j]
                        if(w>0f) total++
                        mayor=maxOf(mayor,w)
                    }
                    movilidad[i]=((1f-mayor)*2f).coerceIn(0f,1f)
                }
                flexibles=largos.indices.filter { k -> largos[k]>=.001f && movilidad[g.aristas[k*2]]+movilidad[g.aristas[k*2+1]]>=.001f }.toIntArray()
                verticesFlexibles=movilidad.indices.filter { movilidad[it]>0f }.toIntArray()
                offsets[offsets.lastIndex]=total
                huesos=IntArray(total); valores=FloatArray(total)
                var k=0
                for(i in 0 until puntos.size/2) for(j in 0 until cantidad) {
                    val w=pesos[i*cantidad+j]
                    if(w>0f) { huesos[k]=j; valores[k]=w; k++ }
                }
            }
        }
        // Cada hilo mantiene su propio resultado: editor y exportacion no comparten buffers.
        private class Resultado {
            var datos:Datos?=null
            var matrices:List<AfinHueso>?=null
            var vertices=FloatArray(0)
            var ajustes=FloatArray(0)
            var conteos=FloatArray(0)
            var rigidezHuesos=BooleanArray(0)
        }
        private val resultadoLocal=object:ThreadLocal<Resultado>() {
            override fun initialValue()=Resultado()
        }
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
        // Distancias sobre las aristas de la malla, calculadas solo al vincular.
        private fun distanciasGeodesicas(g:GeometriaMalla,p:FloatArray,
                                         hs:List<InfluenciaRig>,nombres:List<String>,radio:Float):Array<FloatArray?> {
            val n=p.size/2
            val vecinos=Array(n){ArrayList<Pair<Int,Float>>()}
            for(k in g.aristas.indices step 2) {
                val a=g.aristas[k]; val b=g.aristas[k+1]
                val d=hypot(p[a*2]-p[b*2],p[a*2+1]-p[b*2+1])
                vecinos[a].add(b to d); vecinos[b].add(a to d)
            }
            val resultado=arrayOfNulls<FloatArray>(hs.size)
            if(n==0) return resultado
            for(j in hs.indices) {
                val h=hs[j]
                val directas=FloatArray(n){i->ControlPesos.distancia(p[i*2],p[i*2+1],h)}
                val minimo=directas.minOrNull() ?: continue
                val d=FloatArray(n){Float.POSITIVE_INFINITY}
                val cola=java.util.PriorityQueue<Pair<Int,Float>>(compareBy { it.second })
                // Semillas cercanas al segmento; el resto sigue la conectividad.
                val margen=maxOf(1f,radio*.30f)
                for(i in 0 until n) if(directas[i]<=minimo+margen) {
                    d[i]=directas[i]; cola.add(i to d[i])
                }
                while(cola.isNotEmpty()) {
                    val (a,da)=cola.poll() ?: break
                    if(da>d[a]) continue
                    for((b,largo) in vecinos[a]) {
                        val nuevo=da+largo
                        if(nuevo<d[b]) { d[b]=nuevo; cola.add(b to nuevo) }
                    }
                }
                resultado[j]=d
            }
            return resultado
        }
        private fun protegerCabeza(x:Float,y:Float,hs:List<InfluenciaRig>,
                                   nombres:List<String>,pesos:FloatArray,inicio:Int) {
            val cabeza=nombres.indexOf("Cabeza"); val cuello=nombres.indexOf("Cuello")
            if(cabeza<0 || cuello<0) return
            val h=hs[cabeza]; val c=hs[cuello]
            val dx=h.fx-c.x; val dy=h.fy-c.y
            val largo=hypot(dx,dy)
            if(largo<1f) return
            val axial=((x-c.x)*dx+(y-c.y)*dy)/largo
            val lateral=abs((x-c.x)*dy-(y-c.y)*dx)/largo
            val zona=hypot(h.x-c.x,h.y-c.y).coerceAtLeast(1f)
            val t=((axial-zona*.35f)/(zona*.65f)).coerceIn(0f,1f)
            val ancho=(largo*1.25f).coerceAtLeast(zona)
            val lateralT=(1f-(lateral-ancho).coerceAtLeast(0f)/ancho).coerceIn(0f,1f)
            val factor=t*t*(3f-2f*t)*lateralT
            if(factor<=0f) return
            var transferido=0f
            for(j in hs.indices) if(nombres[j].substringBefore(' ') in listOf("Hombro","Brazo","Antebrazo","Mano") &&
                hs[j].id.substringBefore(':')==h.id.substringBefore(':')) {
                val quitar=pesos[inicio+j]*factor
                pesos[inicio+j]-=quitar; transferido+=quitar
            }
            pesos[inicio+cabeza]+=transferido*t
            pesos[inicio+cuello]+=transferido*(1f-t)
        }
        // La cabeza conserva una sola transformacion; la union con el cuello es gradual.
        private fun fijarCabeza(x:Float,y:Float,hs:List<InfluenciaRig>,nombres:List<String>,pesos:FloatArray,inicio:Int) {
            val j=nombres.indexOf("Cabeza"); val c=nombres.indexOf("Cuello")
            if(j<0 || c<0) return
            val h=hs[j]; val cuello=hs[c]
            val dx=h.fx-h.x; val dy=h.fy-h.y; val largo=hypot(dx,dy)
            if(largo<1f) return
            val axial=((x-h.x)*dx+(y-h.y)*dy)/largo
            val lateral=abs((x-h.x)*dy-(y-h.y)*dx)/largo
            val zona=(hypot(cuello.fx-cuello.x,cuello.fy-cuello.y)*.55f).coerceAtLeast(1f)
            val masa=pesos[inicio+j]+pesos[inicio+c]
            if(masa<.55f || lateral>largo*1.5f) return
            val t=((axial+zona)/(zona*1.25f)).coerceIn(0f,1f)
            val f=t*t*(3f-2f*t)
            if(f<=0f) return
            for(k in hs.indices) pesos[inicio+k]*=1f-f
            pesos[inicio+j]+=f
        }
        // Una pasada Jacobi acotada: solo vertices con mezcla de huesos.
        // No modifica vertices rigidos ni las matrices del esqueleto.
        private fun relajar(d:Datos,r:Resultado) {
            val v=r.vertices
            if(r.ajustes.size!=v.size) r.ajustes=FloatArray(v.size)
            if(r.conteos.size!=v.size/2) r.conteos=FloatArray(v.size/2)
            val a=r.ajustes; val n=r.conteos
            a.fill(0f); n.fill(0f)
            for(k in d.flexibles) {
                val i=d.g.aristas[k*2]; val j=d.g.aristas[k*2+1]
                val mi=d.movilidad[i]; val mj=d.movilidad[j]
                val suma=mi+mj; val l=d.largos[k]
                if(suma<.001f || l<.001f) continue
                val dx=v[j*2]-v[i*2]; val dy=v[j*2+1]-v[i*2+1]
                val cuadrado=dx*dx+dy*dy
                val minimo=l*.78f; val maximo=l*1.22f
                if(cuadrado>=minimo*minimo && cuadrado<=maximo*maximo) continue
                val actual=hypot(dx,dy)
                if(actual<.001f) continue
                val objetivo=actual.coerceIn(l*.78f,l*1.22f)
                val error=(actual-objetivo).coerceIn(-l*.15f,l*.15f)/actual*.65f
                if(abs(error)<.0001f) continue
                val wi=mi/suma; val wj=mj/suma
                a[i*2]+=dx*error*wi; a[i*2+1]+=dy*error*wi
                a[j*2]-=dx*error*wj; a[j*2+1]-=dy*error*wj
                if(mi>0f) n[i]+=1f
                if(mj>0f) n[j]+=1f
            }
            for(i in d.verticesFlexibles) if(n[i]>0f) {
                v[i*2]+=a[i*2]/n[i]; v[i*2+1]+=a[i*2+1]/n[i]
            }
        }
        private fun datos(b:Bitmap,area:RectF,pose:PoseMallaRig,base:Matrix?):Datos {
            val m=FloatArray(9); (base ?: Matrix()).getValues(m)
            val clave=Clave(pose.enlace,listOf(area.left,area.top,area.right,area.bottom),m.toList(),suavidadControl,rigidezControl,alcanceControl,b.generationId)
            synchronized(cache) {
                val i=cache.indexOfFirst { it.bitmap===b && it.clave==clave }
                if(i>=0) { val e=cache.removeAt(i); cache.add(e); return e.datos }
                val segmentos=FloatArray(pose.enlace.huesos.size*4)
                for((j,h) in pose.enlace.huesos.withIndex()) {
                    segmentos[j*4]=h.x; segmentos[j*4+1]=h.y
                    segmentos[j*4+2]=h.fx; segmentos[j*4+3]=h.fy
                }
                val g=GeneradorMalla.crear(b,area,32,32,segmentos,base)
                val puntosLibres=g.libre?.puntos?.copyOf()?.also { base?.mapPoints(it) }
                val puntos=g.puntos.copyOf(); base?.mapPoints(puntos)
                val hs=pose.enlace.huesos
                val cantidad=hs.size
                val nombres=hs.map { it.id.substringAfter(':', "") }
                val pesos=FloatArray(puntos.size/2*cantidad)
                val escala=hs.map { hypot(it.fx-it.x,it.fy-it.y) }.filter { it>1f }.sorted()
                val paso=maxOf(area.width(),area.height())/32f
                val radio=maxOf(paso*.85f, escala.getOrElse(escala.size/2){20f} *
                        (if(pose.enlace.mallaActiva) (.10f+.18f*clave.suavidad/100f)*(.5f+clave.alcance/100f)/( .75f+clave.rigidez/100f) else .10f))
                val geodesicas=distanciasGeodesicas(g,puntos,hs,nombres,radio)
                val padres=IntArray(cantidad){j->hs.indexOfFirst { it.id==hs[j].padre }}
                val propietarios=IntArray(puntos.size/2)
                for(i in propietarios.indices) {
                    val x=puntos[i*2]; val y=puntos[i*2+1]
                    var principal=0; var menor=Float.POSITIVE_INFINITY
                    for(j in hs.indices) {
                        val geo=geodesicas[j]?.get(i) ?: Float.POSITIVE_INFINITY
                        if(geo<menor) { menor=geo; principal=j }
                    }
                    if(!menor.isFinite()) principal=hs.indices.minByOrNull { ControlPesos.distancia(x,y,hs[it]) } ?: 0
                    if(!pose.enlace.mallaActiva) {
                        propietarios[i]=VinculacionEsqueleto.asignar(x,y,hs,geodesicas,i,pesos,i*cantidad,paso)
                        continue
                    }
                    propietarios[i]=principal
                    val inicio=i*cantidad
                    pesos[inicio+principal]=1f
                    var total=1f
                    for(j in hs.indices) {
                        if(j==principal || (padres[j]!=principal && padres[principal]!=j)) continue
                        val hijo=if(padres[j]==principal) hs[j] else hs[principal]
                        val padre=if(padres[j]==principal) hs[principal] else hs[j]
                        val largo=minOf(hypot(hijo.fx-hijo.x,hijo.fy-hijo.y),hypot(padre.fx-padre.x,padre.fy-padre.y))
                        val zona=maxOf(paso*1.5f,minOf(largo*.65f,radio*2f))
                        val t=(1f-hypot(x-hijo.x,y-hijo.y)/zona).coerceIn(0f,1f)
                        val w=t*t*(3f-2f*t)
                        pesos[inicio+j]=w; total+=w
                    }
                    for(j in hs.indices) pesos[inicio+j]/=total
                }
                // Las aristas de guia y relajacion respetan la jerarquia.
                // Se conserva la cobertura raster para no abrir agujeros.
                val aristas=ArrayList<Int>()
                for(k in g.aristas.indices step 2) {
                    val a=g.aristas[k]; val b=g.aristas[k+1]
                    val u=propietarios[a]; val v=propietarios[b]
                    if(u==v || padres[u]==v || padres[v]==u) { aristas.add(a); aristas.add(b) }
                }
                val anatomica=GeometriaMalla(g.puntos,g.uv,g.indices,aristas.toIntArray(),g.libre)
                val d=Datos(anatomica,puntos,pesos,puntosLibres); cache.add(Entrada(b,clave,d)); while(cache.size>3) cache.removeAt(0); return d
            }
        }
        private fun deformar(d:Datos,pose:PoseMallaRig):FloatArray {
            val r=resultadoLocal.get()!!
            if(r.datos===d && r.matrices==pose.matrices) return r.vertices
            if(r.vertices.size!=d.puntos.size) r.vertices=FloatArray(d.puntos.size)
            val v=r.vertices
            val matrices=pose.matrices
            if(pose.enlace.mallaActiva) {
                if(r.rigidezHuesos.size!=matrices.size) r.rigidezHuesos=BooleanArray(matrices.size)
                for(j in matrices.indices) {
                    val m=matrices[j]
                    r.rigidezHuesos[j]=!(abs(m.a-m.d)>.002f || abs(m.b+m.c)>.002f || abs(m.a*m.a+m.b*m.b-1f)>.004f)
                }
            }
            for(i in 0 until d.puntos.size/2) {
                val x=d.puntos[i*2]; val y=d.puntos[i*2+1]
                var sx=0f; var sy=0f
                var ca=0f; var sa=0f; var px=0f; var py=0f; var total=0f
                var rigidas=true
                val corregir=pose.enlace.mallaActiva && d.offsets[i+1]-d.offsets[i]>1
                for(k in d.offsets[i] until d.offsets[i+1]) {
                    val w=d.valores[k]
                    val m=matrices[d.huesos[k]]
                    sx+=m.x(x,y)*w; sy+=m.y(x,y)*w
                    if(corregir) {
                        val h=pose.enlace.huesos[d.huesos[k]]
                        ca+=m.a*w; sa+=m.b*w
                        px+=h.x*w; py+=h.y*w; total+=w
                        if(!r.rigidezHuesos[d.huesos[k]]) rigidas=false
                    }
                }
                // Compensacion local de la contraccion de la mezcla lineal de rotaciones.
                // No cambia pesos, matrices ni vertices con un solo hueso.
                if(corregir && rigidas && total>.999f && total<1.001f) {
                    val norma=sqrt(ca*ca+sa*sa)
                    if(norma>.15f && norma<.999f) {
                        val dx=x-px/total; val dy=y-py/total
                        val ganancia=minOf(1f/norma-1f,.35f)*.8f
                        sx+=(ca*dx-sa*dy)*ganancia
                        sy+=(sa*dx+ca*dy)*ganancia
                    }
                }
                v[i*2]=sx; v[i*2+1]=sy
            }
            if(pose.enlace.mallaActiva) relajar(d,r)
            r.datos=d; r.matrices=matrices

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
            val d=datos(b,area,pose,base)
            val libre=d.g.libre; val fijos=d.puntosLibres
            if(libre!=null && fijos!=null) RenderMalla.dibujo(c,b,p,libre,fijos)
            RenderMalla.dibujo(c,b,p,d.g,deformar(d,pose))
        }
    }
}