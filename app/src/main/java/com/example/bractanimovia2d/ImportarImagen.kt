
package com.example.bractanimovia2d

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.*

/** Importa una copia reducida de la imagen y la conserva en el JSON del proyecto. */
internal object ImportarImagen {
    private const val MAX_LADO = 2048
    private const val MAX_PIXELES = 2_000_000L
    private const val MAX_BYTES = 2 * 1024 * 1024
    const val MAX_CARACTERES_PROYECTO = 12_000_000L
    const val TIPO_TRAZO = "imagen_importada"
    val formatos = arrayOf("image/png", "image/jpeg", "image/webp")

    data class Imagen(val bitmap: Bitmap, val datos: String)

    private fun actividad(contexto: Context): ComponentActivity? {
        var c = contexto
        while (true) {
            if (c is ComponentActivity) return c
            if (c !is ContextWrapper || c.baseContext === c) return null
            c = c.baseContext
        }
    }

    // No requiere acceso general a la galería ni permisos en el manifiesto.
    @androidx.annotation.MainThread
    fun registrar(contexto: Context, resultado: (Uri?) -> Unit): ActivityResultLauncher<Array<String>> {
        val a = actividad(contexto) ?: error("No se pudo abrir el selector de imágenes")
        return a.activityResultRegistry.register(
            "bract.imagen." + UUID.randomUUID().toString(),
            ActivityResultContracts.OpenDocument()
        ) { uri -> resultado(uri) }
    }

    fun memoriaSuficiente(ancho: Int, alto: Int): Boolean {
        val r = Runtime.getRuntime()
        val disponible = r.maxMemory() - (r.totalMemory() - r.freeMemory())
        // Cada capa del motor actual reserva un bitmap ARGB del documento entero.
        return disponible > ancho.toLong() * alto.toLong() * 4L + 24L * 1024 * 1024
    }

    @androidx.annotation.MainThread
    fun prepararAsync(contexto: Context, uri: Uri, ancho: Int, alto: Int,
                      resultado: (Imagen?, String?) -> Unit) {
        val app = contexto.applicationContext
        val principal = Handler(Looper.getMainLooper())
        val trabajo = object : Runnable {
            @androidx.annotation.WorkerThread
            override fun run() {
                var imagen: Imagen? = null
                var fallo: String? = null
                try {
                    imagen = preparar(app, uri, ancho, alto)
                } catch (_: OutOfMemoryError) {
                    fallo = "Memoria insuficiente. Usa una imagen o un lienzo menor."
                } catch (e: Exception) {
                    fallo = e.message ?: "No se pudo importar la imagen"
                }
                val lista = imagen
                val mensaje = fallo
                principal.post(object : Runnable {
                    @androidx.annotation.MainThread
                    override fun run() {
                        resultado(lista, mensaje)
                    }
                })
            }
        }
        try {
            Thread(trabajo, "Bract-ImportarImagen").start()
        } catch (_: OutOfMemoryError) {
            resultado(null, "Memoria insuficiente para iniciar la importación")
        } catch (_: Exception) {
            resultado(null, "No se pudo iniciar la importación")
        }
    }

    private fun dimensiones(w: Int, h: Int, limite: Int): Pair<Int, Int> {
        require(w > 0 && h > 0) { "Imagen inválida" }
        val factor = minOf(1.0, limite.toDouble() / maxOf(w, h),
            sqrt(MAX_PIXELES.toDouble() / (w.toDouble() * h.toDouble())))
        return maxOf(1, floor(w * factor).toInt()) to maxOf(1, floor(h * factor).toInt())
    }

    @androidx.annotation.WorkerThread
    private fun preparar(c: Context, uri: Uri, ancho: Int, alto: Int): Imagen {
        val resolver = c.contentResolver
        val limite = minOf(MAX_LADO, maxOf(ancho, alto).coerceAtLeast(1))
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, info) }
        require(info.outMimeType in formatos) { "Selecciona una imagen PNG, JPG o WebP válida" }
        val (w, h) = dimensiones(info.outWidth, info.outHeight, limite)
        var bitmap = if (Build.VERSION.SDK_INT >= 28) {
            // ImageDecoder también aplica la orientación EXIF automáticamente.
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { d, i, _ ->
                val (dw, dh) = dimensiones(i.size.width, i.size.height, limite)
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                d.setTargetSize(dw, dh)
            }
        } else {
            var muestra = 1
            while (info.outWidth / muestra > w || info.outHeight / muestra > h) {
                muestra *= 2
            }
            val opciones = BitmapFactory.Options().apply {
                inSampleSize = muestra
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opciones) }
                ?: error("No se pudo leer la imagen")
        }
        try {
            val (dw, dh) = dimensiones(bitmap.width, bitmap.height, limite)
            if (bitmap.width != dw || bitmap.height != dh) {
                val reducido = Bitmap.createScaledBitmap(bitmap, dw, dh, true)
                if (reducido !== bitmap) { bitmap.recycle(); bitmap = reducido }
            }
            if (Build.VERSION.SDK_INT in 24..27) {
                val orientacion = try {
                    resolver.openInputStream(uri)?.use {
                        ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                    } ?: ExifInterface.ORIENTATION_NORMAL
                } catch (_: Exception) { ExifInterface.ORIENTATION_NORMAL }
                val m = Matrix()
                when (orientacion) {
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
                    ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
                    ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
                    ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(-90f); m.postScale(-1f, 1f) }
                    ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
                }
                if (!m.isIdentity) {
                    val orientado = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
                    if (orientado !== bitmap) { bitmap.recycle(); bitmap = orientado }
                }
            }
            // JPEG para fotografías opacas; PNG conserva el canal alfa.
            // Las imágenes con transparencia no se convierten a JPEG.
            val formato = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            while (true) {
                val salida = ByteArrayOutputStream()
                check(bitmap.compress(formato, 90, salida)) { "No se pudo guardar la imagen" }
                if (salida.size() <= MAX_BYTES) {
                    val bytes = salida.toByteArray()
                    val copia = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: error("No se pudo preparar la imagen")
                    try {
                        val datos = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        return Imagen(copia, datos)
                    } catch (e: Throwable) {
                        copia.recycle()
                        throw e
                    }
                }
                // PNG ruidoso: reducir gradualmente sin sacrificar la transparencia.
                val nw = maxOf(1, (bitmap.width * 0.75f).toInt())
                val nh = maxOf(1, (bitmap.height * 0.75f).toInt())
                check(nw != bitmap.width || nh != bitmap.height) { "Imagen demasiado grande" }
                val reducido = Bitmap.createScaledBitmap(bitmap, nw, nh, true)
                if (reducido !== bitmap) { bitmap.recycle(); bitmap = reducido }
            }
        } finally {
            bitmap.recycle()
        }
    }

    fun decodificar(datos: String): Bitmap {
        require(datos.length <= ((MAX_BYTES + 2) / 3) * 4) { "Imagen guardada demasiado grande" }
        val bytes = Base64.decode(datos, Base64.NO_WRAP)
        require(bytes.size <= MAX_BYTES) { "Imagen guardada demasiado grande" }
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info)
        require(info.outWidth in 1..MAX_LADO && info.outHeight in 1..MAX_LADO &&
                info.outWidth.toLong() * info.outHeight <= MAX_PIXELES) { "Imagen guardada inválida" }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: error("Imagen guardada inválida")
    }

    // Inserción centrada y proporcional, sin recortes ni deformación inicial.
    fun dibujar(canvas: Canvas, bitmap: Bitmap, ancho: Int, alto: Int) {
        val escala = minOf(ancho.toFloat() / bitmap.width, alto.toFloat() / bitmap.height)
        val w = bitmap.width * escala
        val h = bitmap.height * escala
        val x = (ancho - w) / 2f
        val y = (alto - h) / 2f
        canvas.drawBitmap(bitmap, null, RectF(x, y, x + w, y + h),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }
}