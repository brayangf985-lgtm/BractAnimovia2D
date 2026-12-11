



package com.example.bractanimovia2d

import android.graphics.*
import android.view.MotionEvent
import kotlin.math.*

/** Solo edición de la geometría de reposo. No interviene en la animación. */
internal class AjusteEsqueleto(private val motor: MotorHuesos, private val d: Float) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val inversa = Matrix()
    private var original: Map<String,HuesoBract>? = null
    private var zona = RectF()
    private var inicio = PointF()
    private var control = -1
    var individual = false
        private set
    var ocupado = false
        private set
    private var cambio = false
    private var fin = false
    private var hueso: String? = null

    fun reiniciar() { individual = false }
    private fun grupo(): List<HuesoBract> {
        val h = motor.activo() ?: return emptyList()
        val ids = motor.rama(h.id).toMutableSet()
        val pref = h.id.substringBefore(':')
        if (':' in h.id) ids.addAll(motor.huesos.keys.filter { it.startsWith("$pref:") })
        // Incluir controles conectados al personaje, sin afectar otros grupos.
        for (id in ids.toList()) ids.addAll(motor.rama(id))
        return motor.huesos.values.filter { it.id in ids }
    }
    private fun seguro(g: List<HuesoBract>): Boolean {
        val ids = g.map { it.id }.toSet()
        return g.isNotEmpty() && motor.deformacion.permiteAjuste(ids) && g.all {
            it.padre == null || it.padre in ids }
    }
    private fun limites(g: List<HuesoBract>): RectF {
        val r = RectF(Float.MAX_VALUE,Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE)
        for(h in g) {
            r.left=minOf(r.left,h.x,h.finX); r.top=minOf(r.top,h.y,h.finY)
            r.right=maxOf(r.right,h.x,h.finX); r.bottom=maxOf(r.bottom,h.y,h.finY)
        }
        if(r.width()<2f) { r.left-=1f; r.right+=1f }
        if(r.height()<2f) { r.top-=1f; r.bottom+=1f }
        return r
    }
    private fun puntos(r: RectF) = floatArrayOf(r.left,r.top,r.centerX(),r.top,r.right,r.top,
        r.right,r.centerY(),r.right,r.bottom,r.centerX(),r.bottom,r.left,r.bottom,r.left,r.centerY(),r.centerX(),r.centerY())
    private fun punto(m: Matrix,x: Float,y: Float): PointF {
        val a=floatArrayOf(x,y); m.mapPoints(a); return PointF(a[0],a[1])
    }
    private fun etiqueta(c:Canvas,s:String,x:Float,y:Float) {
        p.style=Paint.Style.FILL; p.textSize=12*d; p.textAlign=Paint.Align.CENTER
        val w=p.measureText(s)/2+7*d
        c.drawRoundRect(x-w,y-15*d,x+w,y+5*d,5*d,5*d,p.apply { color=0xEE252B31.toInt() })
        p.color=Color.WHITE; c.drawText(s,x,y,p)
    }
    fun dibujar(c:Canvas,m:Matrix) {
        val g=grupo(); if(g.isEmpty()) return
        val h=motor.activo() ?: return
        if(individual) {
            val a=punto(m,h.x,h.y); val b=punto(m,h.finX,h.finY)
            p.color=0xFF59D8C5.toInt(); p.strokeWidth=2*d; p.style=Paint.Style.STROKE
            c.drawLine(a.x,a.y,b.x,b.y,p)
            c.drawCircle(a.x,a.y,8*d,p); c.drawCircle(b.x,b.y,8*d,p)
            etiqueta(c,"Ajustar hueso · arrastra extremos",(a.x+b.x)/2,(a.y+b.y)/2-18*d)
            return
        }
        val a=puntos(limites(g)); m.mapPoints(a)
        p.color=0xFF59D8C5.toInt(); p.style=Paint.Style.STROKE; p.strokeWidth=1.5f*d
        for(i in 0..7) { val j=(i+1)%8; c.drawLine(a[i*2],a[i*2+1],a[j*2],a[j*2+1],p) }
        for(i in 0..8) {
            val x=a[i*2]; val y=a[i*2+1]; val s=5*d
            p.style=Paint.Style.FILL; p.color=0xFF25343A.toInt()
            c.drawRoundRect(x-s,y-s,x+s,y+s,2*d,2*d,p)
            p.style=Paint.Style.STROKE; p.color=0xFF86F2DC.toInt()
            c.drawRoundRect(x-s,y-s,x+s,y+s,2*d,2*d,p)
        }
        etiqueta(c,"Tamaño · toca un hueso para ajustar",a[2],a[3]-12*d)
    }
    private fun cercano(x:Float,y:Float,m:Matrix): HuesoBract? {
        var mejor:HuesoBract?=null; var dist=18*d
        for(h in motor.huesos.values) {
            if(h.tipo!=TipoHueso.CUERPO) continue
            val a=punto(m,h.x,h.y); val b=punto(m,h.finX,h.finY)
            val dx=b.x-a.x; val dy=b.y-a.y
            val t=(((x-a.x)*dx+(y-a.y)*dy)/(dx*dx+dy*dy).coerceAtLeast(1f)).coerceIn(0f,1f)
            val dd=hypot(x-a.x-t*dx,y-a.y-t*dy)
            if(dd<dist) { dist=dd; mejor=h }
        }
        return mejor
    }
    fun tocar(e:MotionEvent,m:Matrix,aviso:(String)->Unit,seleccion:()->Unit,
              guardar:(Map<String,HuesoBract>)->Unit,salir:()->Unit):Boolean {
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                ocupado=true; cambio=false; control=-1; original=null
                if(!m.invert(inversa)) return true
                inicio=punto(inversa,e.x,e.y)
                val g=grupo()
                if(g.isNotEmpty() && !individual) {
                    zona=limites(g)
                    val a=puntos(zona); m.mapPoints(a)
                    var distancia=13*d
                    for(i in 0..8) {
                        val dd=hypot(e.x-a[i*2],e.y-a[i*2+1])
                        if(dd<distancia) { distancia=dd; control=i }
                    }
                }
                if(control<0) {
                    val activo=motor.activo()
                    val h=if(individual && activo!=null && run {
                            val a=punto(m,activo.x,activo.y); val b=punto(m,activo.finX,activo.finY)
                            minOf(hypot(e.x-a.x,e.y-a.y),hypot(e.x-b.x,e.y-b.y))<=14*d
                        }) activo else cercano(e.x,e.y,m)
                    if(h==null) { control=-2; return true }
                    if(!individual || motor.seleccionado!=h.id) {
                        val mismo=g.any { it.id==h.id }
                        motor.seleccionado=h.id; individual=mismo; seleccion()
                        return true
                    }
                    val a=punto(m,h.x,h.y); val b=punto(m,h.finX,h.finY)
                    fin=hypot(e.x-b.x,e.y-b.y)<hypot(e.x-a.x,e.y-a.y)
                    hueso=h.id; control=9
                }
                if(!seguro(grupo())) { aviso("Este enlace requiere una vinculación en reposo para ajustar el esqueleto"); control=-1; return true }
                original=motor.copiaEdicion()
            }
            MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP -> {
                val antes=original
                if(antes!=null && control>=0) {
                    val q=punto(inversa,e.x,e.y); val dx=q.x-inicio.x; val dy=q.y-inicio.y
                    if(dx!=0f || dy!=0f || cambio) {
                        val ids=grupo().map { it.id }
                        // Cada actualización parte de la misma geometría, sin deriva acumulativa.
                        for(id in ids) antes[id]?.let { motor.huesos[id]=it }
                        motor.invalidar()
                        if(control==9) {
                            hueso?.let { motor.ajustarArticulacion(it,fin,dx,dy) }
                        } else {
                            val izq=control in listOf(0,6,7); val der=control in listOf(2,3,4)
                            val arriba=control in listOf(0,1,2); val abajo=control in listOf(4,5,6)
                            val ax=if(izq) zona.right else zona.left
                            val ay=if(arriba) zona.bottom else zona.top
                            var sx=if(izq) 1-dx/zona.width() else if(der) 1+dx/zona.width() else 1f
                            var sy=if(arriba) 1-dy/zona.height() else if(abajo) 1+dy/zona.height() else 1f
                            if((izq||der)&&(arriba||abajo)) {
                                val k=if(abs(sx-1)>abs(sy-1)) sx else sy; sx=k; sy=k
                            }
                            sx=sx.coerceIn(.15f,5f); sy=sy.coerceIn(.15f,5f)
                            fun x(v:Float)=if(control==8) v+dx else ax+(v-ax)*sx
                            fun y(v:Float)=if(control==8) v+dy else ay+(v-ay)*sy
                            val nuevos=ids.mapNotNull { antes[it] }.map { it.copy(x=x(it.x),y=y(it.y),finX=x(it.finX),finY=y(it.finY)) }
                            if(nuevos.all { hypot(it.finX-it.x,it.finY-it.y)>=2f }) for(h in nuevos) motor.huesos[h.id]=h
                        }
                        motor.invalidar(); cambio=antes!=motor.huesos
                    }
                }
                if(e.actionMasked==MotionEvent.ACTION_UP) {
                    if(control==-2) { individual=false; salir() }
                    if(cambio && antes!=null) {
                        val ids=grupo().map { it.id }.toSet()
                        motor.deformacion.actualizarReposo(motor,ids)
                        guardar(antes)
                    }
                    original=null; ocupado=false
                }
            }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN -> {
                original?.let { a -> for((id,h) in a) if(id in motor.huesos) motor.huesos[id]=h; motor.invalidar() }
                original=null; ocupado=e.actionMasked==MotionEvent.ACTION_POINTER_DOWN; control=-1
            }
        }
        return true
    }
}
