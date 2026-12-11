package com.example.bractanimovia2d.mallas

import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.Matrix
import kotlin.math.*

internal class GeometriaMalla(val puntos:FloatArray,val uv:FloatArray,val indices:ShortArray,val aristas:IntArray,
                              val libre:GeometriaMalla?=null)
internal object GeneradorMalla {
    fun crear(b:Bitmap, area:RectF, nx:Int, ny:Int, segmentos:FloatArray?=null, base:Matrix?=null):GeometriaMalla {
        val silueta=MotorReconocimientoDibujo.reconocer(b,nx,ny)
        val ids=silueta.componentes()
        val cantidad=(ids.maxOrNull() ?: -1)+1
        val elegidos=BooleanArray(cantidad){segmentos==null}
        if(segmentos!=null && cantidad>0) {
            // Distancia de los segmentos en coordenadas del raster, no de pantalla.
            val inv=Matrix()
            val seg=segmentos.copyOf()
            val valida=base==null || base.invert(inv)
            if(valida && base!=null) inv.mapPoints(seg)
            val dx=area.width()/nx; val dy=area.height()/ny
            if(valida && dx>0f && dy>0f) {
                for(k in seg.indices step 4) {
                    val ax=(seg[k]-area.left)/dx; val ay=(seg[k+1]-area.top)/dy
                    val bx=(seg[k+2]-area.left)/dx; val by=(seg[k+3]-area.top)/dy
                    val vx=bx-ax; val vy=by-ay; val l=vx*vx+vy*vy
                    var mejor=2.25f; var elegido=-1
                    for(i in ids.indices) {
                        if(ids[i]<0) continue
                        val x=i%nx+.5f; val y=i/nx+.5f
                        val t=if(l>1e-6f) (((x-ax)*vx+(y-ay)*vy)/l).coerceIn(0f,1f) else 0f
                        val ex=x-ax-t*vx; val ey=y-ay-t*vy; val d=ex*ex+ey*ey
                        if(d<mejor) { mejor=d; elegido=ids[i] }
                    }
                    if(elegido>=0) elegidos[elegido]=true
                }
            }
        }
        fun construir(activa:Boolean):GeometriaMalla {
            val puntos=ArrayList<Float>(); val uv=ArrayList<Float>(); val tris=ArrayList<Short>()
            val aristas=LinkedHashSet<Long>(); val mapa=HashMap<Long,Int>()
            fun vert(x:Int,y:Int,celda:Int):Int {
                val grupo=silueta.grupoVertice(x,y,celda)
                val k=(grupo.toLong() shl 32) or (y*(nx+1)+x).toLong()
                return mapa.getOrPut(k) {
                    val i=puntos.size/2
                    puntos.add(area.left+area.width()*x/nx); puntos.add(area.top+area.height()*y/ny)
                    uv.add(b.width.toFloat()*x/nx); uv.add(b.height.toFloat()*y/ny); i
                }
            }
            fun arista(a:Int,b:Int) { if(activa) aristas.add((minOf(a,b).toLong() shl 32) or maxOf(a,b).toLong()) }
            for(y in 0 until ny) for(x in 0 until nx) {
                val id=ids[y*nx+x]
                if(id<0 || elegidos[id]!=activa) continue
                val celda=y*nx+x
                val a=vert(x,y,celda); val b1=vert(x+1,y,celda); val c=vert(x,y+1,celda); val d=vert(x+1,y+1,celda)
                val t=MotorTriangulacion.celda(a,b1,c,d,(x+y)%2==0)
                for(i in t) tris.add(i.toShort())
                if(activa) for(i in t.indices step 3) { arista(t[i],t[i+1]); arista(t[i+1],t[i+2]); arista(t[i+2],t[i]) }
            }
            val lineas=IntArray(aristas.size*2); var k=0
            for(e in aristas) { lineas[k++]=(e ushr 32).toInt(); lineas[k++]=e.toInt() }
            return GeometriaMalla(puntos.toFloatArray(),uv.toFloatArray(),tris.toShortArray(),lineas)
        }
        val g=construir(true)
        val libre=if(elegidos.any{!it}) construir(false) else null
        return GeometriaMalla(g.puntos,g.uv,g.indices,g.aristas,libre)
    }
}