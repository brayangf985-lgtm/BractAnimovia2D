package com.example.bractanimovia2d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotorDeformacionTest {
    private fun esqueleto(): MotorHuesos {
        val m = MotorHuesos()
        assertTrue(m.crear(TipoHueso.CUERPO, 100f, 100f, 100f, 200f))
        assertTrue(m.crear(TipoHueso.CUERPO, 100f, 200f, 100f, 300f))
        return m
    }

    @Test
    fun vinculaVariasCapasYSumaHuesosNuevosSinRehacer() {
        val m = esqueleto()
        val d = m.deformacion
        assertTrue(d.vincular(m, "cuerpo", 0))
        assertTrue(d.vincular(m, "ropa", 0))
        assertEquals(setOf("cuerpo", "ropa"), d.capas())
        val antes = d.ids("cuerpo")

        assertTrue(m.crear(TipoHueso.CUERPO, 100f, 300f, 140f, 300f))
        assertEquals(1, d.nuevosDisponibles(m, "cuerpo").size)
        assertEquals(1, d.agregarNuevos(m, "cuerpo"))
        // Se conservan las influencias previas y en el mismo orden.
        assertEquals(antes, d.ids("cuerpo").take(antes.size))
        assertEquals(3, d.ids("cuerpo").size)
        assertEquals(0, d.agregarNuevos(m, "cuerpo"))
        // La otra capa no cambia hasta que se actualice.
        assertEquals(2, d.ids("ropa").size)
    }

    @Test
    fun quitarHuesosLiberaSoloCapasVacias() {
        val m = esqueleto()
        val d = m.deformacion
        val ids = m.huesos.keys.toList()
        d.vincular(m, "cuerpo", 0)
        assertTrue(d.quitarHuesos(setOf(ids[0])).isEmpty())
        assertEquals(listOf(ids[1]), d.ids("cuerpo"))
        assertEquals(setOf("cuerpo"), d.quitarHuesos(setOf(ids[1])))
        assertFalse(d.contiene("cuerpo"))
    }

    @Test
    fun deformarEInvertirVuelvenAlPuntoOriginal() {
        val m = esqueleto()
        val d = m.deformacion
        d.vincular(m, "cuerpo", 0)
        // Desplaza el primer hueso (y su rama) 30 px a la derecha en el fotograma 5.
        m.seleccionado = m.huesos.keys.first()
        m.guardar(5, EstadoHueso(x = 30f))
        val pose = requireNotNull(d.pose("cuerpo", m, 5))
        assertFalse(pose.identidad)
        val salida = FloatArray(2)
        MotorDeformacion.deformar(pose, 100f, 150f, salida)
        assertEquals(130f, salida[0], 0.5f)
        assertEquals(150f, salida[1], 0.5f)
        val vuelta = FloatArray(2)
        MotorDeformacion.invertirPunto(pose, salida[0], salida[1], vuelta)
        assertEquals(100f, vuelta[0], 1f)
        assertEquals(150f, vuelta[1], 1f)
        // En la pose del vínculo no hay deformación.
        assertTrue(requireNotNull(d.pose("cuerpo", m, 0)).identidad)
    }

    @Test
    fun huesosSeparadosNoSeFusionanAunqueEstenCerca() {
        val m = MotorHuesos()
        m.huesos["torso"] = HuesoBract("torso", TipoHueso.CUERPO, 100f, 100f, 100f, 300f)
        m.huesos["brazo"] = HuesoBract("brazo", TipoHueso.CUERPO, 130f, 100f, 130f, 300f)
        m.deformacion.vincular(m, "capa", 0)
        m.seleccionado = "brazo"
        m.guardar(5, EstadoHueso(x = 50f))
        val pose = requireNotNull(m.deformacion.pose("capa", m, 5))
        val salida = FloatArray(2)
        // Punto del torso cercano al brazo: no debe moverse con el brazo.
        MotorDeformacion.deformar(pose, 112f, 200f, salida)
        assertEquals(112f, salida[0], 0.01f)
        // Punto del brazo: se mueve completo con él.
        MotorDeformacion.deformar(pose, 125f, 200f, salida)
        assertEquals(175f, salida[0], 0.01f)
    }

    @Test
    fun huesosConectadosSeMezclanEnLaArticulacion() {
        val m = MotorHuesos()
        m.huesos["muslo"] = HuesoBract("muslo", TipoHueso.CUERPO, 100f, 100f, 100f, 200f)
        m.huesos["pierna"] = HuesoBract("pierna", TipoHueso.CUERPO, 100f, 200f, 100f, 300f, padre = "muslo")
        m.deformacion.vincular(m, "capa", 0)
        m.seleccionado = "pierna"
        m.guardar(5, EstadoHueso(x = 20f))
        val pose = requireNotNull(m.deformacion.pose("capa", m, 5))
        val salida = FloatArray(2)
        MotorDeformacion.deformar(pose, 100f, 200f, salida)
        assertTrue(salida[0] > 101f && salida[0] < 119f)
        // Lejos de la rodilla cada parte sigue a su hueso.
        MotorDeformacion.deformar(pose, 100f, 120f, salida)
        assertEquals(100f, salida[0], 0.01f)
        MotorDeformacion.deformar(pose, 100f, 290f, salida)
        assertEquals(120f, salida[0], 0.01f)
    }

    @Test
    fun insertarFotogramasMueveLaPoseDelVinculo() {
        val m = esqueleto()
        m.deformacion.vincular(m, "cuerpo", 3)
        m.desplazar(1, false)
        assertTrue(m.deformacion.contiene("cuerpo"))
        assertTrue(m.vinculado("cuerpo"))
        assertTrue(m.vinculadoMalla("cuerpo"))
    }
}
