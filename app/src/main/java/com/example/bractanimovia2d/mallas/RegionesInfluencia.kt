package com.example.bractanimovia2d.mallas

import com.example.bractanimovia2d.InfluenciaRig
import kotlin.math.hypot

internal object RegionesInfluencia {
    fun region(id: String): String {
        val nombre = id.substringAfter(':', "")
        val lado = nombre.substringAfterLast(' ')
        return when {
            nombre in listOf("Cadera", "Torso") -> "torso"
            nombre in listOf("Cuello", "Cabeza") -> "cabeza"
            nombre.substringBefore(' ') in listOf("Hombro", "Brazo", "Antebrazo", "Mano") -> "brazo $lado"
            nombre.substringBefore(' ') in listOf("Pelvis", "Muslo", "Pierna", "Pie") -> "pierna $lado"
            else -> id
        }
    }
    // Coordenadas de reposo: protege el núcleo del tronco antes de elegir huesos.
    fun propietario(x:Float,y:Float,hs:List<InfluenciaRig>):String? {
        fun hueso(nombre:String)=hs.firstOrNull { it.id.substringAfter(':', "")==nombre }
        val t=hueso("Torso") ?: return null
        val dx=t.fx-t.x; val dy=t.fy-t.y
        val largo=hypot(dx,dy)
        if(largo<2f) return null
        val ux=dx/largo; val uy=dy/largo
        val axial=(x-t.x)*ux+(y-t.y)*uy
        val lateral=(x-t.x)*(-uy)+(y-t.y)*ux
        val hombros=listOfNotNull(hueso("Hombro Izq"),hueso("Hombro Der"))
        if(hombros.size!=2) return null
        val ancho=hombros.map { kotlin.math.abs((it.fx-t.x)*(-uy)+(it.fy-t.y)*ux) }.average().toFloat()
        if(ancho<2f) return null
        // Núcleo conservador: no presupone que todo el ancho de hombros sea torso.
        if(axial in 0f..largo && kotlin.math.abs(lateral)<=ancho*.72f) return "torso"
        return null
    }
    fun permite(a: InfluenciaRig, b: InfluenciaRig, x: Float, y: Float, radio: Float): Boolean {
        if (a.id == b.id || region(a.id) == region(b.id)) return true
        // Entre regiones solo se mezclan extremos que comparten una articulación.
        val tolerancia = 1.5f
        fun cerca(ax: Float, ay: Float, bx: Float, by: Float): Boolean =
            hypot(ax-bx, ay-by) <= tolerancia && hypot(x-ax, y-ay) <= radio
        return cerca(a.x,a.y,b.x,b.y) || cerca(a.x,a.y,b.fx,b.fy) ||
                cerca(a.fx,a.fy,b.x,b.y) || cerca(a.fx,a.fy,b.fx,b.fy)
    }
}
