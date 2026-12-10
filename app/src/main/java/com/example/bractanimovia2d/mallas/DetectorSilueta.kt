
package com.example.bractanimovia2d.mallas

import android.graphics.Bitmap

internal object DetectorSilueta {
    fun detectar(b: Bitmap, nx: Int, ny: Int): BooleanArray {
        val w=b.width; val h=b.height
        val c=BooleanArray(nx*ny)
        if (!b.hasAlpha() || b.config == Bitmap.Config.HARDWARE) { c.fill(true); return c }
        val fila=IntArray(w)
        val columnas=IntArray(w) { (it.toLong()*nx/w).toInt() }
        for(y in 0 until h) {
            b.getPixels(fila,0,w,0,y,w,1)
            val j=(y.toLong()*ny/h).toInt()*nx
            for(x in 0 until w) if ((fila[x] ushr 24)!=0) c[j+columnas[x]]=true
        }
        return c
    }
    // Componentes de cuatro vecinos: no unir islas por una esquina.
    fun componentes(c:BooleanArray,nx:Int,ny:Int):IntArray {
        val ids=IntArray(c.size){-1}; val cola=IntArray(c.size)
        var id=0
        for(i in c.indices) {
            if(!c[i] || ids[i]>=0) continue
            var inicio=0; var fin=1; cola[0]=i; ids[i]=id
            fun agregar(k:Int) { if(c[k] && ids[k]<0) { ids[k]=id; cola[fin++]=k } }
            while(inicio<fin) {
                val k=cola[inicio++]; val x=k%nx; val y=k/nx
                if(x>0) agregar(k-1)
                if(x+1<nx) agregar(k+1)
                if(y>0) agregar(k-nx)
                if(y+1<ny) agregar(k+nx)
            }
            id++
        }
        return ids
    }
}



