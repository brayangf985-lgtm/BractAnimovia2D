package com.example.bractanimovia2d

import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import kotlin.math.*

/** Superposición de edición, nunca forma parte del dibujo ni del MP4. */
internal class PanelHuesos(private val vista: View, private val tiempo: LineaTiempo) {
    private val motor get()=tiempo.motorHuesos
    private val ajuste by lazy { AjusteEsqueleto(motor,d) }
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val labels=arrayOf("●","＋","▶","⚙","◆","⋯","☺")
    private var facial=false
    private var inicioBoton=0L
    private var pendientePreview=false
    private val preview=Runnable { pendientePreview=false; if(gesto && modo!=1) { if(ik) {
        if(motor.ikVinculado()) tiempo.mostrarPoseEsqueleto() else vista.invalidate()
    } else {
        val h=motor.activo()
        if(h!=null && motor.afectaCapas(h.id)) tiempo.previsualizarHueso(actual)
        else { motor.previsualizar(actual,nGesto); vista.invalidate() }
    } } }
    private fun cancelarPreview() { vista.removeCallbacks(preview); pendientePreview=false }
    private fun visible(h:HuesoBract)=if(facial) h.tipo!=TipoHueso.CUERPO else h.tipo==TipoHueso.CUERPO
    private val r=RectF()
    private val puntos=FloatArray(4)
    private val inv=Matrix()
    private var abierto=false
    private var mostrarMalla=false
    fun mallaVisible():Boolean = mostrarMalla
    private var modo=0 // 0 seleccionar/rotar, 1 crear, 2 trasladar
    private var tipo=TipoHueso.CUERPO
    private var boton=-1
    private var gesto=false
    private var descartando=false
    private var nGesto=-1
    private var inicioX=0f; private var inicioY=0f
    private var movido=false
    private var sobrePapelera=false
    private var recolocar=false
    private var vinculoPendiente=false
    private var extremoAjuste=false
    private var ik=false
    private var coordinado=true
    private var idObjetivoIK:String?=null
    private var tipoPose=0 // 1 extremo, 2 articulación, 3 cadera, 4 mano/pie, 5 superior, 6 giro del pie
    private var gestoCabeza=0 // 0 sin decidir, 1 giro, 2 agachamiento
    private var giroSuperior=0f
    private var ultimoSuperiorX=0f
    private var ultimoSuperiorY=0f
    private var escalaSuperior=1f
    private var ejeSuperiorX=1f
    private var ejeSuperiorY=0f
    private var objetivoDX=0f; private var objetivoDY=0f
    private val centroControl=FloatArray(2)
    private var ultimoX=0f; private var ultimoY=0f
    private val forma=Path()
    // Degradados unitarios reutilizados: volumen 2D sin bitmaps ni motor 3D.
    private val oroHueso: android.graphics.LinearGradient = android.graphics.LinearGradient(-1f,0f,1f,0f,
        intArrayOf(0xFFC19A3A.toInt(),0xFFF5D983.toInt(),0xFFD0AA48.toInt()),
        floatArrayOf(0f,0.44f,1f),android.graphics.Shader.TileMode.CLAMP)
    private val matrizOro=Matrix()
    private val valoresOro=FloatArray(9)
    private val pinturaOro=Paint(Paint.ANTI_ALIAS_FLAG)
    private fun dibujarDiamante(c:Canvas,ancho:Float,ux:Float,uy:Float,x:Float,y:Float,seleccionado:Boolean,visible:Boolean) {
        val q=pinturaOro
        q.setShader(null)
        q.setStrokeJoin(Paint.Join.ROUND)
        if(seleccionado && visible) {
            q.style=Paint.Style.STROKE
            q.color=0x19FFE39A; q.strokeWidth=10f*d; c.drawPath(forma,q)
            q.color=0x40FFE39A; q.strokeWidth=4f*d; c.drawPath(forma,q)
        }
        q.style=Paint.Style.FILL
        if(!visible) {
            q.color=0x257F8A91
        } else {
            valoresOro[0]=-uy*ancho; valoresOro[1]=ux; valoresOro[2]=x
            valoresOro[3]=ux*ancho; valoresOro[4]=uy; valoresOro[5]=y
            valoresOro[6]=0f; valoresOro[7]=0f; valoresOro[8]=1f
            matrizOro.setValues(valoresOro); oroHueso.setLocalMatrix(matrizOro)
            q.color=Color.WHITE; q.setShader(oroHueso)
        }
        c.drawPath(forma,q); q.setShader(null)
    }
    private fun dibujarAnillo(c:Canvas,x:Float,y:Float,radio:Float,seleccionado:Boolean) {
        val q=pinturaOro
        q.setShader(null); q.style=Paint.Style.FILL
        if(seleccionado) {
            q.color=0x20FFE39A; c.drawCircle(x,y,radio+6f*d,q)
            q.color=0x38FFE39A; c.drawCircle(x,y,radio+3f*d,q)
        }
        // Anillo fino y punto central: sin reflejo esférico.
        q.color=0xFF34312C.toInt()
        c.drawCircle(x,y,radio,q)
        q.style=Paint.Style.STROKE
        q.strokeWidth=minOf(1.3f*d,radio*.35f)
        q.color=0xFFE7C66E.toInt()
        c.drawCircle(x,y,radio-q.strokeWidth*.5f,q)
        q.style=Paint.Style.FILL
        q.color=0xFFF5DF9E.toInt()
        c.drawCircle(x,y,radio*.34f,q)
    }
    private val papelera=RectF()
    private val barraPose=RectF()
    private var arrastrePose=false
    private var destinoPose=-1
    private var toqueClave=false
    private fun zonaPose() {
        barraPose.set(52f*d,vista.height-42f*d,vista.width-6f*d,vista.height-6f*d)
    }
    private fun visibleBarra()=abierto && modo==0 && motor.huesos.isNotEmpty() && vista.width>190f*d && !tiempo.enReproduccion
    private fun inicioBarra()=barraPose.left+12f*d
    private fun finBarra()=barraPose.right-48f*d
    private fun framePose(x:Float):Int {
        val total=tiempo.cantidadFotogramasObjeto().coerceAtLeast(1)
        return (((x-inicioBarra())/(finBarra()-inicioBarra()).coerceAtLeast(1f)).coerceIn(0f,1f)*(total-1)).roundToInt()
    }
    private fun dibujarBarraPose(c:Canvas) {
        zonaPose()
        p.style=Paint.Style.FILL; p.color=0xED252B31.toInt()
        c.drawRoundRect(barraPose,8f*d,8f*d,p)
        val a=inicioBarra(); val b=finBarra(); val y=barraPose.bottom-10f*d
        val total=tiempo.cantidadFotogramasObjeto().coerceAtLeast(1)
        val n=if(arrastrePose && destinoPose>=0) destinoPose else tiempo.fotogramaObjetoActual()
        p.color=0xFF687681.toInt(); p.strokeWidth=2f*d; c.drawLine(a,y,b,y,p)
        val claves=motor.puntosPose()
        for(k in claves) if(k in 0 until total) {
            val x=a+(b-a)*k/(total-1).coerceAtLeast(1)
            p.color=0xFFCA9AFF.toInt()
            forma.reset(); forma.moveTo(x,y-4*d); forma.lineTo(x+4*d,y); forma.lineTo(x,y+4*d); forma.lineTo(x-4*d,y); forma.close()
            c.drawPath(forma,p)
        }
        val x=a+(b-a)*n.coerceIn(0,total-1)/(total-1).coerceAtLeast(1)
        p.color=Color.WHITE; c.drawCircle(x,y,5.5f*d,p)
        p.textSize=10f*d; p.textAlign=Paint.Align.LEFT
        c.drawText("Poses  ·  ${n+1}/$total",a,barraPose.top+12f*d,p)
        p.color=0xFFCA9AFF.toInt(); p.textSize=20f*d; p.textAlign=Paint.Align.CENTER
        c.drawText("◆+",barraPose.right-21f*d,barraPose.centerY()+6f*d,p)
    }
    private var x0=0f; private var y0=0f; private var x1=0f; private var y1=0f
    private var base=EstadoHueso()
    private var actual=EstadoHueso()
    private var padreInv=AfinHueso()
    private val d get()=vista.resources.displayMetrics.density
    private fun compacto()=vista.height < 60f*d+7*32f*d+6f*d
    private fun lado()=minOf(42f*d,(vista.height-60f*d-6f*d)/(if(compacto()) 1f else 7f)).coerceAtLeast(0f)
    private fun top()=60f*d
    private fun aviso(t:String) = Toast.makeText(vista.context,t,Toast.LENGTH_SHORT).show()
    private fun nombre(h:HuesoBract) = PlantillaEsqueleto.nombre(h) ?: "${h.tipo.name.lowercase().replaceFirstChar { it.uppercase() }} ${motor.huesos.keys.indexOf(h.id)+1}"
    private fun zonaPapelera() {
        val s=minOf(52f*d,vista.height*0.26f,vista.width*0.26f)
        papelera.set(6f*d,vista.height-s-6f*d,6f*d+s,vista.height-6f*d)
    }
    private fun dibujarPapelera(c:Canvas) {
        zonaPapelera()
        p.style=Paint.Style.FILL
        p.color=if(sobrePapelera) 0xFFB94343.toInt() else 0xEE30353C.toInt()
        c.drawRoundRect(papelera,10f*d,10f*d,p)
        val x=papelera.centerX(); val y=papelera.centerY()
        p.color=Color.WHITE; p.style=Paint.Style.STROKE; p.strokeWidth=2f*d
        c.drawRoundRect(x-8*d,y-4*d,x+8*d,y+12*d,2*d,2*d,p)
        c.drawLine(x-11*d,y-7*d,x+11*d,y-7*d,p)
        c.drawLine(x-4*d,y-10*d,x+4*d,y-10*d,p)
        c.drawLine(x-3*d,y,x-3*d,y+8*d,p)
        c.drawLine(x+3*d,y,x+3*d,y+8*d,p)
        p.style=Paint.Style.FILL
    }
    private var antesGesto:Map<String,HuesoBract>?=null
    private var undoAntes:Map<String,HuesoBract>?=null
    private var undoDespues:Map<String,HuesoBract>?=null
    private fun registrarUndo(antes:Map<String,HuesoBract>?) {
        if(antes==null) return
        val despues=motor.copiaEdicion()
        if(antes!=despues && antes.keys==despues.keys) {
            undoAntes=antes; undoDespues=despues
        }
    }
    private fun confirmarEliminar(ids:Set<String>,titulo:String) {
        if(ids.isEmpty()) return
        AlertDialog.Builder(vista.context).setTitle(titulo)
            .setMessage("Se eliminarán los huesos elegidos y su animación. Los dibujos se conservan. Los hijos que queden serán independientes.")
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Eliminar"){_,_->
                if(tiempo.huesosEditables()) {
                    tiempo.eliminarHuesos(ids)
                    undoAntes=null; undoDespues=null; modo=0
                    tiempo.seleccionHuesoActualizada()
                }
                vista.invalidate()
            }.show()
    }
    private fun eliminarSeleccionado() {
        val h=motor.activo() ?: return
        confirmarEliminar(setOf(h.id),"Eliminar hueso")
    }
    private fun recuperacion() {
        val h=motor.activo()
        val acciones=mutableListOf("Deshacer último movimiento","Restablecer pose actual","Borrar claves de todos los huesos")
        if(h!=null) { acciones.add("Eliminar hueso seleccionado"); acciones.add("Eliminar rama seleccionada") }
        acciones.add("Eliminar todos los huesos")
        AlertDialog.Builder(vista.context).setTitle("Recuperar esqueleto").setItems(acciones.toTypedArray()){_,i->
            if(!tiempo.huesosEditables()) return@setItems
            when(acciones[i]) {
                "Deshacer último movimiento" -> {
                    val a=undoAntes; val b=undoDespues
                    if(a!=null && b!=null && motor.restaurarEdicion(a,b)) {
                        undoAntes=null; undoDespues=null; tiempo.cambioHuesos()
                    } else aviso("No hay un movimiento reciente que se pueda deshacer")
                }
                "Restablecer pose actual" -> {
                    val antes=motor.copiaEdicion()
                    if(motor.restablecerPose(tiempo.fotogramaObjetoActual())) {
                        registrarUndo(antes); tiempo.cambioHuesos()
                    }
                }
                "Borrar claves de todos los huesos" -> AlertDialog.Builder(vista.context)
                    .setMessage("Se perderá la animación de los huesos en todos los fotogramas. Se conserva el esqueleto y el dibujo.")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Restablecer"){_,_->
                        if(tiempo.huesosEditables()) {
                            val antes=motor.copiaEdicion()
                            if(motor.limpiarPoses(motor.huesos.keys.toSet())) { registrarUndo(antes); tiempo.cambioHuesos() }
                        }
                    }.show()
                "Eliminar hueso seleccionado" -> h?.let { confirmarEliminar(setOf(it.id),"Eliminar hueso") }
                "Eliminar rama seleccionada" -> h?.let { confirmarEliminar(motor.rama(it.id),"Eliminar rama") }
                "Eliminar todos los huesos" -> confirmarEliminar(motor.huesos.keys.toSet(),"Eliminar esqueleto")
            }
            vista.invalidate()
        }.show()
    }
    // Controles con posición en pantalla y área táctil constante, independiente del zoom.
    // Los centros pertenecen a los extremos reales del esqueleto.
    private fun centro(h:HuesoBract,m:Matrix,n:Int) {
        val a=motor.matriz(h.id,n)
        val raiz=PlantillaEsqueleto.nombre(h)=="Cadera"
        val x=if(raiz || h.tipo!=TipoHueso.CUERPO) h.x else h.finX
        val y=if(raiz || h.tipo!=TipoHueso.CUERPO) h.y else h.finY
        centroControl[0]=a.x(x,y); centroControl[1]=a.y(x,y); m.mapPoints(centroControl)
    }
    private fun radioControl(h:HuesoBract,m:Matrix):Float {
        val raiz=PlantillaEsqueleto.nombre(h)=="Cadera"
        if(raiz) return 16f*d
        puntos[0]=h.finX-h.x; puntos[1]=h.finY-h.y
        m.mapVectors(puntos,0,puntos,0,1)
        return (hypot(puntos[0],puntos[1])*.22f).coerceIn(10f*d,15f*d)
    }
    private fun dibujarControl(c:Canvas,h:HuesoBract,m:Matrix,n:Int) {
        centro(h,m,n)
        val x=centroControl[0]; val y=centroControl[1]
        val seleccionado=h.id==motor.seleccionado
        val radio=radioControl(h,m)
        // El radio táctil permanece intacto.
        dibujarAnillo(c,x,y,radio*.78f,seleccionado)
        p.style=Paint.Style.FILL; p.color=0xFFFFE7A0.toInt()
        if(seleccionado) {
            p.textAlign=Paint.Align.CENTER; p.textSize=11f*d
            c.drawText(nombre(h),x,y-radio-5f*d,p)
        }
    }
    private fun rect(i:Int) { val s=lado(); r.set(6f*d,top()+i*s,6f*d+s-2f*d,top()+(i+1)*s-2f*d) }
    fun dibujar(c:Canvas,m:Matrix) {
        if(lado()<15f*d) return
        if(abierto) {
            val n=tiempo.fotogramaObjetoActual()
            p.strokeCap=Paint.Cap.ROUND
            for(h in motor.huesos.values) {
                if(!visible(h) && !(facial && h.tipo==TipoHueso.CUERPO)) continue
                val a=motor.matriz(h.id,n)
                puntos[0]=a.x(h.x,h.y); puntos[1]=a.y(h.x,h.y)
                puntos[2]=a.x(h.finX,h.finY); puntos[3]=a.y(h.finX,h.finY)
                m.mapPoints(puntos)
                val dx=puntos[2]-puntos[0]; val dy=puntos[3]-puntos[1]
                val len=hypot(dx,dy)
                if(len<0.001f) continue
                val ux=dx/len; val uy=dy/len
                val ancho=if(modo==0) minOf(4.5f*d,len*.13f) else minOf(7f*d,len*.19f)
                val ax=puntos[0]+dx*.25f; val ay=puntos[1]+dy*.25f
                forma.reset()
                forma.moveTo(puntos[0],puntos[1])
                forma.lineTo(ax-uy*ancho,ay+ux*ancho)
                forma.lineTo(puntos[2],puntos[3])
                forma.lineTo(ax+uy*ancho,ay-ux*ancho)
                forma.close()
                if(modo!=0 && !visible(h)) continue
                dibujarDiamante(c,ancho,ux,uy,ax,ay,h.id==motor.seleccionado,visible(h))
                if(modo!=0) {
                    dibujarAnillo(c,puntos[0],puntos[1],4.5f*d,false)
                    dibujarAnillo(c,puntos[2],puntos[3],3f*d,false)
                }
            }
            if(modo==4 && !facial) ajuste.dibujar(c,m)
            if(visibleBarra()) dibujarBarraPose(c)
            if(modo==0) {
                for(h in motor.huesos.values) if(visible(h) && h.id!=motor.seleccionado) dibujarControl(c,h,m,n)
                motor.activo()?.takeIf { visible(it) }?.let { dibujarControl(c,it,m,n) }
            }
            if(gesto && (modo==1 || modo==3)) {
                puntos[0]=x0; puntos[1]=y0; puntos[2]=x1; puntos[3]=y1; m.mapPoints(puntos)
                p.color=0xFFFFCA70.toInt(); p.strokeWidth=3f*d
                if(modo==3) { p.style=Paint.Style.STROKE; c.drawRect(minOf(puntos[0],puntos[2]),minOf(puntos[1],puntos[3]),maxOf(puntos[0],puntos[2]),maxOf(puntos[1],puntos[3]),p); p.style=Paint.Style.FILL } else c.drawLine(puntos[0],puntos[1],puntos[2],puntos[3],p)
            }
        }
        for(i in 0 until if(abierto && !compacto()) 7 else 1) {
            rect(i); p.style=Paint.Style.FILL
            p.color=if((i==0&&abierto)||(i==1&&modo==1)||(i==2&&modo==0&&abierto)||(i==3&&modo==4)||(i==6&&facial)) 0xFF426E69.toInt() else 0xE5252B31.toInt()
            c.drawRoundRect(r,7f*d,7f*d,p)
            p.color=Color.WHITE; p.textSize=lado()*0.54f; p.textAlign=Paint.Align.CENTER
            if(i==0) {
                p.strokeWidth=2f*d; c.drawLine(r.centerX()-8*d,r.centerY()+7*d,r.centerX()+8*d,r.centerY()-7*d,p)
                c.drawCircle(r.centerX()-8*d,r.centerY()+7*d,4*d,p)
                c.drawCircle(r.centerX()+8*d,r.centerY()-7*d,4*d,p)
            } else c.drawText(if(i==2 && !coordinado) "↻" else labels[i],r.centerX(),r.centerY()-(p.ascent()+p.descent())/2,p)
        }
        if(gesto && movido && modo==0 && motor.activo()!=null) dibujarPapelera(c)
    }
    private fun seleccionar(x:Float,y:Float,m:Matrix,n:Int): HuesoBract? {
        var mejor:HuesoBract?=null; var dist=24f*d
        for(h in motor.huesos.values) {
            if(!visible(h)) continue
            if(modo==0) {
                centro(h,m,n)
                val dd=hypot(x-centroControl[0],y-centroControl[1])
                if(dd<dist){dist=dd;mejor=h}
                continue
            }
            val a=motor.matriz(h.id,n); puntos[0]=a.x(h.x,h.y); puntos[1]=a.y(h.x,h.y)
            puntos[2]=a.x(h.finX,h.finY); puntos[3]=a.y(h.finX,h.finY); m.mapPoints(puntos)
            val dx=puntos[2]-puntos[0]; val dy=puntos[3]-puntos[1]
            val t=(((x-puntos[0])*dx+(y-puntos[1])*dy)/(dx*dx+dy*dy).coerceAtLeast(1f)).coerceIn(0f,1f)
            val dd=if(modo==4) minOf(hypot(x-puntos[0],y-puntos[1]),hypot(x-puntos[2],y-puntos[3])) else hypot(x-puntos[0]-t*dx,y-puntos[1]-t*dy)
            if(dd<dist){dist=dd;mejor=h}
        }
        return mejor
    }
    private fun confirmarDesvincularEsqueleto() {
        if(!tiempo.capaTieneEsqueleto()) { aviso("Selecciona una capa vinculada al esqueleto"); return }
        AlertDialog.Builder(vista.context).setMessage("¿Quitar el vínculo completo de esta capa?")
            .setNegativeButton("Cancelar",null).setPositiveButton("Quitar"){_,_->tiempo.desvincularEsqueleto(); mostrarMalla=false; vista.invalidate()}.show()
    }
    private fun confirmarDesvincularMalla() {
        if(!tiempo.capaTieneMalla()) { aviso("Selecciona una capa con malla vinculada"); return }
        AlertDialog.Builder(vista.context)
            .setMessage("¿Desactivar la malla? Se conserva la vinculación al esqueleto y sus claves.")
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Desvincular"){_,_->tiempo.desvincularMalla(); vista.invalidate()}.show()
    }
    private fun controlesDeformacion() {
        val contexto=vista.context
        val panel=android.widget.LinearLayout(contexto).apply {
            orientation=android.widget.LinearLayout.VERTICAL
            setPadding(24,8,24,8)
        }
        fun control(nombre:String, inicial:Int, aplicar:(Int)->Unit) {
            val etiqueta=android.widget.TextView(contexto)
            etiqueta.text="$nombre: $inicial%"
            panel.addView(etiqueta)
            val barra=android.widget.SeekBar(contexto).apply { max=100; progress=inicial }
            panel.addView(barra)
            barra.setOnSeekBarChangeListener(object:android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s:android.widget.SeekBar,p:Int,usuario:Boolean) {
                    etiqueta.text="$nombre: $p%"
                    aplicar(p)
                    vista.invalidate()
                }
                override fun onStartTrackingTouch(s:android.widget.SeekBar) {}
                override fun onStopTrackingTouch(s:android.widget.SeekBar) {}
            })
        }
        control("Suavidad",MotorDeformacion.suavidadControl){MotorDeformacion.suavidadControl=it}
        control("Rigidez de influencia",MotorDeformacion.rigidezControl){MotorDeformacion.rigidezControl=it}
        control("Alcance",MotorDeformacion.alcanceControl){MotorDeformacion.alcanceControl=it}
        AlertDialog.Builder(contexto).setTitle("Deformación de malla").setView(panel)
            .setNeutralButton("Restablecer"){_,_->
                MotorDeformacion.suavidadControl=50
                MotorDeformacion.rigidezControl=50
                MotorDeformacion.alcanceControl=50
                vista.invalidate()
            }.setPositiveButton("Listo",null).show()
    }
    private fun opciones() {
        val h=motor.activo() ?: run {
            AlertDialog.Builder(vista.context).setTitle("Esqueleto").setItems(arrayOf("Crear y vincular malla", if(mostrarMalla) "Ocultar malla" else "Mostrar malla", "Desvincular malla", "Recuperar esqueleto", "Ajustar esqueleto", "Control de deformación", "Vincular esqueleto completo", "Desvincular esqueleto")){_,i ->
                when(i) {
                    0 -> if(tiempo.vincularMalla()) mostrarMalla=true
                    1 -> mostrarMalla=!mostrarMalla
                    2 -> confirmarDesvincularMalla()
                    3 -> recuperacion()
                    4 -> { modo=4; ajuste.reiniciar() }
                    5 -> controlesDeformacion()
                    6 -> tiempo.vincularEsqueleto()
                    7 -> confirmarDesvincularEsqueleto()
                }
                vista.invalidate()
            }.show()
            return
        }
        val acciones=arrayOf(
            if(h.capa==null) "Vincular a un solo hueso (sin malla)" else "Desvincular del hueso",
            if(h.padre==null) "Conectar hueso" else "Desconectar hueso",
            "Eliminar hueso","Restablecer pose del hueso","Recuperar esqueleto", "Crear y vincular malla", if(mostrarMalla) "Ocultar malla" else "Mostrar malla", "Desvincular malla", "Ajustar esqueleto", "Control de deformación", "Vincular esqueleto completo", "Desvincular esqueleto")
        AlertDialog.Builder(vista.context).setTitle(nombre(h)+(if(tiempo.capaTieneMalla()) " · Malla vinculada" else "")).setItems(acciones){_,i ->
            if(!tiempo.huesosEditables() || motor.activo()?.id!=h.id) return@setItems
            when(i) {
                0->if(h.capa==null) tiempo.vincularHueso() else
                    AlertDialog.Builder(vista.context).setMessage("Quitar vínculo y movimiento de esta capa? El dibujo se conserva.")
                        .setNegativeButton("Cancelar",null).setPositiveButton("Quitar"){_,_->if(motor.activo()?.id==h.id) tiempo.desvincularHueso()}.show()
                1->if(h.padre!=null) {
                    if(motor.conectar(null)) tiempo.cambioHuesos(visual=false) else aviso("Desconecta antes de animar esta rama")
                } else {
                    val padres=motor.huesos.values.filter { it.id!=h.id && it.tipo==TipoHueso.CUERPO }
                    if(padres.isEmpty()) aviso("Crea otro hueso corporal")
                    else AlertDialog.Builder(vista.context).setTitle("Hueso padre").setItems(padres.map { nombre(it) }.toTypedArray()){_,j ->
                        if(tiempo.huesosEditables() && motor.activo()?.id==h.id) {
                            if(motor.conectar(padres[j].id)) tiempo.cambioHuesos(visual=false) else aviso("No se puede conectar: ciclo o claves en esta rama")
                        }
                    }.show()
                }
                2->eliminarSeleccionado()
                3->tiempo.guardarHueso(EstadoHueso())
                4->recuperacion()
                5->{ if(tiempo.vincularMalla()) mostrarMalla=true }
                6->mostrarMalla=!mostrarMalla
                7->confirmarDesvincularMalla()
                8->{modo=4; ajuste.reiniciar()}
                9->controlesDeformacion()
                10->tiempo.vincularEsqueleto()
                11->confirmarDesvincularEsqueleto()
            }
            vista.invalidate()
        }.show()
    }
    private fun cambiarRostro() {
        facial=!facial; modo=0; motor.seleccionado=null
        tiempo.previsualizarHueso(null); tiempo.seleccionHuesoActualizada()
        vista.invalidate()
    }
    private fun menuRostro() {
        if(!facial) cambiarRostro()
        val controles=motor.huesos.values.filter { it.tipo!=TipoHueso.CUERPO }
        val opciones=listOf("Volver al cuerpo","Añadir control facial")+
                controles.map { nombre(it)+(if(it.capa==null) " · sin capa" else "") }
        AlertDialog.Builder(vista.context).setTitle("Rostro").setItems(opciones.toTypedArray()){_,i->
            when(i) {
                0 -> cambiarRostro()
                1 -> pulsar(1)
                else -> {
                    val h=controles[i-2]
                    motor.seleccionado=h.id; modo=0; tiempo.seleccionHuesoActualizada()
                    vista.invalidate()
                    if(h.capa==null) {
                        AlertDialog.Builder(vista.context).setTitle(nombre(h))
                            .setMessage("Selecciona la capa del dibujo que corresponde a este control antes de vincularla.")
                            .setNegativeButton("Cerrar",null)
                            .setPositiveButton("Vincular capa"){_,_->tiempo.vincularHueso()}.show()
                    } else if(h.tipo==TipoHueso.OJO) aviso("Arrastra el círculo para mover el ojo")
                    else aperturaFacial(h)
                }
            }
        }.show()
    }
    private fun aperturaFacial(h:HuesoBract) {
        if(!tiempo.huesosEditables()) return
        val n=tiempo.fotogramaObjetoActual()
        val inicial=h.estado(n)
        val layout=android.widget.LinearLayout(vista.context).apply {
            orientation=android.widget.LinearLayout.VERTICAL
            setPadding((20*d).toInt(),(8*d).toInt(),(20*d).toInt(),(8*d).toInt())
        }
        val valor=android.widget.TextView(vista.context)
        val barra=android.widget.SeekBar(vista.context).apply {
            max=95; progress=(inicial.apertura*100f).roundToInt().coerceIn(5,100)-5
        }
        fun mostrar(){ valor.text="Apertura: ${barra.progress+5}%" }
        mostrar(); layout.addView(valor); layout.addView(barra)
        barra.setOnSeekBarChangeListener(object:android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s:android.widget.SeekBar,p:Int,usuario:Boolean){mostrar()}
            override fun onStartTrackingTouch(s:android.widget.SeekBar){}
            override fun onStopTrackingTouch(s:android.widget.SeekBar){}
        })
        AlertDialog.Builder(vista.context).setTitle(nombre(h)).setView(layout)
            .setNegativeButton("Cancelar",null).setPositiveButton("Aplicar"){_,_->
                if(tiempo.huesosEditables() && tiempo.fotogramaObjetoActual()==n && motor.activo()?.id==h.id)
                    tiempo.guardarHueso(inicial.copy(apertura=(barra.progress+5)/100f))
            }.show()
    }
    private fun elegirTamano(perfil:Int=0) {
        AlertDialog.Builder(vista.context).setTitle("Tamaño del personaje")
            .setItems(arrayOf("Pequeño","Mediano","Grande")){_,i -> crearHumano(perfil,floatArrayOf(.42f,.62f,.80f)[i]) }.show()
    }
    private fun crearHumano(perfil:Int=0, escala:Float=.62f) {
        if(!tiempo.huesosEditables()) return
        val (ancho,alto)=tiempo.dimensionesEsqueleto()
        val h=minOf(alto*escala,ancho*1.25f)
        val w=h*.72f
        if(motor.huesos.size+20>64) aviso("Límite de 64 huesos. Elimina un esqueleto antes de añadir otro.")
        else if(PlantillaEsqueleto.crear(motor,(ancho-w)/2f,(alto-h)/2f,w,h)) {
            modo=4; ajuste.reiniciar(); coordinado=true; facial=false; vinculoPendiente=true
            tiempo.cambioHuesos(visual=false); tiempo.seleccionHuesoActualizada()
            aviso("Ajusta las articulaciones. Al elegir Animar se vinculará la capa seleccionada.")
        } else aviso("No se pudo crear el esqueleto")
        vista.invalidate()
    }
    private fun pulsar(i:Int) {
        when(i) {
            0->{
                if(compacto()) {
                    abierto=true
                    AlertDialog.Builder(vista.context).setTitle("Huesos")
                        .setItems(arrayOf("Crear control","Animar con círculos","Ajustar tamaño y huesos","Registrar clave","Vínculos y opciones",if(facial) "Opciones del rostro" else "Mostrar rostro","Cerrar huesos")){_,j ->
                            if(j==6){abierto=false;modo=0;tiempo.previsualizarHueso(null);motor.seleccionado=null;tiempo.seleccionHuesoActualizada()} else pulsar(j+1)
                            vista.invalidate()
                        }.show()
                } else { abierto=!abierto; modo=0; tiempo.previsualizarHueso(null); if(!abierto){motor.seleccionado=null;tiempo.seleccionHuesoActualizada()} }
            }
            1->if(!facial) {
                AlertDialog.Builder(vista.context).setTitle("Crear o preparar")
                    .setItems(arrayOf("Esqueleto humano","Ajustar tamaño y huesos","Hueso independiente","Completar pies del esqueleto","Esqueleto de perfil")){_,j->
                        if(j==3) {
                            if(motor.completarPies()) { tiempo.cambioHuesos(visual=false); aviso("Pies añadidos") } else aviso("No hay piernas sin pies o se alcanzó el límite")
                            modo=0; vista.invalidate(); return@setItems
                        }
                        if(!tiempo.huesosEditables()) return@setItems
                        if(j==0) {
                            elegirTamano()
                        } else if(j==4) {
                            AlertDialog.Builder(vista.context).setTitle("Orientación del esqueleto")
                                .setItems(arrayOf("Perfil izquierdo","Perfil derecho")){_,k->elegirTamano(if(k==0) -1 else 1)}.show()
                        } else {
                            modo=if(j==1) 4 else 1
                            if(j==1) ajuste.reiniciar()
                            tipo=TipoHueso.CUERPO
                            aviso(if(j==1) "Arrastra el marco o toca un hueso" else "Arrastra para crear un hueso")
                        }
                        vista.invalidate()
                    }.show()
            } else AlertDialog.Builder(vista.context).setTitle("Control facial")
                .setItems(arrayOf("Ojo / pupila","Párpado","Boca")){_,j ->
                    tipo=TipoHueso.values()[j+1]; modo=1; aviso("Arrastra sobre la parte del rostro"); vista.invalidate()
                }.show()
            2->{
                AlertDialog.Builder(vista.context).setTitle("Movimiento")
                    .setSingleChoiceItems(arrayOf("Coordinado · cuerpo y apoyos","Independiente · giro de huesos"),if(coordinado) 0 else 1){ dialog,i ->
                        if(vinculoPendiente) {
                            dialog.dismiss()
                            AlertDialog.Builder(vista.context).setTitle("Vinculación del personaje")
                                .setItems(arrayOf("Vincular esqueleto completo", "Vincular partes manualmente")){_,op ->
                                    if(op==0 && !tiempo.vincularEsqueleto()) return@setItems
                                    mostrarMalla=false
                                    vinculoPendiente=false
                                    coordinado=i==0; modo=0; vista.invalidate()
                                }.setNegativeButton("Cancelar",null).show()
                            return@setSingleChoiceItems
                        }
                        coordinado=i==0; modo=0; dialog.dismiss(); vista.invalidate()
                    }.setNegativeButton("Cerrar",null).show()
            }
            3->{modo=4; ajuste.reiniciar(); aviso(if(facial) "Arrastra una articulación" else "Arrastra el marco o toca un hueso")}
            4->tiempo.fijarPoseCompleta()
            5->opciones()
            6->menuRostro()
        }
        vista.invalidate()
    }
    private fun tocarAjuste(e:MotionEvent,m:Matrix):Boolean {
        val resultado=ajuste.tocar(e,m,{ aviso(it) },{ tiempo.seleccionHuesoActualizada() },
            { antes -> registrarUndo(antes); tiempo.cambioHuesos(); tiempo.mostrarPoseEsqueleto() },
            { modo=0 })
        vista.parent?.requestDisallowInterceptTouchEvent(ajuste.ocupado)
        vista.postInvalidateOnAnimation()
        return resultado
    }
    fun tocar(e:MotionEvent,m:Matrix):Boolean {
        if(modo==4 && !facial && ajuste.ocupado && e.actionMasked!=MotionEvent.ACTION_DOWN)
            return tocarAjuste(e,m)
        if(arrastrePose) {
            when(e.actionMasked) {
                MotionEvent.ACTION_MOVE -> if(!toqueClave) destinoPose=framePose(e.x)
                MotionEvent.ACTION_UP -> {
                    arrastrePose=false
                    vista.parent?.requestDisallowInterceptTouchEvent(false)
                    if(toqueClave) { if(barraPose.contains(e.x,e.y) && e.x>=finBarra()+10f*d) tiempo.fijarPoseCompleta() }
                    else tiempo.irFotogramaPose(framePose(e.x))
                    destinoPose=-1
                }
                MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN -> {
                    arrastrePose=false; destinoPose=-1; vista.parent?.requestDisallowInterceptTouchEvent(false)
                    descartando=e.actionMasked==MotionEvent.ACTION_POINTER_DOWN
                }
            }
            vista.invalidate(); return true
        }
        if(e.actionMasked==MotionEvent.ACTION_DOWN && visibleBarra() && tiempo.huesosEditables()) {
            zonaPose()
            val control=seleccionar(e.x,e.y,m,tiempo.fotogramaObjetoActual())
            val sobreControl=control?.let { centro(it,m,tiempo.fotogramaObjetoActual()); hypot(e.x-centroControl[0],e.y-centroControl[1])<=radioControl(it,m) }==true
            if(barraPose.contains(e.x,e.y) && !sobreControl) {
                arrastrePose=true; toqueClave=e.x>=finBarra()+10f*d
                destinoPose=if(toqueClave) tiempo.fotogramaObjetoActual() else framePose(e.x)
                vista.parent?.requestDisallowInterceptTouchEvent(true); vista.invalidate(); return true
            }
        }
        if(descartando && e.actionMasked!=MotionEvent.ACTION_DOWN) {
            if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL) descartando=false
            return true
        }
        if(e.actionMasked==MotionEvent.ACTION_DOWN) descartando=false
        if(tiempo.enReproduccion || lado()<15f*d) {
            if(gesto){if(modo==4 && movido) tiempo.cambioHuesos(visual=false); gesto=false; cancelarPreview(); tiempo.previsualizarHueso(null); vista.parent?.requestDisallowInterceptTouchEvent(false)}
            boton=-1; return false
        }
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            boton=-1
            for(i in 0 until if(abierto && !compacto()) 7 else 1) { rect(i); if(r.contains(e.x,e.y)){boton=i;inicioBoton=e.eventTime;return true} }
            if(!abierto || !tiempo.huesosEditables() || !m.invert(inv)) return false
            if(modo==4 && !facial) return tocarAjuste(e,m)
            val n=tiempo.fotogramaObjetoActual()
            if(modo!=1 && modo!=3) {
                val h=seleccionar(e.x,e.y,m,n) ?: return false
                motor.previsualizar(null); motor.seleccionado=h.id; tiempo.seleccionHuesoActualizada(); base=h.estado(n); actual=base
                val nombrePose=PlantillaEsqueleto.nombre(h).orEmpty()
                tipoPose=if(modo==0 && nombrePose in setOf("Cabeza","Cuello","Torso")) 5
                else if(modo==0 && nombrePose.startsWith("Pie ")) 6
                else if(modo!=0 || !coordinado) 0 else when {
                    nombrePose=="Cadera" -> 3
                    nombrePose.startsWith("Brazo ") || nombrePose.startsWith("Muslo ") -> 2
                    nombrePose.startsWith("Antebrazo ") || nombrePose.startsWith("Pierna ") -> 1
                    nombrePose.startsWith("Mano ") -> 4
                    else -> 0
                }
                idObjetivoIK=if(tipoPose==4) h.padre else h.id
                if(tipoPose==4 && idObjetivoIK?.let { motor.huesos[it] }==null) tipoPose=0
                ik=tipoPose!=0
                if(modo==0) {
                    centro(h,m,n)
                    inv.mapPoints(centroControl)
                    if(tipoPose==4) idObjetivoIK?.let { motor.huesos[it] }?.let { extremo ->
                        val a=motor.matriz(extremo.id,n)
                        centroControl[0]=a.x(extremo.finX,extremo.finY)
                        centroControl[1]=a.y(extremo.finX,extremo.finY)
                    }
                    puntos[0]=e.x; puntos[1]=e.y; inv.mapPoints(puntos,0,puntos,0,1)
                    objetivoDX=centroControl[0]-puntos[0]; objetivoDY=centroControl[1]-puntos[1]
                }
                recolocar=motor.puedeRecolocar(h) && modo==2
                padreInv=h.padre?.let { motor.matriz(it,n) } ?: AfinHueso()
                if(tipoPose==5) {
                    gestoCabeza=0
                    giroSuperior=0f; ultimoSuperiorX=e.x; ultimoSuperiorY=e.y
                    // Eje lateral en pantalla del padre: también funciona con lienzo girado.
                    puntos[0]=padreInv.a; puntos[1]=padreInv.b
                    m.mapVectors(puntos,0,puntos,0,1)
                    val norma=hypot(puntos[0],puntos[1]).coerceAtLeast(.001f)
                    ejeSuperiorX=puntos[0]/norma; ejeSuperiorY=puntos[1]/norma
                    puntos[0]=h.finX-h.x; puntos[1]=h.finY-h.y
                    m.mapVectors(puntos,0,puntos,0,1)
                    escalaSuperior=65f/hypot(puntos[0],puntos[1]).coerceAtLeast(24f*d)
                }
                if(modo==4) {
                    if(motor.ramaAnimada(h.id)){ aviso("Ajusta el esqueleto antes de animar"); return true }
                    val a=motor.matriz(h.id,n)
                    puntos[0]=a.x(h.x,h.y); puntos[1]=a.y(h.x,h.y)
                    puntos[2]=a.x(h.finX,h.finY); puntos[3]=a.y(h.finX,h.finY); m.mapPoints(puntos)
                    extremoAjuste=hypot(e.x-puntos[2],e.y-puntos[3])<hypot(e.x-puntos[0],e.y-puntos[1])
                }
            }
            puntos[0]=e.x; puntos[1]=e.y; inv.mapPoints(puntos,0,puntos,0,1)
            inicioX=e.x; inicioY=e.y; movido=false; sobrePapelera=false
            antesGesto=null
            x0=puntos[0];y0=puntos[1];x1=x0;y1=y0;ultimoX=x0;ultimoY=y0;nGesto=n;gesto=true
            vista.parent?.requestDisallowInterceptTouchEvent(true); vista.invalidate(); return true
        }
        if(boton>=0) {
            if(e.actionMasked==MotionEvent.ACTION_UP){val i=boton;boton=-1;rect(i);if(r.contains(e.x,e.y)) { if(i==4 && e.eventTime-inicioBoton>=450L) tiempo.quitarClaveHueso() else pulsar(i) }}
            else if(e.actionMasked==MotionEvent.ACTION_CANCEL || e.actionMasked==MotionEvent.ACTION_POINTER_DOWN) { boton=-1; descartando=e.actionMasked==MotionEvent.ACTION_POINTER_DOWN }
            return true
        }
        if(!gesto) return false
        if(e.actionMasked==MotionEvent.ACTION_CANCEL || e.actionMasked==MotionEvent.ACTION_POINTER_DOWN || nGesto!=tiempo.fotogramaObjetoActual()) {
            if(modo==4 && movido) tiempo.cambioHuesos(visual=false); gesto=false; cancelarPreview(); descartando=e.actionMasked!=MotionEvent.ACTION_CANCEL && e.actionMasked!=MotionEvent.ACTION_UP; tiempo.previsualizarHueso(null); vista.parent?.requestDisallowInterceptTouchEvent(false);vista.invalidate();return true
        }
        if(e.actionMasked==MotionEvent.ACTION_MOVE || e.actionMasked==MotionEvent.ACTION_UP) {
            if(!movido && hypot(e.x-inicioX,e.y-inicioY)>=3f*d) {
                movido=true
                if(modo!=1 && modo!=3) antesGesto=motor.copiaEdicion()
            }
            if(!movido && e.actionMasked==MotionEvent.ACTION_MOVE) return true
            zonaPapelera()
            sobrePapelera=movido && modo==0 && motor.activo()!=null && papelera.contains(e.x,e.y)
            if(sobrePapelera) {
                cancelarPreview()
                if(e.actionMasked==MotionEvent.ACTION_UP) {
                    gesto=false; sobrePapelera=false
                    vista.parent?.requestDisallowInterceptTouchEvent(false)
                    tiempo.previsualizarHueso(null)
                    eliminarSeleccionado()
                }
                vista.postInvalidateOnAnimation()
                return true
            }
            puntos[0]=e.x;puntos[1]=e.y;inv.mapPoints(puntos,0,puntos,0,1);x1=puntos[0];y1=puntos[1]
            if(movido && modo==4) {
                motor.activo()?.let { motor.ajustarArticulacion(it.id,extremoAjuste,x1-ultimoX,y1-ultimoY) }
                ultimoX=x1;ultimoY=y1;vista.postInvalidateOnAnimation()
            }
            if(movido && modo!=1 && modo!=3 && modo!=4) motor.activo()?.let { h ->
                if(ik) {
                    val ok=when(tipoPose) {
                        5 -> {
                            if(coordinado && PlantillaEsqueleto.nombre(h)=="Cabeza" && gestoCabeza==0) {
                                gestoCabeza=if(abs(y1-y0)>abs(x1-x0)) 2 else 1
                            }
                            if(gestoCabeza==2) {
                                motor.previsualizarAgachamientoCabeza(h.id,nGesto,y1-y0)
                            } else {
                                val avance=(e.x-ultimoSuperiorX)*ejeSuperiorX+(e.y-ultimoSuperiorY)*ejeSuperiorY
                                giroSuperior=motor.previsualizarSuperior(h.id,nGesto,giroSuperior+avance*escalaSuperior,coordinado)
                                ultimoSuperiorX=e.x; ultimoSuperiorY=e.y
                                true
                            }
                        }
                        6 -> motor.previsualizarGiroDirecto(h.id,nGesto,x1+objetivoDX,y1+objetivoDY)
                        3 -> motor.previsualizarCadera(h.id,nGesto,x1-x0,y1-y0)
                        2 -> motor.previsualizarArticulacion(h.id,nGesto,x1+objetivoDX,y1+objetivoDY)
                        else -> motor.previsualizarIK(idObjetivoIK ?: h.id,nGesto,x1+objetivoDX,y1+objetivoDY)
                    }
                    if(ok) {
                        if(e.actionMasked==MotionEvent.ACTION_MOVE && !pendientePreview){pendientePreview=true;vista.postOnAnimation(preview)}
                        return@let
                    }
                    // No cambiar de modo a mitad del gesto si una cadena no es válida.
                    if(e.actionMasked==MotionEvent.ACTION_MOVE && !pendientePreview){pendientePreview=true;vista.postOnAnimation(preview)}
                    return@let
                }
                val a=padreInv
                // El padre corporal es rígido: su inversa lineal es la traspuesta.
                val dx=a.a*(x1-x0)+a.b*(y1-y0); val dy=a.c*(x1-x0)+a.d*(y1-y0)
                actual=when {
                    modo==2 || h.tipo==TipoHueso.OJO || PlantillaEsqueleto.nombre(h)=="Cadera" -> base.copy(x=base.x+dx,y=base.y+dy)
                    h.tipo==TipoHueso.PARPADO || h.tipo==TipoHueso.BOCA -> base.copy(apertura=(base.apertura+dy/maxOf(8f,abs(h.finY-h.y),hypot(h.finX-h.x,h.finY-h.y)*0.35f)).coerceIn(0.05f,1f))
                    else -> {
                        val cx=a.x(h.x+base.x,h.y+base.y); val cy=a.y(h.x+base.x,h.y+base.y)
                        val ox=if(modo==0) objetivoDX else 0f; val oy=if(modo==0) objetivoDY else 0f
                        val ang=(atan2(y1+oy-cy,x1+ox-cx)-atan2(y0+oy-cy,x0+ox-cx))*180f/PI.toFloat()
                        val giro=((ang+540f)%360f)-180f
                        if(PlantillaEsqueleto.nombre(h)=="Cabeza") {
                            val inicial=((base.giro+180f)%360f+360f)%360f-180f
                            puntos[0]=h.finX-h.x; puntos[1]=h.finY-h.y
                            m.mapVectors(puntos,0,puntos,0,1)
                            val largo=hypot(puntos[0],puntos[1]).coerceAtLeast(24f*d)
                            base.copy(giro=(inicial.coerceIn(-70f,70f)+(e.x-inicioX)*65f/largo).coerceIn(-70f,70f))
                        } else base.copy(giro=base.giro+giro)
                    }
                }
                if(e.actionMasked==MotionEvent.ACTION_MOVE && !pendientePreview) { pendientePreview=true; vista.postOnAnimation(preview) }
            }
            if(e.actionMasked==MotionEvent.ACTION_UP) {
                gesto=false; cancelarPreview(); vista.parent?.requestDisallowInterceptTouchEvent(false)
                if(modo==4) {
                    if(movido) tiempo.cambioHuesos(visual=false)
                } else if(modo==3) {
                    if(movido && PlantillaEsqueleto.crear(motor,minOf(x0,x1),minOf(y0,y1),abs(x1-x0),abs(y1-y0))) {
                        tiempo.cambioHuesos(visual=false); tiempo.seleccionHuesoActualizada(); modo=0
                        aviso("Ajusta las articulaciones; vincula las capas antes de animar")
                    } else aviso("Área demasiado pequeña o límite de huesos")
                } else if(modo==1) {
                    if(movido && motor.crear(tipo,x0,y0,x1,y1)){tiempo.cambioHuesos(visual=false);tiempo.seleccionHuesoActualizada();modo=0}else aviso("Trazo demasiado corto o límite de 64 huesos")
                } else if(ik && movido) {
                    val visual=motor.ikVinculado()
                    if(motor.confirmarIK(nGesto)) tiempo.cambioHuesos(visual=visual)
                    else tiempo.previsualizarHueso(null)
                } else if(actual!=base) {
                    if(recolocar && motor.recolocar(actual.x-base.x,actual.y-base.y,actual.giro-base.giro)) {
                        tiempo.previsualizarHueso(null); tiempo.cambioHuesos(visual=false)
                    } else tiempo.guardarHueso(actual)
                } else tiempo.previsualizarHueso(null)
                registrarUndo(antesGesto); antesGesto=null
            }
            if(modo==1 || modo==3 || modo==4 || e.actionMasked==MotionEvent.ACTION_UP) vista.postInvalidateOnAnimation()
        }
        return true
    }
}
