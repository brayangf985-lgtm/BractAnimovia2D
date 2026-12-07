package com.example.bractanimovia2d

import android.graphics.Bitmap
import kotlin.math.roundToInt

internal object DatosLineaTiempo {
    /** Copias de vista previa; nunca se amplían las imágenes. */
    internal fun reducirVista(b: Bitmap, lado: Int): Bitmap {
        val largo = maxOf(b.width, b.height)
        if (largo <= lado) return b
        val escala = lado.toFloat() / largo
        return Bitmap.createScaledBitmap(b,
            (b.width * escala).roundToInt().coerceAtLeast(1),
            (b.height * escala).roundToInt().coerceAtLeast(1), true)
    }

    /** El decodificador trabaja exclusivamente con datos comprimidos, sin tocar vistas. */
    @androidx.annotation.WorkerThread
    internal fun leerMiniaturaGuardada(texto: String, lado: Int, maxTexto: Int): Bitmap? {
        if (texto.isEmpty() || texto.length > maxTexto) return null
        return try {
            val bytes = android.util.Base64.decode(texto, android.util.Base64.NO_WRAP)
            val info = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info)
            val limiteAnterior = maxOf(lado, 500)
            if (info.outWidth !in 1..limiteAnterior || info.outHeight !in 1..limiteAnterior) return null
            val original = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            if (maxOf(original.width, original.height) <= lado) return original
            try {
                val escala = lado.toFloat() / maxOf(original.width, original.height)
                Bitmap.createScaledBitmap(original,
                    (original.width * escala).roundToInt().coerceAtLeast(1),
                    (original.height * escala).roundToInt().coerceAtLeast(1), true)
            } finally {
                original.recycle()
            }
        } catch (_: OutOfMemoryError) { null }
        catch (_: Exception) { null }
    }

    @androidx.annotation.WorkerThread
    internal fun codificarMiniatura(b: Bitmap, limite: Int): String? {
        return try {
            val salida = java.io.ByteArrayOutputStream()
            // Mantener el mismo límite de almacenamiento del formato anterior.
            for (calidad in intArrayOf(86, 72, 58, 42)) {
                salida.reset()
                if (!b.compress(Bitmap.CompressFormat.JPEG, calidad, salida)) return null
                if ((salida.size().toLong() + 2L) / 3L * 4L <= limite) {
                    return android.util.Base64.encodeToString(salida.toByteArray(), android.util.Base64.NO_WRAP)
                }
            }
            null
        } catch (_: OutOfMemoryError) { null }
        catch (_: Exception) { null }
    }
}



