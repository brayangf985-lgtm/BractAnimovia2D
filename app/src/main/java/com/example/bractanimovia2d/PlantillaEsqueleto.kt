package com.example.bractanimovia2d

import kotlin.math.*

/** Plantilla original en coordenadas normalizadas. No contiene imágenes. */
internal object PlantillaEsqueleto {
    fun crear(m: MotorHuesos, x: Float,y: Float,w: Float,h: Float,perfil:Int=0): Boolean {
        if(m.huesos.size+20>64 || w<10f || h<10f) return false
        val pref=java.util.UUID.randomUUID().toString()
        fun b(nombre:String, padre:String?, ax:Float,ay:Float,bx:Float,by:Float) {
            val id="$pref:$nombre"
            fun px(v:Float)=if(perfil==0) v else .5f+(v-.5f)*.56f*perfil
            m.huesos[id]=HuesoBract(id,TipoHueso.CUERPO,x+px(ax)*w,y+ay*h,x+px(bx)*w,y+by*h,padre?.let {"$pref:$it"})
        }
        b("Cadera",null,.5f,.52f,.5f,.45f)
        b("Torso","Cadera",.5f,.52f,.5f,.22f)
        b("Cuello","Torso",.5f,.22f,.5f,.16f)
        b("Cabeza","Cuello",.5f,.16f,.5f,.08f)
        for (lado in listOf("Izq","Der")) {
            val signo=if(lado=="Izq") -1f else 1f
            val hombro=.5f+signo*.16f; val codo=.5f+signo*.29f; val mano=.5f+signo*.39f
            // De frente, ambas piernas son el reflejo exacto de la derecha.
            // En perfil, separar la izquierda un poco para poder tocar sus controles
            // sin cambiar longitudes ni la orientación de sus huesos.
            val separacion=if(perfil!=0 && lado=="Izq") -.07f else 0f
            val cadera=.5f+signo*.09f+separacion
            val rodilla=.5f+signo*.12f+separacion
            val pie=.5f+signo*.15f+separacion
            b("Hombro $lado","Torso",.5f,.22f,hombro,.25f)
            b("Brazo $lado","Hombro $lado",hombro,.25f,codo,.41f)
            b("Antebrazo $lado","Brazo $lado",codo,.41f,mano,.56f)
            b("Mano $lado","Antebrazo $lado",mano,.56f,mano+signo*.035f,.60f)
            b("Pelvis $lado","Cadera",.5f,.52f,cadera,.55f)
            b("Muslo $lado","Pelvis $lado",cadera,.55f,rodilla,.75f)
            b("Pierna $lado","Muslo $lado",rodilla,.75f,pie,.90f)
            b("Pie $lado","Pierna $lado",pie,.90f,pie+(if(perfil==0) signo else 1f)*.09f,.96f)
        }
        m.seleccionado="$pref:Cadera"; m.invalidar(); return true
    }
    fun nombre(h:HuesoBract): String? = h.id.substringAfter(':',"").takeIf { it.isNotEmpty() }
}



