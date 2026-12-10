package com.example.bractanimovia2d.mallas

import android.graphics.Bitmap

internal object DetectorSilueta {
    // Marca cada celda que contiene al menos un píxel visible.
    fun detectar(b: Bitmap, nx: Int, ny: Int): BooleanArray {
        val w=b.width; val h=b.height
        val c=BooleanArray(nx*ny)
        if (!b.hasAlpha() || b.config == Bitmap.Config.HARDWARE) { c.fill(true); return c }
        val fila=IntArray(w)
        for(y in 0 until h) {
            b.getPixels(fila,0,w,0,y,w,1)
            val j=(y.toLong()*ny/h).toInt()
            for(x in 0 until w) if ((fila[x] ushr 24)!=0) c[j*nx+(x.toLong()*nx/w).toInt()]=true
        }
        // Margen de una celda para conservar filtrado y bordes.
        val salida=c.copyOf()
        for(j in 0 until ny) for(i in 0 until nx) if(c[j*nx+i])
            for(yy in maxOf(0,j-1)..minOf(ny-1,j+1)) for(xx in maxOf(0,i-1)..minOf(nx-1,i+1)) salida[yy*nx+xx]=true
        return salida
    }
}
