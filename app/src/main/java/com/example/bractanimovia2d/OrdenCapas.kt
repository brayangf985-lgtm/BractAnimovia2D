package com.example.bractanimovia2d

/** Devuelve las mismas referencias en orden de fondo a frente. */
internal fun <T> ordenarCapasPorId(capas: List<T>, orden: List<String>, id: (T) -> String): List<T>? {
    if (capas.size != orden.size) return null
    val porId = capas.associateBy(id).toMutableMap()
    if (porId.size != capas.size) return null
    return orden.map { porId.remove(it) ?: return null }
}

internal data class EstadoOrdenCapas(val ids: List<String>, val activa: String) {
    fun mover(origen: Int, destino: Int): EstadoOrdenCapas? {
        if (origen !in ids.indices || destino !in ids.indices || origen == destino) return null
        val nuevoOrden = ids.toMutableList()
        val elegida = nuevoOrden.removeAt(origen)
        nuevoOrden.add(destino, elegida)
        return EstadoOrdenCapas(nuevoOrden, elegida)
    }
}

/** El historial de orden conserva solo identidades, sin dibujos ni imágenes. */
internal class HistorialOrdenCapas {
    private data class Cambio(val antes: EstadoOrdenCapas, val despues: EstadoOrdenCapas)
    private val atras = ArrayDeque<Cambio>()
    private val adelante = ArrayDeque<Cambio>()

    fun limpiar() {
        atras.clear()
        adelante.clear()
    }

    fun registrar(antes: EstadoOrdenCapas, despues: EstadoOrdenCapas) {
        if (atras.size == 32) atras.removeFirst()
        atras.addLast(Cambio(antes, despues))
        adelante.clear()
    }

    fun deshacerDisponible(ids: List<String>) = atras.lastOrNull()?.despues?.ids == ids
    fun rehacerDisponible(ids: List<String>) = adelante.lastOrNull()?.antes?.ids == ids

    fun recorrer(ids: List<String>, rehacer: Boolean, aplicar: (EstadoOrdenCapas) -> Boolean): Boolean {
        val origen = if (rehacer) adelante else atras
        val destino = if (rehacer) atras else adelante
        val cambio = origen.lastOrNull() ?: return false
        val estado = if (rehacer) cambio.despues else cambio.antes
        val esperado = if (rehacer) cambio.antes else cambio.despues
        if (ids != esperado.ids || !aplicar(estado)) return false
        destino.addLast(origen.removeLast())
        return true
    }
}
