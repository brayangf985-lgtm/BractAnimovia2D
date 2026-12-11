package com.example.bractanimovia2d.mallas

import android.graphics.Bitmap

/** Topologia del raster en reposo. No se ejecuta por fotograma. */
internal object MotorReconocimientoDibujo {
    internal class Silueta(val nx:Int,val ny:Int,val ocupada:BooleanArray,
                           private val derecha:BooleanArray,private val abajo:BooleanArray) {
        private fun unidos(a:Int,b:Int):Boolean {
            if(a !in ocupada.indices || b !in ocupada.indices || !ocupada[a] || !ocupada[b]) return false
            val d=b-a
            return when {
                d==1 && a/nx==b/nx -> derecha[a]
                d == -1 && a/nx==b/nx -> derecha[b]
                d==nx -> abajo[a]
                d == -nx -> abajo[b]
                else -> false
            }
        }
        fun componentes():IntArray {
            val ids=IntArray(ocupada.size){-1}; val cola=IntArray(ocupada.size)
            var id=0
            for(i in ocupada.indices) {
                if(!ocupada[i] || ids[i]>=0) continue
                var inicio=0; var fin=1; cola[0]=i; ids[i]=id
                while(inicio<fin) {
                    val a=cola[inicio++]
                    fun agregar(b:Int) { if(unidos(a,b) && ids[b]<0) { ids[b]=id; cola[fin++]=b } }
                    if(a%nx>0) agregar(a-1)
                    if(a%nx+1<nx) agregar(a+1)
                    if(a/nx>0) agregar(a-nx)
                    if(a/nx+1<ny) agregar(a+nx)
                }
                id++
            }
            return ids
        }
        // No compartir un vertice por una esquina o por una union lejana.
        fun grupoVertice(x:Int,y:Int,celda:Int):Int {
            val vecinas=IntArray(4){-1}; var n=0
            for(j in y-1..y) for(i in x-1..x) {
                if(i in 0 until nx && j in 0 until ny && ocupada[j*nx+i]) vecinas[n++]=j*nx+i
            }
            var mascara=0
            for(i in 0 until n) if(vecinas[i]==celda) mascara=1 shl i
            repeat(4) {
                for(i in 0 until n) if(mascara and (1 shl i)!=0) {
                    for(j in 0 until n) if(unidos(vecinas[i],vecinas[j])) mascara=mascara or (1 shl j)
                }
            }
            var grupo=celda
            for(i in 0 until n) if(mascara and (1 shl i)!=0) grupo=minOf(grupo,vecinas[i])
            return grupo
        }
    }
    fun reconocer(b:Bitmap,nx:Int,ny:Int):Silueta {
        require(nx>0 && ny>0)
        val w=b.width; val h=b.height
        val ocupada=BooleanArray(nx*ny); val derecha=BooleanArray(nx*ny); val abajo=BooleanArray(nx*ny)
        if(!b.hasAlpha() || b.config==Bitmap.Config.HARDWARE || w<nx || h<ny) {
            val c=DetectorSilueta.detectar(b,nx,ny)
            for(i in c.indices) {
                derecha[i]=c[i] && i%nx+1<nx && c[i+1]
                abajo[i]=c[i] && i/nx+1<ny && c[i+nx]
            }
            return Silueta(nx,ny,c,derecha,abajo)
        }
        val columnas=IntArray(w){(it.toLong()*nx/w).toInt()}
        var anterior=IntArray(w); var fila=IntArray(w); var jAnterior=0
        for(y in 0 until h) {
            b.getPixels(fila,0,w,0,y,w,1)
            val j=(y.toLong()*ny/h).toInt()
            for(x in 0 until w) {
                if(fila[x] ushr 24==0) continue
                val i=columnas[x]; val k=j*nx+i
                ocupada[k]=true
                if(x>0 && columnas[x-1]!=i && anteriorVisible(fila[x-1])) derecha[k-1]=true
                if(y>0 && jAnterior!=j && anteriorVisible(anterior[x])) abajo[k-nx]=true
            }
            val tmp=anterior; anterior=fila; fila=tmp; jAnterior=j
        }
        return Silueta(nx,ny,ocupada,derecha,abajo)
    }
    private fun anteriorVisible(pixel:Int)=pixel ushr 24 != 0
}