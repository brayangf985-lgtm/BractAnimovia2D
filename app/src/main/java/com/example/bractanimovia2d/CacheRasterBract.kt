package com.example.bractanimovia2d

import android.graphics.Bitmap

// Caché descartable, no forma parte del archivo de proyecto. Nunca sustituye los trazos.
// Guarda los bytes nativos del bitmap (incluido alfa premultiplicado), sin escalar ni JPEG.
internal class CacheRasterBract(private val directorio: java.io.File,
                                private val ancho: Int, private val alto: Int, private val fondo: Int) {
    private val maximo = 96L * MemoriaBract.MIB
    private val maxCapa = 32L * MemoriaBract.MIB
    private val marca = 0x42524331

    fun clave(datos: String): String? = try {
        val sha = java.security.MessageDigest.getInstance("SHA-256")
        sha.update("bract-raster-1:$ancho:$alto:$fondo:".toByteArray(Charsets.UTF_8))
        sha.update(datos.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        buildString(64) {
            for (byte in sha.digest()) {
                val n = byte.toInt() and 255
                append(hex[n ushr 4]); append(hex[n and 15])
            }
        }
    } catch (_: OutOfMemoryError) { null } catch (_: Exception) { null }

    private fun archivo(clave: String, posicion: Int) = java.io.File(directorio, "$clave-$posicion.ras")

    private fun apto(b: Bitmap): Boolean = !b.isRecycled && b.isMutable &&
            b.config == Bitmap.Config.ARGB_8888 && b.byteCount.toLong() in 1L..maxCapa &&
            MemoriaBract.disponible() > b.byteCount.toLong() + MemoriaBract.margen

    fun recuperar(clave: String?, posicion: Int, b: Bitmap): Boolean {
        if (clave == null || !apto(b)) return false
        val archivo = archivo(clave, posicion)
        if (!archivo.isFile) return false
        val inflater = java.util.zip.Inflater()
        return try {
            java.io.DataInputStream(java.util.zip.InflaterInputStream(
                java.io.BufferedInputStream(archivo.inputStream(), 65536), inflater, 65536)).use { entrada ->
                if (entrada.readInt() != marca || entrada.readInt() != b.width ||
                    entrada.readInt() != b.height || entrada.readInt() != b.rowBytes ||
                    entrada.readInt() != b.byteCount) return false
                val datos = ByteArray(b.byteCount)
                entrada.readFully(datos)
                if (entrada.read() != -1) return false
                b.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(datos))
            }
            true
        } catch (_: OutOfMemoryError) { false }
        catch (_: Exception) { archivo.delete(); false }
        finally { inflater.end() }
    }

    // Solo llamar en un hilo auxiliar sobre un documento privado o retirado definitivamente.
    fun guardar(clave: String?, posicion: Int, b: Bitmap) {
        if (clave == null || !apto(b)) return
        var temporal: java.io.File? = null
        val destino = archivo(clave, posicion)
        try {
            if (destino.isFile) return
            if (!directorio.isDirectory && !directorio.mkdirs() && !directorio.isDirectory) return
            // No ocupar el almacenamiento cuando el dispositivo tiene poco espacio.
            if (directorio.usableSpace < 128L * MemoriaBract.MIB) return
            val datos = ByteArray(b.byteCount)
            b.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(datos))
            val tmp = java.io.File.createTempFile("raster-", ".tmp", directorio)
            temporal = tmp
            val deflater = java.util.zip.Deflater(java.util.zip.Deflater.BEST_SPEED)
            try {
                java.io.DataOutputStream(java.util.zip.DeflaterOutputStream(
                    java.io.BufferedOutputStream(tmp.outputStream(), 65536), deflater, 65536)).use { salida ->
                    salida.writeInt(marca); salida.writeInt(b.width); salida.writeInt(b.height)
                    salida.writeInt(b.rowBytes); salida.writeInt(b.byteCount); salida.write(datos)
                }
            } finally { deflater.end() }
            if (!destino.isFile && tmp.length() in 1L..maxCapa) tmp.renameTo(destino)
            podar()
        } catch (_: OutOfMemoryError) { }
        catch (_: Exception) { }
        finally { temporal?.delete() }
    }

    private fun podar() {
        val archivos = directorio.listFiles()?.filter { it.isFile && it.name.endsWith(".ras") }
            ?.sortedBy { it.lastModified() } ?: return
        var bytes = archivos.sumOf { it.length() }
        var cantidad = archivos.size
        for (f in archivos) {
            if (bytes <= maximo && cantidad <= 240) break
            val largo = f.length()
            if (f.delete()) { bytes -= largo; cantidad-- }
        }
        // Restos de escrituras interrumpidas por el sistema, nunca archivos del usuario.
        val ahora = System.currentTimeMillis()
        directorio.listFiles()?.filter { it.name.endsWith(".tmp") && ahora - it.lastModified() > 3600000L }
            ?.forEach { it.delete() }
    }
}




