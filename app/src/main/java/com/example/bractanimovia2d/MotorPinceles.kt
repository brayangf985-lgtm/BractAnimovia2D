package com.example.bractanimovia2d

import android.graphics.*
import android.util.LruCache
import java.util.Random
import kotlin.math.*

internal class MotorPinceles {
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val acabado = Paint(Paint.FILTER_BITMAP_FLAG)
    private val medida = PathMeasure()
    private val matriz = Matrix()
    private val posicion = FloatArray(2)
    private val limites = RectF()
    private val cache = LruCache<String, Bitmap>(32)
    private val granos = LruCache<String, Bitmap>(32)

    private fun crearPunta(a: AjustePincel): Bitmap {
        val clave = "${a.dureza}_${a.punta}"
        cache.get(clave)?.let { return it }
        val n = 128
        val pixels = IntArray(n*n)
        val suavidad = (1f-a.dureza/100f).coerceAtLeast(0.025f)
        for (y in 0 until n) for (x in 0 until n) {
            val nx = (x+0.5f-n/2f)/(n/2f)
            val ny = (y+0.5f-n/2f)/(n/2f)
            val d = if (a.punta=="plana") max(abs(nx),abs(ny)) else hypot(nx,ny)
            val borde = ((1f-d)/suavidad).coerceIn(0f,1f)
            pixels[y*n+x] = Color.argb((borde*255f).roundToInt(),255,255,255)
        }
        return Bitmap.createBitmap(pixels,n,n,Bitmap.Config.ARGB_8888).also { cache.put(clave,it) }
    }

    private fun crearGrano(p: PerfilPincel,a: AjustePincel): Bitmap {
        val clave = "${p.id}_${a.textura}_${p.grano}"
        granos.get(clave)?.let { return it }
        val n = 64
        val pixels = IntArray(n*n)
        val random = Random(738L+p.id.hashCode().toLong())
        val intensidad = a.textura/100f
        for(y in 0 until n) for(x in 0 until n) {
            val r = random.nextFloat()
            val ruido = when(p.id) {
                "lapiz" -> r.pow(1.4f)
                "lapiz2b" -> r.pow(1.8f)
                "lapiz6b" -> r.pow(0.8f)
                "portaminas" -> r.pow(1.2f)
                "carboncillo" -> r.pow(3f)
                "tiza" -> if(r>0.35f) r else 0f
                "pastel" -> r.pow(1.7f)
                "seco" -> (sin(x*1.7f)+1f)/2f*(0.3f+r*0.7f)
                "acrilico" -> (sin(x*1.1f)+1f)/2f*0.7f+r*0.3f
                "acuarela","acuarela_plana" -> (sin(x*0.392699f)*cos(y*0.392699f)+1f)/2f*0.7f+r*0.3f
                "gouache" -> 0.35f+r*0.65f
                "aerografo" -> 0.75f+r*0.25f
                else -> r
            }
            val alpha = (255f*(1f-intensidad+intensidad*ruido)).roundToInt().coerceIn(0,255)
            pixels[y*n+x] = Color.argb(alpha,255,255,255)
        }
        return Bitmap.createBitmap(pixels,n,n,Bitmap.Config.ARGB_8888).also { granos.put(clave,it) }
    }

    fun pintar(canvas: Canvas,t: Trazo): Boolean {
        if(t.borrar || t.tipo!="pincel" || t.puntos.isEmpty()) return false
        val perfil = Pinceles.perfil(t.pincel)
        val ajuste = Pinceles.leer(t.pincel)
        val diametro = t.grosor.coerceAtLeast(0.5f)
        val afinado = ajuste.inicio != 100 || ajuste.finalTrazo != 100
        val alphaTrazo = (t.opacidad.coerceIn(0,100)/100f*ajuste.flujo.coerceIn(1,100)/100f*255f).roundToInt()
        if(alphaTrazo==0) return true
        val primero = t.puntos.first()
        val color = t.color or Color.BLACK
        if(!afinado && ajuste.textura==0 && ajuste.dureza>=98 && ajuste.punta=="redonda" && ajuste.espacio<=10) {
            pintura.reset()
            pintura.isAntiAlias=true
            pintura.color=color
            pintura.alpha=alphaTrazo
            pintura.strokeWidth=diametro
            pintura.strokeCap=Paint.Cap.ROUND
            pintura.strokeJoin=Paint.Join.ROUND
            pintura.style=Paint.Style.STROKE
            if(t.puntos.size==1) {
                pintura.style=Paint.Style.FILL
                canvas.drawCircle(primero.x,primero.y,diametro/2f,pintura)
            } else canvas.drawPath(t.camino,pintura)
            return true
        }
        val imagen=crearPunta(ajuste)
        val espacio=(diametro*ajuste.espacio/100f).coerceAtLeast(0.35f)
        t.camino.computeBounds(limites,true)
        if(t.puntos.size==1) limites.set(primero.x,primero.y,primero.x,primero.y)
        limites.inset(-diametro,-diametro)
        val estado=canvas.saveLayerAlpha(limites,alphaTrazo)
        try {
            pintura.reset()
            pintura.isAntiAlias=true
            pintura.isFilterBitmap=true
            pintura.colorFilter=PorterDuffColorFilter(color,PorterDuff.Mode.SRC_IN)
            pintura.alpha=if(ajuste.dureza>=95) 255 else (255f*(ajuste.espacio/22f).coerceIn(0.12f,1f)).roundToInt()
            fun sello(x:Float,y:Float, ancho:Float=diametro) {
                val sx=ancho/imagen.width
                val sy=if(ajuste.punta=="plana") sx*0.32f else sx
                matriz.reset()
                matriz.setTranslate(-imagen.width/2f,-imagen.height/2f)
                matriz.postScale(sx,sy)
                matriz.postRotate(ajuste.angulo.toFloat())
                matriz.postTranslate(x,y)
                canvas.drawBitmap(imagen,matriz,pintura)
            }
            var dibujado=false
            if(t.puntos.size>1) {
                medida.setPath(t.camino,false)
                do {
                    val largo=medida.length
                    if(largo>0f) {
                        fun anchoEn(d: Float): Float {
                            if (!afinado) return diametro
                            val zona = (largo * ajuste.longitudAfinado / 100f).coerceAtLeast(0.001f)
                            fun suave(x: Float): Float {
                                val u = x.coerceIn(0f, 1f)
                                return u * u * (3f - 2f * u)
                            }
                            val inicio = ajuste.inicio / 100f
                            val fin = ajuste.finalTrazo / 100f
                            val a = inicio + (1f - inicio) * suave(d / zona)
                            val b = fin + (1f - fin) * suave((largo - d) / zona)
                            return (diametro * min(a, b)).coerceAtLeast(0.15f)
                        }
                        val paso=max(espacio,largo/12000f)
                        var d=0f
                        while(d<largo) {
                            if(medida.getPosTan(d,posicion,null)) {
                                sello(posicion[0],posicion[1],anchoEn(d))
                                dibujado=true
                            }
                            d += if (afinado) {
                                max(largo / 12000f, min(paso, (anchoEn(d) * ajuste.espacio / 100f).coerceAtLeast(0.12f)))
                            } else paso
                        }
                        if(medida.getPosTan(largo,posicion,null)) {
                            sello(posicion[0],posicion[1],anchoEn(largo))
                            dibujado=true
                        }
                    }
                } while(medida.nextContour())
            }
            if(!dibujado) sello(primero.x,primero.y)
            if(ajuste.textura>0) {
                val shader=BitmapShader(crearGrano(perfil,ajuste),Shader.TileMode.REPEAT,Shader.TileMode.REPEAT)
                val escala=when(perfil.id) {
                    "lapiz","lapiz2b","lapiz6b","portaminas" -> 0.65f
                    "carboncillo","tiza","pastel" -> 1.4f
                    "acuarela","acuarela_plana" -> 2f
                    else -> 1f
                }
                matriz.reset()
                matriz.setScale(escala,escala)
                shader.setLocalMatrix(matriz)
                acabado.reset()
                acabado.isFilterBitmap=true
                acabado.shader=shader
                acabado.xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                canvas.drawRect(limites,acabado)
                acabado.xfermode=null
                acabado.shader=null
            }
        } finally {
            canvas.restoreToCount(estado)
        }
        return true
    }
    fun limpiarCache() {
        cache.evictAll()
        granos.evictAll()
    }
}



