package com.example.bractanimovia2d.mallas

import com.example.bractanimovia2d.InfluenciaRig
import kotlin.math.hypot

/** Pesos del modo esqueleto; independientes de los ajustes de malla. */
internal object VinculacionEsqueleto {
    fun asignar(x:Float,y:Float,hs:List<InfluenciaRig>,geo:Array<FloatArray?>,
                vertice:Int,pesos:FloatArray,inicio:Int,paso:Float):Int {
        val region=RegionesInfluencia.propietario(x,y,hs)
        val candidatos=hs.indices.filter { region==null || RegionesInfluencia.region(hs[it].id)==region }
            .ifEmpty { hs.indices.toList() }
        val principal=candidatos.filter { geo[it]?.get(vertice)?.isFinite()==true }
            .minByOrNull { geo[it]!![vertice] }
            ?: candidatos.minByOrNull { ControlPesos.distancia(x,y,hs[it]) } ?: 0
        val h=hs[principal]
        pesos[inicio+principal]=1f
        var total=1f
        for(j in hs.indices) {
            if(j==principal) continue
            val otro=hs[j]
            if(otro.padre!=h.id && h.padre!=otro.id) continue
            val hijo=if(otro.padre==h.id) otro else h
            val largo=minOf(hypot(h.fx-h.x,h.fy-h.y),hypot(otro.fx-otro.x,otro.fy-otro.y))
            val radio=maxOf(1f,minOf(paso*1.25f,largo*.35f))
            if(!RegionesInfluencia.permite(h,otro,x,y,radio)) continue
            val t=(1f-hypot(x-hijo.x,y-hijo.y)/radio).coerceIn(0f,1f)
            val w=t*t*(3f-2f*t)
            pesos[inicio+j]=w; total+=w
        }
        for(j in hs.indices) pesos[inicio+j]/=total
        return principal
    }
}