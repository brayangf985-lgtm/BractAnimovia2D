package com.example.bractanimovia2d

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.*

internal class MotorHuesos {
    val huesos = LinkedHashMap<String,HuesoBract>()
    /** Capas completas deformadas por el esqueleto (malla); convive con el vínculo rígido. */
    val deformacion = MotorDeformacion()
    var seleccionado: String? = null
    private var provisional: Pair<String,EstadoHueso>? = null
    private var nProvisional = -1
    private var cadena: Map<String,EstadoHueso> = emptyMap()
    private var cacheN = -1
    private val cache = HashMap<String,AfinHueso>()
    fun invalidar() { cacheN=-1; cache.clear() }
    fun activo() = seleccionado?.let { huesos[it] }
    fun clavesJerarquia(id: String): Set<Int> {
        val claves=LinkedHashSet<Int>()
        var h=huesos[id]
        while(h!=null) { claves.addAll(h.claves.keys); h=h.padre?.let { huesos[it] } }
        return claves
    }
    fun reposoJerarquia(id:String):Boolean {
        var h=huesos[id]
        while(h!=null) {
            if(h.estado(0)!=EstadoHueso()) return false
            h=h.padre?.let { huesos[it] }
        }
        return true
    }
    fun animado() = huesos.values.any { it.claves.isNotEmpty() }
    fun ramaAnimada(id: String): Boolean {
        fun depende(h: HuesoBract): Boolean {
            var p: String? = h.id
            while(p!=null) { if(p==id) return true; p=huesos[p]?.padre }
            return false
        }
        return clavesJerarquia(id).isNotEmpty() || huesos.values.any { it.claves.isNotEmpty() && depende(it) }
    }
    private fun desciendeDe(hijo: String, id: String): Boolean {
        var p: String?=hijo
        while(p!=null) { if(p==id) return true; p=huesos[p]?.padre }
        return false
    }
    fun afectaCapas(id: String): Boolean = huesos.values.any { h -> h.capa!=null && desciendeDe(h.id,id) } ||
        deformacion.idsInfluyentes().any { desciendeDe(it,id) }
    fun crear(tipo: TipoHueso,x: Float,y: Float,fx: Float,fy: Float): Boolean {
        if(huesos.size>=64 || hypot(fx-x,fy-y)<2f) return false
        val h=HuesoBract(UUID.randomUUID().toString(),tipo,x,y,fx,fy)
        huesos[h.id]=h; seleccionado=h.id; invalidar(); return true
    }
    fun conectar(padre: String?): Boolean {
        val h=activo() ?: return false
        if(ramaAnimada(h.id) || padre==h.id || (padre!=null && clavesJerarquia(padre).isNotEmpty())) return false
        if(padre!=null && huesos[padre]?.tipo!=TipoHueso.CUERPO) return false
        var p=padre
        while(p!=null) { if(p==h.id) return false; p=huesos[p]?.padre }
        h.padre=padre; invalidar(); return true
    }
    // Recuperación de edición: solo datos del esqueleto, nunca imágenes.
    fun copiaEdicion(): Map<String,HuesoBract> = huesos.mapValues { (_,h) ->
        h.copy(claves=java.util.TreeMap(h.claves))
    }
    fun restaurarEdicion(antes:Map<String,HuesoBract>, despues:Map<String,HuesoBract>):Boolean {
        if(huesos != despues || antes.keys != despues.keys ||
            antes.any { (id,h) -> h.capa != despues[id]?.capa || h.padre != despues[id]?.padre }) return false
        huesos.clear()
        for((id,h) in antes) huesos[id]=h.copy(claves=java.util.TreeMap(h.claves))
        previsualizar(null)
        return true
    }
    fun borrarIds(ids:Set<String>):Boolean {
        if(ids.isEmpty() || ids.any { huesos[it]?.capa!=null }) return false
        for(h in huesos.values) if(h.padre?.let { it in ids }==true) h.padre=null
        for(id in ids) huesos.remove(id)
        if(seleccionado?.let { it in ids }==true) seleccionado=null
        previsualizar(null)
        return true
    }
    fun borrar():Boolean = seleccionado?.let { borrarIds(setOf(it)) } ?: false
    fun rama(id:String):Set<String> {
        val ids=linkedSetOf(id)
        do {
            val anterior=ids.size
            for(h in huesos.values) if(h.padre?.let { it in ids }==true) ids.add(h.id)
        } while(ids.size!=anterior)
        return ids
    }
    fun restablecerPose(n:Int):Boolean {
        val grupo=grupoPose()
        if(grupo.isEmpty()) return false
        for(h in grupo) {
            if(h.claves.isEmpty() && n>0) h.claves[0]=EstadoHueso()
            h.claves[n]=EstadoHueso()
        }
        previsualizar(null)
        return true
    }
    fun limpiarPoses(ids:Set<String>):Boolean {
        var cambio=false
        for(id in ids) huesos[id]?.let { if(it.claves.isNotEmpty()) {it.claves.clear(); cambio=true} }
        previsualizar(null)
        return cambio
    }
    fun puedeRecolocar(h: HuesoBract): Boolean =
        h.capa==null && !ramaAnimada(h.id) && !afectaCapas(h.id) &&
                huesos.values.none { it.padre==h.id }
    fun recolocar(dx: Float,dy: Float,giro: Float=0f): Boolean {
        val h=activo() ?: return false
        if(!puedeRecolocar(h)) return false
        val rad=giro*PI/180.0
        val vx=h.finX-h.x; val vy=h.finY-h.y
        val fx=(vx*cos(rad)-vy*sin(rad)).toFloat()
        val fy=(vx*sin(rad)+vy*cos(rad)).toFloat()
        huesos[h.id]=h.copy(x=h.x+dx,y=h.y+dy,finX=h.x+dx+fx,finY=h.y+dy+fy)
        provisional=null; invalidar(); return true
    }
    fun ajustarArticulacion(id:String,fin:Boolean,dx:Float,dy:Float):Boolean {
        val h=huesos[id] ?: return false
        if(ramaAnimada(id)) return false
        val px=if(fin) h.finX else h.x; val py=if(fin) h.finY else h.y
        val grupo=id.substringBefore(':')
        for (a in huesos.values.toList()) {
            if(a.id.substringBefore(':')!=grupo && a.id!=h.id && a.padre!=h.id && h.padre!=a.id) continue
            val inicio=hypot(a.x-px,a.y-py)<0.01f
            val extremo=hypot(a.finX-px,a.finY-py)<0.01f
            if((inicio || extremo) && ramaAnimada(a.id)) return false
            if(inicio || extremo) {
                val lx=a.finX-a.x+(if(extremo) dx else 0f)-(if(inicio) dx else 0f)
                val ly=a.finY-a.y+(if(extremo) dy else 0f)-(if(inicio) dy else 0f)
                if(!lx.isFinite() || !ly.isFinite() || hypot(lx,ly)<2f) return false
            }
        }
        for (a in huesos.values.toList()) {
            if(a.id.substringBefore(':')!=grupo && a.id!=h.id && a.padre!=h.id && h.padre!=a.id) continue
            val inicio=hypot(a.x-px,a.y-py)<0.01f
            val extremo=hypot(a.finX-px,a.finY-py)<0.01f
            if(inicio || extremo) huesos[a.id]=a.copy(x=a.x+(if(inicio) dx else 0f),y=a.y+(if(inicio) dy else 0f),
                finX=a.finX+(if(extremo) dx else 0f),finY=a.finY+(if(extremo) dy else 0f))
        }
        invalidar(); return true
    }
    fun estado(h: HuesoBract,n: Int) = (if(n==nProvisional) cadena[h.id] else null) ?: provisional?.takeIf { it.first==h.id && n==nProvisional }?.second ?: h.estado(n)
    fun previsualizar(e: EstadoHueso?, n: Int = -1) { cadena=emptyMap(); provisional=e?.let { v -> activo()?.let { it.id to v } }; nProvisional=n; invalidar() }
    private fun comenzarPose(n:Int) {
        cadena=emptyMap(); provisional=null; nProvisional=n; invalidar()
    }
    private fun cercano(giro:Float,base:Float):Float =
        base+((giro-base+180f)%360f+360f)%360f-180f

    // Flexión anatómica en modo coordinado. La pose de reposo define el lado,
    // y una pose manual ya doblada conserva su sentido al iniciar otro gesto.
    private fun sentidoFlexion(h:HuesoBract,a0:Float,b0:Float,giro:Float):Float {
        val rad=PI.toFloat()/180f
        val actual=sin(b0-a0+giro*rad)
        val nombre=PlantillaEsqueleto.nombre(h).orEmpty()
        if(abs(actual)>.001f) return if(actual<0f) -1f else 1f
        val reposo=sin(b0-a0)
        if(abs(reposo)>.001f) return if(reposo<0f) -1f else 1f
        return if(nombre.endsWith("Izq")) -1f else 1f
    }
    private fun limiteFlexion(h:HuesoBract):Float =
        if(PlantillaEsqueleto.nombre(h)?.startsWith("Pierna ")==true) 150f else 155f

    private fun resolverExtremo(inferior:HuesoBract,n:Int,x:Float,y:Float,
                                cambios:MutableMap<String,EstadoHueso>):Boolean {
        val superior=inferior.padre?.let { huesos[it] } ?: return false
        val nombreInferior=PlantillaEsqueleto.nombre(inferior).orEmpty()
        val nombreSuperior=PlantillaEsqueleto.nombre(superior).orEmpty()
        val esperado=when {
            nombreInferior.startsWith("Antebrazo ") -> "Brazo "+nombreInferior.substringAfter("Antebrazo ")
            nombreInferior.startsWith("Pierna ") -> "Muslo "+nombreInferior.substringAfter("Pierna ")
            else -> return false
        }
        if(nombreSuperior!=esperado) return false
        val p=superior.padre?.let { matriz(it,n) } ?: AfinHueso()
        val ex=superior.estado(n); val ey=inferior.estado(n)
        val sx=superior.x+ex.x; val sy=superior.y+ex.y
        val tx=p.a*(x-p.tx)+p.b*(y-p.ty)-sx
        val ty=p.c*(x-p.tx)+p.d*(y-p.ty)-sy
        val l1=hypot(inferior.x-superior.x,inferior.y-superior.y)
        val l2=hypot(inferior.finX-inferior.x,inferior.finY-inferior.y)
        if(!l1.isFinite() || !l2.isFinite() || l1<1f || l2<1f) return false
        val a0=atan2(inferior.y-superior.y,inferior.x-superior.x)
        val b0=atan2(inferior.finY-inferior.y,inferior.finX-inferior.x)
        val rad=PI.toFloat()/180f
        val alcance=l1+l2
        val maxFlex=limiteFlexion(inferior)*rad
        val minimo=sqrt((l1*l1+l2*l2+2f*l1*l2*cos(maxFlex)).coerceAtLeast(0f))
        val dist=hypot(tx,ty).coerceIn(minimo.coerceIn(abs(l1-l2)+.001f,alcance),alcance)
        val sign=sentidoFlexion(inferior,a0,b0,ey.giro)
        val q=sign*acos(((dist*dist-l1*l1-l2*l2)/(2f*l1*l2)).coerceIn(-1f,1f))
        val angle=(if(hypot(tx,ty)<.001f) a0+ex.giro*PI.toFloat()/180f else atan2(ty,tx))-atan2(l2*sin(q),l1+l2*cos(q))
        val deg=180f/PI.toFloat()
        cambios[superior.id]=ex.copy(giro=cercano((angle-a0)*deg,ex.giro))
        cambios[inferior.id]=ey.copy(giro=cercano((q-(b0-a0))*deg,ey.giro),x=0f,y=0f)
        return true
    }
    // Giro superior relativo al inicio del gesto, sin arrastrar la cadera.
    // Devuelve el desplazamiento realmente aplicado para que el dedo pueda invertir
    // de inmediato al alcanzar un límite, sin una zona muerta por sobrepasarlo.
    fun previsualizarSuperior(id:String,n:Int,delta:Float,coordinado:Boolean):Float {
        comenzarPose(n)
        val h=huesos[id] ?: return 0f
        val nombre=PlantillaEsqueleto.nombre(h).orEmpty()
        val e=h.estado(n)
        val cuello=h.padre?.let { huesos[it] }?.takeIf {
            nombre=="Cabeza" && coordinado && PlantillaEsqueleto.nombre(it)=="Cuello"
        }
        fun normal(g:Float)=((g+180f)%360f+360f)%360f-180f
        val inicial=normal(e.giro)
        if(cuello!=null) {
            val ec=cuello.estado(n)
            val nc=normal(ec.giro)
            val total=inicial+nc
            val objetivo=(total+delta).coerceIn(-70f,70f)
            var giroCuello=(nc+(objetivo-total)*.22f).coerceIn(-20f,20f)
            val giroCabeza=(objetivo-giroCuello).coerceIn(-55f,55f)
            giroCuello=(objetivo-giroCabeza).coerceIn(-20f,20f)
            cadena=linkedMapOf(cuello.id to ec.copy(giro=giroCuello),
                h.id to e.copy(giro=giroCabeza))
            invalidar()
            return giroCabeza+giroCuello-total
        }
        val limite=when(nombre) {"Cuello"->20f; "Torso"->45f; else->70f}
        val giro=(inicial+delta).coerceIn(-limite,limite)
        val cambios=linkedMapOf(id to e.copy(giro=giro))
        if(nombre=="Torso" && coordinado) {
            val avance=giro-inicial
            for(hijo in huesos.values) {
                if(hijo.padre!=id) continue
                val nombreHijo=PlantillaEsqueleto.nombre(hijo).orEmpty()
                val factor=when {
                    nombreHijo=="Cuello" || nombreHijo=="Cabeza" -> .12f
                    nombreHijo.startsWith("Hombro ") -> .08f
                    else -> 0f
                }
                if(factor!=0f) {
                    val anterior=hijo.estado(n)
                    cambios[hijo.id]=anterior.copy(giro=anterior.giro+avance*factor)
                }
            }
        }
        cadena=cambios; invalidar()
        return giro-inicial
    }
    fun previsualizarGiroDirecto(id:String,n:Int,x:Float,y:Float):Boolean {
        comenzarPose(n)
        val h=huesos[id] ?: return false
        val e=h.estado(n)
        val p=h.padre?.let { matriz(it,n) } ?: AfinHueso()
        val tx=p.a*(x-p.tx)+p.b*(y-p.ty)-h.x-e.x
        val ty=p.c*(x-p.tx)+p.d*(y-p.ty)-h.y-e.y
        if(hypot(tx,ty)<.001f) return false
        val giro=cercano((atan2(ty,tx)-atan2(h.finY-h.y,h.finX-h.x))*180f/PI.toFloat(),e.giro)
        cadena=mapOf(id to e.copy(giro=giro)); invalidar(); return true
    }
    fun previsualizarIK(id:String,n:Int,x:Float,y:Float):Boolean {
        comenzarPose(n)
        val h=huesos[id] ?: return false
        val nombre=PlantillaEsqueleto.nombre(h) ?: return false
        if(!nombre.startsWith("Antebrazo") && !nombre.startsWith("Pierna")) return false
        val cambios=LinkedHashMap<String,EstadoHueso>()
        if(!resolverExtremo(h,n,x,y,cambios)) return previsualizarGiroDirecto(id,n,x,y)
        cadena=cambios; invalidar(); return true
    }
    // Codo o rodilla: el padre proximal acompaña parcialmente, la extremidad distal flexiona.
    fun previsualizarArticulacion(id:String,n:Int,x:Float,y:Float):Boolean {
        comenzarPose(n)
        val h=huesos[id] ?: return false
        val nombre=PlantillaEsqueleto.nombre(h) ?: return false
        val brazo=nombre.startsWith("Brazo ")
        if(!brazo && !nombre.startsWith("Muslo ")) return false
        val proximal=h.padre?.let { huesos[it] } ?: return previsualizarGiroDirecto(id,n,x,y)
        if(!brazo) {
            if(huesos.values.none { it.padre==id &&
                        PlantillaEsqueleto.nombre(it)?.startsWith("Pierna ")==true }) return previsualizarGiroDirecto(id,n,x,y)
            val lado=nombre.substringAfter("Muslo ")
            val pierna=huesos[h.id.substringBefore(':')+":Pierna "+lado]
            if(pierna==null || pierna.padre!=h.id) return previsualizarGiroDirecto(id,n,x,y)
            return previsualizarRodilla(h,pierna,n,x,y)
        }
        val lado=nombre.substringAfter("Brazo ")
        val antebrazo=huesos[h.id.substringBefore(':')+":Antebrazo "+lado]
        if(antebrazo==null || antebrazo.padre!=h.id ||
            PlantillaEsqueleto.nombre(proximal)!="Hombro "+lado) return previsualizarGiroDirecto(id,n,x,y)
        return previsualizarCodo(h,antebrazo,proximal,n,x,y)
    }

    // Codo directo, con acompañamiento moderado del hombro.
    // La muñeca sigue parcialmente al codo: el brazo no se comporta como
    // una pierna apoyada en el suelo. Ambos lados usan el mismo cálculo.
    private fun previsualizarCodo(brazo:HuesoBract,antebrazo:HuesoBract,hombro:HuesoBract,
                                  n:Int,x:Float,y:Float):Boolean {
        val e=brazo.estado(n); val ea=antebrazo.estado(n); val eh=hombro.estado(n)
        val mb=matriz(brazo.id,n)
        val ma=matriz(antebrazo.id,n)
        val sx=mb.x(brazo.x,brazo.y); val sy=mb.y(brazo.x,brazo.y)
        val cx=mb.x(brazo.finX,brazo.finY); val cy=mb.y(brazo.finX,brazo.finY)
        val wx=ma.x(antebrazo.finX,antebrazo.finY)
        val wy=ma.y(antebrazo.finX,antebrazo.finY)
        if(hypot(x-sx,y-sy)<.001f || hypot(cx-sx,cy-sy)<.001f) return false
        val rad=180f/PI.toFloat()
        val delta=cercano((atan2(y-sy,x-sx)-atan2(cy-sy,cx-sx))*rad,0f)
        val cambios=linkedMapOf(hombro.id to eh.copy(giro=eh.giro+(delta*.18f).coerceIn(-18f,18f)))
        cadena=cambios; invalidar()
        val padre=matriz(hombro.id,n)
        val tx=padre.a*(x-padre.tx)+padre.b*(y-padre.ty)-brazo.x-e.x
        val ty=padre.c*(x-padre.tx)+padre.d*(y-padre.ty)-brazo.y-e.y
        val a0=atan2(antebrazo.y-brazo.y,antebrazo.x-brazo.x)
        val b0=atan2(antebrazo.finY-antebrazo.y,antebrazo.finX-antebrazo.x)
        val giro=if(hypot(tx,ty)<.001f) e.giro else cercano((atan2(ty,tx)-a0)*rad,e.giro)
        cambios[brazo.id]=e.copy(giro=giro)
        cadena=cambios; invalidar()
        val p=matriz(brazo.id,n)
        val nx=p.x(antebrazo.x,antebrazo.y)
        val ny=p.y(antebrazo.x,antebrazo.y)
        val objetivoX=wx+(nx-cx)*.55f
        val objetivoY=wy+(ny-cy)*.55f
        val dx=p.a*(objetivoX-p.tx)+p.b*(objetivoY-p.ty)-antebrazo.x-ea.x
        val dy=p.c*(objetivoX-p.tx)+p.d*(objetivoY-p.ty)-antebrazo.y-ea.y
        val reposo=(b0-a0)*rad
        val espejo=if(PlantillaEsqueleto.nombre(antebrazo)=="Antebrazo Izq") -1f else 1f
        val inicial=espejo*cercano(espejo*(reposo+ea.giro),0f)
        val flex=if(hypot(dx,dy)<.001f) inicial
        else espejo*cercano(espejo*(atan2(dy,dx)-a0)*rad,0f)
        cambios[antebrazo.id]=ea.copy(giro=cercano(flex.coerceIn(-155f,155f)-reposo,ea.giro))
        cadena=cambios; invalidar(); return true
    }
    // La rodilla es un objetivo directo. Puede cruzar ambos lados de la
    // pierna; el tobillo acompaña sin imponer el sentido fijo del IK distal.
    private fun previsualizarRodilla(muslo:HuesoBract,pierna:HuesoBract,n:Int,x:Float,y:Float):Boolean {
        val e=muslo.estado(n)
        val ec=pierna.estado(n)
        val m=matriz(pierna.id,n)
        val tobilloX=m.x(pierna.finX,pierna.finY)
        val tobilloY=m.y(pierna.finX,pierna.finY)
        val lado=PlantillaEsqueleto.nombre(pierna)?.substringAfter("Pierna ").orEmpty()
        val pie=huesos.values.firstOrNull { it.padre==pierna.id &&
                PlantillaEsqueleto.nombre(it)=="Pie "+lado }
        val angPie=pie?.let { matriz(it.id,n) }?.let { atan2(it.b,it.a)*180f/PI.toFloat() }
        val p=muslo.padre?.let { matriz(it,n) } ?: AfinHueso()
        val tx=p.a*(x-p.tx)+p.b*(y-p.ty)-muslo.x-e.x
        val ty=p.c*(x-p.tx)+p.d*(y-p.ty)-muslo.y-e.y
        if(hypot(tx,ty)<.001f) return false
        val rad=180f/PI.toFloat()
        val a0=atan2(pierna.y-muslo.y,pierna.x-muslo.x)
        val b0=atan2(pierna.finY-pierna.y,pierna.finX-pierna.x)
        val giro=cercano((atan2(ty,tx)-a0)*rad,e.giro)
        val cambios=linkedMapOf(muslo.id to e.copy(giro=giro))
        cadena=cambios; invalidar()
        val padre=matriz(muslo.id,n)
        val dx=padre.a*(tobilloX-padre.tx)+padre.b*(tobilloY-padre.ty)-pierna.x-ec.x
        val dy=padre.c*(tobilloX-padre.tx)+padre.d*(tobilloY-padre.ty)-pierna.y-ec.y
        val reposo=(b0-a0)*rad
        // La derecha conserva su cálculo. La izquierda usa el mismo
        // cálculo angular en coordenadas reflejadas, no otra regla de flexión.
        val espejo=if(PlantillaEsqueleto.nombre(pierna)=="Pierna Izq") -1f else 1f
        val inicial=espejo*cercano(espejo*(reposo+ec.giro),0f)
        val flex=if(hypot(dx,dy)<.001f) inicial
        else espejo*cercano(espejo*(atan2(dy,dx)-a0)*rad,0f)
        cambios[pierna.id]=ec.copy(giro=cercano(flex.coerceIn(-150f,150f)-reposo,ec.giro))
        cadena=cambios; invalidar()
        if(pie!=null && angPie!=null) {
            val mp=matriz(pierna.id,n)
            val ep=pie.estado(n)
            cambios[pie.id]=ep.copy(giro=cercano(angPie-atan2(mp.b,mp.a)*rad,ep.giro))
        }
        cadena=cambios; invalidar(); return true
    }

    fun previsualizarAgachamientoCabeza(id:String,n:Int,dy:Float):Boolean {
        var h=huesos[id] ?: return false
        while(PlantillaEsqueleto.nombre(h)!="Cadera") {
            h=h.padre?.let { huesos[it] } ?: return false
        }
        return previsualizarCadera(h.id,n,0f,dy)
    }

    // Mantiene los tobillos en la posición inicial del fotograma mientras se arrastra la cadera.
    fun previsualizarCadera(id:String,n:Int,dx:Float,dy:Float):Boolean {
        comenzarPose(n)
        val raiz=huesos[id] ?: return false
        if(PlantillaEsqueleto.nombre(raiz)!="Cadera") return false
        if(raiz.padre!=null) {
            val p=matriz(raiz.padre!!,n)
            val e=raiz.estado(n)
            cadena=mapOf(id to e.copy(x=e.x+p.a*dx+p.b*dy,y=e.y+p.c*dx+p.d*dy))
            invalidar(); return true
        }
        val piernas=huesos.values.filter { it.id.substringBefore(':')==id.substringBefore(':') &&
                PlantillaEsqueleto.nombre(it)?.startsWith("Pierna ")==true }
        if(piernas.size!=2) {
            val e=raiz.estado(n)
            cadena=mapOf(id to e.copy(x=e.x+dx,y=e.y+dy))
            invalidar(); return true
        }
        val apoyos=piernas.map { h ->
            val m=matriz(h.id,n); Triple(h,m.x(h.finX,h.finY),m.y(h.finX,h.finY))
        }
        val pies=apoyos.mapNotNull { (h,_,_) ->
            huesos.values.firstOrNull { it.padre==h.id && PlantillaEsqueleto.nombre(it)?.startsWith("Pie ")==true }
        }.associateWith { h -> val m=matriz(h.id,n); atan2(m.b,m.a)*180f/PI.toFloat() }
        val e=raiz.estado(n)
        // No sobrepasar la distancia alcanzable de ninguna pierna.
        var factor=1f
        for((h,fx,fy) in apoyos) {
            val muslo=h.padre?.let { huesos[it] } ?: run {
                cadena=mapOf(id to e.copy(x=e.x+dx,y=e.y+dy))
                invalidar(); return true
            }
            val m=matriz(muslo.id,n)
            val sx=m.x(muslo.x,muslo.y); val sy=m.y(muslo.x,muslo.y)
            val alcance=hypot(h.x-muslo.x,h.y-muslo.y)+hypot(h.finX-h.x,h.finY-h.y)
            val vx=sx-fx; val vy=sy-fy
            val a=dy*dy
            if(a>0.0001f) {
                val b=vy*dy
                val c=vx*vx+vy*vy-alcance*alcance
                if(hypot(vx,vy+dy)>alcance)
                    factor=minOf(factor,((-b+sqrt((b*b-a*c).coerceAtLeast(0f)))/a).coerceIn(0f,1f))
                val l1=hypot(h.x-muslo.x,h.y-muslo.y)
                val l2=hypot(h.finX-h.x,h.finY-h.y)
                val minimo=sqrt((l1*l1+l2*l2+2f*l1*l2*cos(limiteFlexion(h)*PI.toFloat()/180f)).coerceAtLeast(0f))
                val cm=vx*vx+vy*vy-minimo*minimo
                val disc=b*b-a*cm
                if(b<0f && cm>=0f && disc>=0f) {
                    val entrada=(-b-sqrt(disc))/a
                    if(entrada in 0f..1f) factor=minOf(factor,entrada)
                }
            }
        }
        // Desplazamiento lateral libre: los apoyos acompañan en X; en Y
        // se conservan mientras la longitud de las piernas lo permita.
        val anchoPelvis=hypot(raiz.finX-raiz.x,raiz.finY-raiz.y).coerceAtLeast(2f)
        val giro=(e.giro+dx*12f/anchoPelvis).coerceIn(-15f,15f)
        val cambios=linkedMapOf(id to e.copy(x=e.x+dx,y=e.y+dy*factor,giro=giro))
        cadena=cambios; invalidar()
        for((h,fx,fy) in apoyos) {
            if(!resolverExtremo(h,n,fx+dx,fy,cambios)) {
                comenzarPose(n)
                cadena=mapOf(id to e.copy(x=e.x+dx,y=e.y+dy))
                invalidar(); return true
            }
            cadena=cambios; invalidar()
        }
        for((pie,angulo) in pies) {
            val padre=pie.padre?.let { matriz(it,n) } ?: continue
            val ePie=pie.estado(n)
            cambios[pie.id]=ePie.copy(giro=cercano(angulo-atan2(padre.b,padre.a)*180f/PI.toFloat(),ePie.giro))
        }
        acompanarBrazosAgachamiento(raiz,n,piernas,cambios)
        cadena=cambios; invalidar()
        return true
    }
    // Acompañamiento aditivo, exclusivamente al mover la cadera en Y.
    // No crea vínculos ni restricciones permanentes: se puede editar cada brazo
    // después y la próxima acción parte de esa nueva pose.
    private fun acompanarBrazosAgachamiento(raiz:HuesoBract,n:Int,
                                            piernas:List<HuesoBract>,cambios:MutableMap<String,EstadoHueso>) {
        val anterior=raiz.estado(n)
        val nuevo=cambios[raiz.id] ?: return
        val dy=nuevo.y-anterior.y
        if(abs(dy)<.001f) return
        val grupo=raiz.id.substringBefore(':')
        for(pierna in piernas) {
            val lado=PlantillaEsqueleto.nombre(pierna)?.substringAfter("Pierna ") ?: continue
            val muslo=pierna.padre?.let { huesos[it] } ?: continue
            val brazo=huesos["$grupo:Brazo $lado"] ?: continue
            val antebrazo=huesos["$grupo:Antebrazo $lado"] ?: continue
            val hombro=huesos["$grupo:Hombro $lado"] ?: continue
            if(brazo.padre!=hombro.id || antebrazo.padre!=brazo.id) continue
            val largo=hypot(pierna.x-muslo.x,pierna.y-muslo.y)+
                    hypot(pierna.finX-pierna.x,pierna.finY-pierna.y)
            if(largo<2f || !largo.isFinite()) continue
            val profundidad=(dy/largo).coerceIn(-1f,1f)
            val reposo=(atan2(pierna.finY-pierna.y,pierna.finX-pierna.x)-
                    atan2(pierna.y-muslo.y,pierna.x-muslo.x))*180f/PI.toFloat()
            val antes=abs(cercano(reposo+pierna.estado(n).giro,0f))
            val despues=abs(cercano(reposo+(cambios[pierna.id] ?: pierna.estado(n)).giro,0f))
            val flexion=((despues-antes)/150f).coerceIn(-1f,1f)
            val avance=(profundidad*.75f+flexion*.25f).coerceIn(-1f,1f)
            val pie=huesos["$grupo:Pie $lado"]
            val direccion=if(pie!=null && abs(pie.finX-pie.x)>.001f)
                if(pie.finX>pie.x) -1f else 1f
            else if(lado=="Izq") 1f else -1f
            val eb=brazo.estado(n); val ea=antebrazo.estado(n)
            cambios[brazo.id]=eb.copy(giro=eb.giro+direccion*avance*44f)
            cambios[antebrazo.id]=ea.copy(giro=ea.giro-direccion*avance*30f)
        }
    }
    private fun grupoPose():List<HuesoBract> {
        val h=activo() ?: return huesos.values.toList()
        val pref=h.id.substringBefore(':')
        return if(':' in h.id) huesos.values.filter { it.id.substringBefore(':')==pref } else listOf(h)
    }
    fun puntosPose():Set<Int> = grupoPose().flatMapTo(sortedSetOf<Int>()) { it.claves.keys }
    fun fijarPose(n:Int):Boolean {
        val grupo=grupoPose()
        if(grupo.isEmpty()) return false
        val estados=grupo.map { it to it.estado(n) }
        for((h,e) in estados) {
            if(h.claves.isEmpty() && n>0) h.claves[0]=EstadoHueso()
            h.claves[n]=e
        }
        invalidar(); return true
    }
    fun completarPies():Boolean {
        var cambio=false
        for(h in huesos.values.toList()) {
            val nombre=PlantillaEsqueleto.nombre(h) ?: continue
            if(!nombre.startsWith("Pierna ") || huesos.size>=64) continue
            val lado=nombre.substringAfter("Pierna ")
            val id=h.id.substringBefore(':')+":Pie "+lado
            if(id in huesos) continue
            val largo=hypot(h.finX-h.x,h.finY-h.y)*.42f
            if(largo<2f) continue
            val signo=if(lado=="Izq") -1f else 1f
            huesos[id]=HuesoBract(id,TipoHueso.CUERPO,h.finX,h.finY,h.finX+signo*largo,h.finY,h.id)
            cambio=true
        }
        if(cambio) invalidar()
        return cambio
    }
    fun ikVinculado():Boolean = cadena.keys.any { afectaCapas(it) }
    fun confirmarIK(n:Int):Boolean {
        if(cadena.isEmpty()) return false
        for((id,e) in cadena) {
            val h=huesos[id] ?: continue
            if(h.claves.isEmpty() && n>0) h.claves[0]=EstadoHueso()
            h.claves[n]=e
        }
        cadena=emptyMap(); provisional=null; invalidar(); return true
    }
    fun guardar(n: Int,e: EstadoHueso) {
        val h=activo() ?: return
        if(h.claves.isEmpty() && n>0) h.claves[0]=EstadoHueso()
        h.claves[n]=e; provisional=null; invalidar()
    }
    fun borrarClave(n: Int): Boolean {
        val h=activo() ?: return false
        val ok=h.claves.remove(n)!=null; invalidar(); return ok
    }
    fun matriz(id: String,n: Int): AfinHueso {
        if(cacheN!=n) { cacheN=n; cache.clear() }
        cache[id]?.let { return it }
        val h=huesos[id] ?: return AfinHueso()
        val local=AfinHueso.local(h,estado(h,n))
        val r=h.padre?.let { matriz(it,n).unir(local) } ?: local
        cache[id]=r; return r
    }
    fun vinculado(capa: String) = huesos.values.any { it.capa==capa } || deformacion.contiene(capa)
    fun vinculadoMalla(capa: String) = deformacion.contiene(capa)
    fun malla(capa: String,n: Int): PoseMallaRig? = deformacion.pose(capa,this,n)
    /** Claves de todos los huesos que mueven una capa con malla. */
    fun clavesMalla(capa: String): Set<Int> = deformacion.ids(capa).flatMapTo(LinkedHashSet()) { clavesJerarquia(it) }
    fun pose(capa: String,n: Int,w: Int,h: Int): PoseClaveBract? {
        // Una capa con malla no se transforma entera: la deformación va aparte.
        if(deformacion.contiene(capa) && huesos.values.none { it.capa==capa }) return PoseClaveBract()
        val bone=huesos.values.firstOrNull { it.capa==capa } ?: return null
        val m=matriz(bone.id,n); val cx=w/2f; val cy=h/2f
        return PoseClaveBract(x=m.x(cx,cy)-cx,y=m.y(cx,cy)-cy,
            giro=(atan2(m.b,m.a)*180f/PI.toFloat()),
            escalaX=hypot(m.a,m.b),escalaY=hypot(m.c,m.d))
    }
    fun desplazar(n: Int,eliminar: Boolean) {
        for(h in huesos.values) {
            val copia=h.claves.toMap(); h.claves.clear()
            for((i,e) in copia) if(!eliminar || i!=n) h.claves[if(i>=n) i+(if(eliminar) -1 else 1) else i]=e
        }
        deformacion.desplazar(n,eliminar)
        invalidar()
    }
    fun json()=JSONArray().apply { for(h in huesos.values) put(JSONObject()
        .put("id",h.id).put("tipo",h.tipo.name).put("x",h.x.toDouble()).put("y",h.y.toDouble())
        .put("fx",h.finX.toDouble()).put("fy",h.finY.toDouble()).put("padre",h.padre ?: "")
        .put("capa",h.capa ?: "").put("claves",JSONArray().apply {
            for((n,e) in h.claves) put(e.json().put("n",n))
        })) }
    fun cargar(a: JSONArray?, cantidad: Int) {
        huesos.clear(); seleccionado=null; provisional=null; cadena=emptyMap(); deformacion.limpiar()
        if(a!=null) for(i in 0 until minOf(a.length(),64)) {
            val o=a.optJSONObject(i) ?: continue
            val id=o.optString("id"); if(id.isBlank() || id in huesos) continue
            val tipo=runCatching { TipoHueso.valueOf(o.optString("tipo")) }.getOrNull() ?: continue
            val h=HuesoBract(id,tipo,o.optDouble("x",0.0).toFloat(),o.optDouble("y",0.0).toFloat(),
                o.optDouble("fx",0.0).toFloat(),o.optDouble("fy",0.0).toFloat(),capa=o.optString("capa").takeIf { it.isNotBlank() })
            val k=o.optJSONArray("claves")
            if(k!=null) for(j in 0 until minOf(k.length(),cantidad)) {
                val v=k.optJSONObject(j) ?: continue; val n=v.optInt("n",-1)
                if(n in 0 until cantidad) h.claves[n]=EstadoHueso.leer(v)
            }
            huesos[id]=h
        }
        // Validar enlaces y ciclos sin alterar las claves cargadas.
        if(a!=null) for(i in 0 until minOf(a.length(),64)) {
            val o=a.optJSONObject(i) ?: continue; val h=huesos[o.optString("id")] ?: continue
            val padre=o.optString("padre"); if(padre==h.id || huesos[padre]?.tipo!=TipoHueso.CUERPO) continue
            var p: String?=padre; var ciclo=false
            while(p!=null) { if(p==h.id) { ciclo=true; break }; p=huesos[p]?.padre }
            if(!ciclo) h.padre=padre
        }
        invalidar()
    }
}



