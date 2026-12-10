package com.example.bractanimovia2d.mallas

internal object VinculacionRigida {
    // Una pista de movimiento independiente no se convierte silenciosamente.
    fun disponible(ocupado: Boolean, tieneMovimiento: Boolean, vinculado: Boolean, tieneTramos: Boolean): Boolean =
        !ocupado && !tieneMovimiento && !vinculado && !tieneTramos
}
