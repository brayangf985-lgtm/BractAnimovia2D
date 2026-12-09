package com.example.bractanimovia2d

import kotlin.math.*

/** Plantilla original en coordenadas normalizadas. No contiene imágenes. */
internal object PlantillaEsqueleto {
    fun crear(m: MotorHuesos, x: Float,y: Float,w: Float,h: Float): Boolean {
        if(m.huesos.size+20>64 || w<10f || h<10f) return false
        val pref=java.util.UUID.randomUUID().toString()
        fun b(nombre:String, padre:String?, ax:Float,ay:Float,bx:Float,by:Float) {
            val id="$pref:$nombre"
            m.huesos[id]=HuesoBract(id,TipoHueso.CUERPO,x+ax*w,y+ay*h,x+bx*w,y+by*h,padre?.let {"$pref:$it"})
        }
        b("Cadera",null,.5f,.52f,.5f,.45f)
        b("Torso","Cadera",.5f,.52f,.5f,.22f)
        b("Cuello","Torso",.5f,.22f,.5f,.17f)
        b("Cabeza","Cuello",.5f,.17f,.5f,.08f)
        for (lado in listOf("Izq","Der")) {
            val signo=if(lado=="Izq") -1f else 1f
            val hombro=.5f+signo*.16f; val codo=.5f+signo*.29f; val mano=.5f+signo*.39f
            val cadera=.5f+signo*.09f; val rodilla=.5f+signo*.12f; val pie=.5f+signo*.15f
            b("Hombro $lado","Torso",.5f,.22f,hombro,.25f)
            b("Brazo $lado","Hombro $lado",hombro,.25f,codo,.41f)
            b("Antebrazo $lado","Brazo $lado",codo,.41f,mano,.56f)
            b("Mano $lado","Antebrazo $lado",mano,.56f,mano+signo*.035f,.60f)
            b("Pelvis $lado","Cadera",.5f,.52f,cadera,.55f)
            b("Muslo $lado","Pelvis $lado",cadera,.55f,rodilla,.75f)
            b("Pierna $lado","Muslo $lado",rodilla,.75f,pie,.94f)
            b("Pie $lado","Pierna $lado",pie,.94f,pie+signo*.08f,.96f)
        }
        m.seleccionado="$pref:Cadera"; m.invalidar(); return true
    }
    fun nombre(h:HuesoBract): String? = h.id.substringAfter(':',"").takeIf { it.isNotEmpty() }
}
