package com.example.bractanimovia2d.mallas

import android.graphics.*

internal object RenderMalla {
    fun dibujo(c:Canvas,b:Bitmap,p:Paint,g:GeometriaMalla,v:FloatArray) {
        if(g.indices.isEmpty()) return
        val pintura=Paint(p).apply { shader=BitmapShader(b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP); isFilterBitmap=true }
        c.drawVertices(Canvas.VertexMode.TRIANGLES,v.size,v,0,g.uv,0,null,0,g.indices,0,g.indices.size,pintura)
    }
    fun guia(c:Canvas,g:GeometriaMalla,v:FloatArray,vista:Matrix) {
        val puntos=v.copyOf(); vista.mapPoints(puntos)
        val lineas=FloatArray(g.aristas.size*2)
        for(i in g.aristas.indices) { val k=g.aristas[i]*2; lineas[i*2]=puntos[k]; lineas[i*2+1]=puntos[k+1] }
        c.drawLines(lineas,Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xB055DCCB.toInt(); strokeWidth=1.3f })
    }
}
