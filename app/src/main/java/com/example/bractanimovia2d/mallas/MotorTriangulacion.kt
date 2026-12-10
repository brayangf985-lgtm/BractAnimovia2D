package com.example.bractanimovia2d.mallas

internal object MotorTriangulacion {
    fun celda(a:Int,b:Int,c:Int,d:Int,alternar:Boolean):IntArray =
        if(alternar) intArrayOf(a,b,d,a,d,c) else intArrayOf(a,b,c,b,d,c)
}
