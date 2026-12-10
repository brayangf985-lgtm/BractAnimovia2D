 package com.example.bractanimovia2d.mallas

import android.graphics.*

internal object RenderMalla {
    private class Buffers {
        val pintura=Paint()
        val guia=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xB055DCCB.toInt(); strokeWidth=1.3f }
        var bitmap:Bitmap?=null
        var shader:BitmapShader?=null
        var puntos=FloatArray(0)
        var lineas=FloatArray(0)
    }
    private val local=object:ThreadLocal<Buffers>() {
        override fun initialValue()=Buffers()
    }
    fun dibujo(c:Canvas,b:Bitmap,p:Paint,g:GeometriaMalla,v:FloatArray) {
        if(g.indices.isEmpty()) return
        val r=local.get()!!
        if(r.bitmap!==b || r.shader==null) {
            r.bitmap=b
            r.shader=BitmapShader(b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
        }
        r.pintura.set(p)
        r.pintura.shader=r.shader
        r.pintura.isFilterBitmap=true
        c.drawVertices(Canvas.VertexMode.TRIANGLES,v.size,v,0,g.uv,0,null,0,g.indices,0,g.indices.size,r.pintura)
    }
    fun guia(c:Canvas,g:GeometriaMalla,v:FloatArray,vista:Matrix) {
        val r=local.get()!!
        if(r.puntos.size!=v.size) r.puntos=FloatArray(v.size)
        if(r.lineas.size!=g.aristas.size*2) r.lineas=FloatArray(g.aristas.size*2)
        v.copyInto(r.puntos)
        vista.mapPoints(r.puntos)
        for(i in g.aristas.indices) { val k=g.aristas[i]*2; r.lineas[i*2]=r.puntos[k]; r.lineas[i*2+1]=r.puntos[k+1] }
        c.drawLines(r.lineas,r.guia)
    }
}