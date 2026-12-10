package com.example.bractanimovia2d.mallas

import android.graphics.Bitmap
import android.graphics.RectF

internal class GeometriaMalla(val puntos:FloatArray,val uv:FloatArray,val indices:ShortArray,val aristas:IntArray)
internal object GeneradorMalla {
    fun crear(b:Bitmap, area:RectF, nx:Int, ny:Int):GeometriaMalla {
        val ocupadas=DetectorSilueta.detectar(b,nx,ny)
        val mapa=IntArray((nx+1)*(ny+1)){-1}
        val puntos=ArrayList<Float>(); val uv=ArrayList<Float>(); val tris=ArrayList<Short>()
        val aristas=LinkedHashSet<Long>()
        fun vert(x:Int,y:Int):Int {
            val k=y*(nx+1)+x
            if(mapa[k]>=0) return mapa[k]
            val i=puntos.size/2; mapa[k]=i
            puntos.add(area.left+area.width()*x/nx); puntos.add(area.top+area.height()*y/ny)
            uv.add(b.width.toFloat()*x/nx); uv.add(b.height.toFloat()*y/ny)
            return i
        }
        fun arista(a:Int,b:Int) { aristas.add((minOf(a,b).toLong() shl 32) or maxOf(a,b).toLong()) }
        for(y in 0 until ny) for(x in 0 until nx) if(ocupadas[y*nx+x]) {
            val a=vert(x,y); val b1=vert(x+1,y); val c=vert(x,y+1); val d=vert(x+1,y+1)
            val t=MotorTriangulacion.celda(a,b1,c,d,(x+y)%2==0)
            for(i in t) tris.add(i.toShort())
            for(i in t.indices step 3) { arista(t[i],t[i+1]); arista(t[i+1],t[i+2]); arista(t[i+2],t[i]) }
        }
        val lineas=IntArray(aristas.size*2); var k=0
        for(e in aristas) { lineas[k++]=(e ushr 32).toInt(); lineas[k++]=e.toInt() }
        return GeometriaMalla(puntos.toFloatArray(),uv.toFloatArray(),tris.toShortArray(),lineas)
    }
}
