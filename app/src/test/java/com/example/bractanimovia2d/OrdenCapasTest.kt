package com.example.bractanimovia2d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OrdenCapasTest {
    @Test
    fun mueveAlFrenteYAlFondoReutilizandoReferencias() {
        val fondo = "fondo" to Any()
        val medio = "medio" to Any()
        val frente = "frente" to Any()
        val capas = listOf(fondo, medio, frente)
        val inicial = EstadoOrdenCapas(capas.map { it.first }, medio.first)

        val alFrente = requireNotNull(inicial.mover(0, 2))
        val ordenadas = requireNotNull(ordenarCapasPorId(capas, alFrente.ids) { it.first })
        assertEquals(listOf("medio", "frente", "fondo"), alFrente.ids)
        assertEquals("fondo", alFrente.activa)
        assertSame(fondo, ordenadas.last())
        assertSame(medio, ordenadas.first())

        val alFondo = requireNotNull(alFrente.mover(2, 0))
        assertEquals(inicial.ids, alFondo.ids)
    }

    @Test
    fun rechazaIdsDuplicadosODesconocidosYPosicionesInvalidas() {
        val capas = listOf("a", "b")
        assertNull(ordenarCapasPorId(capas, listOf("a", "a")) { it })
        assertNull(ordenarCapasPorId(capas, listOf("a", "c")) { it })
        assertNull(ordenarCapasPorId(listOf("a", "a"), capas) { it })
        assertNull(EstadoOrdenCapas(capas, "a").mover(0, 2))
    }

    @Test
    fun deshaceYRehaceSinModificarElHistorialSiFallaLaAplicacion() {
        val historial = HistorialOrdenCapas()
        val antes = EstadoOrdenCapas(listOf("a", "b", "c"), "a")
        val despues = requireNotNull(antes.mover(2, 0))
        historial.registrar(antes, despues)

        assertFalse(historial.recorrer(despues.ids, false) { false })
        assertTrue(historial.deshacerDisponible(despues.ids))
        assertFalse(historial.recorrer(listOf("c", "otro"), false) { error("orden incompatible") })

        assertTrue(historial.recorrer(despues.ids, false) {
            assertEquals(antes, it)
            true
        })
        assertTrue(historial.recorrer(antes.ids, true) {
            assertEquals(despues, it)
            true
        })
    }
}
