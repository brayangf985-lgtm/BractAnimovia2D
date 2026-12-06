






package com.example.bractanimovia2d

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import org.json.JSONArray
import org.json.JSONObject
import java.util.BitSet
import java.util.ArrayDeque
import kotlin.math.*

// Caché descartable, no forma parte del archivo de proyecto. Nunca sustituye los trazos.
// Guarda los bytes nativos del bitmap (incluido alfa premultiplicado), sin escalar ni JPEG.
private class CacheRasterBract(private val directorio: java.io.File,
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

internal class Lienzo(
    context: Context,
    private val ancho: Int,
    private val alto: Int,
    private val colorFondo: Int
) : View(context), EditorFotogramas {

    var colorPincel = Color.BLACK
    override var grosor: Float = 8f
    var opacidad = 100
    var tipoPincel = "tinta"
    var relleno = false
    override var modificado = false

    var herramienta = "pincel"
        set(value) {
            field = value
            quitarSeleccion()
        }

    var alTomarColor: ((Int) -> Unit)? = null

    private class MotorRaster {
        val pinceles = MotorPinceles()
        val pintura = Paint()
        val figura = Path()
    }
    private val rasterUI = MotorRaster()
    // Un solo trabajo auxiliar por editor; conserva las puntas de pincel ya generadas.
    // Este motor jamás se comparte con el hilo que recibe los trazos del usuario.
    private val rasterAuxiliar by lazy { MotorRaster() }
    private val cacheRaster = CacheRasterBract(java.io.File(context.cacheDir, "bract-raster-v1"), ancho, alto, colorFondo)
    private var modoCarga = "—"
    private var detalleCarga = ""
    override fun diagnosticoCarga(): String = if (detalleCarga.isEmpty()) modoCarga else "$modoCarga · $detalleCarga"
    private var archivandoRaster = false

    // El documento ya no está en el editor ni en la caché RAM, así que no puede editarse.
    // Solo un archivado auxiliar a la vez. Si no cabe, el JSON sigue siendo suficiente.
    private fun archivarRetirado(clave: String, estado: FotogramaReciente) {
        if (archivandoRaster || rasterEnCurso || !isAttachedToWindow || estado.bytes > limiteFotogramas) return
        archivandoRaster = true
        try {
            Thread({
                try {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                    // Verificar que la clave describe el documento retirado; de otro modo no publicar.
                    if (estado.documento.serializar().toString() == clave) {
                        val k = cacheRaster.clave(clave)
                        for ((i, capa) in estado.documento.capas.withIndex()) {
                            // El historial vacío representa una capa transparente. No archivar
                            // 8 MiB de píxeles vacíos por cada pista y pose.
                            if (capa.trazos.isNotEmpty()) cacheRaster.guardar(k, i, capa.bitmap)
                        }
                    }
                } catch (_: OutOfMemoryError) { } catch (_: Exception) { }
                finally { entregaRaster.post { archivandoRaster = false } }
            }, "Bract-ArchivoRaster").start()
        } catch (_: OutOfMemoryError) { archivandoRaster = false }
        catch (_: Exception) { archivandoRaster = false }
    }

    // SISTEMA DE CAPAS

    private var capas = CapasDibujo(
        ancho,
        alto,
        colorFondo
    )

    // Cache de documentos editables recientes: conserva las capas y los trazos,
    // no solo la imagen compuesta. Solo se guardan documentos fuera de uso.
    private data class FotogramaReciente(val documento: CapasDibujo, val bytes: Long, val especulativo: Boolean)
    // Orden de incorporación, no de lectura: generar miniaturas no cambia la prioridad.
    private val fotogramasRecientes = LinkedHashMap<String, FotogramaReciente>(3, 0.75f, false)
    private var memoriaFotogramas = 0L
    private var rasterEnCurso = false
    private var generacionRaster = 0L
    private val entregaRaster = android.os.Handler(android.os.Looper.getMainLooper())
    override fun preparandoRaster(): Boolean = rasterEnCurso || archivandoRaster
    private val limiteFotogramas = MemoriaBract.fotogramas

    private fun memoriaDisponibleFotogramas(): Long = MemoriaBract.disponible()

    private fun retirarFotogramaReciente(clave: String): FotogramaReciente? {
        val estado = fotogramasRecientes.remove(clave) ?: return null
        memoriaFotogramas -= estado.bytes
        return estado
    }

    private fun vaciarFotogramasRecientes() {
        generacionRaster++
        // No reciclar bitmaps usados por el RenderThread: soltar sus referencias.
        fotogramasRecientes.clear()
        memoriaFotogramas = 0L
    }

    private fun resumenRAM(): String = "RAM ${fotogramasRecientes.size} · ${memoriaFotogramas / MemoriaBract.MIB}/${limiteFotogramas / MemoriaBract.MIB} MiB"
    private fun resumenCapas(): String = "Capas ${capas.capas.size} · vacías ${capas.capas.count { it.trazos.isEmpty() }}"

    private fun cabePreparacion(bytes: Long): Boolean =
        fotogramasRecientes.size < MemoriaBract.maxFotogramas &&
                bytes <= limiteFotogramas - memoriaFotogramas

    // Reservar espacio para un vecino sin expulsar los dibujos del entorno inmediato.
    // Se calcula el plan completo antes de quitar referencias; nunca se reciclan
    // bitmaps que Android podría estar presentando.
    private fun reservarVecino(bytes: Long, cercanos: List<String>): Boolean {
        if (bytes > limiteFotogramas) return false
        if (cabePreparacion(bytes)) return true
        val candidatos = fotogramasRecientes.entries.filter { it.key !in cercanos }
            .sortedBy { if (it.value.especulativo) 0 else 1 }
        val quitar = ArrayList<String>()
        var ocupada = memoriaFotogramas
        var cantidad = fotogramasRecientes.size
        for (entrada in candidatos) {
            if (cantidad < MemoriaBract.maxFotogramas && bytes <= limiteFotogramas - ocupada) break
            quitar.add(entrada.key)
            ocupada -= entrada.value.bytes
            cantidad--
        }
        if (cantidad >= MemoriaBract.maxFotogramas || bytes > limiteFotogramas - ocupada) return false
        // Sin compresión ni escritura al disco aquí: el vecino tiene prioridad.
        for (clave in quitar) retirarFotogramaReciente(clave)
        return true
    }

    private fun conservarFotograma(clave: String, documento: CapasDibujo, especulativo: Boolean = false) {
        if (documento === capas) return
        // La caché es opcional: un fallo aquí no puede invalidar un salto ya aplicado.
        try {
            for (capa in documento.capas) capa.repetidos.clear()
            val bytes = documento.capas.fold(0L) { total, capa ->
                total + capa.bytesRaster + 512L + capa.trazos.sumOf { 256L + it.puntos.size.toLong() * 40L }
            }
            // La precarga nunca expulsa dibujos que el usuario ya visitó.
            if (especulativo && !cabePreparacion(bytes)) return
            if (bytes > limiteFotogramas) return
            if (memoriaDisponibleFotogramas() < MemoriaBract.margen) {
                if (!especulativo) vaciarFotogramasRecientes()
                return
            }
            retirarFotogramaReciente(clave)
            while (fotogramasRecientes.isNotEmpty() &&
                (fotogramasRecientes.size >= MemoriaBract.maxFotogramas || memoriaFotogramas + bytes > limiteFotogramas)) {
                val antiguaClave = fotogramasRecientes.entries.firstOrNull { it.value.especulativo }?.key
                    ?: fotogramasRecientes.keys.first()
                retirarFotogramaReciente(antiguaClave)?.let { archivarRetirado(antiguaClave, it) }
            }
            fotogramasRecientes[clave] = FotogramaReciente(documento, bytes, especulativo)
            memoriaFotogramas += bytes
        } catch (_: OutOfMemoryError) {
            vaciarFotogramasRecientes()
        } catch (_: Exception) {
            vaciarFotogramasRecientes()
        }
    }

    // LINEA DE TIEMPO 0.9.2
    private val fotogramaVacio = capas.serializar().toString()
    private val lineaTiempo: LineaTiempo by lazy { LineaTiempo(this, this) }
    private var vistaFotograma: Bitmap? = null
    private var ultimoContactoVista = 0L

    private fun notificarEdicion() {
        modificado = true
        lineaTiempo.edicionRealizada()
    }


    private var actual: Trazo? = null

    // SISTEMA DE SELECCION

    private var controlSeleccion:
            ControlTransformacion? = null

    private var toqueSeleccion = false

    private val filtro = Paint(
        Paint.ANTI_ALIAS_FLAG or
                Paint.FILTER_BITMAP_FLAG
    )

    private val pinturaFondo = Paint()

    private val area = RectF(
        0f, 0f,
        ancho.toFloat(),
        alto.toFloat()
    )

    private val matriz = Matrix()
    private val inversa = Matrix()

    private var zoom = 1f
    private var giro = 0f
    private var panX = 0f
    private var panY = 0f

    private var gestos = false
    private var dosDedos = false

    private var anteriorX = 0f
    private var anteriorY = 0f
    private var distancia = 0f
    private var angulo = 0f

    private val punto = FloatArray(2)

    // CUENTAGOTAS CON LUPA

    private var lupaVisible = false
    private var lupaX = 0f
    private var lupaY = 0f
    private var lupaDocX = 0f
    private var lupaDocY = 0f

    private val pinturaLupa =
        Paint(Paint.ANTI_ALIAS_FLAG)

    private val caminoLupa = Path()

    private fun dp(valor: Int): Int =
        (valor * resources.displayMetrics.density)
            .roundToInt()

    init {

        setBackgroundColor(
            Color.parseColor("#303840")
        )

        contentDescription = "Lienzo de dibujo"

        if (Color.alpha(colorFondo) == 0) {

            val mosaico = Bitmap.createBitmap(
                64, 64,
                Bitmap.Config.ARGB_8888
            )

            val c = Canvas(mosaico)

            c.drawColor(Color.WHITE)

            val p = Paint().apply {
                color = Color.LTGRAY
            }

            c.drawRect(
                0f, 0f, 32f, 32f, p
            )

            c.drawRect(
                32f, 32f, 64f, 64f, p
            )

            pinturaFondo.shader = BitmapShader(
                mosaico,
                Shader.TileMode.REPEAT,
                Shader.TileMode.REPEAT
            )

        } else {

            pinturaFondo.color = colorFondo
        }
    }

    // SELECCION 0.7: regiones, portapapeles e historial.
    private class SeleccionRegion(
        val capa: CapaDibujo,
        val puntos: FloatArray,
        val imagen: Bitmap,
        val estado: TransformacionCapa,
        val png: String? = null,
        val idObjeto: String? = null
    )

    private var seleccionRegion: SeleccionRegion? = null
    private var modoRegion: String? = null
    // Identidad local al fotograma y a la capa: registro, no pista de movimiento.
    private var lazoIdentidadObjeto = false
    private var contornoIdentificado: FloatArray? = null
    private var capaContornoIdentificado: CapaDibujo? = null
    private var trabajoIdentidad = 0L
    private var objetoEnEdicion: String? = null
    private var objetoGesto: String? = null
    private var borrandoTramo=false
    private var borradoEnCurso: BorradoObjetoBract?=null
    private val puntosBorrado=ArrayList<Float>(256)
    private var caminoBorradoPreview: Path?=null
    private var gestoBorrado=false
    private var gestoObjetoConsumido=false
    private var ultimoPreviewBorrado=0L
    private fun terminarToqueObjeto() {
        toqueValido=false; maxDedos=0; posiciones.clear(); gestoObjetoConsumido=false
        parent?.requestDisallowInterceptTouchEvent(false)
    }
    private fun cancelarBorradoTramo() {
        gestoBorrado=false; borradoEnCurso=null; puntosBorrado.clear(); caminoBorradoPreview=null; ultimoPreviewBorrado=0L
    }
    private var fotogramaGestoObjeto = -1
    private fun salirEdicionTramo() {
        if (objetoEnEdicion==null && objetoGesto==null) return
        objetoEnEdicion=null; objetoGesto=null; gestoMovimiento=false; poseGestoMovimiento=null
        borrandoTramo=false; cancelarBorradoTramo(); terminarToqueObjeto()
        inicioGestoMovimiento=null; rectGestoMovimiento=null; tiradorMovimiento=-1; dedosMovimiento=0
        parent?.requestDisallowInterceptTouchEvent(false)
        lineaTiempo.actualizarIdentificacionObjeto(); invalidate()
    }
    private val tipoIdentidadObjeto = "bract_objeto_identificado_v1"
    private var gestoRegion = false
    private val puntosRegion = ArrayList<PointF>()
    private var portapapeles: String? = null
    private val pinturaSeleccion = Paint(Paint.ANTI_ALIAS_FLAG)

    // IMPORTACION DE IMAGENES 0.8.0
    private var selectorImagen: ActivityResultLauncher<Array<String>>? = null
    private var importandoImagen = false

    @androidx.annotation.MainThread
    private fun importarImagen(referencia: Boolean) {
        if (importandoImagen) { aviso("Ya se está importando una imagen"); return }
        quitarSeleccion()
        if (!ImportarImagen.memoriaSuficiente(ancho, alto)) {
            vaciarHistorialRapido()
            vaciarFotogramasRecientes()
        }
        if (!ImportarImagen.memoriaSuficiente(ancho, alto)) {
            aviso("Memoria insuficiente para otra capa")
            return
        }
        try {
            importandoImagen = true
            selectorImagen = ImportarImagen.registrar(context) { uri ->
                selectorImagen?.unregister()
                selectorImagen = null
                if (uri == null || !isAttachedToWindow) {
                    importandoImagen = false
                } else {
                    aviso("Preparando imagen…")
                    ImportarImagen.prepararAsync(context, uri, ancho, alto) { imagen, error ->
                        importandoImagen = false
                        if (!isAttachedToWindow) {
                            imagen?.bitmap?.recycle()
                        } else if (imagen == null) {
                            aviso(error ?: "No se pudo importar la imagen")
                        } else {
                            insertarImagen(imagen, referencia)
                        }
                    }
                }
            }
            selectorImagen?.launch(ImportarImagen.formatos)
        } catch (_: Exception) {
            selectorImagen?.unregister()
            selectorImagen = null
            importandoImagen = false
            aviso("No se pudo abrir la galería")
        }
    }

    @androidx.annotation.MainThread
    private fun insertarImagen(imagen: ImportarImagen.Imagen, referencia: Boolean) {
        try {
            quitarSeleccion()
            var total = imagen.datos.length.toLong()
            for (capa in capas.capas) {
                for (t in capa.trazos) {
                    if (t.tipo == ImportarImagen.TIPO_TRAZO) total += t.pincel.length
                }
                for (t in capa.repetidos) {
                    if (t.tipo == ImportarImagen.TIPO_TRAZO) total += t.pincel.length
                }
            }
            if (total > ImportarImagen.MAX_CARACTERES_PROYECTO) {
                aviso("Límite de imágenes importadas del proyecto alcanzado")
                return
            }
            if (!ImportarImagen.memoriaSuficiente(ancho, alto)) {
                vaciarHistorialRapido()
                vaciarFotogramasRecientes()
            }
            if (!ImportarImagen.memoriaSuficiente(ancho, alto)) {
                aviso("Memoria insuficiente para otra capa")
                return
            }
            val t = Trazo(Color.BLACK, 1f, 100, false,
                ImportarImagen.TIPO_TRAZO, imagen.datos, false)
            t.agregar(0f, 0f)
            val cantidadAnterior = capas.capas.size
            capas.nueva()
            if (capas.capas.size <= cantidadAnterior) {
                aviso("No se pudo crear otra capa")
                return
            }
            val capa = capas.activa
            notificarEdicion()
            // La referencia se puede transformar antes de bloquearla manualmente.
            capa.nombre = if (referencia) "Referencia" else "Imagen"
            capa.opacidad = if (referencia) 40 else 100
            ImportarImagen.dibujar(capa.canvas, imagen.bitmap, ancho, alto)
            capa.trazos.add(t)
            capa.repetidos.clear()
            herramienta = "pincel"
            notificarEdicion()
            invalidate()
            aviso(if (referencia) "Referencia importada. Selecciona la capa para ajustarla."
            else "Imagen importada. Selecciona la capa para transformarla.")
        } catch (_: OutOfMemoryError) {
            aviso("Memoria insuficiente al crear la capa")
        } catch (_: Exception) {
            aviso("No se pudo insertar la imagen")
        } finally {
            imagen.bitmap.recycle()
        }
    }

    fun seleccionarCapa() {
        if (lineaTiempo.enReproduccion) return
        val opciones = ArrayList<String>()
        val acciones = ArrayList<() -> Unit>()
        fun opcion(nombre: String, accion: () -> Unit) {
            opciones.add(nombre)
            acciones.add(accion)
        }
        if (seleccionRegion != null) {
            opcion("Aplicar y salir") { quitarSeleccion() }
            opcion("Copiar") { copiarSeleccion(false) }
            if (seleccionRegion?.png == null) {
                opcion("Cortar") { copiarSeleccion(true) }
            }
            opcion("Cancelar transformación") { descartarSeleccion() }
        } else {
            opcion("Capa completa") { iniciarSeleccionCompleta() }
            opcion("Rectángulo") { prepararRegion("rectangulo") }
            opcion("Lazo libre") { prepararRegion("lazo") }
            if (portapapeles != null) {
                opcion("Pegar") { pegarSeleccion() }
            }
            if (modoRegion != null) {
                opcion("Salir de selección") { descartarSeleccion() }
            }
        }
        opcion("Importar imagen") { importarImagen(false) }
        opcion("Importar referencia") { importarImagen(true) }
        androidx.appcompat.app.AlertDialog.Builder(context)
            .setTitle("Seleccionar e importar")
            .setItems(opciones.toTypedArray()) { _, i -> acciones[i]() }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun prepararSeleccionMovimiento(): Boolean {
        val p = movimientosVisibles[capas.activa.id]?.pose
        if (p != null && p != PoseClaveBract()) { aviso("Para transformar regiones, usa una pose neutra; el pincel sí funciona en poses animadas"); return false }
        return prepararDibujoMovimiento()
    }
    override fun identificandoObjeto(): Boolean = lazoIdentidadObjeto || seleccionRegion?.idObjeto != null || objetoEnEdicion!=null

    override fun cancelarIdentificacionObjeto() {
        salirEdicionTramo()
        if (lazoIdentidadObjeto) {
            lazoIdentidadObjeto = false; modoRegion = null; gestoRegion = false
            puntosRegion.clear(); parent?.requestDisallowInterceptTouchEvent(false)
            lineaTiempo.actualizarIdentificacionObjeto()
        }
        trabajoIdentidad++
        contornoIdentificado = null; capaContornoIdentificado = null
        invalidate()
    }

    override fun alternarIdentificacionObjeto() {
        if(objetoEnEdicion!=null) { salirEdicionTramo(); return }
        if (seleccionRegion?.idObjeto != null) { quitarSeleccion(); return }
        if (lazoIdentidadObjeto) { cancelarIdentificacionObjeto(); return }
        if (operacionImagenPendiente() || lineaTiempo.enReproduccion || lineaTiempo.navegandoFotogramas) return
        quitarSeleccion()
        val capa = capas.activa
        val hayAnimados = lineaTiempo.tramosObjetos().any { lineaTiempo.editarTramoObjeto(it) }
        if (!hayAnimados && !puedeDibujar()) return
        if (!hayAnimados && lineaTiempo.capaTieneMovimientoAnterior(capa.id)) {
            aviso("Esta capa usa el motor anterior. Prueba en una capa sin movimiento."); return
        }
        if (!hayAnimados && !capa.transformacion.matriz().isIdentity) {
            aviso("Aplica primero la transformación normal de la capa"); return
        }
        if (!hayAnimados && capa.bitmapSiExiste == null) { aviso("Dibuja primero un objeto"); return }
        lazoIdentidadObjeto = true; modoRegion = "lazo"; puntosRegion.clear()
        lineaTiempo.actualizarIdentificacionObjeto()
        aviso("Rodea un dibujo o toca un objeto animado")
        invalidate()
    }

    override fun idObjetoEnEdicion(): String? = objetoEnEdicion
    override fun seleccionarObjetoDesdeBarra(id: String) {
        val o=lineaTiempo.tramoObjeto(id) ?: return
        if (!lineaTiempo.editarTramoObjeto(o) || operacionImagenPendiente()) return
        quitarSeleccion(); cancelarIdentificacionObjeto()
        objetoEnEdicion=id; borrandoTramo=false
        lineaTiempo.actualizarIdentificacionObjeto(); invalidate()
    }

    override fun accionObjetoDisponible(): String? = when {
        objetoEnEdicion != null -> "Opciones"
        seleccionRegion?.idObjeto != null -> "Animar"
        else -> null
    }

    override fun accionObjetoSeleccionado() {
        if (operacionImagenPendiente() || lineaTiempo.enReproduccion || lineaTiempo.navegandoFotogramas) return
        objetoEnEdicion?.let { id -> lineaTiempo.tramoObjeto(id)?.let { menuTramoObjeto(it) }; return }
        val s=seleccionRegion ?: return
        val id=s.idObjeto ?: return
        val capa=s.capa
        quitarSeleccion() // Confirmar la pose local antes de recortar el recurso.
        if (capas.activa !== capa) return
        val previo=lineaTiempo.tramoObjeto(id)
        if (previo!=null) { menuTramoObjeto(previo); return }
        val registro=registrosIdentidad(capa).firstOrNull { it.optString("id")==id } ?: return
        crearTramoIdentificado(capa,registro)
    }

    private fun abrirObjetoIdentificado(puntos: FloatArray,id: String) {
        if (id.isBlank() || !puedeDibujar() || lineaTiempo.enReproduccion || lineaTiempo.navegandoFotogramas || operacionImagenPendiente()) return
        if (lineaTiempo.capaTieneMovimientoAnterior(capas.activa.id) || !capas.activa.transformacion.matriz().isIdentity) {
            aviso("Selecciona una capa sin transformación previa"); return
        }
        val tramo = lineaTiempo.tramoObjeto(id)
        if (tramo != null) { menuTramoObjeto(tramo); return }
        if (MemoriaBract.disponible() < ancho.toLong()*alto*4L + MemoriaBract.margen) {
            aviso("Memoria insuficiente para transformar"); return
        }
        iniciarRegion(puntos,id)
        lineaTiempo.actualizarIdentificacionObjeto()
        if (seleccionRegion?.idObjeto==id) aviso("Arrastra el marco · Animar para crear movimiento · rombo para salir")
    }

    private fun seleccionarObjetoAnimado(x: Float, y: Float): Boolean {
        mapear(x,y)
        val n = lineaTiempo.fotogramaObjetoActual()
        val candidatos = lineaTiempo.tramosObjetos().toList().asReversed()
        for (o in candidatos) {
            if (!lineaTiempo.editarTramoObjeto(o) || o.imagen.isRecycled) continue
            val pose = o.pose(n) ?: continue
            if (pose.opacidad <= 0) continue
            val inversa = Matrix()
            if (!matrizMovimiento(pose).invert(inversa)) continue
            val local = floatArrayOf(punto[0],punto[1])
            inversa.mapPoints(local)
            if (!o.rect().contains(local[0],local[1])) continue
            // Seleccionar por el marco del objeto, también si es un dibujo hueco.
            // Un objeto borrado completamente en este fotograma no captura toques.
            val camino = o.recorte(n)
            if (camino != null && camino.isEmpty) continue
            objetoEnEdicion = o.id
            borrandoTramo = false
            lineaTiempo.actualizarIdentificacionObjeto()
            invalidate()
            aviso("Mueve el objeto; la clave se guarda al soltar")
            return true
        }
        return false
    }

    private fun seleccionarRegistradoAlToque(x: Float,y: Float): Boolean {
        val capa=capas.activa
        if (!puedeDibujar(false) || lineaTiempo.capaTieneMovimientoAnterior(capa.id) || !capa.transformacion.matriz().isIdentity) return false
        val b=capa.bitmapSiExiste ?: return false
        if (b.isRecycled) return false
        mapear(x,y)
        val px=punto[0]; val py=punto[1]
        if (px < 0f || py < 0f || px >= b.width.toFloat() || py >= b.height.toFloat()) return false
        for (o in registrosIdentidad(capa).asReversed()) {
            val a=o.optJSONArray("lazo") ?: continue
            val id=o.optString("id"); if (id.isBlank() || a.length()<6 || a.length()%2!=0) continue
            val p=FloatArray(a.length()) { a.optDouble(it,Double.NaN).toFloat() }
            if (p.any { !it.isFinite() }) continue
            if (puntoDentroLazo(p,px,py)) {
                abrirObjetoIdentificado(p,id)
                return true
            }
        }
        return false
    }

    private fun puntoDentroLazo(p: FloatArray, x: Float, y: Float): Boolean {
        if (p.size < 6 || p.size % 2 != 0) return false
        var dentro = false
        var j = p.size - 2
        var i = 0
        while (i < p.size) {
            val xi=p[i]; val yi=p[i+1]; val xj=p[j]; val yj=p[j+1]
            if ((yi > y) != (yj > y)) {
                if (x < (xj-xi)*(y-yi)/(yj-yi)+xi) dentro = !dentro
            }
            j=i; i+=2
        }
        return dentro
    }

    // Identidad y posición derivadas del historial de ESTE fotograma.
    // La transformación normal ya sabe reproducir/rehacer el cambio de píxeles.
    private fun registrosIdentidad(capa: CapaDibujo): List<JSONObject> {
        val objetos = LinkedHashMap<String, JSONObject>()
        for (t in capa.trazos) {
            if (t.tipo != tipoIdentidadObjeto && t.tipo != "seleccion_region") continue
            try {
                val datos = JSONObject(t.pincel)
                if (t.tipo == tipoIdentidadObjeto) {
                    val id = datos.optString("id")
                    if (id.isNotEmpty()) objetos[id] = datos
                } else {
                    val id = datos.optString("idObjeto")
                    val o = objetos[id] ?: continue
                    if (datos.optBoolean("cortar")) { objetos.remove(id); continue }
                    val a = datos.optJSONArray("lazoObjeto") ?: continue
                    if (a.length() < 6 || a.length() % 2 != 0) continue
                    val puntos = FloatArray(a.length()) { a.getDouble(it).toFloat() }
                    if (puntos.any { !it.isFinite() }) continue
                    val r = RectF(); caminoRegion(puntos).computeBounds(r,true)
                    o.put("lazo",a); o.put("x",floor(r.left).toInt()); o.put("y",floor(r.top).toInt())
                    o.put("w",(ceil(r.right)-floor(r.left)).toInt()); o.put("h",(ceil(r.bottom)-floor(r.top)).toInt())
                    // El recorte inicial no es la imagen vigente después de editar.
                    o.remove("png")
                }
            } catch (_: Exception) { continue }
        }
        return objetos.values.toList()
    }

    private fun elegirFinTramo(inicio: Int, actual: Int, accion: (Int)->Unit) {
        val opciones=((inicio+1) until lineaTiempo.cantidadFotogramasObjeto()).toList()
        if(opciones.isEmpty()) { aviso("Crea primero los fotogramas que durará el movimiento"); return }
        androidx.appcompat.app.AlertDialog.Builder(context).setTitle("Último fotograma del movimiento")
            .setSingleChoiceItems(opciones.map { "Fotograma ${it+1}" }.toTypedArray(),opciones.indexOf(actual)) { d,i -> d.dismiss(); accion(opciones[i]) }
            .setNegativeButton("Cancelar",null).show()
    }
    private fun crearTramoIdentificado(capa: CapaDibujo, registro: JSONObject) {
        val n=lineaTiempo.fotogramaObjetoActual(); val id=registro.optString("id")
        if(id.isBlank() || lineaTiempo.tramoObjeto(id)!=null) { aviso("Ese objeto ya tiene un movimiento"); return }
        if(n+1>=lineaTiempo.cantidadFotogramasObjeto()) { aviso("Crea primero al menos un fotograma posterior"); return }
        val fin=n+1
        run crear@ {
            if(capas.activa!==capa || n!=lineaTiempo.fotogramaObjetoActual() || !puedeDibujar() || operacionImagenPendiente() ||
                lineaTiempo.enReproduccion || lineaTiempo.navegandoFotogramas || lineaTiempo.capaTieneMovimientoAnterior(capa.id) || !capa.transformacion.matriz().isIdentity) return@crear
            val actualObjeto=registrosIdentidad(capa).firstOrNull { it.optString("id")==id } ?: return@crear
            val a=actualObjeto.optJSONArray("lazo") ?: return@crear
            if(a.length()<6 || a.length()%2!=0) return@crear
            val puntos=FloatArray(a.length()) { a.optDouble(it,0.0).toFloat() }
            if(puntos.any { !it.isFinite() }) return@crear
            val original=capa.bitmapSiExiste ?: return@crear
            val camino=caminoRegion(puntos); val r=RectF(); camino.computeBounds(r,true)
            val x=floor(r.left).toInt().coerceIn(0,ancho); val y=floor(r.top).toInt().coerceIn(0,alto)
            val w=ceil(r.right).toInt().coerceIn(0,ancho)-x; val h=ceil(r.bottom).toInt().coerceIn(0,alto)-y
            if(!lineaTiempo.admiteTramoObjeto(w,h)) { aviso("Recorte demasiado grande o memoria insuficiente"); return@crear }
            val b=try { Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also { salida ->
                val c=Canvas(salida); c.translate(-x.toFloat(),-y.toFloat()); c.drawPath(camino,Paint().apply {
                shader=BitmapShader(original,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP); isAntiAlias=false })
            } } catch(_:Exception) { aviso("No se pudo recortar"); return@crear }
            catch(_:OutOfMemoryError) { aviso("Memoria insuficiente"); return@crear }
            val gen=original.generationId; val tarea=++trabajoIdentidad; copiaEnCurso=true
            val principal=android.os.Handler(android.os.Looper.getMainLooper())
            try { Thread({
                var png: String?=null
                try {
                    val fila=IntArray(w); var contenido=false
                    for(j in 0 until h) { b.getPixels(fila,0,w,0,j,w,1); if(fila.any { it ushr 24!=0 }) { contenido=true; break } }
                    if(contenido) { val bytes=java.io.ByteArrayOutputStream(); if(b.compress(Bitmap.CompressFormat.PNG,100,bytes) && bytes.size()<=1024*1024)
                        png=android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP) }
                } catch(_:Exception) {} catch(_:OutOfMemoryError) {}
                val recurso=png
                principal.post {
                    copiaEnCurso=false
                    if(!isAttachedToWindow || tarea!=trabajoIdentidad || capas.activa!==capa || capa.bitmapSiExiste!==original || original.generationId!=gen || n!=lineaTiempo.fotogramaObjetoActual() || !puedeDibujar(false)) { b.recycle(); return@post }
                    val guardado=try { recurso!=null && lineaTiempo.registrarTramoObjeto(id,capa.id,fin,x,y,recurso,b) }
                    catch(_:Exception) { false } catch(_:OutOfMemoryError) { false }
                    if(!guardado) { b.recycle(); aviso("No se pudo guardar el recorte; prueba con un objeto menor") }
                    else { lineaTiempo.actualizarIdentificacionObjeto(); aviso("Movimiento creado · arrastra el extremo de la barra violeta y toca un fotograma para mover") }
                }
            },"Bract-TramoObjeto").start() } catch(_:Exception) { copiaEnCurso=false; b.recycle(); aviso("No se pudo preparar el objeto") }
            catch(_:OutOfMemoryError) { copiaEnCurso=false; b.recycle(); aviso("Memoria insuficiente") }
        }
    }
    private fun menuTramoObjeto(o: TramoObjetoBract) {
        val n=lineaTiempo.fotogramaObjetoActual()
        val opciones=arrayOf("Transformar y crear clave aquí","Registrar pose actual aquí","Eliminar clave de este fotograma","Cambiar fotograma final","Quitar movimiento (conservar dibujo de origen)","Borrar en este fotograma","Deshacer edición del objeto","Rehacer edición del objeto")
        androidx.appcompat.app.AlertDialog.Builder(context).setTitle("${o.nombre} · ${o.inicio+1}–${o.fin+1}")
            .setItems(opciones) { _,i ->
                when(i) {
                    0 -> if(lineaTiempo.editarTramoObjeto(o)) { borrandoTramo=false; objetoEnEdicion=o.id; lineaTiempo.actualizarIdentificacionObjeto(); invalidate(); aviso("Mueve o transforma; la clave se guarda al soltar") }
                    else aviso("Ve a un fotograma posterior al origen, dentro del tramo, con la capa visible y desbloqueada")
                    1 -> if(lineaTiempo.guardarClaveObjeto(o.id,n,o.pose(n) ?: PoseClaveBract())) aviso("Clave guardada") else aviso("Fotograma fuera del tramo editable")
                    2 -> if(lineaTiempo.borrarClaveObjeto(o.id)) aviso("Clave eliminada") else aviso("No hay clave editable aquí")
                    3 -> elegirFinTramo(o.inicio,o.fin) { fin -> if(!lineaTiempo.cambiarFinObjeto(o.id,fin)) aviso("El final no puede preceder a la última clave") }
                    4 -> androidx.appcompat.app.AlertDialog.Builder(context).setTitle("Quitar movimiento").setMessage("Se quitará el tramo y sus claves. El dibujo original no se borra.")
                        .setNegativeButton("Cancelar",null).setPositiveButton("Quitar") { _,_ -> lineaTiempo.quitarTramoObjeto(o.id) }.show()
                    5 -> if(lineaTiempo.editarTramoObjeto(o)) { objetoEnEdicion=o.id; borrandoTramo=true; lineaTiempo.actualizarIdentificacionObjeto(); invalidate(); aviso("Borrador del objeto · solo este fotograma. Dos dedos para deshacer; rombo para salir") } else aviso("Ve a un fotograma posterior al origen, dentro del tramo")
                    6 -> if(!lineaTiempo.historialObjeto(o.id,false)) aviso("No hay edición del objeto para deshacer aquí")
                    7 -> if(!lineaTiempo.historialObjeto(o.id,true)) aviso("No hay edición del objeto para rehacer aquí")
                }
            }.setNegativeButton("Cerrar",null).show()
    }
    override fun listarObjetosIdentificados() {
        if (operacionImagenPendiente() || lineaTiempo.enReproduccion || lineaTiempo.navegandoFotogramas) return
        if (accionObjetoDisponible()!=null) { accionObjetoSeleccionado(); return }
        quitarSeleccion()
        val capa = capas.activa
        val registros = registrosIdentidad(capa)
        val tramos=lineaTiempo.tramosObjetos().toList()
        if (registros.isEmpty() && tramos.isEmpty()) { aviso("No hay objetos identificados en este fotograma y capa"); return }
        val nuevos=registros.filter { lineaTiempo.tramoObjeto(it.optString("id"))==null }
        val nombres = (registros.mapIndexed { i, o -> "Editar dibujo ${i+1} · ${o.optInt("w")} × ${o.optInt("h")} px" } +
                nuevos.map { "Crear movimiento · dibujo ${registros.indexOf(it)+1}" } +
                tramos.map { "◆ ${it.nombre} · fotogramas ${it.inicio+1}–${it.fin+1}" }).toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(context)
            .setTitle("Objetos y movimientos")
            .setItems(nombres) { _, i ->
                if (capas.activa !== capa || lineaTiempo.enReproduccion) return@setItems
                if(i>=registros.size+nuevos.size) { menuTramoObjeto(tramos[i-registros.size-nuevos.size]); return@setItems }
                if(i>=registros.size) { crearTramoIdentificado(capa,nuevos[i-registros.size]); return@setItems }
                val id = registros[i].optString("id")
                if (id.isEmpty() || !puedeDibujar() || lineaTiempo.capaTieneMovimientoAnterior(capa.id) ||
                    !capa.transformacion.matriz().isIdentity) return@setItems
                // Leer el dibujo actual, no reutilizar el PNG de antes de borrar o retocar.
                val actualObjeto = registrosIdentidad(capa).firstOrNull { it.optString("id") == id } ?: return@setItems
                val a = actualObjeto.optJSONArray("lazo") ?: return@setItems
                if (a.length() < 6 || a.length() % 2 != 0) return@setItems
                val puntos = FloatArray(a.length()) { a.optDouble(it,0.0).toFloat() }
                if (puntos.any { !it.isFinite() }) return@setItems
                if (MemoriaBract.disponible() < ancho.toLong()*alto*4L + MemoriaBract.margen) {
                    aviso("Memoria insuficiente para transformar"); return@setItems
                }
                iniciarRegion(puntos,id)
                if (seleccionRegion?.idObjeto == id) {
                    lineaTiempo.actualizarIdentificacionObjeto()
                    aviso("Transforma el objeto; pulsa el rombo para aplicar")
                }
            }.setNegativeButton("Cerrar",null).show()
    }

    // Recorte independiente a resolución original. El registro no cambia el ráster visible.
    private fun registrarIdentidadObjeto(puntos: FloatArray) {
        val capa = capas.activa
        val b = capa.bitmapSiExiste ?: return
        if (!puedeDibujar() || lineaTiempo.capaTieneMovimientoAnterior(capa.id) || copiaEnCurso) return
        if (puntos.size < 6 || registrosIdentidad(capa).size >= 24) { aviso("Selección inválida o límite de objetos alcanzado"); return }
        val camino = caminoRegion(puntos)
        val r = RectF(); camino.computeBounds(r,true)
        val x = floor(r.left).toInt().coerceIn(0,ancho); val y = floor(r.top).toInt().coerceIn(0,alto)
        val der = ceil(r.right).toInt().coerceIn(0,ancho); val inf = ceil(r.bottom).toInt().coerceIn(0,alto)
        val w = der-x; val h = inf-y
        if (w <= 0 || h <= 0) { aviso("Rodea una zona con dibujo"); return }
        if (MemoriaBract.disponible() < w.toLong()*h*4L + MemoriaBract.margen) { aviso("Memoria insuficiente para el recorte"); return }
        val recorte = try {
            Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also { salida ->
                val c = Canvas(salida); c.translate(-x.toFloat(),-y.toFloat())
                val p = Paint().apply { isAntiAlias = false; shader = BitmapShader(b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP) }
                c.drawPath(camino,p)
            }
        } catch (_: OutOfMemoryError) { aviso("Memoria insuficiente"); return }
        catch (_: Exception) { aviso("No se pudo recortar el objeto"); return }
        val generacion = b.generationId
        val trabajo = ++trabajoIdentidad
        copiaEnCurso = true
        val principal = android.os.Handler(android.os.Looper.getMainLooper())
        try {
            Thread({
                var resultado: String? = null
                var error = "No se pudo identificar el objeto"
                try {
                    val fila = IntArray(w)
                    var contenido = false
                    for (i in 0 until h) {
                        recorte.getPixels(fila,0,w,0,i,w,1)
                        if (fila.any { it ushr 24 != 0 }) { contenido = true; break }
                    }
                    if (!contenido) error = "No hay dibujo dentro del lazo"
                    else {
                        val bytes = java.io.ByteArrayOutputStream()
                        if (recorte.compress(Bitmap.CompressFormat.PNG,100,bytes)) {
                            if (bytes.size() <= 1024*1024) resultado = android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP)
                            else error = "Objeto demasiado grande para esta prueba; selecciona una región menor"
                        }
                    }
                } catch (_: OutOfMemoryError) { error = "Memoria insuficiente" }
                catch (_: Exception) { error = "No se pudo preparar el recorte" }
                finally { recorte.recycle() }
                val png = resultado; val mensaje = error
                principal.post {
                    copiaEnCurso = false
                    if (!isAttachedToWindow || trabajo != trabajoIdentidad || capas.activa !== capa ||
                        capa.bitmapSiExiste !== b || b.generationId != generacion || lineaTiempo.enReproduccion || !puedeDibujar(false)) return@post
                    if (png == null) { aviso(mensaje); return@post }
                    // Evitar registrar dos veces exactamente el mismo recorte.
                    val anteriores = registrosIdentidad(capa)
                    val igual = anteriores.indexOfFirst { it.optInt("x") == x && it.optInt("y") == y && it.optInt("w") == w && it.optInt("h") == h && it.optString("png") == png }
                    if (igual >= 0) { abrirObjetoIdentificado(puntos,anteriores[igual].optString("id")); return@post }
                    try {
                        val id=java.util.UUID.randomUUID().toString()
                        val datos = JSONObject().apply {
                            put("id",id); put("x",x); put("y",y); put("w",w); put("h",h)
                            put("lazo",JSONArray().apply { puntos.forEach { put(it.toDouble()) } }); put("png",png)
                        }.toString()
                        val t = Trazo(Color.BLACK,1f,100,false,tipoIdentidadObjeto,datos,false).apply { agregar(0f,0f) }
                        if (!lineaTiempo.permiteDatosObjeto(capas.serializar().toString().length,t.serializar().toString().length)) { aviso("Límite de datos del proyecto"); return@post }
                        capa.trazos.add(t); capa.repetidos.clear()
                        notificarEdicion()
                        abrirObjetoIdentificado(puntos,id)
                        invalidate()
                    } catch (_: OutOfMemoryError) { aviso("Memoria insuficiente para guardar el objeto") }
                    catch (_: Exception) { aviso("No se pudo registrar el objeto") }
                }
            },"Bract-IdentidadObjeto").start()
        } catch (_: OutOfMemoryError) { copiaEnCurso=false; recorte.recycle(); aviso("Memoria insuficiente") }
        catch (_: Exception) { copiaEnCurso=false; recorte.recycle(); aviso("No se pudo preparar el objeto") }
    }

    private fun prepararRegion(modo: String) {
        if (!prepararSeleccionMovimiento()) return
        herramienta = "pincel"
        modoRegion = modo
        puntosRegion.clear()
        aviso(if (modo == "lazo") "Rodea el dibujo con el dedo" else "Arrastra para seleccionar")
        invalidate()
    }

    private fun iniciarSeleccionCompleta() {
        if (!prepararSeleccionMovimiento()) return
        herramienta = "pincel"
        iniciarRegion(floatArrayOf(0f, 0f, ancho.toFloat(), 0f,
            ancho.toFloat(), alto.toFloat(), 0f, alto.toFloat()))
    }

    private fun caminoRegion(puntos: FloatArray): Path = Path().apply {
        if (puntos.size >= 6) {
            fillType = Path.FillType.EVEN_ODD
            moveTo(puntos[0], puntos[1])
            for (i in 2 until puntos.size step 2) lineTo(puntos[i], puntos[i + 1])
            close()
        }
    }

    private fun extraerRegion(bitmap: Bitmap, puntos: FloatArray): Bitmap {
        val salida = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
        val p = Paint().apply {
            isAntiAlias = false
            shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        Canvas(salida).drawPath(caminoRegion(puntos), p)
        return salida
    }

    private fun iniciarRegion(puntos: FloatArray, idObjeto: String? = null) {
        if (!puedeDibujar()) return
        val capa = capas.activa
        if (!prepararCapaParaPintar(capa)) return
        try {
            val imagen = extraerRegion(capa.bitmap, puntos)
            abrirMarcoRegion(SeleccionRegion(capa, puntos, imagen,
                TransformacionCapa(ancho, alto), idObjeto = idObjeto))
        } catch (_: OutOfMemoryError) {
            aviso("Memoria insuficiente para seleccionar")
        }
    }

    private fun abrirMarcoRegion(s: SeleccionRegion) {
        val control = ControlTransformacion.crear(s.imagen, s.estado,
            resources.displayMetrics.density) {
            notificarEdicion()
            invalidate()
        }
        if (control == null) {
            // La imagen todavía no fue usada por el lienzo.
            s.imagen.recycle()
            aviso("No hay dibujo en esa zona")
            return
        }
        seleccionRegion = s
        controlSeleccion = control
        if (s.png != null) notificarEdicion()
        invalidate()
    }

    private fun puntosMarquesina(): FloatArray {
        if (puntosRegion.size < 2) return FloatArray(0)
        if (modoRegion == "rectangulo") {
            val a = puntosRegion.first()
            val b = puntosRegion.last()
            return floatArrayOf(a.x, a.y, b.x, a.y, b.x, b.y, a.x, b.y)
        }
        return FloatArray(puntosRegion.size * 2).also { p ->
            for (i in puntosRegion.indices) {
                p[2 * i] = puntosRegion[i].x
                p[2 * i + 1] = puntosRegion[i].y
            }
        }
    }

    private fun agregarPuntoRegion(x: Float, y: Float) {
        mapear(x, y)
        val p = PointF(punto[0].coerceIn(0f, ancho.toFloat()),
            punto[1].coerceIn(0f, alto.toFloat()))
        if (modoRegion == "rectangulo" && puntosRegion.size == 2) {
            puntosRegion[1] = p
        } else if (puntosRegion.size >= 4096) {
            puntosRegion[puntosRegion.lastIndex] = p
        } else if (puntosRegion.isEmpty() || modoRegion == "rectangulo" ||
            hypot(p.x - puntosRegion.last().x, p.y - puntosRegion.last().y) >= 1f) {
            puntosRegion.add(p)
        }
    }

    private fun tocarRegion(e: MotionEvent): Boolean {
        if (modoRegion == null && !gestoRegion) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                puntosRegion.clear()
                gestoRegion = true
                parent?.requestDisallowInterceptTouchEvent(true)
                if (modoRegion != null && dentroDocumento(e.x, e.y)) {
                    agregarPuntoRegion(e.x, e.y)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (modoRegion != null && puntosRegion.isNotEmpty()) {
                    if (modoRegion == "lazo") {
                        for (i in 0 until e.historySize) {
                            agregarPuntoRegion(e.getHistoricalX(i), e.getHistoricalY(i))
                        }
                    }
                    agregarPuntoRegion(e.x, e.y)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                modoRegion = null
                puntosRegion.clear()
            }
            MotionEvent.ACTION_UP -> {
                if (modoRegion != null && puntosRegion.isNotEmpty()) {
                    agregarPuntoRegion(e.x, e.y)
                    val p = puntosMarquesina()
                    modoRegion = null
                    puntosRegion.clear()
                    if (lazoIdentidadObjeto) {
                        lazoIdentidadObjeto = false
                        lineaTiempo.actualizarIdentificacionObjeto()
                        // Un toque selecciona un objeto existente; un recorrido delimita uno nuevo.
                        val pantalla=p.copyOf(); matriz.mapPoints(pantalla)
                        val corto=pantalla.size<6 || (0 until pantalla.size/2).all { i ->
                            hypot(pantalla[i*2]-pantalla[0],pantalla[i*2+1]-pantalla[1])<=dp(9).toFloat()
                        }
                        if (corto) {
                            if (!seleccionarObjetoAnimado(e.x,e.y) && !seleccionarRegistradoAlToque(e.x,e.y)) {
                                lazoIdentidadObjeto=true; modoRegion="lazo"; lineaTiempo.actualizarIdentificacionObjeto()
                                aviso("Rodea el dibujo para seleccionarlo")
                            }
                        } else if (!puedeDibujar()) {
                            // La selección de objetos animados no autoriza dibujar en una capa bloqueada.
                        } else if (!capas.activa.transformacion.matriz().isIdentity) aviso("Aplica primero la transformación de la capa")
                        else if (lineaTiempo.capaTieneMovimientoAnterior(capas.activa.id)) aviso("Selecciona una capa sin movimiento anterior")
                        else registrarIdentidadObjeto(p)
                    } else if (p.size >= 6) iniciarRegion(p)
                } else {
                    puntosRegion.clear()
                    if (lazoIdentidadObjeto) cancelarIdentificacionObjeto()
                }
                gestoRegion = false
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (lazoIdentidadObjeto) cancelarIdentificacionObjeto()
                modoRegion = null
                puntosRegion.clear()
                gestoRegion = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        invalidate()
        return true
    }

    private fun dibujarMarquesina(canvas: Canvas) {
        val p = puntosMarquesina()
        if (p.size < 6) return
        val camino = caminoRegion(p)
        camino.transform(matriz)
        pinturaSeleccion.color = Color.parseColor(if (lazoIdentidadObjeto) "#339D62F0" else "#33229BD7")
        pinturaSeleccion.style = Paint.Style.FILL
        canvas.drawPath(camino, pinturaSeleccion)
        pinturaSeleccion.color = Color.parseColor(if (lazoIdentidadObjeto) "#9D62F0" else "#229BD7")
        pinturaSeleccion.style = Paint.Style.STROKE
        pinturaSeleccion.strokeWidth = dp(2).toFloat()
        pinturaSeleccion.pathEffect = DashPathEffect(floatArrayOf(dp(5).toFloat(), dp(3).toFloat()), 0f)
        canvas.drawPath(camino, pinturaSeleccion)
        pinturaSeleccion.pathEffect = null
    }

    private fun borrarRegion(canvas: Canvas, puntos: FloatArray) {
        if (puntos.size < 6) return
        val p = Paint().apply {
            isAntiAlias = false
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        canvas.drawPath(caminoRegion(puntos), p)
    }

    private fun dibujarRegion(canvas: Canvas, imagen: Bitmap, estado: TransformacionCapa) {
        val guardado = canvas.save()
        canvas.concat(estado.matriz())
        canvas.drawBitmap(imagen, null, area,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restoreToCount(guardado)
    }

    private fun datosSeleccion(s: SeleccionRegion, cortar: Boolean): JSONObject {
        val puntos = JSONArray()
        for (v in s.puntos) puntos.put(v.toDouble())
        return JSONObject().apply {
            put("region", puntos)
            put("estado", s.estado.serializar())
            put("cortar", cortar)
            s.png?.let { put("png", it) }
            s.idObjeto?.let { id ->
                put("idObjeto",id)
                if (!cortar) {
                    val nuevos = s.puntos.copyOf()
                    s.estado.matriz().mapPoints(nuevos)
                    put("lazoObjeto",JSONArray().apply { nuevos.forEach { put(it.toDouble()) } })
                }
            }
        }
    }

    private fun registrarSeleccion(s: SeleccionRegion, cortar: Boolean = false) {
        if (!cortar && s.png == null && s.estado.matriz().isIdentity) return
        val t = Trazo(Color.BLACK, 1f, 100, false, "seleccion_region",
            datosSeleccion(s, cortar).toString(), false)
        t.agregar(0f, 0f)
        guardarEstadoAnterior(s.capa)
        borrarRegion(s.capa.canvas, s.puntos)
        if (!cortar) dibujarRegion(s.capa.canvas, s.imagen, s.estado)
        s.capa.trazos.add(t)
        s.capa.repetidos.clear()
        notificarEdicion()
    }

    private fun reproducirSeleccion(capa: CapaDibujo, t: Trazo): Boolean {
        val datos = JSONObject(t.pincel)
        val a = datos.getJSONArray("region")
        val puntos = FloatArray(a.length()) { a.getDouble(it).toFloat() }
        if (datos.optBoolean("cortar")) {
            borrarRegion(capa.canvas, puntos)
            return true
        }
        val estado = TransformacionCapa(ancho, alto)
        estado.cargar(datos.getJSONObject("estado"))
        val imagen = if (datos.has("png")) {
            decodificarPng(datos.getString("png"))
        } else {
            extraerRegion(capa.bitmap, puntos)
        }
        try {
            borrarRegion(capa.canvas, puntos)
            dibujarRegion(capa.canvas, imagen, estado)
        } finally {
            imagen.recycle()
        }
        return true
    }

    private fun decodificarPng(png: String): Bitmap {
        val bytes = android.util.Base64.decode(png, android.util.Base64.NO_WRAP)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: error("Imagen de selección inválida")
        if (bitmap.width != ancho || bitmap.height != alto) {
            bitmap.recycle()
            error("Dimensiones de selección incorrectas")
        }
        return bitmap
    }

    // Copiar y cortar: el lienzo se modifica exclusivamente en el hilo UI.
    private var copiaEnCurso = false

    private data class ResultadoCopia(val png: String?, val mensaje: String?)

    @androidx.annotation.WorkerThread
    private fun comprimirSeleccion(bitmap: Bitmap): ResultadoCopia {
        return try {
            val salida = java.io.ByteArrayOutputStream()
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, salida)) {
                ResultadoCopia(null, "No se pudo copiar la imagen")
            } else if (salida.size() > 6 * 1024 * 1024) {
                ResultadoCopia(null, "La selección es demasiado grande para copiar")
            } else {
                ResultadoCopia(android.util.Base64.encodeToString(
                    salida.toByteArray(), android.util.Base64.NO_WRAP), null)
            }
        } catch (_: OutOfMemoryError) {
            ResultadoCopia(null, "Memoria insuficiente para copiar")
        } catch (_: Exception) {
            ResultadoCopia(null, "No se pudo copiar la imagen")
        } finally {
            bitmap.recycle()
        }
    }

    @androidx.annotation.MainThread
    private fun finalizarCopia(s: SeleccionRegion, cortar: Boolean,
                               matrizInicial: FloatArray, resultado: ResultadoCopia) {
        copiaEnCurso = false
        if (!isAttachedToWindow) return
        val png = resultado.png
        if (png == null) {
            aviso(resultado.mensaje ?: "No se pudo copiar la imagen")
            return
        }
        if (seleccionRegion !== s) {
            aviso("La selección cambió; vuelve a copiar")
            return
        }
        val matrizActual = FloatArray(9)
        s.estado.matriz().getValues(matrizActual)
        if (!matrizInicial.contentEquals(matrizActual)) {
            aviso("La selección cambió; vuelve a copiar")
            return
        }
        portapapeles = png
        if (cortar && s.png == null) {
            registrarSeleccion(s, true)
            descartarSeleccion()
        } else {
            quitarSeleccion()
        }
        aviso(if (cortar) "Selección cortada" else "Selección copiada")
    }

    @androidx.annotation.MainThread
    private fun copiarSeleccion(cortar: Boolean) {
        val s = seleccionRegion ?: return
        if (copiaEnCurso) return
        val matrizInicial = FloatArray(9)
        s.estado.matriz().getValues(matrizInicial)
        val temporal = try {
            Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            aviso("Memoria insuficiente para copiar")
            return
        }
        try {
            dibujarRegion(Canvas(temporal), s.imagen, s.estado)
        } catch (_: OutOfMemoryError) {
            temporal.recycle()
            aviso("Memoria insuficiente para copiar")
            return
        } catch (_: Exception) {
            temporal.recycle()
            aviso("No se pudo copiar la imagen")
            return
        }
        copiaEnCurso = true
        val principal = android.os.Handler(android.os.Looper.getMainLooper())
        try {
            val trabajo = object : Runnable {
                @androidx.annotation.WorkerThread
                override fun run() {
                    val resultado = comprimirSeleccion(temporal)
                    principal.post(object : Runnable {
                        @androidx.annotation.MainThread
                        override fun run() {
                            finalizarCopia(s, cortar, matrizInicial, resultado)
                        }
                    })
                }
            }
            Thread(trabajo, "Bract-CopiarSeleccion").start()
        } catch (_: OutOfMemoryError) {
            copiaEnCurso = false
            temporal.recycle()
            aviso("Memoria insuficiente para copiar")
        } catch (_: Exception) {
            copiaEnCurso = false
            temporal.recycle()
            aviso("No se pudo iniciar la copia")
        }
    }

    private fun pegarSeleccion() {
        val png = portapapeles ?: return
        if (!prepararSeleccionMovimiento()) return
        herramienta = "pincel"
        val capa = capas.activa
        if (!prepararCapaParaPintar(capa)) return
        try {
            val imagen = decodificarPng(png)
            val estado = TransformacionCapa(ancho, alto)
            abrirMarcoRegion(SeleccionRegion(capa, FloatArray(0), imagen, estado, png))
        } catch (_: OutOfMemoryError) {
            aviso("Memoria insuficiente para pegar")
        } catch (_: Exception) {
            aviso("No se pudo pegar la selección")
        }
    }

    private fun quitarSeleccion() {
        seleccionRegion?.let { registrarSeleccion(it) }
        descartarSeleccion()
    }

    private fun descartarSeleccion() {
        cancelarIdentificacionObjeto()
        val teniaSeleccion = seleccionRegion != null
        val teniaObjeto = seleccionRegion?.idObjeto != null
        seleccionRegion = null
        controlSeleccion = null
        modoRegion = null
        puntosRegion.clear()
        gestoRegion = false
        toqueSeleccion = false
        if (teniaObjeto) {
            toqueValido = false; maxDedos = 0; posiciones.clear()
            lineaTiempo.actualizarIdentificacionObjeto()
        }
        actual = null
        parent?.requestDisallowInterceptTouchEvent(false)
        if (teniaSeleccion) lineaTiempo.edicionRealizada()
        invalidate()
    }

    private fun aviso(mensaje: String) {

        Toast.makeText(
            context,
            mensaje,
            Toast.LENGTH_SHORT
        ).show()
    }

    // ABRIR PANEL DE CAPAS

    override fun abrirCapas() {
        if (lineaTiempo.abrirPanelDeAnimaciones()) return
        if (lineaTiempo.enReproduccion || operacionImagenPendiente() || lineaTiempo.navegandoFotogramas) return

        quitarSeleccion()

        actual = null
        lupaVisible = false

        invalidate()

        vaciarHistorialRapido()
        PanelCapas.abrir(
            context,
            capas
        ) {

            vaciarHistorialRapido()
            actual = null
            notificarEdicion()

            invalidate()
        }
    }

    // Las miniaturas de capas se obtienen del bitmap existente, sin reconstruir trazos.
    override fun miniaturaPistaCache(datos: String, posicion: Int): Bitmap? {
        val capa = fotogramasRecientes[datos]?.documento?.capas?.getOrNull(posicion) ?: return null
        return try {
            val escala = minOf(1f, 96f / maxOf(ancho, alto))
            val w = maxOf(1, (ancho * escala).roundToInt())
            val h = maxOf(1, (alto * escala).roundToInt())
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.scale(w.toFloat() / ancho, h.toFloat() / alto)
            c.concat(capa.transformacion.matriz()); c.clipRect(area)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            p.alpha = if (capa.visible) (capa.opacidad * 255f / 100f).roundToInt().coerceIn(0, 255) else 0
            capa.bitmapSiExiste?.let { c.drawBitmap(it, null, area, p) }
            b
        } catch (_: OutOfMemoryError) { null } catch (_: Exception) { null }
    }

    // Solo para la composición visible; no altera los trazos ni las claves de caché.
    private var vistaOpacidadCapa: Pair<CapaDibujo, Int>? = null

    override fun previsualizarOpacidadCapa(posicion: Int, opacidad: Int?) {
        val capa = capas.capas.getOrNull(posicion)
        vistaOpacidadCapa = if (capa != null && opacidad != null)
            capa to opacidad.coerceIn(0, 100) else null
        if (vistaOpacidadCapa != null) vistaFotograma = null
        invalidate()
    }

    override fun aplicarMetaCapa(posicion: Int, nombre: String, visible: Boolean, bloqueada: Boolean, opacidad: Int): Boolean {
        val capa = capas.capas.getOrNull(posicion) ?: return false
        if (!listoParaCapas()) return false
        capa.nombre = nombre; capa.visible = visible; capa.bloqueada = bloqueada
        capa.opacidad = opacidad.coerceIn(0, 100)
        vistaOpacidadCapa = null
        vistaFotograma = null
        invalidate()
        return true
    }

    override fun elegirPistaSilenciosa(posicion: Int): Boolean {
        val elegida = capas.capas.getOrNull(posicion) ?: return false
        if (elegida === capas.activa) return true
        if (!listoParaCapas()) return false
        capas.seleccionar(elegida)
        modificado = true
        invalidate()
        return capas.activa === elegida
    }

    override fun aplicarOrdenCapas(estado: EstadoOrdenCapas): Boolean {
        if (!listoParaCapas() || !capas.aplicarOrden(estado)) return false
        vistaOpacidadCapa = null
        vistaFotograma = null
        modificado = true
        invalidate()
        return true
    }

    override fun vistasCapas(): List<VistaCapaBract> = capas.capas.map(::vistaCapa)
    override fun miniaturaCapaActual(posicion: Int): Bitmap? = capas.capas.getOrNull(posicion)?.let { vistaCapa(it).imagen }

    private fun vistaCapa(capa: CapaDibujo): VistaCapaBract {
        val escala = minOf(1f, 96f / maxOf(ancho, alto))
        val w = maxOf(1, (ancho * escala).roundToInt())
        val h = maxOf(1, (alto * escala).roundToInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val imagen = try {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.scale(w.toFloat() / ancho, h.toFloat() / alto)
            val movimiento = movimientosVisibles[capa.id]
            if (movimiento != null) dibujarCapaAnimada(c, capa, movimiento, p, capa.opacidad)
            else {
                c.concat(capa.transformacion.matriz())
                c.clipRect(area)
                p.alpha = (capa.opacidad * 255f / 100f).roundToInt().coerceIn(0, 255)
                capa.bitmapSiExiste?.let { c.drawBitmap(it, null, area, p) }
            }
            b
        } catch (_: OutOfMemoryError) { null }
        return VistaCapaBract(capa.id, capa.nombre, imagen, capa === capas.activa, capa.visible, capa.bloqueada, capa.opacidad)
    }

    private fun listoParaCapas(): Boolean {
        if (lineaTiempo.enReproduccion || lineaTiempo.navegandoFotogramas || operacionImagenPendiente()) return false
        quitarSeleccion()
        actual = null
        lupaVisible = false
        return true
    }

    override fun elegirCapa(posicion: Int) {
        val elegida = capas.capas.getOrNull(posicion) ?: return
        if (elegida === capas.activa || !listoParaCapas()) return
        capas.seleccionar(elegida)
        notificarEdicion()
        invalidate()
    }

    override fun nuevaCapaDesdeTira() {
        if (!listoParaCapas()) return
        try {
            val bytes = ancho.toLong() * alto.toLong() * 4L
            if (MemoriaBract.disponible() < bytes + MemoriaBract.margen) {
                vaciarFotogramasRecientes()
                vaciarHistorialRapido()
                if (MemoriaBract.disponible() < bytes + MemoriaBract.margen) {
                    aviso("Memoria insuficiente para otra capa")
                    return
                }
            }
            capas.nueva()
            notificarEdicion()
            invalidate()
        } catch (_: OutOfMemoryError) { aviso("Memoria insuficiente para otra capa") }
        catch (_: Exception) { aviso("No se pudo crear la capa") }
    }

    override fun moverCapaDesdeTira(direccion: Int) {
        if (direccion !in listOf(-1, 1) || !listoParaCapas()) return
        val elegida = capas.activa
        val anterior = capas.capas.indexOf(elegida)
        if (anterior + direccion !in capas.capas.indices) return
        capas.mover(direccion)
        if (capas.capas.indexOf(elegida) != anterior) {
            notificarEdicion()
            invalidate()
        }
    }

    override fun reordenarCapaDesdeTira(origen: Int, destino: Int) {
        if (origen !in capas.capas.indices || destino !in capas.capas.indices || origen == destino) return
        if (!listoParaCapas()) return
        val estado = EstadoOrdenCapas(capas.capas.map(CapaDibujo::id), capas.activa.id).mover(origen, destino) ?: return
        if (capas.aplicarOrden(estado)) {
            notificarEdicion()
            invalidate()
        }
    }

    private fun puedeDibujar(
        avisar: Boolean = true
    ): Boolean {

        val capa = capas.activa

        val mensaje = when {

            capa.bloqueada ->
                "La capa activa está bloqueada"

            !capa.visible ->
                "La capa activa está oculta"

            capa.opacidad == 0 ->
                "La opacidad de la capa es 0%"

            else -> null
        }

        if (mensaje != null) {

            if (avisar) aviso(mensaje)

            return false
        }

        return true
    }

    // ZOOM, ROTACION Y MOVIMIENTO DEL LIENZO

    private fun actualizarMatriz() {

        val base = min(
            (width - dp(12))
                .coerceAtLeast(1)
                .toFloat() / ancho,

            (height - dp(12))
                .coerceAtLeast(1)
                .toFloat() / alto
        )

        matriz.reset()

        matriz.setTranslate(
            -ancho / 2f,
            -alto / 2f
        )

        matriz.postScale(
            base * zoom,
            base * zoom
        )

        matriz.postRotate(giro)

        matriz.postTranslate(
            width / 2f + panX,
            height / 2f + panY
        )

        matriz.invert(inversa)
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int
    ) {

        super.onSizeChanged(
            w, h, oldw, oldh
        )

        actualizarMatriz()
    }

    fun restablecerVista() {

        zoom = 1f
        giro = 0f
        panX = 0f
        panY = 0f

        actualizarMatriz()
        invalidate()
    }

    fun girarVista() {

        giro = (giro + 90f) % 360f

        actualizarMatriz()
        invalidate()
    }

    // DIBUJAR CAPAS CON TRANSFORMACIONES

    private var escenaPlay: List<CapaPlayBract>? = null
    private var posesPlay: Map<String, PoseClaveBract> = emptyMap()
    override fun matrizCapaPlay(datos: JSONObject?): Matrix = TransformacionCapa(ancho,alto).apply { cargar(datos) }.matriz()
    override fun mostrarEscenaPlay(capas: List<CapaPlayBract>?, poses: Map<String, PoseClaveBract>) {
        if (escenaPlay === capas && posesPlay == poses) return
        escenaPlay = capas; posesPlay = if (capas == null) emptyMap() else poses
        invalidate()
    }
    private fun dibujarEscenaPlay(canvas: Canvas, escena: List<CapaPlayBract>) {
        canvas.drawRect(area,pinturaFondo)
        val n = lineaTiempo.fotogramaObjetoVisible(true)
        val tiempo = lineaTiempo.tiempoObjetoVisible(true)
        for (capa in escena) {
            val imagen = capa.imagen
            val pose = posesPlay[capa.id]
            val alpha = (capa.opacidad * (pose?.opacidad ?: 100) * 255f / 10000f).roundToInt().coerceIn(0,255)
            if (imagen != null && !imagen.isRecycled && alpha > 0) {
                val estado = canvas.save()
                if (pose != null) canvas.concat(matrizMovimiento(pose))
                capa.matrizBase?.let { canvas.concat(it) }
                canvas.clipRect(area)
                filtro.alpha = alpha
                canvas.drawBitmap(imagen, null, area, filtro)
                canvas.restoreToCount(estado)
            }
            dibujarTramosObjeto(canvas, n, tiempo, capa.id)
        }
        filtro.alpha = 255
    }
    private var movimientosVisibles: Map<String, MovimientoCapaBract> = emptyMap()
    override fun mostrarMovimientos(movimientos: Map<String, MovimientoCapaBract>) {
        if (movimientosVisibles == movimientos) return
        movimientosVisibles = movimientos
        invalidate()
    }
    private fun matrizMovimiento(p: PoseClaveBract): Matrix = Matrix().apply {
        setScale(p.escalaX,p.escalaY,ancho/2f,alto/2f)
        postRotate(p.giro,ancho/2f,alto/2f)
        postTranslate(p.x,p.y)
    }
    private fun dibujarCapaAnimada(canvas: Canvas, capa: CapaDibujo, movimiento: MovimientoCapaBract,
                                   filtro: Paint, opacidadCapa: Int, trazo: Trazo? = null) {
        val propio = capa.bitmapSiExiste?.takeIf { capa.trazos.isNotEmpty() && !it.isRecycled }
        val bitmap = if (capa.trazos.isNotEmpty()) propio else movimiento.fuente?.takeUnless { it.isRecycled }
        val alpha = (opacidadCapa * movimiento.pose.opacidad * 255f / 10000f).roundToInt().coerceIn(0,255)
        if (alpha==0) return
        val estado=canvas.save()
        canvas.concat(matrizMovimiento(movimiento.pose))
        if (propio != null) canvas.concat(capa.transformacion.matriz())
        canvas.clipRect(area)
        val grupo = if (trazo != null && (trazo.borrar || alpha < 255)) canvas.saveLayerAlpha(area,alpha) else canvas.save()
        filtro.alpha = if (trazo != null) 255 else alpha
        bitmap?.let { canvas.drawBitmap(it,null,area,filtro) }
        filtro.alpha=255
        trazo?.let { pintar(canvas,it) }
        canvas.restoreToCount(grupo); canvas.restoreToCount(estado)
    }
    private fun capasEnOrden(doc: CapasDibujo, orden: List<String>): List<CapaDibujo> {
        if (orden.isEmpty()) return doc.capas
        val capasPorId = doc.capas.associateBy(CapaDibujo::id)
        // Una guía de cebolla contiene solo parte de las capas.
        return orden.mapNotNull(capasPorId::get)
    }

    private fun dibujarCapas(canvas: Canvas, incluirActual: Boolean, incluirTrazo: Boolean = incluirActual,
                             documento: CapasDibujo = capas, filtro: Paint = this.filtro,
                             previsualizarOpacidad: Boolean = false,
                             movimientos: Map<String, MovimientoCapaBract> = if (documento === capas) movimientosVisibles else emptyMap(),
                             ordenCapas: List<String> = emptyList(), despuesCapa: ((String) -> Unit)? = null) {
        val provisional = if (previsualizarOpacidad) vistaOpacidadCapa else null
        for (capa in capasEnOrden(documento, ordenCapas)) {
            val opacidadCapa = if (provisional?.first === capa) provisional.second else capa.opacidad
            if (!capa.visible || opacidadCapa == 0) continue
            val movimiento = movimientos[capa.id]
            if (movimiento != null && (movimiento.pose != PoseClaveBract() || capa.trazos.isEmpty())) {
                dibujarCapaAnimada(canvas,capa,movimiento,filtro,opacidadCapa,
                    if(incluirTrazo && capa == documento.activa) actual else null)
                despuesCapa?.invoke(capa.id)
                continue
            }
            val alpha = (opacidadCapa * 255f / 100f).roundToInt()
            val seleccion = if (incluirActual) seleccionRegion else null
            if (seleccion != null && seleccion.capa == capa &&
                (seleccion.png != null || !seleccion.estado.matriz().isIdentity)) {
                val grupoSeleccion = canvas.saveLayerAlpha(area, alpha)
                filtro.alpha = 255
                capa.bitmapSiExiste?.let { canvas.drawBitmap(it, null, area, filtro) }
                borrarRegion(canvas, seleccion.puntos)
                dibujarRegion(canvas, seleccion.imagen, seleccion.estado)
                canvas.restoreToCount(grupoSeleccion)
                despuesCapa?.invoke(capa.id)
                continue
            }
            val t = if (incluirTrazo && capa == documento.activa) actual else null

            // El trazo nuevo siempre usa coordenadas del documento.
            // La capa se transforma sola, no el pincel ni el borrador.
            val grupo = when {
                t != null && alpha < 255 -> canvas.saveLayerAlpha(area, alpha)
                t?.borrar == true -> canvas.saveLayer(area, null)
                else -> canvas.save()
            }
            val guardado = canvas.save()
            canvas.concat(capa.transformacion.matriz())
            canvas.clipRect(area)
            filtro.alpha = if (t == null) alpha else 255
            capa.bitmapSiExiste?.let { canvas.drawBitmap(it, null, area, filtro) }
            filtro.alpha = 255
            canvas.restoreToCount(guardado)
            if (t != null) pintar(canvas, t)
            canvas.restoreToCount(grupo)
            despuesCapa?.invoke(capa.id)
        }
    }

    private var guiasCebolla: List<VistaCebollaBract> = emptyList()
    private val pinturaCebolla = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val filtroCebollaAntes = PorterDuffColorFilter(0xFFD43E43.toInt(), PorterDuff.Mode.SRC_IN)
    private val filtroCebollaDespues = PorterDuffColorFilter(0xFF289A59.toInt(), PorterDuff.Mode.SRC_IN)

    override fun mostrarCebolla(vistas: List<VistaCebollaBract>) {
        if (guiasCebolla == vistas) return
        guiasCebolla = vistas
        invalidate()
    }

    private fun dibujarCebolla(canvas: Canvas) {
        if (lineaTiempo.enReproduccion || gestoBorrado) return
        for (v in guiasCebolla) {
            if (v.imagen.isRecycled) continue
            pinturaCebolla.alpha = v.alpha
            pinturaCebolla.colorFilter = when (v.color) {
                0xFFD43E43.toInt() -> filtroCebollaAntes
                0xFF289A59.toInt() -> filtroCebollaDespues
                else -> null
            }
            canvas.drawBitmap(v.imagen, null, area, pinturaCebolla)
        }
        // Objetos: guías independientes del cache de dibujos normales, nunca en el raster editable.
        for(g in lineaTiempo.guiasObjetos()) for(o in lineaTiempo.tramosObjetos()) {
            if(o.capa !in g.ids || g.n<=o.inicio || g.n>o.fin || o.imagen.isRecycled) continue
            val pose=o.pose(g.n) ?: continue
            val alpha=lineaTiempo.opacidadTramoObjeto(o.capa)*pose.opacidad*g.alpha/10000
            if(alpha<=0) continue
            pinturaCebolla.alpha=alpha
            pinturaCebolla.colorFilter=when(g.color) { 0xFFD43E43.toInt()->filtroCebollaAntes; 0xFF289A59.toInt()->filtroCebollaDespues; else->null }
            dibujarImagenObjeto(canvas,o,pose,g.n,pinturaCebolla,false)
        }
        pinturaCebolla.colorFilter = null
        pinturaCebolla.alpha = 255
    }

    private val pinturaTramoObjeto=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private fun dibujarImagenObjeto(c: Canvas,o: TramoObjetoBract,pose: PoseClaveBract,n: Int,p: Paint,preview: Boolean) {
        val save=c.save(); c.concat(matrizMovimiento(pose))
        o.recorte(n)?.let { c.clipPath(it) }
        if(preview && objetoEnEdicion==o.id && gestoBorrado) caminoBorradoPreview?.let { c.clipPath(it) }
        c.drawBitmap(o.imagen,null,o.rect(),p); c.restoreToCount(save)
    }
    private fun dibujarTramosObjeto(canvas: Canvas, n: Int, tiempo: Float, capa: String? = null) {
        for(o in lineaTiempo.tramosObjetos()) {
            if ((capa != null && o.capa != capa) || n <= o.inicio || n > o.fin || o.imagen.isRecycled) continue
            val pose=if(objetoGesto==o.id && fotogramaGestoObjeto==n && !lineaTiempo.enReproduccion)
                poseGestoMovimiento ?: o.pose(n) else o.pose(tiempo)
            if(pose==null) continue
            val alpha=lineaTiempo.opacidadTramoObjeto(o.capa)*pose.opacidad*255/10000
            if(alpha<=0) continue
            pinturaTramoObjeto.alpha=alpha
            dibujarImagenObjeto(canvas,o,pose,n,pinturaTramoObjeto,!lineaTiempo.enReproduccion)
        }
        pinturaTramoObjeto.alpha=255
    }
    private fun rectTramo(o: TramoObjetoBract): RectF = RectF(o.x.toFloat(),o.y.toFloat(),(o.x+o.imagen.width).toFloat(),(o.y+o.imagen.height).toFloat()).apply {
        if(width()<24f) inset(-(24f-width())/2f,0f); if(height()<24f) inset(0f,-(24f-height())/2f)
    }
    override fun onDraw(canvas: Canvas) {

        super.onDraw(canvas)

        if (width <= 0 || height <= 0) return

        val estado = canvas.save()

        canvas.concat(matriz)

        canvas.clipRect(area)

        val escena = escenaPlay
        if (escena != null && lineaTiempo.enReproduccion) {
            dibujarEscenaPlay(canvas,escena)
            canvas.restoreToCount(estado)
            return
        }
        val vista = vistaFotograma
        if (vista != null && !vista.isRecycled) {
            filtro.alpha = 255
            canvas.drawBitmap(vista, null, area, filtro)
            dibujarCebolla(canvas)
            if (!lineaTiempo.objetosHorneadosEnPlay()) {
                dibujarTramosObjeto(canvas, lineaTiempo.fotogramaObjetoVisible(true), lineaTiempo.tiempoObjetoVisible(true))
            }
            canvas.restoreToCount(estado)
            return
        }

        canvas.drawRect(
            area,
            pinturaFondo
        )

        val n = lineaTiempo.fotogramaObjetoVisible(false)
        val tiempo = lineaTiempo.tiempoObjetoVisible(false)
        dibujarCapas(canvas, incluirActual = true, previsualizarOpacidad = true,
            despuesCapa = if (lineaTiempo.tramosObjetos().isEmpty()) null
                else { id -> dibujarTramosObjeto(canvas, n, tiempo, id) })
        // Solo una guía visual: nunca se pinta sobre los bitmaps de las capas.
        dibujarCebolla(canvas)

        canvas.restoreToCount(estado)

        dibujarMarquesina(canvas)
        if (capaContornoIdentificado === capas.activa && !lineaTiempo.enReproduccion) {
            contornoIdentificado?.let { puntos ->
                val camino = caminoRegion(puntos); camino.transform(matriz)
                pinturaSeleccion.color = Color.parseColor("#9D62F0")
                pinturaSeleccion.style = Paint.Style.STROKE
                pinturaSeleccion.strokeWidth = dp(2).toFloat()
                pinturaSeleccion.pathEffect = DashPathEffect(floatArrayOf(dp(5).toFloat(),dp(3).toFloat()),0f)
                canvas.drawPath(camino,pinturaSeleccion); pinturaSeleccion.pathEffect = null
            }
        }

        // MARCO DE SELECCION EN PANTALLA

        controlSeleccion?.dibujar(
            canvas,
            matriz
        )

        dibujarMarcoMovimiento(canvas)

        if (lupaVisible) {

            dibujarLupa(canvas)
        }
    }

    // MOTOR DE PINCELES Y FIGURAS

    private fun pintar(
        canvas: Canvas,
        t: Trazo,
        raster: MotorRaster = rasterUI
    ) {
        val pinceles = raster.pinceles
        val pintura = raster.pintura
        val figura = raster.figura

        if (t.puntos.isEmpty()) return

        if (t.tipo == "relleno_cubo") return

        if (
            !t.borrar &&
            t.tipo == "pincel" &&
            pinceles.pintar(canvas, t)
        ) return

        pintura.reset()

        pintura.isAntiAlias = true
        pintura.color = t.color

        pintura.strokeWidth =
            t.grosor.coerceAtLeast(0.5f)

        pintura.strokeCap =
            Paint.Cap.ROUND

        pintura.strokeJoin =
            Paint.Join.ROUND

        pintura.style =
            Paint.Style.STROKE

        pintura.alpha = (
                t.opacidad.coerceIn(0, 100) *
                        255f / 100f
                ).roundToInt()

        if (t.borrar) {

            pintura.alpha = 255

            pintura.xfermode =
                PorterDuffXfermode(
                    PorterDuff.Mode.CLEAR
                )
        }

        if (
            t.borrar ||
            t.tipo == "pincel"
        ) {

            if (t.puntos.size == 1) {

                pintura.style =
                    Paint.Style.FILL

                val p = t.puntos.first()

                canvas.drawCircle(
                    p.x,
                    p.y,
                    t.grosor / 2f,
                    pintura
                )

            } else {

                canvas.drawPath(
                    t.camino,
                    pintura
                )
            }

            return
        }

        if (t.puntos.size < 2) return

        val a = t.puntos[0]
        val b = t.puntos[1]

        var x = b.x
        var y = b.y

        if (
            t.tipo == "circulo" ||
            t.tipo == "cuadrado"
        ) {

            val lado = max(
                abs(b.x - a.x),
                abs(b.y - a.y)
            )

            x = a.x +
                    if (b.x >= a.x)
                        lado
                    else
                        -lado

            y = a.y +
                    if (b.y >= a.y)
                        lado
                    else
                        -lado
        }

        val l = min(a.x, x)
        val r = max(a.x, x)

        val top = min(a.y, y)
        val bot = max(a.y, y)

        pintura.style = if (
            t.relleno &&
            t.tipo != "linea"
        ) {

            Paint.Style.FILL

        } else {

            Paint.Style.STROKE
        }

        when (t.tipo) {

            "linea" -> {

                canvas.drawLine(
                    a.x, a.y,
                    b.x, b.y,
                    pintura
                )
            }

            "circulo", "elipse" -> {

                canvas.drawOval(
                    l, top, r, bot,
                    pintura
                )
            }

            "cuadrado", "rectangulo" -> {

                canvas.drawRect(
                    l, top, r, bot,
                    pintura
                )
            }

            "triangulo" -> {

                figura.reset()

                figura.moveTo(
                    (l + r) / 2f,
                    top
                )

                figura.lineTo(r, bot)

                figura.lineTo(l, bot)

                figura.close()

                canvas.drawPath(
                    figura,
                    pintura
                )
            }

            "pentagono", "estrella" -> {

                figura.reset()

                val n = if (
                    t.tipo == "estrella"
                ) 10 else 5

                for (i in 0 until n) {

                    val ang =
                        -PI / 2 + 2 * PI * i / n

                    val f = if (
                        t.tipo == "estrella" &&
                        i % 2 == 1
                    ) 0.43 else 1.0

                    val px = (
                            (l + r) / 2f +
                                    (r - l) / 2f *
                                    cos(ang) * f
                            ).toFloat()

                    val py = (
                            (top + bot) / 2f +
                                    (bot - top) / 2f *
                                    sin(ang) * f
                            ).toFloat()

                    if (i == 0) {

                        figura.moveTo(px, py)

                    } else {

                        figura.lineTo(px, py)
                    }
                }

                figura.close()

                canvas.drawPath(
                    figura,
                    pintura
                )
            }
        }
    }

    // CUBO DE PINTURA POR CAPA

    private fun aplicarCubo(
        capa: CapaDibujo,
        t: Trazo
    ): Boolean {

        val p = t.puntos.firstOrNull()
            ?: return false

        val alpha = (
                t.opacidad.coerceIn(0, 100) *
                        255f / 100f
                ).roundToInt()

        val nuevoColor = Color.argb(
            alpha,
            Color.red(t.color),
            Color.green(t.color),
            Color.blue(t.color)
        )

        return RellenoCubo.aplicar(
            capa.bitmap,
            p.x.toInt(),
            p.y.toInt(),
            nuevoColor
        )
    }

    // Aplica una transformación al contenido, sin mover los límites de la capa.
    // El historial conserva la instrucción para reconstruir dibujos guardados.
    private fun aplicarMatrizEnBitmap(capa: CapaDibujo, m: Matrix): Boolean {
        if (m.isIdentity) return true
        val temporal = try {
            Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return false
        }
        try {
            val c = Canvas(temporal)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            c.concat(m)
            capa.bitmapSiExiste?.let { c.drawBitmap(it, null, area, p) }
            capa.bitmap.eraseColor(Color.TRANSPARENT)
            capa.canvas.drawBitmap(temporal, null, area, null)
            return true
        } finally {
            temporal.recycle()
        }
    }

    private fun asegurarRasterEditable(capa: CapaDibujo): Boolean {
        if (capa.bitmapSiExiste != null) return true
        val bytes = ancho.toLong() * alto.toLong() * 4L
        if (MemoriaBract.disponible() < bytes + MemoriaBract.margen) {
            vaciarFotogramasRecientes(); vaciarHistorialRapido()
            lineaTiempo.liberarVistasReproduccion()
        }
        if (MemoriaBract.disponible() < bytes + MemoriaBract.margen) {
            aviso("Memoria insuficiente para dibujar otra capa"); return false
        }
        return try { capa.bitmap; true } catch (_: OutOfMemoryError) {
            aviso("Memoria insuficiente para dibujar otra capa"); false
        }
    }

    private fun prepararCapaParaPintar(capa: CapaDibujo): Boolean {
        if (!asegurarRasterEditable(capa)) return false
        val m = capa.transformacion.matriz()
        if (m.isIdentity) return true
        val orden = Trazo(Color.BLACK, 1f, 100, false,
            "aplicar_transformacion", capa.transformacion.serializar().toString(), false)
        orden.agregar(0f, 0f)
        guardarEstadoAnterior(capa)
        if (!aplicarMatrizEnBitmap(capa, m)) {
            aviso("Memoria insuficiente para aplicar la transformación")
            return false
        }
        capa.trazos.add(orden)
        capa.repetidos.clear()
        capa.transformacion.restablecer()
        notificarEdicion()
        return true
    }

    private fun pintarEnCapa(capa: CapaDibujo, t: Trazo, raster: MotorRaster = rasterUI): Boolean {
        // El recorte es un recurso identificado, no una orden de pintura ni de duplicación.
        if (t.tipo == "vacio_animado" || t.tipo == tipoIdentidadObjeto) return true
        if (t.tipo == ImportarImagen.TIPO_TRAZO) {
            val bitmap = ImportarImagen.decodificar(t.pincel)
            try {
                ImportarImagen.dibujar(capa.canvas, bitmap, ancho, alto)
            } finally {
                bitmap.recycle()
            }
            return true
        }
        if (t.tipo == "seleccion_region") return reproducirSeleccion(capa, t)
        if (t.tipo == "aplicar_transformacion") {
            val estado = TransformacionCapa(ancho, alto)
            estado.cargar(JSONObject(t.pincel))
            check(aplicarMatrizEnBitmap(capa, estado.matriz())) {
                "Memoria insuficiente al recuperar transformación"
            }
            return true
        }
        if (t.tipo == "relleno_cubo") return aplicarCubo(capa, t)
        pintar(capa.canvas, t, raster)
        return true
    }

    private fun rellenarZona(
        x: Float,
        y: Float
    ) {

        if (!puedeDibujar(false)) return

        val capa = capas.activa
        if (!prepararCapaParaPintar(capa)) return

        val t = Trazo(
            colorPincel,
            grosor,
            opacidad,
            false,
            "relleno_cubo",
            "tinta",
            true
        )

        t.agregar(x, y)

        guardarEstadoAnterior(capa)
        if (aplicarCubo(capa, t)) {

            capa.trazos.add(t)

            capa.repetidos.clear()

            notificarEdicion()

            invalidate()
        }
    }

    // COORDENADAS DEL LIENZO

    private fun mapear(
        x: Float,
        y: Float
    ) {

        punto[0] = x
        punto[1] = y

        inversa.mapPoints(punto)
    }

    private fun dentro(): Boolean {

        return punto[0] >= 0f &&
                punto[0] < ancho &&
                punto[1] >= 0f &&
                punto[1] < alto
    }

    private fun dentroDocumento(
        x: Float,
        y: Float
    ): Boolean {

        mapear(x, y)

        return dentro()
    }

    private val inversaMovimientoEdicion = Matrix()
    private var poseInversaEdicion: PoseClaveBract? = null
    private fun mapearDibujo(x: Float,y: Float): Boolean {
        mapear(x,y)
        val pose = movimientosVisibles[capas.activa.id]?.pose ?: return dentro()
        if (poseInversaEdicion != pose) {
            if (!matrizMovimiento(pose).invert(inversaMovimientoEdicion)) return false
            poseInversaEdicion = pose
        }
        inversaMovimientoEdicion.mapPoints(punto)
        return dentro()
    }
    private fun agregarPunto(t: Trazo, x: Float, y: Float) {
        mapearDibujo(x, y)
        val px = punto[0]
        val py = punto[1]
        if (t.tipo == "pincel" || t.borrar) {
            t.agregar(px, py)
        } else {
            t.extremo(px, py)
        }
    }

    // CUENTAGOTAS COMPATIBLE CON TRANSFORMACIONES

    private fun colorEn(
        x: Int,
        y: Int
    ): Int {

        val px = x.coerceIn(
            0, ancho - 1
        )

        val py = y.coerceIn(
            0, alto - 1
        )

        val base = if (
            Color.alpha(colorFondo) == 0
        ) {

            if (
                (px / 32 + py / 32) % 2 == 0
            ) {

                Color.LTGRAY

            } else {

                Color.WHITE
            }

        } else {

            colorFondo
        }

        var r = Color.red(base)
        var g = Color.green(base)
        var b = Color.blue(base)

        for (capa in capas.capas) {

            if (
                !capa.visible ||
                capa.opacidad == 0
            ) continue

            val local = floatArrayOf(
                px.toFloat(),
                py.toFloat()
            )

            val movimiento=movimientosVisibles[capa.id]
            val propio=capa.bitmapSiExiste?.takeIf { capa.trazos.isNotEmpty() }
            val raster=if(movimiento!=null && capa.trazos.isEmpty()) movimiento.fuente else capa.bitmapSiExiste
            if(movimiento!=null) {
                val inversa=Matrix()
                if(!matrizMovimiento(movimiento.pose).invert(inversa)) continue
                inversa.mapPoints(local)
                if(propio!=null) capa.transformacion.aLocal(local)
            } else capa.transformacion.aLocal(local)

            if (
                local[0] < 0f ||
                local[1] < 0f ||
                local[0] >= ancho ||
                local[1] >= alto
            ) continue

            val c = raster?.takeUnless { it.isRecycled }?.getPixel(local[0].toInt(), local[1].toInt()) ?: continue

            val a = (
                    Color.alpha(c) *
                            capa.opacidad / 100f * (movimiento?.pose?.opacidad ?: 100) / 100f
                    ).roundToInt()

            fun mezclar(
                nuevo: Int,
                anterior: Int
            ): Int {

                return (
                        nuevo * a +
                                anterior * (255 - a) +
                                127
                        ) / 255
            }

            r = mezclar(
                Color.red(c), r
            )

            g = mezclar(
                Color.green(c), g
            )

            b = mezclar(
                Color.blue(c), b
            )
        }

        return Color.rgb(r, g, b)
    }

    // LUPA DEL CUENTAGOTAS

    private fun actualizarLupa(
        x: Float,
        y: Float
    ) {

        mapear(x, y)

        lupaX = x
        lupaY = y

        lupaDocX = punto[0].coerceIn(
            0f,
            ancho - 1f
        )

        lupaDocY = punto[1].coerceIn(
            0f,
            alto - 1f
        )

        lupaVisible = true

        invalidate()
    }

    private fun dibujarLupa(
        canvas: Canvas
    ) {

        val radio = min(
            dp(58).toFloat(),
            min(width, height) / 2f - dp(5)
        )

        if (radio <= 0f) return

        val cx = lupaX.coerceIn(
            radio,
            width - radio
        )

        var cy =
            lupaY - radio - dp(34)

        if (cy - radio < 0f) {

            cy = lupaY + radio + dp(34)
        }

        cy = cy.coerceIn(
            radio,
            height - radio
        )

        val ampliacion = max(
            2f,
            matriz.mapRadius(1f) * 3f
        )

        pinturaLupa.reset()

        pinturaLupa.isAntiAlias = true

        pinturaLupa.color =
            Color.argb(100, 0, 0, 0)

        canvas.drawCircle(
            cx + dp(2),
            cy + dp(3),
            radio + dp(3),
            pinturaLupa
        )

        caminoLupa.reset()

        caminoLupa.addCircle(
            cx,
            cy,
            radio,
            Path.Direction.CW
        )

        val estado = canvas.save()

        canvas.clipPath(caminoLupa)

        canvas.drawColor(
            Color.parseColor("#C7C7C7")
        )

        canvas.translate(cx, cy)

        canvas.scale(
            ampliacion,
            ampliacion
        )

        canvas.rotate(giro)

        canvas.translate(
            -lupaDocX,
            -lupaDocY
        )

        canvas.clipRect(area)

        canvas.drawRect(
            area,
            pinturaFondo
        )

        dibujarCapas(
            canvas,
            incluirActual = false
        )

        canvas.restoreToCount(estado)

        pinturaLupa.style =
            Paint.Style.STROKE

        pinturaLupa.strokeWidth =
            dp(3).toFloat()

        pinturaLupa.color =
            Color.WHITE

        canvas.drawCircle(
            cx,
            cy,
            radio,
            pinturaLupa
        )

        pinturaLupa.strokeWidth =
            dp(1).toFloat()

        pinturaLupa.color =
            Color.BLACK

        canvas.drawCircle(
            cx,
            cy,
            radio + dp(2),
            pinturaLupa
        )

        // CRUZ DE PRECISION

        for (
        c in intArrayOf(
            Color.WHITE,
            Color.BLACK
        )
        ) {

            pinturaLupa.color = c

            pinturaLupa.strokeWidth =
                if (c == Color.WHITE)
                    dp(3).toFloat()
                else
                    dp(1).toFloat()

            canvas.drawLine(
                cx - dp(8),
                cy,
                cx + dp(8),
                cy,
                pinturaLupa
            )

            canvas.drawLine(
                cx,
                cy - dp(8),
                cx,
                cy + dp(8),
                pinturaLupa
            )
        }

        val seleccionado = colorEn(
            lupaDocX.toInt(),
            lupaDocY.toInt()
        )

        val muestraX =
            cx + radio * 0.70f

        val muestraY =
            cy + radio * 0.70f

        pinturaLupa.style =
            Paint.Style.FILL

        pinturaLupa.color =
            Color.WHITE

        canvas.drawCircle(
            muestraX,
            muestraY,
            dp(13).toFloat(),
            pinturaLupa
        )

        pinturaLupa.color =
            seleccionado

        canvas.drawCircle(
            muestraX,
            muestraY,
            dp(10).toFloat(),
            pinturaLupa
        )
    }

    // GESTOS MULTITACTILES DEL LIENZO

    private fun iniciarGesto(
        e: MotionEvent
    ) {

        val dx =
            e.getX(1) - e.getX(0)

        val dy =
            e.getY(1) - e.getY(0)

        anteriorX =
            (e.getX(0) + e.getX(1)) / 2f

        anteriorY =
            (e.getY(0) + e.getY(1)) / 2f

        distancia =
            hypot(dx, dy)
                .coerceAtLeast(1f)

        angulo = atan2(dy, dx)

        dosDedos = true
    }

    private fun moverGesto(
        e: MotionEvent
    ) {

        val dx =
            e.getX(1) - e.getX(0)

        val dy =
            e.getY(1) - e.getY(0)

        val cx =
            (e.getX(0) + e.getX(1)) / 2f

        val cy =
            (e.getY(0) + e.getY(1)) / 2f

        val d =
            hypot(dx, dy)
                .coerceAtLeast(1f)

        val a = atan2(dy, dx)

        mapear(
            anteriorX,
            anteriorY
        )

        zoom = (
                zoom * d / distancia
                ).coerceIn(0.5f, 12f)

        val cambio = atan2(
            sin(a - angulo),
            cos(a - angulo)
        )

        giro = (
                giro +
                        Math.toDegrees(
                            cambio.toDouble()
                        ).toFloat()
                ) % 360f

        actualizarMatriz()

        matriz.mapPoints(punto)

        panX += cx - punto[0]

        panY += cy - punto[1]

        actualizarMatriz()

        anteriorX = cx
        anteriorY = cy

        distancia = d
        angulo = a

        invalidate()
    }

    // DESHACER Y REHACER CON DOS Y TRES DEDOS

    private var inicioToque = 0L
    private var maxDedos = 0
    private var toqueValido = false
    private var huboSalida = false

    private val posiciones =
        HashMap<Int, PointF>()

    private fun registrarToque(
        e: MotionEvent
    ) {

        if (
            e.actionMasked ==
            MotionEvent.ACTION_DOWN
        ) {

            inicioToque = e.eventTime
            maxDedos = 1
            toqueValido = true
            huboSalida = false

            posiciones.clear()
        }

        if (
            e.actionMasked ==
            MotionEvent.ACTION_POINTER_DOWN &&
            huboSalida
        ) {

            toqueValido = false
        }

        maxDedos = max(
            maxDedos,
            e.pointerCount
        )

        if (
            e.eventTime - inicioToque > 450L ||
            maxDedos > 3
        ) {

            toqueValido = false
        }

        for (i in 0 until e.pointerCount) {

            if (
                e.getToolType(i) !=
                MotionEvent.TOOL_TYPE_FINGER
            ) {

                toqueValido = false
            }

            val id = e.getPointerId(i)

            val x = e.getX(i)
            val y = e.getY(i)

            val inicial = posiciones[id]

            if (inicial == null) {

                posiciones[id] =
                    PointF(x, y)

            } else if (
                hypot(
                    x - inicial.x,
                    y - inicial.y
                ) > dp(18)
            ) {

                toqueValido = false
            }

            val origen =
                posiciones[id] ?: continue

            for (j in 0 until e.historySize) {

                if (
                    hypot(
                        e.getHistoricalX(i, j) -
                                origen.x,

                        e.getHistoricalY(i, j) -
                                origen.y
                    ) > dp(18)
                ) {

                    toqueValido = false
                }
            }
        }

        if (
            e.actionMasked ==
            MotionEvent.ACTION_POINTER_UP
        ) {

            huboSalida = true
        }
    }

    private var cuboPreparado = false
    private var contactoDuranteNavegacion = false

    // CONTROL TACTIL PRINCIPAL

    // Marco de movimiento: solo una guía en pantalla. La pose conserva los píxeles originales.
    private data class LimiteRasterMovimiento(val generacion: Int, val rect: RectF)
    private val limitesRasterMovimiento = java.util.WeakHashMap<Bitmap, LimiteRasterMovimiento>()
    private val pinturaMarcoMovimiento = Paint(Paint.ANTI_ALIAS_FLAG)
    private val colorMarcoMovimiento = Color.rgb(157, 98, 240)
    private data class MarcoMovimiento(val rect: RectF, val puntos: FloatArray, val rotacion: PointF)
    // Muestreo acotado, una sola vez por revisión del bitmap; evita recorrer millones de píxeles.
    private fun limiteRasterMovimiento(b: Bitmap): RectF {
        limitesRasterMovimiento[b]?.takeIf { it.generacion == b.generationId }?.let { return RectF(it.rect) }
        val rect = try {
            val escala = minOf(1f, 192f / maxOf(b.width,b.height))
            val w = maxOf(1,(b.width*escala).roundToInt()); val h = maxOf(1,(b.height*escala).roundToInt())
            val muestra = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            try {
                Canvas(muestra).drawBitmap(b,null,Rect(0,0,w,h),Paint(Paint.FILTER_BITMAP_FLAG))
                val pixeles = IntArray(w*h); muestra.getPixels(pixeles,0,w,0,0,w,h)
                var iz=w; var de=-1; var ar=h; var ab=-1
                for(y in 0 until h) for(x in 0 until w) if((pixeles[y*w+x] ushr 24)>0) {
                    iz=minOf(iz,x); de=maxOf(de,x); ar=minOf(ar,y); ab=maxOf(ab,y)
                }
                if(de<iz || ab<ar) RectF(area) else RectF(
                    (iz-2).coerceAtLeast(0)*ancho.toFloat()/w,(ar-2).coerceAtLeast(0)*alto.toFloat()/h,
                    (de+3).coerceAtMost(w)*ancho.toFloat()/w,(ab+3).coerceAtMost(h)*alto.toFloat()/h)
            } finally { muestra.recycle() }
        } catch (_: OutOfMemoryError) { RectF(area) } catch (_: Exception) { RectF(area) }
        limitesRasterMovimiento[b]=LimiteRasterMovimiento(b.generationId,RectF(rect))
        return rect
    }
    private fun rectMovimiento(): RectF? {
        val capa=capas.activa
        if(!capa.visible || capa.bloqueada) return null
        val propio=capa.bitmapSiExiste?.takeIf { capa.trazos.isNotEmpty() && !it.isRecycled }
        val b=(if (capa.trazos.isNotEmpty()) propio else movimientosVisibles[capa.id]?.fuente?.takeUnless { it.isRecycled }) ?: return null
        val r=limiteRasterMovimiento(b)
        if(propio!=null) capa.transformacion.matriz().mapRect(r)
        if(r.width()<1f || r.height()<1f) return RectF(area)
        // Tamaño mínimo de referencia para trazos delgados.
        if(r.width()<24f) r.inset(-(24f-r.width())/2f,0f)
        if(r.height()<24f) r.inset(0f,-(24f-r.height())/2f)
        return r
    }
    // Orden: esquinas pares (0,2,4,6), laterales impares (1,3,5,7).
    private fun puntosRectMovimiento(r: RectF): FloatArray = floatArrayOf(
        r.left,r.top, r.centerX(),r.top, r.right,r.top, r.right,r.centerY(),
        r.right,r.bottom, r.centerX(),r.bottom, r.left,r.bottom, r.left,r.centerY())
    private fun marcoMovimiento(pose: PoseClaveBract, rect: RectF): MarcoMovimiento {
        val p=puntosRectMovimiento(rect)
        matrizMovimiento(pose).mapPoints(p); matriz.mapPoints(p)
        // Tirador de giro separado del lateral superior, en coordenadas de pantalla.
        val dx=p[2]-(p[0]+p[8])/2f; val dy=p[3]-(p[1]+p[9])/2f
        val largo=hypot(dx,dy).coerceAtLeast(.001f)
        return MarcoMovimiento(rect,p,PointF(p[2]+dx/largo*dp(30),p[3]+dy/largo*dp(30)))
    }
    private fun dibujarMarcoMovimiento(c: Canvas) {
        if(lineaTiempo.enReproduccion || lineaTiempo.navegandoFotogramas) return
        val objeto=objetoEnEdicion?.let { lineaTiempo.tramoObjeto(it) }
        if(objeto==null && !lineaTiempo.modoMovimiento) return
        if(objeto!=null && (!lineaTiempo.editarTramoObjeto(objeto) || borrandoTramo)) return
        val r=rectGestoMovimiento ?: objeto?.let { rectTramo(it) } ?: rectMovimiento() ?: return
        val pose=poseGestoMovimiento ?: objeto?.pose(lineaTiempo.fotogramaObjetoActual()) ?: movimientosVisibles[capas.activa.id]?.pose ?: PoseClaveBract()
        val m=marcoMovimiento(pose,r); val p=m.puntos; val paint=pinturaMarcoMovimiento
        paint.style=Paint.Style.STROKE; paint.strokeWidth=dp(1).toFloat().coerceAtLeast(1f)
        paint.color=colorMarcoMovimiento
        val camino=Path().apply { moveTo(p[0],p[1]); lineTo(p[4],p[5]); lineTo(p[8],p[9]); lineTo(p[12],p[13]); close() }
        c.drawPath(camino,paint); c.drawLine(p[2],p[3],m.rotacion.x,m.rotacion.y,paint)
        for(i in 0..7) {
            val x=p[i*2]; val y=p[i*2+1]; val radio=dp(if(i%2==0) 5 else 4).toFloat()
            paint.style=Paint.Style.FILL; paint.color=Color.WHITE
            if(i%2==0) c.drawRect(x-radio,y-radio,x+radio,y+radio,paint) else c.drawCircle(x,y,radio,paint)
            paint.style=Paint.Style.STROKE; paint.color=colorMarcoMovimiento
            if(i%2==0) c.drawRect(x-radio,y-radio,x+radio,y+radio,paint) else c.drawCircle(x,y,radio,paint)
        }
        paint.style=Paint.Style.FILL; paint.color=colorMarcoMovimiento; c.drawCircle(m.rotacion.x,m.rotacion.y,dp(7).toFloat(),paint)
        paint.style=Paint.Style.STROKE; paint.color=Color.WHITE; c.drawCircle(m.rotacion.x,m.rotacion.y,dp(3).toFloat(),paint)
    }
    private var gestoMovimiento = false
    private var poseGestoMovimiento: PoseClaveBract? = null
    private var inicioGestoMovimiento: PoseClaveBract? = null
    private var baseGestoMovimiento = PoseClaveBract()
    private var rectGestoMovimiento: RectF? = null
    // -1 mover, 0..7 escalar, 8 girar; dos dedos siempre escalan y giran.
    private var tiradorMovimiento = -1
    private var dedosMovimiento = 0
    private var centroMovimientoX = 0f
    private var centroMovimientoY = 0f
    private var distanciaMovimiento = 1f
    private var anguloMovimiento = 0f
    private fun puntosMovimiento(e: MotionEvent, excluir: Int = -1): FloatArray {
        val indices=(0 until e.pointerCount).filter { it!=excluir }.take(2)
        val p=FloatArray(indices.size*2)
        for ((i,k) in indices.withIndex()) { p[i*2]=e.getX(k); p[i*2+1]=e.getY(k) }
        val inversa=Matrix(); if (matriz.invert(inversa)) inversa.mapPoints(p)
        return p
    }
    private fun anclarMovimiento(p: FloatArray) {
        if(p.size<2) return
        baseGestoMovimiento=poseGestoMovimiento ?: PoseClaveBract()
        dedosMovimiento=p.size/2
        centroMovimientoX=if(p.size>=4) (p[0]+p[2])/2f else p[0]
        centroMovimientoY=if(p.size>=4) (p[1]+p[3])/2f else p[1]
        if(p.size>=4) {
            distanciaMovimiento=hypot(p[2]-p[0],p[3]-p[1]).coerceAtLeast(1f)
            anguloMovimiento=atan2(p[3]-p[1],p[2]-p[0])
        }
    }
    private fun detectarTiradorMovimiento(x: Float,y: Float,pose: PoseClaveBract,r: RectF): Int {
        val m=marcoMovimiento(pose,r); val radio=dp(20).toFloat()
        if(hypot(x-m.rotacion.x,y-m.rotacion.y)<=radio) return 8
        var mejor=-1; var distancia=radio
        for(i in 0..7) {
            val d=hypot(x-m.puntos[i*2],y-m.puntos[i*2+1])
            if(d<distancia) { distancia=d; mejor=i }
        }
        return mejor
    }
    private fun puntoPoseMovimiento(pose: PoseClaveBract,x: Float,y: Float): FloatArray =
        floatArrayOf(x,y).also { matrizMovimiento(pose).mapPoints(it) }
    // Ajustar la traslación para que el ancla elegida no se mueva al escalar o girar.
    private fun fijarAnclaMovimiento(base: PoseClaveBract,nueva: PoseClaveBract,x: Float,y: Float,
                                     dx: Float=0f,dy: Float=0f): PoseClaveBract {
        val a=puntoPoseMovimiento(base,x,y); val b=puntoPoseMovimiento(nueva,x,y)
        return nueva.copy(x=(nueva.x+a[0]-b[0]+dx).coerceIn(-100000f,100000f),
            y=(nueva.y+a[1]-b[1]+dy).coerceIn(-100000f,100000f))
    }
    private fun deltaGiroMovimiento(a: Float,b: Float): Float {
        var d=(b-a)*180f/PI.toFloat()
        if(d>180f) d-=360f; if(d< -180f) d+=360f
        return d
    }
    private fun escalaProporcionalMovimiento(p: PoseClaveBract,factor: Float): PoseClaveBract {
        val minFactor=maxOf(.05f/p.escalaX,.05f/p.escalaY)
        val maxFactor=minOf(10f/p.escalaX,10f/p.escalaY)
        val f=factor.coerceIn(minFactor,minOf(maxFactor.coerceAtLeast(minFactor),Float.MAX_VALUE))
        return p.copy(escalaX=(p.escalaX*f).coerceIn(.05f,10f),escalaY=(p.escalaY*f).coerceIn(.05f,10f))
    }
    private fun calcularPoseMovimiento(p: FloatArray): PoseClaveBract {
        val base=baseGestoMovimiento; val r=rectGestoMovimiento ?: RectF(area)
        val cx=if(p.size>=4) (p[0]+p[2])/2f else p[0]
        val cy=if(p.size>=4) (p[1]+p[3])/2f else p[1]
        val dx=cx-centroMovimientoX; val dy=cy-centroMovimientoY
        if(p.size>=4) {
            val factor=hypot(p[2]-p[0],p[3]-p[1])/distanciaMovimiento
            val giro=deltaGiroMovimiento(anguloMovimiento,atan2(p[3]-p[1],p[2]-p[0]))
            val nueva=escalaProporcionalMovimiento(base,factor).copy(giro=(base.giro+giro).coerceIn(-36000f,36000f))
            return fijarAnclaMovimiento(base,nueva,r.centerX(),r.centerY(),dx,dy)
        }
        if(tiradorMovimiento==8) {
            val pivote=puntoPoseMovimiento(base,r.centerX(),r.centerY())
            val a=atan2(centroMovimientoY-pivote[1],centroMovimientoX-pivote[0])
            val z=atan2(cy-pivote[1],cx-pivote[0])
            return fijarAnclaMovimiento(base,base.copy(giro=(base.giro+deltaGiroMovimiento(a,z)).coerceIn(-36000f,36000f)),r.centerX(),r.centerY())
        }
        if(tiradorMovimiento in 0..7) {
            val puntos=puntosRectMovimiento(r); val i=tiradorMovimiento; val opuesto=(i+4)%8
            val ax=puntos[opuesto*2]; val ay=puntos[opuesto*2+1]
            val vx=(puntos[i*2]-ax)*base.escalaX; val vy=(puntos[i*2+1]-ay)*base.escalaY
            val ang=base.giro*PI.toFloat()/180f
            val lx=dx*cos(ang)+dy*sin(ang); val ly=-dx*sin(ang)+dy*cos(ang)
            val nueva=when(i) {
                1,5 -> base.copy(escalaY=(base.escalaY*(1f+ly/vy)).coerceIn(.05f,10f))
                3,7 -> base.copy(escalaX=(base.escalaX*(1f+lx/vx)).coerceIn(.05f,10f))
                else -> escalaProporcionalMovimiento(base,1f+(lx*vx+ly*vy)/(vx*vx+vy*vy).coerceAtLeast(.001f))
            }
            return fijarAnclaMovimiento(base,nueva,ax,ay)
        }
        return base.copy(x=(base.x+dx).coerceIn(-100000f,100000f),y=(base.y+dy).coerceIn(-100000f,100000f))
    }
    private fun agregarPuntoBorrado(pose: PoseClaveBract,x: Float,y: Float) {
        if(puntosBorrado.size>=1024) return
        val p=floatArrayOf(x,y); inversa.mapPoints(p)
        val inv=Matrix(); if(!matrizMovimiento(pose).invert(inv)) return; inv.mapPoints(p)
        if(p.any { !it.isFinite() || abs(it)>1000000f }) return
        if(puntosBorrado.size>=2 && hypot((p[0]-puntosBorrado[puntosBorrado.size-2])*pose.escalaX,(p[1]-puntosBorrado.last())*pose.escalaY)<.5f) return
        puntosBorrado.add(p[0]); puntosBorrado.add(p[1])
    }
    private fun tocarBorradorObjeto(e: MotionEvent,o: TramoObjetoBract): Boolean {
        val n=lineaTiempo.fotogramaObjetoActual(); val pose=o.pose(n) ?: return true
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelarBorradoTramo(); gestoBorrado=true; parent?.requestDisallowInterceptTouchEvent(true)
                agregarPuntoBorrado(pose,e.x,e.y)
            }
            MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP -> if(gestoBorrado && e.pointerCount==1) {
                for(i in 0 until e.historySize) agregarPuntoBorrado(pose,e.getHistoricalX(i),e.getHistoricalY(i))
                agregarPuntoBorrado(pose,e.x,e.y)
            }
            MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_CANCEL -> cancelarBorradoTramo()
        }
        if(gestoBorrado && puntosBorrado.size>=2) {
            val b=BorradoObjetoBract(puntosBorrado.toFloatArray(),grosor.coerceIn(.5f,2000f),pose.escalaX,pose.escalaY)
            borradoEnCurso=b
            if(e.actionMasked!=MotionEvent.ACTION_UP && (e.actionMasked==MotionEvent.ACTION_DOWN || e.eventTime-ultimoPreviewBorrado>=32L)) {
                ultimoPreviewBorrado=e.eventTime
                try {
                    val p=Path().apply { addRect(o.rect(),Path.Direction.CW) }
                    caminoBorradoPreview=if(p.op(b.camino(),Path.Op.DIFFERENCE)) p else null
                } catch(_:OutOfMemoryError) { caminoBorradoPreview=null } catch(_:Exception) { caminoBorradoPreview=null }
            }
        }
        if(e.actionMasked==MotionEvent.ACTION_UP) {
            val b=borradoEnCurso
            if(gestoBorrado && b!=null && !lineaTiempo.guardarBorradoObjeto(o.id,n,b)) aviso("No se pudo guardar el borrado o se alcanzó el límite de edición")
            cancelarBorradoTramo(); parent?.requestDisallowInterceptTouchEvent(false)
        } else if(e.actionMasked==MotionEvent.ACTION_CANCEL) parent?.requestDisallowInterceptTouchEvent(false)
        invalidate(); return true
    }
    private fun tocarMovimiento(e: MotionEvent): Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            val o=objetoEnEdicion?.let { lineaTiempo.tramoObjeto(it) }
            if(o==null && !lineaTiempo.modoMovimiento) return false
            if(o!=null) {
                if(!lineaTiempo.editarTramoObjeto(o)) { salirEdicionTramo(); return false }
                val pose=o.pose(lineaTiempo.fotogramaObjetoActual()) ?: return false
                val r=rectTramo(o); val tirador=detectarTiradorMovimiento(e.x,e.y,pose,r)
                val p=puntosMovimiento(e); val inv=Matrix()
                if(matrizMovimiento(pose).invert(inv)) inv.mapPoints(p)
                if(tirador<0 && (p.size<2 || !r.contains(p[0],p[1]))) return false
                objetoGesto=o.id; fotogramaGestoObjeto=lineaTiempo.fotogramaObjetoActual()
                gestoMovimiento=true; poseGestoMovimiento=pose; inicioGestoMovimiento=pose
                rectGestoMovimiento=r; tiradorMovimiento=tirador; anclarMovimiento(puntosMovimiento(e))
                parent?.requestDisallowInterceptTouchEvent(true); invalidate(); return true
            }
            quitarSeleccion()
            gestoMovimiento=true; poseGestoMovimiento=lineaTiempo.iniciarGestoMovimiento(); inicioGestoMovimiento=poseGestoMovimiento
            parent?.requestDisallowInterceptTouchEvent(true)
            val pose=poseGestoMovimiento
            if(pose!=null) {
                rectGestoMovimiento=rectMovimiento() ?: RectF(area)
                tiradorMovimiento=detectarTiradorMovimiento(e.x,e.y,pose,rectGestoMovimiento!!)
                anclarMovimiento(puntosMovimiento(e)); invalidate()
            }
            return true
        }
        if(!gestoMovimiento) return false
        when(e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> if(poseGestoMovimiento!=null) { tiradorMovimiento=-1; anclarMovimiento(puntosMovimiento(e)) }
            MotionEvent.ACTION_POINTER_UP -> if(poseGestoMovimiento!=null) { tiradorMovimiento=-1; anclarMovimiento(puntosMovimiento(e,e.actionIndex)) }
            MotionEvent.ACTION_MOVE -> if(poseGestoMovimiento!=null) {
                val p=puntosMovimiento(e)
                if(p.size>=2) {
                    if(p.size/2!=dedosMovimiento) { tiradorMovimiento=-1; anclarMovimiento(p) }
                    val pose=calcularPoseMovimiento(p)
                    poseGestoMovimiento=pose; if(objetoGesto==null) lineaTiempo.previsualizarMovimiento(pose); invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val pose=if(e.actionMasked==MotionEvent.ACTION_UP && poseGestoMovimiento!=inicioGestoMovimiento) poseGestoMovimiento else null
                gestoMovimiento=false; poseGestoMovimiento=null; inicioGestoMovimiento=null; dedosMovimiento=0
                rectGestoMovimiento=null; tiradorMovimiento=-1
                parent?.requestDisallowInterceptTouchEvent(false)
                val id=objetoGesto; objetoGesto=null
                if(id!=null) { if(pose!=null) lineaTiempo.guardarClaveObjeto(id,fotogramaGestoObjeto,pose) }
                else lineaTiempo.finalizarGestoMovimiento(pose)
                invalidate()
            }
        }
        return true
    }
    // Copiar los trazos de la fuente una sola vez si el fotograma heredado va a editarse.
    // No cambiar el fotograma de origen; la transformación de movimiento sigue aparte.
    override fun prepararDibujoMovimiento(): Boolean {
        if (!puedeDibujar()) return false
        val capa = capas.activa
        val movimiento = movimientosVisibles[capa.id] ?: return true
        if (capa.trazos.isNotEmpty()) return prepararCapaParaPintar(capa)
        return try {
            val datos = lineaTiempo.datosOrigenMovimiento() ?: return true
            val temporal = CapasDibujo(ancho,alto,colorFondo)
            temporal.cargar(datos)
            val fuente = temporal.activa
            if (fuente.trazos.isEmpty()) return true
            if (!asegurarRasterEditable(capa)) return false
            val b = movimiento.fuente?.takeUnless { it.isRecycled }
            if (b != null) {
                capa.bitmap.eraseColor(Color.TRANSPARENT)
                capa.canvas.drawBitmap(b,null,area,null)
                capa.trazos.addAll(fuente.trazos)
                if (!fuente.transformacion.matriz().isIdentity) {
                    val t = Trazo(Color.BLACK,1f,100,false,"aplicar_transformacion",fuente.transformacion.serializar().toString(),false)
                    t.agregar(0f,0f); capa.trazos.add(t)
                }
                capa.transformacion.restablecer()
            } else {
                // La fuente aún no está en RAM: recuperar sus instrucciones originales.
                capa.trazos.addAll(fuente.trazos)
                capa.transformacion.cargar(fuente.transformacion.serializar())
                reconstruir(capa)
                if (!prepararCapaParaPintar(capa)) {
                    capa.trazos.clear(); capa.transformacion.restablecer(); capa.soltarRaster(); return false
                }
            }
            capa.repetidos.clear(); notificarEdicion(); true
        } catch (_: OutOfMemoryError) {
            capa.trazos.clear(); capa.transformacion.restablecer(); capa.soltarRaster()
            aviso("Memoria insuficiente para editar el dibujo"); false
        } catch (_: Exception) {
            capa.trazos.clear(); capa.transformacion.restablecer(); capa.soltarRaster()
            aviso("No se pudo preparar el dibujo animado"); false
        }
    }

    override fun onTouchEvent(
        e: MotionEvent
    ): Boolean {

        val puedeEditar = lineaTiempo.contactoLienzo(e.actionMasked)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            contactoDuranteNavegacion = !puedeEditar
        }
        if (contactoDuranteNavegacion) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                contactoDuranteNavegacion = false
            }
            return true
        }
        if (!puedeEditar) {
            if(gestoMovimiento && (e.actionMasked==MotionEvent.ACTION_CANCEL || e.actionMasked==MotionEvent.ACTION_UP)) {
                gestoMovimiento=false; poseGestoMovimiento=null; inicioGestoMovimiento=null; rectGestoMovimiento=null; tiradorMovimiento=-1; lineaTiempo.finalizarGestoMovimiento(null); invalidate()
            }
            return true
        }

        ultimoContactoVista = android.os.SystemClock.uptimeMillis()
        if (e.actionMasked == MotionEvent.ACTION_DOWN && contornoIdentificado != null) {
            contornoIdentificado = null; capaContornoIdentificado = null; invalidate()
        }
        // El historial del objeto se resuelve antes del gesto de transformación.
        val objeto=objetoEnEdicion?.let { lineaTiempo.tramoObjeto(it) }
        if(objeto!=null && lineaTiempo.editarTramoObjeto(objeto)) {
            registrarToque(e)
            if(e.actionMasked==MotionEvent.ACTION_DOWN) gestoObjetoConsumido=false
            if(e.actionMasked==MotionEvent.ACTION_UP && toqueValido && maxDedos in 2..3) {
                val rehacer=maxDedos==3
                cancelarBorradoTramo(); gestoMovimiento=false; objetoGesto=null; poseGestoMovimiento=null; inicioGestoMovimiento=null; rectGestoMovimiento=null; tiradorMovimiento=-1; dedosMovimiento=0
                if(!lineaTiempo.historialObjeto(objeto.id,rehacer)) aviso(if(rehacer) "No hay edición para rehacer" else "No hay edición para deshacer")
                toqueValido=false; maxDedos=0; posiciones.clear(); gestoObjetoConsumido=false
                parent?.requestDisallowInterceptTouchEvent(false); invalidate(); return true
            }
            val terminal=e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL
            if(borrandoTramo) { tocarBorradorObjeto(e,objeto); if(terminal) terminarToqueObjeto(); return true }
            if(tocarMovimiento(e)) { if(terminal) terminarToqueObjeto(); return true }
            // En edición de objeto no se empieza un dibujo accidental fuera de su marco.
            if(e.actionMasked==MotionEvent.ACTION_DOWN) { objetoEnEdicion=objeto.id; lineaTiempo.actualizarIdentificacionObjeto(); gestoObjetoConsumido=true; parent?.requestDisallowInterceptTouchEvent(true) }
            if(terminal) terminarToqueObjeto()
            return true
        }
        if(objetoEnEdicion!=null) salirEdicionTramo()
        if (tocarMovimiento(e)) return true
        // Registrar todos los contactos, también durante una selección.
        registrarToque(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            lineaTiempo.cancelarSaltoPendiente()
            parent?.requestDisallowInterceptTouchEvent(true)
        }

        // Resolver un toque múltiple antes de que la selección lo consuma.
        if (e.actionMasked == MotionEvent.ACTION_UP &&
            toqueValido && maxDedos in 2..3) {
            val dedos = maxDedos
            actual = null
            lupaVisible = false
            cuboPreparado = false
            gestos = false
            dosDedos = false
            toqueValido = false
            maxDedos = 0
            posiciones.clear()
            // El historial aplica una transformación pendiente, si existe,
            // y limpia todos los estados de selección.
            if (dedos == 2) deshacer() else rehacer()
            parent?.requestDisallowInterceptTouchEvent(false)
            invalidate()
            return true
        }

        if (tocarRegion(e)) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                toqueValido = false; maxDedos = 0; posiciones.clear()
                huboSalida = false
            }
            return true
        }

        // PRIORIDAD A LA SELECCION

        if (
            e.actionMasked ==
            MotionEvent.ACTION_DOWN
        ) {

            toqueSeleccion =
                controlSeleccion != null

            if (toqueSeleccion) {

                parent
                    ?.requestDisallowInterceptTouchEvent(
                        true
                    )

                val dentroMarco =
                    controlSeleccion?.tocar(
                        e,
                        matriz
                    ) ?: false

                if (!dentroMarco) {
                    quitarSeleccion()
                    // Consumir el gesto completo: no crear un trazo al soltar.
                    toqueSeleccion = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }

                return true
            }
        }

        if (toqueSeleccion) {

            controlSeleccion?.tocar(
                e,
                matriz
            )

            if (
                e.actionMasked ==
                MotionEvent.ACTION_UP ||

                e.actionMasked ==
                MotionEvent.ACTION_CANCEL
            ) {

                toqueSeleccion = false

                parent
                    ?.requestDisallowInterceptTouchEvent(
                        false
                    )
            }

            invalidate()

            return true
        }

        // DIBUJO NORMAL

        when (e.actionMasked) {

            MotionEvent.ACTION_DOWN -> {

                gestos = false
                dosDedos = false

                actual = null
                lupaVisible = false
                cuboPreparado = false

                anteriorX = e.x
                anteriorY = e.y

                val dentroLienzo =
                    dentroDocumento(e.x, e.y)

                when (herramienta) {

                    "gota" -> {

                        if (dentroLienzo) {

                            actualizarLupa(
                                e.x,
                                e.y
                            )
                        }
                    }

                    "mover" -> {}

                    "cubo" -> {

                        cuboPreparado = dentroLienzo && mapearDibujo(e.x,e.y) && prepararDibujoMovimiento()
                    }

                    else -> {

                        if (dentroLienzo && mapearDibujo(e.x,e.y) && prepararDibujoMovimiento()) {

                            val borrar =
                                herramienta ==
                                        "borrador"

                            actual = Trazo(

                                colorPincel,

                                grosor,

                                opacidad,

                                borrar,

                                if (borrar)
                                    "pincel"
                                else
                                    herramienta,

                                tipoPincel,

                                relleno

                            ).apply {

                                agregar(
                                    punto[0],
                                    punto[1]
                                )
                            }
                        }
                    }
                }

                invalidate()
            }

            MotionEvent.ACTION_POINTER_DOWN -> {

                actual = null

                lupaVisible = false

                cuboPreparado = false

                gestos = true

                dosDedos = false

                if (e.pointerCount == 2) {

                    iniciarGesto(e)
                }

                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {

                if (gestos) {

                    if (
                        e.pointerCount == 2 &&
                        !toqueValido &&
                        maxDedos == 2
                    ) {

                        if (!dosDedos) {

                            iniciarGesto(e)

                        } else {

                            moverGesto(e)
                        }
                    }

                } else {

                    when (herramienta) {

                        "gota" -> {

                            actualizarLupa(
                                e.x,
                                e.y
                            )
                        }

                        "cubo" -> {}

                        "mover" -> {

                            panX +=
                                e.x - anteriorX

                            panY +=
                                e.y - anteriorY

                            anteriorX = e.x
                            anteriorY = e.y

                            actualizarMatriz()

                            invalidate()
                        }

                        else -> {

                            actual?.let { t ->

                                if (
                                    t.tipo == "pincel" ||
                                    t.borrar
                                ) {

                                    for (
                                    i in 0 until
                                            e.historySize
                                    ) {

                                        agregarPunto(
                                            t,
                                            e.getHistoricalX(i),
                                            e.getHistoricalY(i)
                                        )
                                    }
                                }

                                agregarPunto(
                                    t,
                                    e.x,
                                    e.y
                                )

                                invalidate()
                            }
                        }
                    }
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {

                dosDedos = false

                gestos = true

                actual = null

                lupaVisible = false

                cuboPreparado = false

                invalidate()
            }

            MotionEvent.ACTION_UP -> {

                if (!gestos) {

                    when (herramienta) {

                        "gota" -> {

                            if (lupaVisible) {

                                actualizarLupa(
                                    e.x,
                                    e.y
                                )

                                alTomarColor?.invoke(

                                    colorEn(
                                        lupaDocX.toInt(),
                                        lupaDocY.toInt()
                                    )
                                )
                            }
                        }

                        "cubo" -> {

                            val dentroLienzo = mapearDibujo(e.x,e.y)

                            if (cuboPreparado && dentroLienzo) {

                                rellenarZona(
                                    punto[0],
                                    punto[1]
                                )
                            }
                        }

                        else -> {

                            actual?.let { t ->

                                if (
                                    puedeDibujar(false)
                                ) {

                                    agregarPunto(
                                        t,
                                        e.x,
                                        e.y
                                    )

                                    val capa =
                                        capas.activa

                                    if (prepararCapaParaPintar(capa)) {
                                        guardarEstadoAnterior(capa)
                                        if (pintarEnCapa(capa, t)) {
                                            capa.trazos.add(t)
                                            capa.repetidos.clear()
                                            notificarEdicion()
                                        }
                                    }
                                }
                            }
                        }
                    }

                }

                actual = null

                lupaVisible = false

                cuboPreparado = false

                gestos = false

                dosDedos = false

                toqueValido = false

                posiciones.clear()
                maxDedos = 0
                parent?.requestDisallowInterceptTouchEvent(false)

                invalidate()

                performClick()
            }

            MotionEvent.ACTION_CANCEL -> {

                actual = null

                lupaVisible = false

                cuboPreparado = false

                gestos = false

                dosDedos = false

                toqueValido = false

                posiciones.clear()
                maxDedos = 0
                parent?.requestDisallowInterceptTouchEvent(false)

                invalidate()
            }
        }

        return true
    }

    override fun performClick(): Boolean {

        super.performClick()

        return true
    }

    // HISTORIAL RAPIDO 0.7.4: estados previos con memoria limitada.
    // Los trazos siguen siendo la fuente del guardado del proyecto.
    private class EstadoHistorial(
        val capa: CapaDibujo,
        val cantidad: Int,
        val ultimo: Trazo,
        val imagen: Bitmap,
        val bytes: Long
    )

    private val estadosHistorial = ArrayDeque<EstadoHistorial>()
    private var memoriaHistorial = 0L
    private val limiteHistorial = MemoriaBract.historial

    private fun liberarEstado(estado: EstadoHistorial) {
        memoriaHistorial -= estado.bytes
        estado.imagen.recycle()
    }

    private fun vaciarHistorialRapido() {
        while (estadosHistorial.isNotEmpty()) {
            liberarEstado(estadosHistorial.removeFirst())
        }
    }

    private fun guardarEstadoAnterior(capa: CapaDibujo) {
        // Quitar copias de ramas descartadas al dibujar después de deshacer.
        val cantidad = capa.trazos.size
        val iterador = estadosHistorial.iterator()
        while (iterador.hasNext()) {
            val estado = iterador.next()
            if (estado.capa === capa && estado.cantidad >= cantidad) {
                iterador.remove()
                liberarEstado(estado)
            }
        }
        val ultimo = capa.trazos.lastOrNull() ?: return
        val bytes = capa.bytesRaster
        if (bytes == 0L) return
        if (bytes > limiteHistorial) return
        val runtime = Runtime.getRuntime()
        while (estadosHistorial.isNotEmpty() &&
            (memoriaHistorial + bytes > limiteHistorial ||
                    estadosHistorial.size >= 8)) {
            liberarEstado(estadosHistorial.removeFirst())
        }
        val libre = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        if (libre < bytes + MemoriaBract.margen) return
        try {
            val imagen = capa.bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return
            val real = imagen.allocationByteCount.toLong()
            if (real > limiteHistorial - memoriaHistorial) {
                imagen.recycle()
                return
            }
            estadosHistorial.addLast(EstadoHistorial(capa, cantidad, ultimo, imagen, real))
            memoriaHistorial += real
        } catch (_: OutOfMemoryError) {
            vaciarHistorialRapido()
        }
    }

    private fun restaurarEstadoAnterior(capa: CapaDibujo): Boolean {
        val ultimo = capa.trazos.lastOrNull()
        if (ultimo == null) {
            capa.soltarRaster()
            return true
        }
        val cantidad = capa.trazos.size
        val iterador = estadosHistorial.descendingIterator()
        while (iterador.hasNext()) {
            val estado = iterador.next()
            if (estado.capa !== capa || estado.cantidad != cantidad ||
                estado.ultimo !== ultimo) continue
            iterador.remove()
            try {
                capa.bitmap.eraseColor(Color.TRANSPARENT)
                capa.canvas.drawBitmap(estado.imagen, null, area, null)
            } finally {
                liberarEstado(estado)
            }
            return true
        }
        return false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // MainActivity termina de construir su interfaz antes del montaje.
        post {
            if (isAttachedToWindow && !lineaTiempo.montar()) {
                aviso("No se pudo colocar la línea de tiempo en este diseño")
            }
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (!isAttachedToWindow) return
        if (visibility != View.VISIBLE) {
            lineaTiempo.cancelarSaltoPendiente()
            if (lineaTiempo.enReproduccion) lineaTiempo.detener()
            lineaTiempo.liberarVistasReproduccion()
            vaciarHistorialRapido()
            vaciarFotogramasRecientes()
        } else {
            lineaTiempo.reanudarVistas()
        }
    }

    override fun onDetachedFromWindow() {
        lineaTiempo.desconectar()
        selectorImagen?.unregister()
        selectorImagen = null
        importandoImagen = false
        vaciarHistorialRapido()
        vaciarFotogramasRecientes()
        super.onDetachedFromWindow()
    }

    // HISTORIAL POR CAPA

    fun deshacer() {
        if (lineaTiempo.enReproduccion) return
        objetoEnEdicion?.let { if(!lineaTiempo.historialObjeto(it,false)) aviso("No hay edición del objeto para deshacer"); return }

        quitarSeleccion()

        if (!puedeDibujar()) return

        val capa = capas.activa

        if (capa.trazos.isEmpty() || capa.trazos.last().tipo == "vacio_animado") return

        val retirado = capa.trazos.removeAt(capa.trazos.lastIndex)
        capa.repetidos.add(retirado)
        // Una identificación no modifica el raster: deshacerla tampoco debe modificarlo.
        if (retirado.tipo != tipoIdentidadObjeto && !restaurarEstadoAnterior(capa)) reconstruir(capa)

        notificarEdicion()

        invalidate()
    }

    fun rehacer() {
        if (lineaTiempo.enReproduccion) return
        objetoEnEdicion?.let { if(!lineaTiempo.historialObjeto(it,true)) aviso("No hay edición del objeto para rehacer"); return }

        quitarSeleccion()

        if (!puedeDibujar()) return

        val capa = capas.activa

        if (capa.repetidos.isEmpty()) return
        if (!asegurarRasterEditable(capa)) return

        val t = capa.repetidos.removeAt(
            capa.repetidos.lastIndex
        )

        if (t.tipo != tipoIdentidadObjeto) guardarEstadoAnterior(capa)
        capa.trazos.add(t)

        if (t.tipo != tipoIdentidadObjeto) pintarEnCapa(
            capa,
            t
        )

        notificarEdicion()

        invalidate()
    }

    fun limpiar() {
        if (lineaTiempo.enReproduccion) return

        quitarSeleccion()

        if (!puedeDibujar()) return

        val capa = capas.activa

        vaciarHistorialRapido()
        capa.trazos.clear()
        if (movimientosVisibles[capa.id] != null) {
            val vacio = Trazo(Color.BLACK,1f,100,false,"vacio_animado","tinta",false)
            vacio.agregar(0f,0f); capa.trazos.add(vacio)
        }
        capa.transformacion.restablecer()

        capa.repetidos.clear()

        capa.soltarRaster()

        actual = null

        lupaVisible = false

        notificarEdicion()

        invalidate()
    }

    private fun reconstruir(
        capa: CapaDibujo,
        raster: MotorRaster = rasterUI
    ) {

        if (capa.trazos.isEmpty() || capa.trazos.all { it.tipo == "vacio_animado" }) { capa.soltarRaster(); return }
        capa.bitmapSiExiste?.eraseColor(Color.TRANSPARENT)

        for (t in capa.trazos) {

            pintarEnCapa(capa, t, raster)
        }
    }

    // Restaurar el raster completo cuando existe; el historial de trazos se carga igual.
    // La clave incluye todo el documento y el orden de sus capas. Si falta o falla el caché,
    // reconstruir exactamente como antes. Nunca se usa una miniatura para editar.
    private fun reconstruirDocumento(doc: CapasDibujo, datos: JSONArray, texto: String,
                                     raster: MotorRaster = rasterUI, escribir: Boolean = false): Pair<Int, Int> {
        val lista = datos.optJSONObject(0)?.optJSONArray("capas")
        // Las capas sin instrucciones de dibujo siempre se reconstruyen transparentes.
        // No descomprimir su caché de disco ni reservar el búfer temporal de píxeles.
        val clave = if (lista != null && lista.length() == doc.capas.size &&
            doc.capas.any { it.trazos.isNotEmpty() }) cacheRaster.clave(texto) else null
        var recuperadas = 0
        var redibujadas = 0
        for ((i, capa) in doc.capas.withIndex()) {
            if (capa.trazos.isEmpty() || capa.trazos.all { it.tipo == "vacio_animado" }) {
                capa.soltarRaster()
                continue
            }
            if (cacheRaster.recuperar(clave, i, capa.bitmap)) recuperadas++
            else {
                reconstruir(capa, raster)
                redibujadas++
                if (escribir) cacheRaster.guardar(clave, i, capa.bitmap)
            }
        }
        return recuperadas to redibujadas
    }

    // GUARDADO Y RECUPERACION

    override fun datosFotograma(): JSONArray {
        quitarSeleccion()
        return capas.serializar()
    }

    override fun datosFotogramaVacio(): String = fotogramaVacio

    override fun operacionImagenPendiente(): Boolean = importandoImagen || copiaEnCurso

    override fun mostrarVistaFotograma(vista: Bitmap?) {
        vistaFotograma = vista
        invalidate()
    }

    override fun ladoVistaReproduccion(pixelesMax: Long): Int {
        val largo = maxOf(ancho, alto).coerceAtLeast(1)
        val corto = minOf(ancho, alto).coerceAtLeast(1)
        val relacion = corto.toDouble() / largo
        val limite = sqrt(pixelesMax.coerceAtLeast(1L).toDouble() / relacion).toInt()
        // No ampliar los originales ni usar más de 2048 px por lado.
        return minOf(largo, 2048, limite.coerceAtLeast(1))
    }

    override fun enReposoParaVistas(): Boolean {
        return android.os.SystemClock.uptimeMillis() - ultimoContactoVista >= 350L &&
                actual == null && seleccionRegion == null && !gestoRegion && !toqueSeleccion &&
                !gestos && !dosDedos && !toqueValido && !operacionImagenPendiente()
    }

    // Todos los rasterizados especulativos usan un documento privado, no el lienzo visible.
    // Un solo trabajo por editor; la publicación y la caché se modifican en el hilo UI.
    override fun bytesFuenteMovimiento(): Long = ancho.toLong()*alto.toLong()*4L
    override fun capturarFuenteMovimiento(posicion: Int): Bitmap? {
        val capa=capas.capas.getOrNull(posicion) ?: return null
        if(capa.trazos.isEmpty()) return null
        return try { miniCapaRaster(capa,maxOf(ancho,alto),fuente=true) }
        catch (_: OutOfMemoryError) { null } catch (_: Exception) { null }
    }
    override fun solicitarFuenteMovimiento(datos: String, posicion: Int, entregar: (Bitmap?) -> Unit): Boolean {
        if (preparandoRaster()) return false
        val reciente=fotogramasRecientes[datos]?.documento?.capas?.getOrNull(posicion)
        if(reciente!=null) {
            val b=try { if(reciente.trazos.isEmpty()) null else miniCapaRaster(reciente,maxOf(ancho,alto),fuente=true) }
            catch (_: OutOfMemoryError) { null } catch (_: Exception) { null }
            entregar(b); return true
        }
        return iniciarRaster(datos,maxOf(ancho,alto),posicion,false,fuenteMovimiento=true,entregar=entregar)
    }
    override fun solicitarCapaPlay(datos: String, posicion: Int, lado: Int, entregar: (Bitmap?) -> Unit): Boolean {
        if (preparandoRaster()) return false
        val reciente = fotogramasRecientes[datos]?.documento?.capas?.getOrNull(posicion)
        if (reciente != null) {
            val b = try { miniCapaRaster(reciente,lado,fuente=true,rasterPuro=true) }
            catch (_: OutOfMemoryError) { null } catch (_: Exception) { null }
            entregar(b); return true
        }
        return iniciarRaster(datos,lado,posicion,false,fuenteMovimiento=true,rasterPuro=true,entregar=entregar)
    }
    private fun miniCapaRaster(capa: CapaDibujo, lado: Int, movimiento: MovimientoCapaBract? = null, fuente: Boolean = false,
                               rasterPuro: Boolean = false): Bitmap {
        val escala = minOf(1f, lado.toFloat() / maxOf(ancho, alto))
        val w = maxOf(1, (ancho * escala).roundToInt())
        val h = maxOf(1, (alto * escala).roundToInt())
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.scale(w.toFloat() / ancho, h.toFloat() / alto)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if(movimiento!=null && !fuente) {
            if(capa.visible) dibujarCapaAnimada(c,capa,movimiento,p,capa.opacidad)
        } else {
            if (!rasterPuro) c.concat(capa.transformacion.matriz())
            c.clipRect(area)
            p.alpha = if(fuente) 255 else if (capa.visible) (capa.opacidad * 255f / 100f).roundToInt().coerceIn(0, 255) else 0
            capa.bitmapSiExiste?.let { c.drawBitmap(it, null, area, p) }
        }
        return b
    }

    private fun capturarCebolla(doc: CapasDibujo, lado: Int, ids: Set<String>,
                                movimientos: Map<String, MovimientoCapaBract> = if (doc === capas) movimientosVisibles else emptyMap(),
                                ordenCapas: List<String> = emptyList()): Bitmap {
        val escala = minOf(1f, lado.toFloat() / maxOf(ancho, alto))
        val w = maxOf(1, (ancho * escala).roundToInt())
        val h = maxOf(1, (alto * escala).roundToInt())
        val b = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(b)
            c.scale(w.toFloat()/ancho,h.toFloat()/alto); c.clipRect(area)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for (capa in capasEnOrden(doc, ordenCapas)) {
                if (capa.id !in ids || !capa.visible || capa.opacidad == 0) continue
                val movimiento=movimientos[capa.id]
                if(movimiento!=null) { dibujarCapaAnimada(c,capa,movimiento,p,capa.opacidad); continue }
                val bitmap = capa.bitmapSiExiste ?: continue
                val s = c.save()
                c.concat(capa.transformacion.matriz()); c.clipRect(area)
                p.alpha = (capa.opacidad * 255f / 100f).roundToInt().coerceIn(0,255)
                c.drawBitmap(bitmap,null,area,p); c.restoreToCount(s)
            }
            return b
        } catch (e: Throwable) { b.recycle(); throw e }
    }

    override fun vistaCebollaActual(lado: Int, ids: Set<String>): Bitmap? {
        if (ids.isEmpty() || actual != null || operacionImagenPendiente()) return null
        return try { capturarCebolla(capas, lado, ids) }
        catch (_: OutOfMemoryError) { null } catch (_: Exception) { null }
    }

    override fun vistaCebollaRAM(datos: String, lado: Int, ids: Set<String>, movimientos: Map<String, MovimientoCapaBract>,
                                  ordenCapas: List<String>): Bitmap? {
        if (ids.isEmpty()) return null
        val reciente = fotogramasRecientes[datos]?.documento ?: return null
        return try { capturarCebolla(reciente, lado, ids, movimientos, ordenCapas) }
        catch (_: OutOfMemoryError) { null } catch (_: Exception) { null }
    }

    override fun solicitarVistaCebolla(datos: String, lado: Int, ids: Set<String>, movimientos: Map<String, MovimientoCapaBract>,
                                       ordenCapas: List<String>, entregar: (Bitmap?) -> Unit): Boolean {
        if (ids.isEmpty()) return false
        vistaCebollaRAM(datos, lado, ids, movimientos, ordenCapas)?.let { entregar(it); return true }
        if (preparandoRaster()) return false
        return iniciarRaster(datos, lado, null, false, ids, movimientos = movimientos, ordenCapas = ordenCapas, entregar = entregar)
    }

    override fun solicitarVistaGuardada(datos: String, lado: Int, idCapa: String?, conservar: Boolean,
                                        movimientos: Map<String, MovimientoCapaBract>, ordenCapas: List<String>,
                                        entregar: (Bitmap?) -> Unit): Boolean {
        if (preparandoRaster()) return false
        val reciente = fotogramasRecientes[datos]?.documento
        if (reciente != null) {
            val b = try {
                if (idCapa != null) reciente.capas.firstOrNull { it.id == idCapa }?.let { miniCapaRaster(it, lado, movimientos[it.id]) }
                else capturarDocumento(reciente, lado, false, movimientos = movimientos, ordenCapas = ordenCapas)
            } catch (_: OutOfMemoryError) { null } catch (_: Exception) { null }
            entregar(b)
            return true
        }
        return iniciarRaster(datos, lado, null, conservar, movimientos = movimientos, idCapa = idCapa,
            ordenCapas = ordenCapas, entregar = entregar)
    }

    private fun liberarRasterPrivado(doc: CapasDibujo?) {
        doc?.capas?.forEach { capa ->
            capa.reciclarRasterPrivado()
        }
    }

    private fun capasConContenido(datos: JSONArray): Int {
        val cs = datos.optJSONObject(0)?.optJSONArray("capas")
            ?: return if (datos.length() == 0) 0 else 1
        return (0 until cs.length()).count { (cs.optJSONObject(it)?.optJSONArray("trazos")?.length() ?: 0) > 0 }
    }

    private fun iniciarRaster(datos: String, lado: Int, posicion: Int?, conservar: Boolean,
                              idsCebolla: Set<String>? = null, movimientos: Map<String, MovimientoCapaBract> = emptyMap(),
                              fuenteMovimiento: Boolean = false, rasterPuro: Boolean = false,
                              idCapa: String? = null, ordenCapas: List<String> = emptyList(), entregar: (Bitmap?) -> Unit): Boolean {
        val individual = posicion != null || idCapa != null
        if (preparandoRaster() || !isAttachedToWindow || windowVisibility != View.VISIBLE) return false
        val porCapa = ancho.toLong() * alto.toLong() * 4L
        if (MemoriaBract.disponible() < porCapa * 3L + MemoriaBract.margen) return false
        if (lado == 0 && !cabePreparacion(porCapa)) return false
        // Captura de presupuesto en UI: el hilo privado no consulta el mapa mutable.
        val espacioEditable = limiteFotogramas - memoriaFotogramas
        val generacion = generacionRaster
        val fondoTrabajo = Paint(pinturaFondo)
        rasterEnCurso = true
        try {
            Thread({
                var documento: CapasDibujo? = null
                var vista: Bitmap? = null
                val inicio = android.os.SystemClock.uptimeMillis()
                try {
                    // Un documento editable cercano tiene prioridad sobre las miniaturas lejanas.
                    android.os.Process.setThreadPriority(if (conservar && posicion == null)
                        android.os.Process.THREAD_PRIORITY_DEFAULT + 2
                    else android.os.Process.THREAD_PRIORITY_BACKGROUND)
                    val json = JSONArray(datos)
                    val raiz = json.optJSONObject(0)
                    val lista = raiz?.optJSONArray("capas")
                    val indicesCebolla = ArrayList<Int>()
                    if (idsCebolla != null && lista != null && raiz != null) {
                        val elegidas = JSONArray()
                        for (i in 0 until lista.length()) {
                            val capa = lista.getJSONObject(i)
                            if (capa.optString("id") in idsCebolla && capa.optBoolean("visible",true) && capa.optInt("opacidad",100) > 0) {
                                indicesCebolla.add(i); elegidas.put(capa)
                            }
                        }
                        if (elegidas.length() > 0) {
                            raiz.put("capas", elegidas); raiz.put("activa", elegidas.getJSONObject(0).getString("id"))
                        }
                    } else if (individual && lista != null && raiz != null) {
                        val capa = if (posicion != null) lista.optJSONObject(posicion)
                        else (0 until lista.length()).firstNotNullOfOrNull { i ->
                            lista.optJSONObject(i)?.takeIf { it.optString("id") == idCapa }
                        }
                        if (capa == null) {
                            raiz.put("capas", JSONArray())
                        } else {
                            raiz.put("capas", JSONArray().put(capa)); raiz.put("activa", capa.getString("id"))
                        }
                    }
                    val cantidad = capasConContenido(json)
                    val estimado = porCapa * cantidad
                    if (idsCebolla != null && indicesCebolla.isEmpty()) {
                        vista = Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888)
                    } else if (!(individual && raiz?.optJSONArray("capas")?.length() == 0) &&
                        MemoriaBract.disponible() >= estimado + porCapa * 2L + MemoriaBract.margen &&
                        (lado > 0 || estimado <= espacioEditable)) {
                        val doc = CapasDibujo(ancho, alto, colorFondo)
                        documento = doc
                        doc.cargar(json)
                        if (idsCebolla != null) {
                            // La copia en disco usa el índice original, no el de las capas filtradas.
                            val claveOriginal = cacheRaster.clave(datos)
                            for ((i, capa) in doc.capas.withIndex()) {
                                if (capa.trazos.isEmpty()) continue
                                if (!cacheRaster.recuperar(claveOriginal, indicesCebolla[i], capa.bitmap)) reconstruir(capa, rasterAuxiliar)
                            }
                            vista = capturarCebolla(doc, lado, idsCebolla, movimientos, ordenCapas)
                        } else {
                            reconstruirDocumento(doc, json, if (individual) json.toString() else datos, rasterAuxiliar,
                                escribir = !individual && lado > 0)
                            if (lado > 0) vista = if (individual) {
                                if(fuenteMovimiento && doc.activa.trazos.isEmpty()) null
                                else miniCapaRaster(doc.activa, lado, movimientos[doc.activa.id], fuenteMovimiento, rasterPuro)
                            } else capturarDocumento(doc, lado, false, fondoTrabajo,
                                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG), movimientos, ordenCapas)
                        }
                    }
                } catch (_: OutOfMemoryError) {
                    liberarRasterPrivado(documento); documento = null; vista?.recycle(); vista = null
                } catch (e: Exception) {
                    android.util.Log.w("BractRendimiento", "Raster auxiliar", e)
                    liberarRasterPrivado(documento); documento = null; vista?.recycle(); vista = null
                }
                if (!conservar || individual) {
                    liberarRasterPrivado(documento); documento = null
                }
                val resultadoDoc = documento
                val resultadoVista = vista
                android.util.Log.d("BractRendimiento", "Raster auxiliar: ${android.os.SystemClock.uptimeMillis() - inicio} ms")
                entregaRaster.post {
                    rasterEnCurso = false
                    if (generacion == generacionRaster && isAttachedToWindow && windowVisibility == View.VISIBLE) {
                        if (conservar && !individual && resultadoDoc != null && !fotogramasRecientes.containsKey(datos)) {
                            conservarFotograma(datos, resultadoDoc, especulativo = true)
                        }
                        if (resultadoDoc != null && fotogramasRecientes[datos]?.documento !== resultadoDoc) {
                            liberarRasterPrivado(resultadoDoc)
                        }
                        try { entregar(resultadoVista) }
                        catch (_: OutOfMemoryError) { }
                        catch (e: Exception) { android.util.Log.w("BractRendimiento", "Entrega de miniatura", e) }
                    } else {
                        // Ninguno de estos bitmaps se publicó en Android RenderThread.
                        liberarRasterPrivado(resultadoDoc)
                        resultadoVista?.recycle()
                    }
                }
            }, "Bract-Raster").start()
            return true
        } catch (_: OutOfMemoryError) { rasterEnCurso = false; return false }
        catch (_: Exception) { rasterEnCurso = false; return false }
    }

    override fun datosFotogramaEnReposo(): JSONArray? {
        // No confirmar ni cancelar una selección o un gesto al guardar en reposo.
        if (actual != null || seleccionRegion != null || gestoRegion || toqueSeleccion ||
            gestos || dosDedos || toqueValido || operacionImagenPendiente()) return null
        return capas.serializar()
    }

    override fun dimensionesVideo(): Pair<Int,Int> = ancho to alto

    // Exportador privado: nunca carga los fotogramas en el editor ni utiliza las miniaturas.
    override fun crearRenderVideo(ordenCapas: List<String>): RenderVideoBract = object : RenderVideoBract {
        private var documento: CapasDibujo? = null
        private var anterior: String? = null
        private val motor = MotorRaster()
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        override fun render(datos: String, salida: Bitmap, movimientos: Map<String, MovimientoCapaBract>,
                            objetos: List<ObjetoVideoBract>, n: Int, tiempo: Float) {
            if (anterior != datos || documento == null) {
                liberarRasterPrivado(documento); documento = null; anterior = null
                val json = JSONArray(datos)
                val estimado = ancho.toLong()*alto*4L*(capasConContenido(json)+2L)
                check(MemoriaBract.disponible() >= estimado + MemoriaBract.margen) { "Memoria insuficiente para renderizar este fotograma" }
                val doc = CapasDibujo(ancho,alto,colorFondo)
                documento = doc
                doc.cargar(json)
                // No leer ni escribir cachés del editor durante el exportado.
                for (capa in doc.capas) reconstruir(capa,motor)
                anterior = datos
            }
            salida.eraseColor(Color.WHITE)
            val c = Canvas(salida)
            c.scale(salida.width.toFloat()/ancho,salida.height.toFloat()/alto)
            c.clipRect(area)
            if (Color.alpha(colorFondo)>0) c.drawColor(colorFondo)
            dibujarCapas(c, false, false, requireNotNull(documento), p, false, movimientos, ordenCapas) { id ->
                for (v in objetos) {
                    val o = v.tramo
                    if (o.capa != id || n <= o.inicio || n > o.fin || v.opacidad <= 0) continue
                    check(!o.imagen.isRecycled) { "Recurso del objeto no disponible" }
                    val pose = o.pose(tiempo) ?: continue
                    p.alpha = (v.opacidad * pose.opacidad * 255 / 10000).coerceIn(0, 255)
                    dibujarImagenObjeto(c, o, pose, n, p, false)
                    p.alpha = 255
                }
            }
            p.alpha=255
        }
        override fun close() { liberarRasterPrivado(documento); documento=null; anterior=null }
    }

    override fun capturarVistaFotograma(lado: Int, fotogramaConObjetos: Int?): Bitmap =
        capturarDocumento(capas, lado, true, despuesCapa = fotogramaConObjetos?.let { n ->
            { canvas, id -> dibujarTramosObjeto(canvas, n, n.toFloat(), id) }
        })

    private fun capturarDocumento(documento: CapasDibujo, lado: Int, incluirActual: Boolean,
                                  fondo: Paint = pinturaFondo, filtro: Paint = this.filtro,
                                  movimientos: Map<String, MovimientoCapaBract> = if (documento === capas) movimientosVisibles else emptyMap(),
                                  ordenCapas: List<String> = emptyList(), despuesCapa: ((Canvas, String) -> Unit)? = null): Bitmap {
        val escala = minOf(1f, lado.toFloat() / maxOf(ancho, alto))
        val w = maxOf(1, (ancho * escala).roundToInt())
        val h = maxOf(1, (alto * escala).roundToInt())
        val imagen = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(imagen)
            c.scale(w.toFloat() / ancho, h.toFloat() / alto)
            c.clipRect(area)
            c.drawRect(area, fondo)
            dibujarCapas(c, incluirActual = incluirActual, incluirTrazo = false, documento = documento, filtro = filtro,
                movimientos = movimientos, ordenCapas = ordenCapas,
                despuesCapa = despuesCapa?.let { publicar -> { id -> publicar(c, id) } })
            return imagen
        } catch (e: Throwable) {
            imagen.recycle()
            throw e
        }
    }

    override fun prepararDuplicado() {
        descartarSeleccion()
        lupaVisible = false
        actual = null
        vaciarHistorialRapido()
        for (capa in capas.capas) capa.repetidos.clear()
        invalidate()
    }

    override fun prepararFotogramaVecino(datos: String, cercanos: List<String>, cantidadCapas: Int): Boolean {
        // No esperar 350 ms tras cada toque: solo exigir que el gesto ya haya terminado.
        // La línea de tiempo también verifica que no exista un dedo sobre el lienzo.
        if (actual != null || seleccionRegion != null || gestoRegion || toqueSeleccion ||
            gestos || dosDedos || toqueValido || operacionImagenPendiente() ||
            preparandoRaster() || fotogramasRecientes.containsKey(datos) ||
            !isAttachedToWindow || windowVisibility != View.VISIBLE) return false
        val porCapa = ancho.toLong() * alto.toLong() * 4L
        // Las capas declaradas no equivalen a bitmaps ocupados. El trabajador
        // comprueba el número real de capas con trazos antes de reconstruir.
        val estimado = porCapa
        if (MemoriaBract.disponible() < estimado + porCapa * 2L + MemoriaBract.margen) return false
        if (!reservarVecino(estimado, cercanos)) return false
        return iniciarRaster(datos, 0, null, true) { }
    }

    override fun cambiarFotogramaRapido(origen: String, destino: String) {
        // El origen fue guardado antes de entrar aquí. No mezclar los historiales.
        descartarSeleccion()
        lupaVisible = false
        actual = null
        vaciarHistorialRapido()
        val anterior = capas
        detalleCarga = ""
        if (origen == destino) {
            // Dos fotogramas duplicados idénticos no necesitan redibujarse.
            modoCarga = "Idéntico"
            for (capa in capas.capas) capa.repetidos.clear()
            invalidate()
            return
        }
        val inicioRaster = android.os.SystemClock.uptimeMillis()
        val reciente = retirarFotogramaReciente(destino)
        if (reciente != null) {
            modoCarga = "RAM"
            capas = reciente.documento
            conservarFotograma(origen, anterior)
            detalleCarga = "${resumenRAM()} · ${resumenCapas()}"
            invalidate()
            android.util.Log.d("BractRendimiento", "Cambio desde caché: ${android.os.SystemClock.uptimeMillis() - inicioRaster} ms")
            return
        }

        val datos = JSONArray(destino)
        val porCapa = ancho.toLong() * alto.toLong() * 4L
        val reserva = porCapa * (capasConContenido(datos).toLong() + 2L) + MemoriaBract.margen
        if (memoriaDisponibleFotogramas() < reserva) {
            vaciarFotogramasRecientes()
            lineaTiempo.liberarVistasReproduccion()
        }
        if (memoriaDisponibleFotogramas() < reserva) {
            // No destruir el documento activo al intentar cargar otro bajo presión.
            throw OutOfMemoryError("Memoria insuficiente para cambiar de fotograma")
        }

        // Preparar el documento nuevo antes de sustituir el actual.
        // Si falla, el dibujo anterior permanece intacto.
        val nuevo = CapasDibujo(ancho, alto, colorFondo)
        nuevo.cargar(datos)
        val finDatos = android.os.SystemClock.uptimeMillis()
        val (recuperadas, redibujadas) = reconstruirDocumento(nuevo, datos, destino)
        val finRaster = android.os.SystemClock.uptimeMillis()
        modoCarga = when {
            recuperadas == 0 && redibujadas == 0 -> "Vacío"
            redibujadas == 0 -> "Disco"
            recuperadas == 0 -> "Trazos"
            else -> "Mixto"
        }
        capas = nuevo
        conservarFotograma(origen, anterior)
        detalleCarga = "Datos ${finDatos - inicioRaster} · Ráster ${finRaster - finDatos} ms · ${resumenRAM()}\n${resumenCapas()} · Disco $recuperadas · Trazos $redibujadas"
        invalidate()
        android.util.Log.d("BractRendimiento", "Cambio sin caché: ${android.os.SystemClock.uptimeMillis() - inicioRaster} ms")
    }

    override fun cargarFotograma(datos: JSONArray) {
        vaciarFotogramasRecientes()
        descartarSeleccion()
        lupaVisible = false
        actual = null
        vaciarHistorialRapido()
        capas.cargar(datos)
        reconstruirDocumento(capas, datos, datos.toString())
        invalidate()
    }

    fun serializar(): JSONArray = lineaTiempo.serializar()

    fun cargar(datos: JSONArray): Unit {
        lineaTiempo.cargar(datos)
    }
}

// MOTOR DE RELLENO POR CAPA

private object RellenoCubo {

    fun aplicar(
        bitmap: Bitmap,
        x: Int,
        y: Int,
        nuevoColor: Int
    ): Boolean {

        val w = bitmap.width
        val h = bitmap.height

        if (
            x !in 0 until w ||
            y !in 0 until h
        ) return false

        val pixeles = IntArray(w * h)

        bitmap.getPixels(
            pixeles,
            0, w,
            0, 0,
            w, h
        )

        val inicio = y * w + x

        val objetivo =
            pixeles[inicio]

        if (objetivo == nuevoColor) {

            return false
        }

        val visitados =
            BitSet(pixeles.size)

        val pendientes =
            ArrayDeque<Int>()

        val tolerancia = 12

        val oa = Color.alpha(objetivo)

        val rojo =
            Color.red(objetivo) * oa / 255

        val verde =
            Color.green(objetivo) * oa / 255

        val azul =
            Color.blue(objetivo) * oa / 255

        fun coincide(i: Int): Boolean {

            if (visitados.get(i)) {

                return false
            }

            val c = pixeles[i]

            if (c == objetivo) {

                return true
            }

            val a = Color.alpha(c)

            return abs(a - oa) <= tolerancia &&

                    abs(
                        Color.red(c) * a / 255 -
                                rojo
                    ) <= tolerancia &&

                    abs(
                        Color.green(c) * a / 255 -
                                verde
                    ) <= tolerancia &&

                    abs(
                        Color.blue(c) * a / 255 -
                                azul
                    ) <= tolerancia
        }

        pendientes.addLast(inicio)

        while (!pendientes.isEmpty()) {

            val i = pendientes.removeLast()

            if (!coincide(i)) continue

            val fila = i / w

            val base = fila * w

            var izquierda = i % w

            var derecha = izquierda

            while (
                izquierda > 0 &&
                coincide(
                    base + izquierda - 1
                )
            ) {

                izquierda--
            }

            while (
                derecha < w - 1 &&
                coincide(
                    base + derecha + 1
                )
            ) {

                derecha++
            }

            for (col in izquierda..derecha) {

                val pos = base + col

                visitados.set(pos)

                pixeles[pos] = nuevoColor
            }

            for (dy in -1..1 step 2) {

                val otraFila = fila + dy

                if (
                    otraFila !in 0 until h
                ) continue

                val otraBase =
                    otraFila * w

                var col = izquierda

                while (col <= derecha) {

                    if (
                        coincide(otraBase + col)
                    ) {

                        pendientes.addLast(
                            otraBase + col
                        )

                        while (
                            col <= derecha &&
                            coincide(otraBase + col)
                        ) {

                            col++
                        }

                    } else {

                        col++
                    }
                }
            }
        }

        bitmap.setPixels(
            pixeles,
            0, w,
            0, 0,
            w, h
        )

        return true
    }
}




