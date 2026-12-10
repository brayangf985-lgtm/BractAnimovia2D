package com.example.bractanimovia2d.mallas

import com.example.bractanimovia2d.InfluenciaRig
import kotlin.math.*

internal object ControlPesos {
    fun distancia(x: Float, y: Float, h: InfluenciaRig): Float {
        val dx=h.fx-h.x; val dy=h.fy-h.y
        val t=(((x-h.x)*dx+(y-h.y)*dy)/(dx*dx+dy*dy).coerceAtLeast(1f)).coerceIn(0f,1f)
        return hypot(x-h.x-t*dx,y-h.y-t*dy)
    }
    fun peso(d: Float, menor: Float, radio: Float, exponente: Float): Float {
        val t=(1f-(d-menor)/radio.coerceAtLeast(0.001f)).coerceIn(0f,1f)
        return (t*t*(3f-2f*t)).pow(exponente)
    }
}
