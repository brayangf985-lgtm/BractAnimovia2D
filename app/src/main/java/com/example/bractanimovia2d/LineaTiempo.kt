









package com.example.bractanimovia2d

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Copias de vista previa; nunca se amplían las imágenes. */
private fun reducirVista(b: Bitmap, lado: Int): Bitmap {
    val largo = maxOf(b.width, b.height)
    if (largo <= lado) return b
    val escala = lado.toFloat() / largo
    return Bitmap.createScaledBitmap(b,
        (b.width * escala).roundToInt().coerceAtLeast(1),
        (b.height * escala).roundToInt().coerceAtLeast(1), true)
}

/** El decodificador trabaja exclusivamente con datos comprimidos, sin tocar vistas. */
@androidx.annotation.WorkerThread
private fun leerMiniaturaGuardada(texto: String, lado: Int, maxTexto: Int): Bitmap? {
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
private fun codificarMiniatura(b: Bitmap, limite: Int): String? {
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


/** Desplazamiento nativo: Android distingue el toque del arrastre y gestiona la inercia. */
private class TiraDeslizable(contexto: android.content.Context) : HorizontalScrollView(contexto) {
    var alTocar: ((Boolean) -> Unit)? = null
    var alDesplazar: (() -> Unit)? = null
    private var gestoActivo = false
    // Solo la tira de fotogramas admite el gesto vertical del panel de capas.
    var alGestoVertical: ((Boolean) -> Unit)? = null
    private val umbralGesto = android.view.ViewConfiguration.get(contexto).scaledTouchSlop
    private var inicioX = 0f
    private var inicioY = 0f
    private var ejeGesto = 0 // 0: pendiente, 1: horizontal, 2: vertical

    override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
        if (evento.actionMasked == MotionEvent.ACTION_DOWN) {
            gestoActivo = true
            inicioX = evento.rawX; inicioY = evento.rawY; ejeGesto = 0
            // Impedir que un contenedor exterior robe el gesto. No desactivar
            // la interceptación de este HorizontalScrollView sobre sus hijos.
            parent?.requestDisallowInterceptTouchEvent(true)
            alTocar?.invoke(true)
        }
        if (gestoActivo && alGestoVertical != null) {
            val dx = evento.rawX - inicioX
            val dy = evento.rawY - inicioY
            if (evento.actionMasked == MotionEvent.ACTION_POINTER_DOWN && ejeGesto == 0) ejeGesto = 1
            if (evento.actionMasked == MotionEvent.ACTION_MOVE && ejeGesto == 0) {
                val ax = kotlin.math.abs(dx); val ay = kotlin.math.abs(dy)
                if (ay > umbralGesto && ay > ax * 1.25f) {
                    ejeGesto = 2
                    // Cancelar el toque del hijo, incluido su menú de tres puntos.
                    val cancelacion = MotionEvent.obtain(evento)
                    try {
                        cancelacion.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancelacion)
                    } finally { cancelacion.recycle() }
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else if (ax > umbralGesto && ax >= ay) ejeGesto = 1
            }
            if (ejeGesto == 2) {
                when (evento.actionMasked) {
                    MotionEvent.ACTION_UP -> {
                        terminarGesto()
                        if (kotlin.math.abs(dy) >= umbralGesto * 2f) alGestoVertical?.invoke(dy < 0f)
                        ejeGesto = 0
                    }
                    MotionEvent.ACTION_CANCEL -> { terminarGesto(); ejeGesto = 0 }
                }
                return true
            }
        }
        return try {
            super.dispatchTouchEvent(evento)
        } finally {
            if (evento.actionMasked == MotionEvent.ACTION_UP ||
                evento.actionMasked == MotionEvent.ACTION_CANCEL) {
                terminarGesto()
            }
        }
    }

    private fun terminarGesto() {
        if (!gestoActivo) return
        gestoActivo = false
        parent?.requestDisallowInterceptTouchEvent(false)
        alTocar?.invoke(false)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (l != oldl) alDesplazar?.invoke()
    }

    override fun onDetachedFromWindow() {
        terminarGesto()
        super.onDetachedFromWindow()
    }
}

/** Presupuestos de caché, no una reserva de RAM ni un aumento del heap de Android. */
internal object MemoriaBract {
    const val MIB = 1024L * 1024L
    private val heap = Runtime.getRuntime().maxMemory()
    // Más RAM para documentos editables, sin solicitar un heap ilimitado.
    // El presupuesto cuenta los bytes de los bitmaps aunque estén en memoria nativa.
    val fotogramas = minOf(128L * MIB, heap * 2L / 5L)
    const val maxFotogramas = 16
    val historial = minOf(24L * MIB, heap / 12L)
    val reproduccion = minOf(48L * MIB, heap / 8L)
    val margen = (heap / 8L).coerceIn(24L * MIB, 64L * MIB)

    // Aproximación del heap administrado; los bitmaps también tienen sus propios límites.
    fun disponible(): Long {
        val r = Runtime.getRuntime()
        return (r.maxMemory() - (r.totalMemory() - r.freeMemory())).coerceAtLeast(0L)
    }
}

/** Miniaturas de la capa activa del documento, de fondo a frente. */
internal data class VistaCapaBract(
    val id: String, val nombre: String, val imagen: Bitmap?, val activa: Boolean,
    val visible: Boolean, val bloqueada: Boolean, val opacidad: Int = 100
)

/** Guía visual de un fotograma vecino, ajena a los datos editables. */
internal data class VistaCebollaBract(val imagen: Bitmap, val alpha: Int, val color: Int?)

internal interface RenderVideoBract : java.io.Closeable {
    fun render(datos: String, salida: Bitmap, movimientos: Map<String, MovimientoCapaBract>,
               objetos: List<ObjetoVideoBract>, n: Int, tiempo: Float)
}
internal data class ObjetoVideoBract(val tramo: TramoObjetoBract, val opacidad: Int)

/** Contrato explícito entre el editor y la línea de tiempo. */
@androidx.annotation.MainThread
internal interface EditorFotogramas {
    var grosor: Float
    fun dimensionesVideo(): Pair<Int,Int>
    fun crearRenderVideo(ordenCapas: List<String>): RenderVideoBract
    fun mostrarMovimientos(movimientos: Map<String, MovimientoCapaBract>)
    fun matrizCapaPlay(datos: JSONObject?): android.graphics.Matrix
    fun solicitarCapaPlay(datos: String, posicion: Int, lado: Int, entregar: (Bitmap?) -> Unit): Boolean
    fun mostrarEscenaPlay(capas: List<CapaPlayBract>?, poses: Map<String, PoseClaveBract> = emptyMap())
    fun prepararDibujoMovimiento(): Boolean
    fun alternarIdentificacionObjeto()
    fun listarObjetosIdentificados()
    fun accionObjetoDisponible(): String? = null
    fun accionObjetoSeleccionado() {}
    fun idObjetoEnEdicion(): String? = null
    fun seleccionarObjetoDesdeBarra(id: String) {}
    fun identificandoObjeto(): Boolean
    fun cancelarIdentificacionObjeto()
    fun capturarFuenteMovimiento(posicion: Int): Bitmap?
    fun solicitarFuenteMovimiento(datos: String, posicion: Int, entregar: (Bitmap?) -> Unit): Boolean
    fun bytesFuenteMovimiento(): Long
    fun mostrarCebolla(vistas: List<VistaCebollaBract>)
    fun vistaCebollaRAM(datos: String, lado: Int, ids: Set<String>, movimientos: Map<String, MovimientoCapaBract>, ordenCapas: List<String>): Bitmap?
    fun vistaCebollaActual(lado: Int, ids: Set<String>): Bitmap?
    fun solicitarVistaCebolla(datos: String, lado: Int, ids: Set<String>, movimientos: Map<String, MovimientoCapaBract>,
                              ordenCapas: List<String>, entregar: (Bitmap?) -> Unit): Boolean
    var modificado: Boolean
    fun datosFotograma(): JSONArray
    fun datosFotogramaVacio(): String
    fun operacionImagenPendiente(): Boolean
    fun cargarFotograma(datos: JSONArray)
    fun cambiarFotogramaRapido(origen: String, destino: String)
    fun diagnosticoCarga(): String
    fun prepararFotogramaVecino(datos: String, cercanos: List<String>, cantidadCapas: Int): Boolean
    fun preparandoRaster(): Boolean
    fun capturarVistaFotograma(lado: Int, fotogramaConObjetos: Int? = null): Bitmap
    fun ladoVistaReproduccion(pixelesMax: Long): Int
    fun datosFotogramaEnReposo(): JSONArray?
    fun mostrarVistaFotograma(vista: Bitmap?)
    fun prepararDuplicado()
    fun enReposoParaVistas(): Boolean
    fun solicitarVistaGuardada(datos: String, lado: Int, idCapa: String?, conservar: Boolean,
                               movimientos: Map<String, MovimientoCapaBract>,
                               ordenCapas: List<String> = emptyList(), entregar: (Bitmap?) -> Unit): Boolean
    fun miniaturaPistaCache(datos: String, posicion: Int): Bitmap?
    fun elegirPistaSilenciosa(posicion: Int): Boolean
    fun previsualizarOpacidadCapa(posicion: Int, opacidad: Int?)
    fun aplicarMetaCapa(posicion: Int, nombre: String, visible: Boolean, bloqueada: Boolean, opacidad: Int): Boolean
    fun vistasCapas(): List<VistaCapaBract>
    fun miniaturaCapaActual(posicion: Int): Bitmap?
    fun aplicarOrdenCapas(estado: EstadoOrdenCapas): Boolean
    fun elegirCapa(posicion: Int)
    fun nuevaCapaDesdeTira()
    fun moverCapaDesdeTira(direccion: Int)
    fun reordenarCapaDesdeTira(origen: Int, destino: Int)
    fun abrirCapas()
}

@androidx.annotation.MainThread
internal class LineaTiempo(private val lienzo: View, private val editor: EditorFotogramas) {
    private val contexto: android.content.Context = lienzo.context
    private val principal = Handler(Looper.getMainLooper())
    private val fotogramas = ArrayList<String>()
    // Miniaturas independientes de la imagen de reproducción.
    private val vistas = ArrayList<Bitmap?>()
    // Miniaturas comprimidas persistentes, independientes de los bitmaps HD.
    private val miniaturasDatos = ArrayList<String?>()
    private val miniaturasFallidas = HashSet<Int>()
    private val maxMiniaturaTexto = 100_000
    private var pausaVistasHDHasta = 0L
    private val fallosVistasHD = HashSet<String>()
    private var leyendoMiniaturas = false
    // Reservar los primeros instantes para que Android dibuje el editor.
    private var aperturaHasta = 0L
    private var tocandoTira = false
    private var ultimoDesplazamiento = 0L
    private var navegando = false
    // Un toque confirmado por Android no necesita la espera de la inercia.
    private var confirmacionDirecta = false
    private var desplazamientoUsuario = false
    private var centrando = false
    private var candidato = -1
    private var centroIndicador: View? = null
    val navegandoFotogramas: Boolean get() = navegando
    private val confirmarNavegacion: Runnable = object : Runnable {
        @androidx.annotation.MainThread
        override fun run() {
            if (!navegando || tocandoTira || panel == null || enReproduccion) return
            val espera = if (confirmacionDirecta) 0L
            else 140L - (SystemClock.uptimeMillis() - ultimoDesplazamiento)
            if (espera > 0L) { principal.postDelayed(this, espera); return }
            val destino = candidato.takeIf { it in fotogramas.indices } ?: indice
            val directo = confirmacionDirecta
            terminarNavegacion()
            cambiar(destino, centrar = false)
            // Un solo ajuste al centro, también si la carga falló.
            desplazarASeleccion(indice, suave = true)
            etiqueta?.text = "${indice + 1}/${fotogramas.size} · $fps FPS"
            programarVistasPendientes(if (directo) 650L else 500L)
        }
    }

    private fun terminarNavegacion() {
        principal.removeCallbacks(confirmarNavegacion)
        val anterior = candidato
        val estaba = navegando
        navegando = false
        confirmacionDirecta = false
        candidato = -1
        desplazamientoUsuario = false
        if (estaba) {
            actualizarBotonQuitarClaveObjeto()
            actualizarReloj(indice)
            editor.mostrarVistaFotograma(null)
            actualizarCelda(anterior)
            actualizarCelda(indice)
            controlesCapas()
            programarCapas(100L)
            sincronizarCebolla()
        }
    }

    private fun mostrarCandidato(n: Int) {
        if (n !in fotogramas.indices || enReproduccion) return
        val anterior = if (navegando) candidato else indice
        val primero = !navegando
        navegando = true
        candidato = n
        if (primero) { controlesCapas(); actualizarBotonQuitarClaveObjeto() }
        if (primero || anterior != n) {
            actualizarCelda(anterior)
            actualizarCelda(n)
            mostrarVistaCandidato(n)
        }
    }

    private fun mostrarVistaCandidato(n: Int) {
        if (!navegando || n != candidato || n !in fotogramas.indices) return
        actualizarReloj(n)
        // Un toque directo abre el documento editable, sin ampliar un bitmap de 500 px.
        if (confirmacionDirecta) {
            etiqueta?.text = "${n + 1}/${fotogramas.size} · Abriendo"
            editor.mostrarVistaFotograma(null)
            sincronizarCebolla()
            return
        }
        val vista = vistasHD[n]?.takeUnless { it.isRecycled }
        etiqueta?.text = if (n == indice || vista != null)
            "${n + 1}/${fotogramas.size} · Desplazando"
        else "${n + 1}/${fotogramas.size} · Vista pendiente"
        // Nunca ampliar una miniatura de 128 px a todo el lienzo.
        // Si falta la vista, conservar visible el dibujo editable hasta confirmar el salto.
        editor.mostrarVistaFotograma(if (n == indice) null else vista)
        // La cebolla pertenece al dibujo que realmente está visible, no al
        // índice editable anterior ni a una vista todavía pendiente de cargar.
        sincronizarCebolla()
    }

    private fun candidatoCentral(): Int {
        val d = desplazador ?: return indice
        if (celdas.isEmpty()) return indice
        val centro = d.scrollX + d.width / 2
        return celdas.indices.minByOrNull { i ->
            kotlin.math.abs(celdas[i].left + celdas[i].width / 2 - centro)
        } ?: indice
    }

    private fun programarConfirmacion() {
        principal.removeCallbacks(confirmarNavegacion)
        if (navegando && !tocandoTira) {
            if (confirmacionDirecta) principal.post(confirmarNavegacion)
            else principal.postDelayed(confirmarNavegacion, 140L)
        }
    }

    private val vistasHD = ArrayList<Bitmap?>()
    private val presupuestoHD = MemoriaBract.reproduccion
    private var ladoHD = 0
    private var ladoHDLimitado = 500
    private var avisoCalidad = false
    private val celdas = ArrayList<LinearLayout>()
    private val miniaturas = ArrayList<ImageView>()
    private var datosPendientes = true
    private var vistaPendiente = true
    private var editorDesplazado = false
    private var ultimoMostrado = -1
    private var ultimoSalto = -1000L
    // Un contacto en el lienzo siempre tiene prioridad sobre trabajos especulativos.
    private var dedoEnLienzo = false
    private var ultimoContactoLienzo = -1000L
    private fun esperaEdicion(): Boolean = dedoEnLienzo ||
            SystemClock.uptimeMillis() - maxOf(ultimoContactoLienzo, ultimoSalto) < 850L

    fun contactoLienzo(accion: Int): Boolean {
        ultimoContactoLienzo = SystemClock.uptimeMillis()
        if (accion == MotionEvent.ACTION_DOWN) {
            dedoEnLienzo = true
            cancelarPreparacionVecinos()
            principal.removeCallbacks(cargarVistasPendientes)
            principal.removeCallbacks(actualizarMiniatura)
            principal.removeCallbacks(guardarEnReposo)
            principal.removeCallbacks(actualizarCapas)
            if (enReproduccion || tocandoTira) return false
            if (navegando) {
                // Confirmar el candidato visible ANTES de aceptar el primer punto.
                // No cancelar el salto ni descartar un gesto completo por la inercia.
                val destino = candidato.takeIf { it in fotogramas.indices } ?: indice
                terminarNavegacion()
                cambiar(destino, centrar = false)
                desplazarASeleccion(indice)
                if (indice != destino) return false
            }
        } else if (accion == MotionEvent.ACTION_UP || accion == MotionEvent.ACTION_CANCEL) {
            dedoEnLienzo = false
            if (panel != null && !enReproduccion) {
                principal.removeCallbacks(actualizarMiniatura)
                principal.removeCallbacks(guardarEnReposo)
                if (vistaPendiente) principal.postDelayed(actualizarMiniatura, 900L)
                if (datosPendientes) principal.postDelayed(guardarEnReposo, 1000L)
                programarCapas(900L)
                programarVecino()
                programarVistasPendientes(1100L)
            }
        }
        return !enReproduccion && !navegando && !tocandoTira
    }

    fun cancelarSaltoPendiente() {
        val estaba = navegando
        terminarNavegacion()
        if (estaba) {
            etiqueta?.text = "${indice + 1}/${fotogramas.size} · $fps FPS"
            if (!tocandoTira) desplazarASeleccion(indice)
        }
    }

    private fun solicitarCambio(n: Int) {
        if (n !in fotogramas.indices || enReproduccion) return
        // Android cancela el clic de la celda cuando reconoce un arrastre.
        // Un clic válido no debe descartarse por el estado de una inercia anterior.
        desplazamientoUsuario = false
        confirmacionDirecta = true
        inicioSolicitudDirecta = SystemClock.uptimeMillis()
        cancelarPreparacionVecinos()
        principal.removeCallbacks(cargarVistasPendientes)
        principal.removeCallbacks(actualizarMiniatura)
        principal.removeCallbacks(guardarEnReposo)
        val mismoCandidato = navegando && candidato == n
        mostrarCandidato(n)
        // Incluso si el candidato no cambió, retirar la vista de la inercia anterior.
        if (mismoCandidato) mostrarVistaCandidato(n)
        ultimoDesplazamiento = SystemClock.uptimeMillis()
        // OnClick llega después de que Android reconoce un toque (no un arrastre).
        // Si ACTION_UP ya finalizó, confirmar ahora, no en otro mensaje del Handler.
        if (!tocandoTira) confirmarNavegacion.run() else programarConfirmacion()
    }
    // Preparar documentos editables completos, no una miniatura ampliada.
    private var vecinosIntentados = 0
    private var vecinosPendientes = false
    private fun cancelarPreparacionVecinos() {
        vecinosPendientes = false
        principal.removeCallbacks(prepararVecino)
    }
    private val prepararVecino: Runnable = object : Runnable {
        @androidx.annotation.MainThread
        override fun run() {
            if (panel == null || enReproduccion || !lienzo.isAttachedToWindow ||
                lienzo.windowVisibility != View.VISIBLE) {
                vecinosPendientes = false
                return
            }
            val ahora = SystemClock.uptimeMillis()
            if (navegando || tocandoTira || arrastreCapa != null || ajustandoOpacidad || ahora < aperturaHasta ||
                ahora - ultimoDesplazamiento < 70L || dedoEnLienzo || editor.preparandoRaster()) {
                principal.postDelayed(this, 60L)
                return
            }
            if (vecinosIntentados >= 8) { vecinosPendientes = false; return }
            val intento = vecinosIntentados++
            val distancia = intento / 2 + 1
            val n = indice + if (intento % 2 == 0) distancia else -distancia
            if (n in fotogramas.indices) {
                try {
                    val datos = destinoEditable(n)
                    // Proteger los vecinos más próximos; las miniaturas lejanas no
                    // deben impedir preparar el siguiente dibujo editable.
                    val cercanos = ArrayList<String>(9)
                    for (p in maxOf(0, indice - 4)..minOf(fotogramas.lastIndex, indice + 4)) {
                        cercanos.add(fotogramas[p])
                    }
                    if (datos != fotogramas[indice]) editor.prepararFotogramaVecino(datos, cercanos,
                        if (formatoPistas) pistas.size.coerceAtLeast(1) else 1)
                } catch (_: Exception) { }
                catch (_: OutOfMemoryError) { }
            }
            if (vecinosIntentados < 8) principal.postDelayed(this, 40L)
            else vecinosPendientes = false
        }
    }

    private fun programarVecino() {
        cancelarPreparacionVecinos()
        vecinosIntentados = 0
        if (panel != null && !enReproduccion && fotogramas.size > 1) {
            vecinosPendientes = true
            principal.postDelayed(prepararVecino, 32L)
        }
    }
    private val ladoVista = 128
    private var indice = 0
    private var fps = 24
    private var fpsCargados = false
    private var preparando = false
    private var reproduciendo = false
    private var cursor = 0
    private var inicioReproduccion = 0L
    // Mismo reloj que los dibujos. Solo se consulta en reproducción activa.
    private var tiempoObjetosPlay = 0f
    private var panel: LinearLayout? = null
    // La limpieza del panel se difiere hasta que termina el detach de Android.
    private var limpiezaPanelPendiente: Runnable? = null
    private var sesionVistas = 0L
    private var tira: LinearLayout? = null
    private var desplazador: HorizontalScrollView? = null
    private var etiqueta: TextView? = null
    private var relojAnimacion: TextView? = null

    // Tiempo de inicio del fotograma (índice base cero) y duración total.
    // Se deriva de los FPS y del índice, sin temporizadores adicionales.
    private fun formatoTiempo(ms: Long): String {
        val minutos = (ms / 60000L).toString().padStart(2, '0')
        val segundos = (ms / 1000L % 60L).toString().padStart(2, '0')
        val milisegundos = (ms % 1000L).toString().padStart(3, '0')
        return "$minutos:$segundos.$milisegundos"
    }

    private fun actualizarReloj(n: Int) {
        val reloj = relojAnimacion ?: return
        val cantidad = fotogramas.size
        val velocidad = fps.coerceAtLeast(1)
        val posicion = n.coerceIn(0, (cantidad - 1).coerceAtLeast(0))
        val actual = formatoTiempo(posicion.toLong() * 1000L / velocidad)
        val total = formatoTiempo(cantidad.toLong() * 1000L / velocidad)
        val texto = "$actual / $total"
        if (reloj.text.toString() != texto) {
            reloj.text = texto
            reloj.contentDescription = "Tiempo actual $actual, duración total $total"
        }
    }
    // Diagnóstico temporal visible incluso cuando el dispositivo filtra Logcat.
    private var etiquetaDiagnostico: TextView? = null
    private var inicioSolicitudDirecta = -1L
    private fun mostrarDiagnostico(mensaje: String) {
        etiquetaDiagnostico?.text = mensaje
        android.util.Log.w("BractRendimiento", mensaje.replace('\n', ' '))
    }
    private var botonPlay: Button? = null
    private var botonFps: Button? = null
    // Ventanas flotantes ancladas al lienzo: no se cambia su padre ni su tamaño.
    private var botonColores: TextView? = null
    // Ajuste rápido del grosor en los iconos existentes del editor.
    private var ventanaGrosor: android.widget.PopupWindow? = null
    private var etiquetaGrosor: TextView? = null
    private val limpiarGestosGrosor = ArrayList<() -> Unit>()
    private data class ControlGrosor(val barra: android.widget.SeekBar, val minimo: Int)
    private var ventanaColor: android.widget.PopupWindow? = null
    private var ventanaPaleta: android.widget.PopupWindow? = null
    private var contenidoPaleta: android.widget.ScrollView? = null
    private var contenedorPaleta: LinearLayout? = null
    private data class ControlColorOriginal(val vista: View, val visibilidad: Int,
                                            val padre: LinearLayout, val posicion: Int, val parametros: android.view.ViewGroup.LayoutParams)
    private val ubicacionesColor = ArrayList<ControlColorOriginal>()
    private var posicionColor = 0.35f
    private val alCambiarMarcoColor = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        colocarBotonColor()
        if (ventanaPaleta?.isShowing == true) colocarPaleta(false)
    }
    private val botonesEdicion = ArrayList<Button>()
    private var exportacionVideo: java.util.concurrent.atomic.AtomicBoolean? = null
    private var botonCompartirVideo: Button? = null
    private var filaCompartirPropia: LinearLayout? = null
    private var ultimoVideoExportado: android.net.Uri? = null
    private val controlesOriginales = ArrayList<Pair<View, Int>>()
    private val maxFotogramas = 120
    private val maxDatos = 24_000_000L
    private val fondo = Color.parseColor("#181C20")
    private val acero = Color.parseColor("#303840")
    private val acento = Color.parseColor("#426E69")
    private val blanco = Color.parseColor("#E8EAED")
    private val gris = Color.parseColor("#A5ADB5")

    val enReproduccion: Boolean get() = preparando || reproduciendo

    // Medidas visuales; no afectan las dimensiones del documento ni sus bitmaps.
    private val anchoFotogramaUI = 58
    private val altoFotogramaUI = 58
    private val separacionFotogramaUI = 3
    // El motor de audio recibe únicamente datos y operaciones del editor.
    private val motorAudio by lazy {
        MotorAudio(lienzo, { fotogramas.size }, { indice }, { fps },
            { enReproduccion }, { reproduciendo }, { inicioReproduccion },
            { panel != null }, { exportacionVideo != null }, { listo() },
            { editor.modificado = true }, { celdas }, { desplazador },
            { dx -> val anterior = centrando; centrando = true
                try { desplazador?.scrollBy(dx,0) } finally { centrando = anterior } },
            separacionFotogramaUI)
    }
    // Alturas compactas del panel de capas; se conserva cada control.
    private fun altoTarjetaCapaUI() = dp(42)
    private fun pasoTarjetaCapaUI() = altoTarjetaCapaUI() + dp(2)
    private val restaurarUICompacta = ArrayList<() -> Unit>()
    private fun dp(n: Int) = (n * contexto.resources.displayMetrics.density).roundToInt()
    private fun aviso(t: String) = Toast.makeText(contexto, t, Toast.LENGTH_SHORT).show()
    private fun superficie(c: Int) = GradientDrawable().apply {
        setColor(c); cornerRadius = dp(8).toFloat()
    }
    private fun boton(t: String, descripcion: String = t, accion: () -> Unit): Button = Button(contexto).apply {
        text = t; contentDescription = descripcion; textSize = 12f; isAllCaps = false
        setTextColor(blanco); minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(7), 0, dp(7), 0); background = superficie(acero)
        setOnClickListener { accion() }
    }
    private fun fila() = LinearLayout(contexto).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    }
    private fun LinearLayout.agregarBoton(b: Button, ancho: Int = -2) {
        addView(b, LinearLayout.LayoutParams(if (ancho == -2) -2 else dp(ancho), dp(38)).apply {
            marginEnd = dp(2)
        })
    }

    // Tira independiente: nunca cambia de fotograma al deslizar las capas.
    private var panelCapas: LinearLayout? = null
    private var asaCapas: TextView? = null
    private var capasDesplegadas = false
    private var tiraCapas: LinearLayout? = null
    private var scrollCapas: android.widget.ScrollView? = null
    private var etiquetaCapas: TextView? = null
    private var capaAnterior: Button? = null
    private var capaSiguiente: Button? = null
    private var crearCapa: Button? = null
    private var ajustesCapas: Button? = null
    private var capasFotograma = -1
    private var datosCapas: List<VistaCapaBract> = emptyList()
    private val tarjetasCapas = ArrayList<LinearLayout>()
    private val imagenesCapas = ArrayList<ImageView>()
    private val nombresCapas = ArrayList<TextView>()
    private val ojosCapas = ArrayList<android.widget.ImageButton>()
    private val candadosCapas = ArrayList<android.widget.ImageButton>()
    private val opacidadesCapas = ArrayList<android.widget.SeekBar>()
    private val porcentajesCapas = ArrayList<TextView>()
    private var ajustandoOpacidad = false
    private data class ArrastreCapa(val fotograma: Int, val origen: Int)
    private var arrastreCapa: ArrastreCapa? = null
    private var destinoCapa = -1
    private var posicionArrastre = 0f
    private var sobreCapas = false
    private var ultimoAvanceCapa = 0L
    private var copiaFotograma: String? = null
    // Las pistas se ordenan de fondo a frente. Los fotogramas comparten el reloj.
    private val pistas = ArrayList<JSONObject>()
    private var pistaActiva = 0
    private var formatoPistas = false
    private var ordenActualPendiente = false
    private val historialOrdenCapas = HistorialOrdenCapas()
    private var ultimoGestoCapas = -1000L
    private var tocandoCapas = false
    private val miniPistas = LinkedHashMap<Int, Bitmap?>()
    private var tituloPista: TextView? = null

    private val movimientos = LinkedHashMap<String, PistaMovimiento>()
    private val fuentesMovimiento = HashMap<FuenteClave, Bitmap>()
    private val fuentesPendientes = HashSet<FuenteClave>()
    private val fuentesFallidas = HashSet<FuenteClave>()
    private val fuentesSucias = HashSet<FuenteClave>()
    private var generacionFuentes = 0L
    private var provisionalMovimiento: Pair<String, PoseClaveBract>? = null
    private var botonMovimiento: Button? = null
    private var botonAccionObjeto: Button? = null
    private var botonQuitarClaveObjeto: Button? = null
    private val marcasMovimiento = ArrayList<TextView>()
    private val violetaMovimiento = Color.parseColor("#C29AFF")
    private val limiteFuentes = minOf(48L * MemoriaBract.MIB, Runtime.getRuntime().maxMemory()/6L)
    var modoMovimiento = false
        private set
    private fun idMovimiento(): String? = pistas.getOrNull(pistaActiva)?.optString("id")
    private fun memoriaFuentes(): Long = fuentesMovimiento.values.sumOf { it.allocationByteCount.toLong() }
    private fun poseEn(n: Int, id: String): PoseClaveBract? = movimientos[id]?.pose(n)
    private fun movimientosPara(n: Int, provisional: Boolean = false): Map<String, MovimientoCapaBract> {
        if (movimientos.isEmpty()) return emptyMap()
        val resultado = LinkedHashMap<String, MovimientoCapaBract>()
        for ((id, pista) in movimientos) {
            if (pistas.none { it.optString("id") == id }) continue
            val pose = (if (provisional && n == indice) provisionalMovimiento?.takeIf { it.first == id }?.second else null)
                ?: pista.pose(n) ?: continue
            resultado[id] = MovimientoCapaBract(pose, fuentesMovimiento[FuenteClave(id, pista.origenEn(n))])
        }
        return resultado
    }
    private fun mostrarMovimientoActual() { editor.mostrarMovimientos(movimientosPara(indice, true)); actualizarBotonMovimiento(); lienzo.invalidate() }
    private fun actualizarBotonMovimiento() {
        actualizarBarraObjeto()
        botonMovimiento?.apply {
            val activo = editor.identificandoObjeto()
            text = if (activo) "◆" else "◇"
            setTextColor(if (activo) violetaMovimiento else gris)
            background = superficie(if (activo) Color.parseColor("#49336B") else acero)
            contentDescription = if (activo) "Salir de selección de objeto" else "Seleccionar objeto"
            isEnabled = !enReproduccion && formatoPistas
        }
        botonAccionObjeto?.apply {
            val accion=editor.accionObjetoDisponible()
            visibility=if(accion!=null && !enReproduccion && formatoPistas) View.VISIBLE else View.GONE
            if(accion!=null) { text=accion; contentDescription=accion }
            isEnabled=!enReproduccion && formatoPistas
        }
    }
    // Pistas de objetos nuevas: separadas del motor anterior y del historial de dibujos.
    private val tramosObjeto = LinkedHashMap<String,TramoObjetoBract>()
    private var idBarraObjeto: String? = null
    private var barraObjeto: BarraObjeto? = null

    private fun tramoBarra(): TramoObjetoBract? = idBarraObjeto?.let { tramosObjeto[it] }
    private fun actualizarBarraObjeto() {
        val elegido = editor.idObjetoEnEdicion()?.let { tramosObjeto[it] }
        if (elegido != null) idBarraObjeto = elegido.id
        if (tramoBarra() == null) idBarraObjeto = tramosObjeto.values.lastOrNull()?.id
        actualizarBotonQuitarClaveObjeto()
        barraObjeto?.apply {
            val v = if (tramoBarra() != null) View.VISIBLE else View.GONE
            if (visibility != v) visibility = v
            invalidate()
        }
    }

    private fun actualizarBotonQuitarClaveObjeto() {
        val o = tramoBarra()
        botonQuitarClaveObjeto?.apply {
            visibility = if (o != null && formatoPistas) View.VISIBLE else View.GONE
            val disponible = o != null && editarTramoObjeto(o) && o.claves.containsKey(indice)
            isEnabled = disponible
            alpha = if (disponible) 1f else 0.45f
        }
    }

    private fun quitarClaveDesdeBarra() {
        if (navegando || tocandoTira || dedoEnLienzo || !listo()) return
        val o = tramoBarra() ?: return
        if (!editarTramoObjeto(o) || !o.claves.containsKey(indice)) return
        // Seleccionar la pista de la barra para que deshacer recupere su clave.
        if (editor.idObjetoEnEdicion() != o.id) editor.seleccionarObjetoDesdeBarra(o.id)
        if (editor.idObjetoEnEdicion() != o.id) return
        if (borrarClaveObjeto(o.id)) aviso("Clave eliminada")
    }

    // Pista visual ligera: no genera bitmaps, no modifica los dibujos ni sus caches.
    // El inicio permanece anclado al fotograma que contiene el dibujo original.
    private inner class BarraObjeto : View(contexto) {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private var arrastrando = false
        private var extremo = false
        private var idGesto: String? = null
        private var finPreview = -1
        private var destino = -1
        private var xDedo = 0f
        private val violeta = Color.parseColor("#8B55D5")
        private val claro = Color.parseColor("#E6D6FF")
        init {
            isClickable = true
            contentDescription = "Movimiento seleccionado. Desliza el extremo derecho para cambiar la duración; toca un fotograma para editar su movimiento."
        }
        private fun izquierda(n: Int): Float = ((celdas.getOrNull(n)?.left ?: 0) - (desplazador?.scrollX ?: 0)).toFloat()
        private fun derecha(n: Int): Float = izquierda(n) + (celdas.getOrNull(n)?.width ?: dp(anchoFotogramaUI))
        private fun centro(n: Int): Float = (izquierda(n) + derecha(n)) / 2f
        private fun frame(x: Float): Int = celdas.indices.minByOrNull { kotlin.math.abs(centro(it) - x) } ?: indice
        private fun minFin(o: TramoObjetoBract): Int = maxOf(o.inicio + 1, o.claves.lastKey(), o.borrados.lastEntry()?.key ?: o.inicio)
        private fun actualizarDestino(o: TramoObjetoBract) {
            val n = frame(xDedo)
            if (extremo) finPreview = n.coerceIn(minFin(o), fotogramas.lastIndex)
            else destino = n.coerceIn(o.inicio, o.fin)
            invalidate()
        }
        private val avanzarBorde = object : Runnable {
            override fun run() {
                if (!arrastrando || enReproduccion || barraObjeto !== this@BarraObjeto) return
                val o = idGesto?.let { tramosObjeto[it] } ?: return
                val d = desplazador ?: return
                val paso = when {
                    xDedo < dp(24) -> -dp(10)
                    xDedo > width - dp(24) -> dp(10)
                    else -> 0
                }
                if (paso != 0) {
                    // Solo desplazar la vista. No abrir documentos mientras se arrastra.
                    val anterior = centrando
                    centrando = true
                    try { d.scrollBy(paso, 0) } finally { centrando = anterior }
                    actualizarDestino(o)
                }
                postDelayed(this, 32L)
            }
        }
        override fun onDraw(c: android.graphics.Canvas) {
            super.onDraw(c)
            val o = tramoBarra() ?: return
            if (celdas.size != fotogramas.size || celdas.isEmpty()) return
            val fin = if (arrastrando && extremo && idGesto == o.id) finPreview else o.fin
            if (fin !in celdas.indices || o.inicio !in celdas.indices) return
            val a = izquierda(o.inicio); val b = derecha(fin)
            val arriba = dp(3).toFloat(); val abajo = height - dp(3).toFloat()
            if (b <= 0 || a >= width) return
            p.color = violeta
            c.drawRoundRect(a, arriba, b, abajo, dp(6).toFloat(), dp(6).toFloat(), p)
            p.color = claro
            // Rombo en cada clave real; nunca crea ni copia fotogramas.
            for (n in o.claves.keys) if (n in celdas.indices && n <= fin) {
                val x = centro(n); val y = (arriba + abajo) / 2f; val r = dp(4).toFloat()
                if (x < -r || x > width + r) continue
                val camino = android.graphics.Path().apply { moveTo(x,y-r); lineTo(x+r,y); lineTo(x,y+r); lineTo(x-r,y); close() }
                c.drawPath(camino,p)
            }
            val tirador = b-dp(7)
            c.drawRoundRect(tirador-dp(2), arriba+dp(4), tirador+dp(2), abajo-dp(4), dp(2).toFloat(), dp(2).toFloat(), p)
            if (arrastrando && !extremo && destino in celdas.indices) {
                p.color = Color.WHITE; c.drawRect(centro(destino)-dp(1), arriba, centro(destino)+dp(1), abajo,p)
            }
        }
        override fun performClick(): Boolean { super.performClick(); return true }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                val o = tramoBarra() ?: return false
                if (enReproduccion || tocandoTira || !listo() || o.fin !in celdas.indices || o.inicio !in celdas.indices) return false
                if (e.x < izquierda(o.inicio)-dp(6) || e.x > derecha(o.fin)+dp(8)) return false
                if (pistas.none { it.optString("id")==o.capa && !it.optBoolean("bloqueada",false) }) return false
                extremo = kotlin.math.abs(e.x-derecha(o.fin)) <= dp(18)
                idGesto = o.id; arrastrando = true; finPreview = o.fin; destino = frame(e.x).coerceIn(o.inicio,o.fin); xDedo = e.x
                parent?.requestDisallowInterceptTouchEvent(true)
                postDelayed(avanzarBorde, 32L); invalidate(); return true
            }
            if (!arrastrando) return false
            val o = idGesto?.let { tramosObjeto[it] }
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> { xDedo=e.x; if(o!=null && !enReproduccion) actualizarDestino(o) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val confirmar = e.actionMasked == MotionEvent.ACTION_UP && o != null && !enReproduccion
                    val cambiarFin = extremo
                    val nuevoFin = finPreview; val n = destino
                    cancelarArrastre()
                    if (confirmar && o != null && listo()) {
                        if (cambiarFin) {
                            if (cambiarFinObjeto(o.id,nuevoFin)) abrirFotogramaBarra(o.id,nuevoFin)
                        } else { performClick(); abrirFotogramaBarra(o.id,n) }
                    }
                }
            }
            return true
        }
        fun cancelarArrastre() {
            arrastrando=false; idGesto=null; finPreview=-1; destino=-1
            removeCallbacks(avanzarBorde); parent?.requestDisallowInterceptTouchEvent(false); invalidate()
        }
        override fun onDetachedFromWindow() { cancelarArrastre(); super.onDetachedFromWindow() }
    }
    private fun abrirFotogramaBarra(id: String, n: Int) {
        val o=tramosObjeto[id] ?: return
        if(n !in o.inicio..o.fin || !listo()) return
        if(n != indice) cambiar(n)
        if(indice == n && n > o.inicio) editor.seleccionarObjetoDesdeBarra(id)
        idBarraObjeto=id; actualizarBarraObjeto()
    }
    private val limiteRasterObjetos = 16L * 1024 * 1024
    private val limiteTextoObjetos = 3_000_000L
    fun fotogramaObjetoActual(): Int = indice
    fun cantidadFotogramasObjeto(): Int = fotogramas.size
    fun fotogramaObjetoVisible(conVista: Boolean): Int = when {
        reproduciendo -> ultimoMostrado.takeIf { it >= 0 } ?: cursor
        preparando -> -1
        navegando && conVista && candidato >= 0 -> candidato
        else -> indice
    }
    fun tiempoObjetoVisible(conVista: Boolean): Float =
        if (reproduciendo) tiempoObjetosPlay else fotogramaObjetoVisible(conVista).toFloat()
    fun tramosObjetos(): Collection<TramoObjetoBract> = tramosObjeto.values
    fun tramoObjeto(id: String): TramoObjetoBract? = tramosObjeto[id]
    fun opacidadTramoObjeto(capa: String): Int {
        val p = pistas.firstOrNull { it.optString("id") == capa } ?: return 0
        return if (p.optBoolean("visible",true)) p.optInt("opacidad",100).coerceIn(0,100) else 0
    }
    fun editarTramoObjeto(o: TramoObjetoBract): Boolean = !enReproduccion && !navegando &&
            indice > o.inicio && indice <= o.fin && opacidadTramoObjeto(o.capa)>0 &&
            pistas.any { it.optString("id")==o.capa && !it.optBoolean("bloqueada",false) }
    private fun bytesObjetos(): Long = tramosObjeto.values.sumOf { it.imagen.byteCount.toLong() }
    private fun textoBorrados(): Long = tramosObjeto.values.sumOf { o -> o.borrados.values.sumOf { lista -> lista.sumOf { 160L+it.puntos.size*26L } } }
    private fun textoObjetos(): Long = tramosObjeto.values.sumOf { it.png.length.toLong() + 12000L } + textoBorrados()
    private fun cambioObjeto(n: Int) {
        editor.modificado=true; actualizarCelda(n); actualizarBarraObjeto(); lienzo.invalidate()
    }
    fun guardarBorradoObjeto(id: String,n: Int,b: BorradoObjetoBract): Boolean {
        val o=tramosObjeto[id] ?: return false
        if(n!=indice || !editarTramoObjeto(o) || b.puntos.size !in 2..1024 || b.puntos.size%2!=0) return false
        val extra=160L+b.puntos.size*26L
        if(textoBorrados()+extra>500_000L || textoObjetos()+extra>limiteTextoObjetos || !permiteDatosObjeto(editor.datosFotograma().toString().length,extra.toInt())) return false
        val toca=try {
            val limites=android.graphics.RectF(); b.camino().computeBounds(limites,true)
            android.graphics.RectF.intersects(limites,o.rect())
        } catch(_:OutOfMemoryError) { return false } catch(_:Exception) { return false }
        if(!toca) return true
        val lista=o.borrados[n].orEmpty()+b
        if(lista.size>64 || !o.prepararRecorte(n,lista)) return false
        o.borrados[n]=lista.toMutableList(); o.registrar(n,CambioObjetoBract(borrado=b)); cambioObjeto(n); return true
    }
    fun historialObjeto(id: String,rehacer: Boolean): Boolean {
        val o=tramosObjeto[id] ?: return false
        if(!editarTramoObjeto(o)) return false
        val n=indice; val desde=if(rehacer) o.repetidos else o.historial; val hasta=if(rehacer) o.historial else o.repetidos
        val h=desde[n] ?: return false; val c=h.peekLast() ?: return false
        val b=c.borrado
        if(b!=null) {
            val lista=o.borrados[n].orEmpty().toMutableList()
            if(rehacer) {
                val extra=160L+b.puntos.size*26L
                if(lista.size>=64 || textoBorrados()+extra>500_000L || textoObjetos()+extra>limiteTextoObjetos || !permiteDatosObjeto(editor.datosFotograma().toString().length,extra.toInt())) return false
                lista.add(b)
            } else if(!lista.remove(b)) return false
            if(!o.prepararRecorte(n,lista)) return false
            if(lista.isEmpty()) o.borrados.remove(n) else o.borrados[n]=lista
        } else {
            val p=if(rehacer) c.siguiente else c.anterior
            if(p==null) o.claves.remove(n) else o.claves[n]=p
        }
        h.removeLast(); hasta.getOrPut(n) { java.util.ArrayDeque() }.addLast(c)
        cambioObjeto(n); return true
    }
    fun guiasObjetos(): List<GuiaObjetoBract> {
        if(!cebollaGeneral || enReproduccion || idsCebollaActivas.isEmpty() || tramosObjeto.isEmpty()) return emptyList()
        val n=fotogramaVisibleCebolla(); val r=ArrayList<GuiaObjetoBract>(4)
        for(d in 2 downTo 1) {
            if(d<=cebollaAntes && n-d in fotogramas.indices && cebollaAlphaAntes>0) r.add(GuiaObjetoBract(n-d,idsCebollaActivas,cebollaAlphaAntes*255/100/d,if(cebollaColor) 0xFFD43E43.toInt() else null))
            if(d<=cebollaDespues && n+d in fotogramas.indices && cebollaAlphaDespues>0) r.add(GuiaObjetoBract(n+d,idsCebollaActivas,cebollaAlphaDespues*255/100/d,if(cebollaColor) 0xFF289A59.toInt() else null))
        }
        return r
    }
    fun admiteTramoObjeto(w: Int, h: Int, texto: Int = 0): Boolean = w>0 && h>0 &&
            tramosObjeto.size<24 && bytesObjetos()+w.toLong()*h*4L<=limiteRasterObjetos &&
            textoObjetos()+texto+12000L<=limiteTextoObjetos &&
            MemoriaBract.disponible()>w.toLong()*h*4L+MemoriaBract.margen
    fun registrarTramoObjeto(id: String, capa: String, fin: Int, x: Int, y: Int, png: String, b: Bitmap): Boolean {
        if (enReproduccion || navegando || fin !in (indice+1)..fotogramas.lastIndex || tramosObjeto.containsKey(id) ||
            !admiteTramoObjeto(b.width,b.height,png.length) || !permiteDatosObjeto(editor.datosFotograma().toString().length,png.length+12000)) return false
        tramosObjeto[id]=TramoObjetoBract(id,capa,"Objeto ${tramosObjeto.size+1}",indice,fin,x,y,png,b)
        idBarraObjeto=id; actualizarBarraObjeto()
        editor.modificado=true; actualizarCelda(indice); lienzo.invalidate(); return true
    }
    fun guardarClaveObjeto(id: String, n: Int, pose: PoseClaveBract): Boolean {
        val o=tramosObjeto[id] ?: return false
        if (n!=indice || !editarTramoObjeto(o)) return false
        val anterior=o.claves[n]
        if(anterior==pose) return true
        o.claves[n]=pose; o.registrar(n,CambioObjetoBract(anterior,pose)); cambioObjeto(n); return true
    }
    fun borrarClaveObjeto(id: String): Boolean {
        val o=tramosObjeto[id] ?: return false
        if (!editarTramoObjeto(o)) return false
        val anterior=o.claves.remove(indice) ?: return false
        o.registrar(indice,CambioObjetoBract(anterior,null)); cambioObjeto(indice); return true
    }
    fun cambiarFinObjeto(id: String, fin: Int): Boolean {
        val o=tramosObjeto[id] ?: return false
        if (enReproduccion || fin !in (o.inicio+1)..fotogramas.lastIndex || fin < (o.claves.lastKey())) return false
        if(o.borrados.keys.any { it>fin }) { aviso("El final no puede preceder a un fotograma con borrados"); return false }
        o.fin=fin; editor.modificado=true; actualizarBarraObjeto(); lienzo.invalidate(); return true
    }
    fun quitarTramoObjeto(id: String) {
        if (enReproduccion || tramosObjeto.remove(id)==null) return
        editor.modificado=true; for (n in celdas.indices) actualizarCelda(n); actualizarBarraObjeto(); lienzo.invalidate()
    }
    private fun desplazarTramosObjeto(n: Int, borrar: Boolean) {
        tramosObjeto.entries.removeAll { !it.value.desplazar(n,borrar) }
    }
    private fun cargarTramosObjeto(a: JSONArray?, cantidad: Int) {
        tramosObjeto.clear(); idBarraObjeto=null; if (a==null) return
        var omitidos=0; var borradosOmitidos=0
        for (i in 0 until a.length()) {
            try {
                val o=a.getJSONObject(i); val inicio=o.getInt("inicio"); val fin=o.getInt("fin")
                val id=o.getString("id"); val capa=o.getString("capa"); val png=o.getString("png")
                require(inicio>=0 && fin in (inicio+1) until cantidad && id.isNotBlank() && id !in tramosObjeto && pistas.any { it.optString("id")==capa })
                require(png.length in 1..1_400_000 && textoObjetos()+png.length+12000L<=limiteTextoObjetos)
                val bytes=android.util.Base64.decode(png,android.util.Base64.NO_WRAP)
                val info=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
                android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,info)
                require(admiteTramoObjeto(info.outWidth,info.outHeight,png.length))
                val b=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size) ?: error("Recorte inválido")
                val tramo=TramoObjetoBract(id,capa,o.optString("nombre","Objeto ${i+1}"),inicio,fin,o.getInt("x"),o.getInt("y"),png,b)
                val claves=o.optJSONArray("claves")
                if(claves!=null) for(j in 0 until claves.length()) {
                    val k=claves.optJSONObject(j) ?: continue; val n=k.optInt("n",-1)
                    if(n in (inicio+1)..fin) k.optJSONObject("pose")?.let { tramo.claves[n]=PoseClaveBract.leer(it) }
                }
                val borrados=o.optJSONArray("borrados")
                var presupuesto=textoBorrados(); var presupuestoTotal=textoObjetos()+png.length+12000L
                if(borrados!=null) for(j in 0 until minOf(borrados.length(),cantidad)) {
                    val k=borrados.optJSONObject(j) ?: continue; val n=k.optInt("n",-1)
                    if(n !in (inicio+1)..fin || tramo.borrados.containsKey(n)) continue
                    val a=k.optJSONArray("trazos") ?: continue; val lista=ArrayList<BorradoObjetoBract>()
                    for(z in 0 until minOf(a.length(),64)) {
                        val b=BorradoObjetoBract.leer(a.optJSONObject(z) ?: continue) ?: continue
                        val extra=160L+b.puntos.size*26L
                        if(presupuesto+extra>500_000L || presupuestoTotal+extra>limiteTextoObjetos) { borradosOmitidos++; break }
                        presupuesto+=extra; presupuestoTotal+=extra; lista.add(b)
                    }
                    if(lista.isNotEmpty()) { if(tramo.prepararRecorte(n,lista)) tramo.borrados[n]=lista else borradosOmitidos++ }
                }
                tramosObjeto[id]=tramo
            } catch (_: Exception) { omitidos++ } catch (_: OutOfMemoryError) { omitidos++ }
        }
        if(omitidos>0 || borradosOmitidos>0) aviso("No se pudieron cargar $omitidos objetos y $borradosOmitidos grupos de borrado. Conserva el archivo original.")
    }
    fun actualizarIdentificacionObjeto() { actualizarBotonMovimiento() }
    fun capaTieneMovimientoAnterior(id: String): Boolean = movimientos.containsKey(id)
    fun permiteDatosObjeto(datosActivos: Int, extra: Int): Boolean {
        val otros = fotogramas.indices.sumOf { if (it == indice) 0L else fotogramas[it].length.toLong() }
        return otros + datosActivos.toLong() + extra.toLong() + textoObjetos() + 4096L <= maxDatos
    }
    private fun invalidarMovimiento(desde: Int = 0, hasta: Int = fotogramas.lastIndex) {
        sesionVistas++; leyendoMiniaturas = false; codificandoMiniaturas = false
        for (n in vistas.indices) if (n in desde..hasta) invalidarCompuesta(n)
        fallosVistasHD.clear(); miniaturasFallidas.clear()
        vistaPendiente = true
        limpiarCebolla()
        mostrarMovimientoActual()
        for (i in celdas.indices) actualizarCelda(i)
        sincronizarCebolla(); programarVistasPendientes(32L)
    }
    private fun limpiarFuentesMovimiento() {
        generacionFuentes++
        fuentesMovimiento.clear(); fuentesPendientes.clear(); fuentesFallidas.clear(); fuentesSucias.clear()
        principal.removeCallbacks(prepararFuentesMovimiento)
        provisionalMovimiento = null
    }
    private fun quitarFuentes(id: String) {
        fuentesMovimiento.keys.removeAll { it.id == id }; fuentesFallidas.removeAll { it.id == id }
        fuentesSucias.removeAll { it.id == id }; fuentesPendientes.removeAll { it.id == id }
        generacionFuentes++
    }
    private fun retirarMovimientosSinCapa() {
        val ids = pistas.map { it.optString("id") }.toSet()
        tramosObjeto.entries.removeAll { it.value.capa !in ids }
        val borrar = movimientos.keys.filter { it !in ids }
        if (borrar.isEmpty()) return
        for (id in borrar) { movimientos.remove(id); quitarFuentes(id) }
        invalidarMovimiento()
    }
    private fun fuentesNecesarias(): List<FuenteClave> = movimientos.flatMap { (id,p) ->
        p.origenes().filter { it in fotogramas.indices }.map { FuenteClave(id,it) }
    }.sortedBy { kotlin.math.abs(it.n-indice) }
    private fun hayFuentesPendientes(): Boolean = fuentesNecesarias().any { it !in fuentesMovimiento && it !in fuentesFallidas }
    private fun programarFuentesMovimiento(espera: Long = 48L) {
        if (panel == null || exportacionVideo != null || !hayFuentesPendientes()) return
        principal.removeCallbacks(prepararFuentesMovimiento)
        principal.postDelayed(prepararFuentesMovimiento, espera)
    }
    private val prepararFuentesMovimiento: Runnable = object : Runnable {
        override fun run() {
            if (panel == null || exportacionVideo != null || !lienzo.isAttachedToWindow || lienzo.windowVisibility != View.VISIBLE || enReproduccion) return
            if (dedoEnLienzo || tocandoTira || navegando || editor.preparandoRaster() || SystemClock.uptimeMillis() < aperturaHasta) { programarFuentesMovimiento(120L); return }
            fuentesPendientes.clear()
            val k = fuentesNecesarias().firstOrNull { it !in fuentesMovimiento && it !in fuentesFallidas } ?: return
            val id = k.id; val n = k.n; val pista = movimientos[id] ?: return
            val pos = pistas.indexOfFirst { it.optString("id") == id }
            if (pos < 0) return
            val bytes = editor.bytesFuenteMovimiento()
            if (memoriaFuentes()+bytes > limiteFuentes || MemoriaBract.disponible() < bytes + MemoriaBract.margen) {
                fuentesFallidas.add(k); aviso("Memoria limitada para preparar un tramo"); programarFuentesMovimiento(); return
            }
            val datos = fotogramas[n]; val generacion = generacionFuentes
            fuentesPendientes.add(k)
            val publicar: (Bitmap?) -> Unit = { b ->
                if (generacion == generacionFuentes && movimientos[id] === pista && n in pista.origenes() && panel != null) {
                    fuentesPendientes.remove(k)
                    if (b != null && memoriaFuentes()+b.allocationByteCount <= limiteFuentes) {
                        fuentesMovimiento[k] = b; invalidarMovimiento()
                    } else fuentesFallidas.add(k)
                    programarFuentesMovimiento()
                }
            }
            val iniciado = if (n == indice && !datosPendientes) { publicar(editor.capturarFuenteMovimiento(pos)); true }
            else editor.solicitarFuenteMovimiento(datos, pos, publicar)
            if (!iniciado) { fuentesPendientes.remove(k); programarFuentesMovimiento(150L) }
            else programarFuentesMovimiento(if (k in fuentesPendientes) 160L else 48L)
        }
    }
    private fun fuenteEditada() {
        if (fuentesSucias.isEmpty()) return
        val ids = fuentesSucias.toList(); fuentesSucias.clear()
        for (k in ids) {
            fuentesMovimiento.remove(k); fuentesFallidas.remove(k)
            if (k.n == indice) {
                val p = pistas.indexOfFirst { it.optString("id") == k.id }
                if (p >= 0 && memoriaFuentes()+editor.bytesFuenteMovimiento() <= limiteFuentes &&
                    MemoriaBract.disponible() >= editor.bytesFuenteMovimiento()+MemoriaBract.margen) {
                    editor.capturarFuenteMovimiento(p)?.let { fuentesMovimiento[k] = it }
                }
            }
        }
        generacionFuentes++; fuentesPendientes.clear(); invalidarMovimiento(); programarFuentesMovimiento()
    }
    private fun marcarFuenteEditada(n: Int) {
        val id = idMovimiento() ?: return
        if (movimientos[id]?.origenes()?.contains(n) == true) fuentesSucias.add(FuenteClave(id,n))
    }
    // Materializar una pose heredada solo cuando realmente se edita el dibujo.
    fun datosOrigenMovimiento(): JSONArray? {
        val id = idMovimiento() ?: return null
        val p = movimientos[id] ?: return null
        if (p.pose(indice) == null) return null
        val n = p.origenEn(indice)
        if (n == indice || n !in fotogramas.indices) return null
        val d = documentoPista(fotogramas[n]); val cs = listaPista(d)
        val c = (0 until cs.length()).mapNotNull { cs.optJSONObject(it) }.firstOrNull { it.optString("id") == id } ?: return null
        d.put("capas", JSONArray().put(c)); d.put("activa",id)
        return JSONArray().put(d)
    }
    private fun iniciarTramoNuevo(): Boolean {
        val id = idMovimiento() ?: return false
        val p = movimientos[id] ?: return asegurarMovimiento()
        if (pistas[pistaActiva].optBoolean("bloqueada",false) || !pistas[pistaActiva].optBoolean("visible",true)) return false
        if (indice <= (p.claves.lastEntry()?.key ?: -1)) { aviso("Ve a un fotograma posterior al último rombo"); return false }
        if (memoriaFuentes()+editor.bytesFuenteMovimiento() > limiteFuentes || MemoriaBract.disponible() < editor.bytesFuenteMovimiento()*2L+MemoriaBract.margen) {
            aviso("Memoria insuficiente para otro movimiento"); return false
        }
        val pose = p.pose(indice) ?: PoseClaveBract()
        if (!editor.prepararDibujoMovimiento()) return false
        capturarActual(false,false)
        val fuente = editor.capturarFuenteMovimiento(pistaActiva) ?: run { aviso("Dibuja primero en este fotograma"); return false }
        p.tramos[indice] = "suave"; p.claves[indice] = pose
        fuentesMovimiento[FuenteClave(id,indice)] = fuente
        editor.modificado = true; modoMovimiento = true; invalidarMovimiento(indice)
        return true
    }
    private fun asegurarMovimiento(): Boolean {
        val id = idMovimiento() ?: return false
        if (pistas[pistaActiva].optBoolean("bloqueada",false) || !pistas[pistaActiva].optBoolean("visible",true)) {
            aviso("Desbloquea y muestra la capa para animarla"); return false
        }
        movimientos[id]?.let {
            if (indice < it.origen) { aviso("Ve al inicio del movimiento o a un fotograma posterior"); return false }
            return true
        }
        capturarActual(false, false)
        if (memoriaFuentes() + editor.bytesFuenteMovimiento() > limiteFuentes ||
            MemoriaBract.disponible() < editor.bytesFuenteMovimiento()+MemoriaBract.margen) {
            aviso("Memoria insuficiente para otra fuente de movimiento"); return false
        }
        val fuente = editor.capturarFuenteMovimiento(pistaActiva)
        if (fuente == null) { aviso("Dibuja primero en esta capa y fotograma"); return false }
        val pista = PistaMovimiento(indice)
        pista.claves[indice] = PoseClaveBract()
        movimientos[id] = pista; fuentesMovimiento[FuenteClave(id,indice)] = fuente; fuentesFallidas.remove(FuenteClave(id,indice))
        editor.modificado = true; invalidarMovimiento(indice)
        return true
    }
    private fun alternarMovimiento() {
        if (!listo()) return
        if (modoMovimiento) {
            modoMovimiento = false; provisionalMovimiento = null; mostrarMovimientoActual(); aviso("Edición desactivada · movimiento conservado")
        } else try {
            val p = idMovimiento()?.let { movimientos[it] }
            if (p != null && indice > (p.claves.lastEntry()?.key ?: -1)) {
                if (!iniciarTramoNuevo()) return
            } else if (!asegurarMovimiento()) return
            modoMovimiento = true; mostrarMovimientoActual()
            aviso("Arrastra el dibujo · lados para estirar · esquinas para escalar")
        } catch (_: OutOfMemoryError) { aviso("Memoria insuficiente") }
        catch (_: Exception) { aviso("No se pudo activar el movimiento") }
    }
    fun iniciarGestoMovimiento(): PoseClaveBract? {
        if (!modoMovimiento || enReproduccion || !formatoPistas) return null
        return try {
            if (!asegurarMovimiento()) null else idMovimiento()?.let { poseEn(indice,it) ?: PoseClaveBract() }
        } catch (_: OutOfMemoryError) { aviso("Memoria insuficiente"); null }
        catch (_: Exception) { aviso("No se pudo iniciar el movimiento"); null }
    }
    fun previsualizarMovimiento(pose: PoseClaveBract) {
        val id = idMovimiento() ?: return
        if (!modoMovimiento || id !in movimientos || enReproduccion) return
        provisionalMovimiento = id to pose
        editor.mostrarMovimientos(movimientosPara(indice,true))
    }
    fun finalizarGestoMovimiento(pose: PoseClaveBract?) {
        provisionalMovimiento = null
        val id = idMovimiento()
        if (pose != null && id != null && modoMovimiento && !enReproduccion) {
            val pista = movimientos[id]
            if (pista != null && pista.claves[indice] != pose) {
                val desde=maxOf(pista.origenEn(indice),pista.claves.lowerKey(indice) ?: indice)
                val hasta=minOf(pista.tramos.higherKey(pista.origenEn(indice))?.minus(1) ?: fotogramas.lastIndex, pista.claves.higherKey(indice) ?: fotogramas.lastIndex)
                pista.claves[indice] = pose; editor.modificado = true; invalidarMovimiento(desde,hasta); return
            }
        }
        mostrarMovimientoActual()
    }
    private fun menuMovimiento() {
        if (!listo()) return
        val id = idMovimiento() ?: return
        if (pistas[pistaActiva].optBoolean("bloqueada",false)) { aviso("Desbloquea la capa"); return }
        val pista = movimientos[id]
        if (pista == null) { alternarMovimiento(); return }
        val n = indice
        val opciones = arrayOf("Registrar clave aquí", "Opacidad del movimiento", "Tipo de movimiento", "Eliminar clave de este fotograma", "Quitar movimiento de esta capa", "Restablecer transformación aquí", "Nuevo movimiento aquí")
        AlertDialog.Builder(contexto).setTitle("Fotogramas clave · ${pistas[pistaActiva].optString("nombre")}")
            .setItems(opciones) { _, cual ->
                if (!listo() || indice != n || idMovimiento() != id || movimientos[id] !== pista) return@setItems
                when (cual) {
                    0 -> { pista.claves[n] = pista.pose(n) ?: PoseClaveBract(); editor.modificado = true; invalidarMovimiento() }
                    1 -> {
                        val original = pista.pose(n) ?: PoseClaveBract()
                        val caja = LinearLayout(contexto).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(8)) }
                        val valor = TextView(contexto).apply { text="${original.opacidad}%" }
                        val barra = android.widget.SeekBar(contexto).apply { max=100; progress=original.opacidad }
                        caja.addView(valor); caja.addView(barra)
                        barra.setOnSeekBarChangeListener(object: android.widget.SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(s: android.widget.SeekBar?, v: Int, usuario: Boolean) { valor.text="$v%" }
                            override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
                            override fun onStopTrackingTouch(s: android.widget.SeekBar?) {}
                        })
                        AlertDialog.Builder(contexto).setTitle("Opacidad del movimiento").setView(caja).setNegativeButton("Cancelar",null)
                            .setPositiveButton("Guardar") { _,_ -> if (idMovimiento()==id && indice==n && movimientos[id]===pista) {
                                pista.claves[n]=original.copy(opacidad=barra.progress); editor.modificado=true; invalidarMovimiento()
                            }}.show()
                    }
                    2 -> {
                        val curvas = arrayOf("lineal","suave","instantaneo")
                        AlertDialog.Builder(contexto).setTitle("Movimiento de esta capa")
                            .setSingleChoiceItems(arrayOf("Lineal","Suave","Instantáneo"),curvas.indexOf(pista.curvaEn(n))) { d,i ->
                                if (movimientos[id]===pista) { val inicio=pista.origenEn(n); if (inicio == pista.origen) pista.curva=curvas[i] else pista.tramos[inicio]=curvas[i]; editor.modificado=true; invalidarMovimiento() }; d.dismiss()
                            }.setNegativeButton("Cancelar",null).show()
                    }
                    3 -> {
                        if (n in pista.origenes() && pista.claves.size > 1) { aviso("La clave inicial de un tramo conserva su dibujo de origen"); return@setItems }
                        if (pista.claves.remove(n) != null) {
                            if (pista.claves.isEmpty()) { movimientos.remove(id); quitarFuentes(id); modoMovimiento=false }
                            editor.modificado=true; invalidarMovimiento()
                        }
                    }
                    6 -> { iniciarTramoNuevo() }
                    5 -> {
                        val anterior = pista.pose(n) ?: PoseClaveBract()
                        pista.claves[n] = PoseClaveBract(opacidad=anterior.opacidad)
                        editor.modificado=true; invalidarMovimiento()
                    }
                    4 -> AlertDialog.Builder(contexto).setTitle("Quitar movimiento")
                        .setMessage("Se eliminarán las claves, pero se conservarán los dibujos originales.")
                        .setNegativeButton("Cancelar",null).setPositiveButton("Quitar") { _,_ ->
                            if (movimientos[id]===pista) { movimientos.remove(id); quitarFuentes(id); modoMovimiento=false; editor.modificado=true; invalidarMovimiento() }
                        }.show()
                }
            }.show()
    }
    private fun desplazarClaves(n: Int, eliminar: Boolean) {
        if (movimientos.isEmpty()) return
        fun desplazar(i: Int) = if (i >= n) i + (if (eliminar) -1 else 1) else i
        val borrar = ArrayList<String>()
        for ((id,pista) in movimientos) {
            val origenes = pista.origenes().sorted()
            val eliminandoOrigen = eliminar && n in origenes
            val fin = if (eliminandoOrigen) origenes.firstOrNull { it > n } ?: Int.MAX_VALUE else n
            val segmentos = java.util.TreeMap<Int,String>()
            for (inicio in origenes) if (!eliminar || inicio != n) segmentos[desplazar(inicio)] = pista.curvaEn(inicio)
            val nuevas = java.util.TreeMap<Int,PoseClaveBract>()
            for ((i,k) in pista.claves) if (!eliminar || (i != n && !(eliminandoOrigen && i in n until fin))) nuevas[desplazar(i)] = k
            if (segmentos.isEmpty() || nuevas.isEmpty()) { borrar.add(id); continue }
            pista.origen = segmentos.firstKey(); pista.curva = segmentos.remove(pista.origen) ?: "suave"
            pista.tramos.clear(); pista.tramos.putAll(segmentos)
            pista.claves.clear(); pista.claves.putAll(nuevas)
        }
        for (id in borrar) movimientos.remove(id)
        // Desplazar también las fuentes ya preparadas, sin reconstruir imágenes.
        val guardadas = fuentesMovimiento.toMap(); limpiarFuentesMovimiento()
        for ((k,b) in guardadas) if (!eliminar || k.n != n) {
            val nueva=FuenteClave(k.id,desplazar(k.n))
            if (movimientos[k.id]?.origenes()?.contains(nueva.n)==true) fuentesMovimiento[nueva]=b
        }
    }
    private fun serializarMovimientos(): JSONArray = JSONArray().apply {
        for ((id,pista) in movimientos) put(JSONObject().apply {
            put("id",id); put("origen",pista.origen); put("curva",pista.curva)
            put("tramos",JSONArray().apply { for ((n,c) in pista.tramos) put(JSONObject().put("n",n).put("curva",c)) })
            put("claves",JSONArray().apply { for ((n,pose) in pista.claves) put(pose.json().put("n",n)) })
        })
    }
    private fun cargarMovimientos(a: JSONArray?, cantidad: Int) {
        movimientos.clear(); limpiarFuentesMovimiento(); modoMovimiento=false
        if (a==null) return
        val ids=pistas.map { it.optString("id") }.toSet()
        for (i in 0 until minOf(a.length(),ids.size)) {
            val o=a.optJSONObject(i) ?: continue; val id=o.optString("id"); val origen=o.optInt("origen",-1)
            if (id !in ids || origen !in 0 until cantidad || id in movimientos) continue
            val pista=PistaMovimiento(origen,o.optString("curva","suave").takeIf { it in listOf("lineal","suave","instantaneo") } ?: "suave")
            val claves=o.optJSONArray("claves") ?: continue
            for (j in 0 until minOf(claves.length(),cantidad)) {
                val k=claves.optJSONObject(j) ?: continue; val n=k.optInt("n",-1)
                if(n in origen until cantidad) pista.claves[n]=PoseClaveBract.leer(k)
            }
            val tramos=o.optJSONArray("tramos") ?: JSONArray()
            for (j in 0 until minOf(tramos.length(),cantidad)) {
                val t=tramos.optJSONObject(j) ?: continue; val n=t.optInt("n",-1)
                if (n > origen && n < cantidad && pista.claves.containsKey(n)) pista.tramos[n]=t.optString("curva","suave").takeIf { it in listOf("lineal","suave","instantaneo") } ?: "suave"
            }
            if(pista.claves.isNotEmpty()) movimientos[id]=pista
        }
    }

    // Piel de cebolla: configuración por identidad de capa, independiente del raster editable.
    // Hasta cuatro guías visibles; caché de vistas transparentes acotada por bytes y cantidad.
    private val capasCebolla = LinkedHashSet<String>()
    private var cebollaGeneral = true
    private var cebollaAntes = 1
    private var cebollaDespues = 1
    private var cebollaAlphaAntes = 30
    private var cebollaAlphaDespues = 20
    private var cebollaColor = true
    private val botonesCebolla = ArrayList<Button>()
    private data class ClaveCebolla(val datos: String, val ids: Set<String>, val revisionActual: Long = 0L, val n: Int = -1)
    private var revisionCebollaActual = 1L
    private var idsCebollaActivas: Set<String> = emptySet()
    private data class GuiaCebolla(val clave: ClaveCebolla, val alpha: Int, val color: Int?)
    private val cacheCebolla = LinkedHashMap<ClaveCebolla, Bitmap?>(8, 0.75f, true)
    private var guiasCebolla = emptyList<GuiaCebolla>()
    private var sesionCebolla = 0L
    private var cebollaEnCurso: ClaveCebolla? = null
    private var cebollaProgramada = false
    private val ladoCebolla = 512
    private val limiteCebolla = minOf(8L * MemoriaBract.MIB, Runtime.getRuntime().maxMemory() / 32L)

    private fun guardarVistaCebolla(clave: ClaveCebolla, imagen: Bitmap?) {
        cacheCebolla[clave] = imagen
        var bytes = cacheCebolla.values.sumOf { it?.allocationByteCount?.toLong() ?: 0L }
        val necesarias = clavesCebollaNecesarias().toSet()
        while (cacheCebolla.size > 12 || bytes > limiteCebolla) {
            val descartar = cacheCebolla.keys.firstOrNull { it !in necesarias }
                ?: cacheCebolla.keys.firstOrNull { k -> guiasCebolla.none { it.clave == k } } ?: break
            bytes -= cacheCebolla.remove(descartar)?.allocationByteCount?.toLong() ?: 0L
        }
    }

    private fun fotogramaVisibleCebolla(): Int {
        return if (navegando && !confirmacionDirecta && candidato in fotogramas.indices &&
            (candidato == indice || vistasHD.getOrNull(candidato)?.let { !it.isRecycled } == true)) candidato else indice
    }

    private fun claveCebolla(n: Int, ids: Set<String>): ClaveCebolla =
        ClaveCebolla(fotogramas[n], ids, if (n == indice && datosPendientes) revisionCebollaActual else 0L, if (movimientos.isEmpty()) -1 else n)

    private fun clavesCebollaNecesarias(): List<ClaveCebolla> {
        if (!cebollaGeneral) return emptyList()
        val actuales = guiasCebolla.asReversed().map { it.clave }.distinct()
        if (idsCebollaActivas.isEmpty() || (cebollaAntes == 0 && cebollaDespues == 0) ||
            (cebollaAlphaAntes == 0 && cebollaAlphaDespues == 0) || navegando || tocandoTira || indice !in fotogramas.indices) return actuales
        // Preparar también la pose activa y las próximas posiciones. Se limita
        // el conjunto al presupuesto de memoria incluso en un lienzo cuadrado.
        val capacidad = (limiteCebolla / (ladoCebolla.toLong() * ladoCebolla * 4L)).toInt().coerceIn(1, 8)
        val claves = LinkedHashSet(actuales)
        for (d in 0..3) {
            for (n in if (d == 0) listOf(indice) else listOf(indice + d, indice - d)) {
                if (claves.size >= maxOf(capacidad, actuales.size)) return claves.toList()
                if (n in fotogramas.indices) claves.add(claveCebolla(n, idsCebollaActivas))
            }
        }
        return claves.toList()
    }

    private fun programarCebolla(demora: Long = 16L) {
        if (!cebollaGeneral) {
            principal.removeCallbacks(prepararCebolla)
            cebollaProgramada = false
            return
        }
        // No reiniciar una tarea ya programada con cada evento de scroll.
        val faltan = clavesCebollaNecesarias().any { !cacheCebolla.containsKey(it) && it != cebollaEnCurso }
        if (!faltan && cebollaEnCurso == null) {
            principal.removeCallbacks(prepararCebolla)
            cebollaProgramada = false
        } else if (!cebollaProgramada) {
            cebollaProgramada = true
            principal.postDelayed(prepararCebolla, demora)
        }
    }

    private fun publicarCebolla() {
        if (!cebollaGeneral || panel == null || enReproduccion || !lienzo.isAttachedToWindow || lienzo.windowVisibility != View.VISIBLE) {
            editor.mostrarCebolla(emptyList()); return
        }
        editor.mostrarCebolla(guiasCebolla.mapNotNull { g ->
            cacheCebolla[g.clave]?.let { VistaCebollaBract(it, g.alpha, g.color) }
        })
    }

    private fun limpiarCebolla() {
        sesionCebolla++
        cebollaEnCurso = null
        principal.removeCallbacks(prepararCebolla)
        cebollaProgramada = false
        guiasCebolla = emptyList()
        idsCebollaActivas = emptySet()
        cacheCebolla.clear()
        // No reciclar bitmaps publicados: RenderThread podría seguir utilizándolos.
        editor.mostrarCebolla(emptyList())
    }

    private fun sincronizarCebolla() {
        if (!cebollaGeneral || panel == null || enReproduccion || !lienzo.isAttachedToWindow ||
            lienzo.windowVisibility != View.VISIBLE || !formatoPistas || indice !in fotogramas.indices || capasCebolla.isEmpty()) {
            principal.removeCallbacks(prepararCebolla)
            cebollaProgramada = false
            guiasCebolla = emptyList()
            idsCebollaActivas = emptySet()
            editor.mostrarCebolla(emptyList())
            return
        }
        capasCebolla.retainAll(pistas.map { it.optString("id") }.toSet())
        val ids = pistas.filter { it.optBoolean("visible", true) && it.optInt("opacidad", 100) > 0 && it.optString("id") in capasCebolla }
            .map { it.optString("id") }.toSet()
        idsCebollaActivas = ids
        val visibles = fotogramaVisibleCebolla()
        val nuevas = ArrayList<GuiaCebolla>(4)
        if (ids.isNotEmpty()) {
            // Las guías más lejanas son más suaves; no repetir en los extremos.
            for (distancia in 2 downTo 1) {
                val anterior = visibles - distancia
                val posterior = visibles + distancia
                if (distancia <= cebollaAntes && anterior in fotogramas.indices && cebollaAlphaAntes > 0)
                    nuevas.add(GuiaCebolla(claveCebolla(anterior, ids),
                        (cebollaAlphaAntes * 255 / 100 / distancia).coerceIn(0, 255), if (cebollaColor) 0xFFD43E43.toInt() else null))
                if (distancia <= cebollaDespues && posterior in fotogramas.indices && cebollaAlphaDespues > 0)
                    nuevas.add(GuiaCebolla(claveCebolla(posterior, ids),
                        (cebollaAlphaDespues * 255 / 100 / distancia).coerceIn(0, 255), if (cebollaColor) 0xFF289A59.toInt() else null))
            }
        }
        if (guiasCebolla != nuevas) {
            // Una falta temporal de memoria puede volver a intentarse en otro fotograma.
            val it = cacheCebolla.entries.iterator()
            while (it.hasNext()) if (it.next().value == null) it.remove()
        }
        val cambiaron = guiasCebolla != nuevas
        guiasCebolla = nuevas
        publicarCebolla()
        // Llamadas repetidas de miniaturas no reinician el temporizador.
        if (cambiaron || !cebollaProgramada) programarCebolla()
    }

    private val prepararCebolla: Runnable = object : Runnable {
        override fun run() {
            cebollaProgramada = false
            if (!cebollaGeneral || panel == null || enReproduccion || !lienzo.isAttachedToWindow || lienzo.windowVisibility != View.VISIBLE) return
            if (cebollaEnCurso != null && !editor.preparandoRaster()) cebollaEnCurso = null
            val faltan = clavesCebollaNecesarias().filter { !cacheCebolla.containsKey(it) && it != cebollaEnCurso }
            if (faltan.isEmpty()) { if (cebollaEnCurso != null) programarCebolla(48L); return }
            if (dedoEnLienzo || ajustandoOpacidad || arrastreCapa != null ||
                editor.operacionImagenPendiente() || SystemClock.uptimeMillis() < aperturaHasta) {
                programarCebolla(48L); return
            }
            // Las copias RAM se leen en UI: no dependen de la cola de raster ni del disco.
            // Una guía por turno, para dejar tiempo al siguiente evento táctil.
            for (clave in faltan) {
                val esActual = indice in fotogramas.indices && clave == claveCebolla(indice, clave.ids)
                val imagen = if (esActual) editor.vistaCebollaActual(ladoCebolla, clave.ids)
                else if (clave.revisionActual == 0L) editor.vistaCebollaRAM(clave.datos, ladoCebolla, clave.ids, movimientosPara(clave.n), idsPistas())
                else null
                if (imagen != null || esActual) {
                    // Si no hay memoria para una copia activa, no insistir a cada tick.
                    guardarVistaCebolla(clave, imagen)
                    publicarCebolla()
                    programarCebolla()
                    return
                }
            }
            // Los primeros dos vecinos editables tienen prioridad. Después una guía
            // cercana puede adelantarse a la preparación de fotogramas lejanos.
            if (cebollaEnCurso != null || editor.preparandoRaster() || (vecinosPendientes && vecinosIntentados < 2)) {
                programarCebolla(32L); return
            }
            val clave = faltan.firstOrNull { it.revisionActual == 0L &&
                    (indice !in fotogramas.indices || it != claveCebolla(indice, it.ids)) }
            if (clave == null) {
                // Nunca reconstruir una pose que todavía se está editando desde JSON antiguo.
                programarCebolla(64L); return
            }
            val sesion = sesionCebolla
            cebollaEnCurso = clave
            val iniciado = try {
                editor.solicitarVistaCebolla(clave.datos, ladoCebolla, clave.ids, movimientosPara(clave.n), idsPistas()) { imagen ->
                    if (sesion == sesionCebolla) {
                        cebollaEnCurso = null
                        if (panel != null) {
                            guardarVistaCebolla(clave, imagen)
                            publicarCebolla()
                            programarCebolla()
                        }
                    }
                }
            } catch (_: OutOfMemoryError) { false } catch (_: Exception) { false }
            if (!iniciado) {
                cebollaEnCurso = null
                if (!editor.preparandoRaster()) guardarVistaCebolla(clave, null)
                programarCebolla(48L)
            } else {
                // Mientras el trabajador prepara una guía, todavía puede haber otra en RAM.
                programarCebolla()
            }
        }
    }

    private fun cambiarCebolla(p: Int) {
        if (!capasDisponibles() || !formatoPistas) return
        val id = pistas.getOrNull(p)?.optString("id") ?: return
        if (!cebollaGeneral) {
            cebollaGeneral = true
            capasCebolla.add(id)
        } else if (!capasCebolla.add(id)) capasCebolla.remove(id)
        sincronizarCebolla()
        editor.modificado = true
        actualizarBotonesCebolla()
    }

    /** Icono vectorial de cebolla, sin bitmaps ni fuentes externas. */
    private class IconoCebolla(private val activo: Boolean) : android.graphics.drawable.Drawable() {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val cuerpo = android.graphics.Path().apply {
            moveTo(12f, 5.5f); cubicTo(10f, 8f, 4f, 10f, 4f, 15.5f)
            cubicTo(4f, 20.2f, 8f, 23f, 12f, 23f)
            cubicTo(16f, 23f, 20f, 20.2f, 20f, 15.5f)
            cubicTo(20f, 10f, 14f, 8f, 12f, 5.5f); close()
        }
        private val detalles = android.graphics.Path().apply {
            moveTo(12f, 5.5f); cubicTo(10f, 4.5f, 9f, 2.5f, 9.5f, 1f)
            moveTo(12f, 5.5f); cubicTo(14f, 4f, 15f, 2.5f, 14.5f, 1f)
            moveTo(12f, 8f); cubicTo(7f, 12f, 6.8f, 18.8f, 10.7f, 21f)
            moveTo(12f, 8f); cubicTo(17f, 12f, 17.2f, 18.8f, 13.3f, 21f)
            moveTo(12f, 9f); lineTo(12f, 21f)
        }
        private var transparencia = 255
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds; val lado = minOf(b.width(), b.height()).toFloat() * 0.72f
            if (lado <= 0f) return
            p.style = android.graphics.Paint.Style.FILL
            p.color = if (activo) 0xFF56393D.toInt() else 0xFF303840.toInt(); p.alpha = transparencia
            canvas.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), lado * .3f, lado * .3f, p)
            val estado = canvas.save()
            canvas.translate(b.exactCenterX()-lado/2f, b.exactCenterY()-lado/2f)
            canvas.scale(lado/24f, lado/24f)
            if (activo) {
                p.color = 0xFF8B4E51.toInt(); p.alpha = transparencia; canvas.drawPath(cuerpo,p)
            }
            p.color = if (activo) 0xFFFF9999.toInt() else 0xFFA5ADB5.toInt()
            p.alpha = transparencia; p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 1.55f
            p.strokeCap = android.graphics.Paint.Cap.ROUND; p.strokeJoin = android.graphics.Paint.Join.ROUND
            canvas.drawPath(cuerpo,p); canvas.drawPath(detalles,p); canvas.restoreToCount(estado)
        }
        override fun setAlpha(alpha: Int) { transparencia = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { p.colorFilter = colorFilter; invalidateSelf() }
        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    private fun actualizarBotonesCebolla() {
        for ((i, b) in botonesCebolla.withIndex()) {
            val m = pistas.getOrNull(i)
            val activo = cebollaGeneral && m != null && m.optString("id") in capasCebolla
            if (b.tag != activo) {
                b.tag = activo
                b.backgroundTintList = null
                b.background = IconoCebolla(activo)
            }
            b.contentDescription = (if (activo) "Desactivar" else "Activar") + " piel de cebolla: " + (m?.optString("nombre") ?: "Capa")
            b.tooltipText = "Piel de cebolla · mantener pulsado para ajustar"
        }
    }

    private fun ajustesCebolla() {
        if (!listo() || !formatoPistas) return
        val caja = LinearLayout(contexto).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16),dp(4),dp(16),dp(8)) }
        fun barra(titulo: String, inicial: Int, maximo: Int, unidad: String): android.widget.SeekBar {
            val etiqueta = TextView(contexto).apply { text = "$titulo: $inicial$unidad"; textSize = 14f }
            caja.addView(etiqueta)
            val b = android.widget.SeekBar(contexto).apply {
                max = maximo; progress = inicial.coerceIn(0,maximo)
                contentDescription = titulo
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seek: android.widget.SeekBar?, valor: Int, usuario: Boolean) { etiqueta.text = "$titulo: $valor$unidad" }
                    override fun onStartTrackingTouch(seek: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(seek: android.widget.SeekBar?) {}
                })
            }
            caja.addView(b); return b
        }
        val general = android.widget.Switch(contexto).apply {
            text = "Piel de cebolla (general)"
            isChecked = cebollaGeneral
            contentDescription = "Mostrar u ocultar todas las guías de cebolla"
        }
        caja.addView(general)
        caja.addView(TextView(contexto).apply {
            text = "0 fotogramas desactiva ese lado. Se conservan las capas y sus ajustes."
            textSize = 12f
        })
        val antes = barra("Fotogramas anteriores", cebollaAntes, 2, "")
        val despues = barra("Fotogramas posteriores", cebollaDespues, 2, "")
        val alphaAntes = barra("Opacidad anterior", cebollaAlphaAntes, 80, "%")
        val alphaDespues = barra("Opacidad posterior", cebollaAlphaDespues, 80, "%")
        val colores = android.widget.CheckBox(contexto).apply { text = "Rojo antes · verde después"; isChecked = cebollaColor }
        caja.addView(colores)
        AlertDialog.Builder(contexto).setTitle("Piel de cebolla").setView(caja)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Aplicar") { _, _ ->
                cebollaGeneral = general.isChecked
                cebollaAntes = antes.progress; cebollaDespues = despues.progress
                cebollaAlphaAntes = alphaAntes.progress; cebollaAlphaDespues = alphaDespues.progress
                cebollaColor = colores.isChecked
                editor.modificado = true
                sincronizarCebolla()
                actualizarBotonesCebolla()
            }.show()
    }


    private fun documentoPista(texto: String): JSONObject {
        val a = JSONArray(texto)
        require(a.length() == 1) { "Formato de capas no reconocido" }
        val d = a.getJSONObject(0)
        require(d.has("activa") && d.getJSONArray("capas").optJSONObject(0)?.has("id") == true) { "Formato de capas no reconocido" }
        return d
    }
    private fun listaPista(d: JSONObject): JSONArray = d.getJSONArray("capas")
    private fun serialPista(d: JSONObject): String = JSONArray().put(d).toString()
    private fun vaciaPista(meta: JSONObject): JSONObject {
        val b = documentoPista(editor.datosFotogramaVacio()).getJSONArray("capas").getJSONObject(0)
        // El prototipo del motor conserva dimensiones y estructura de transformación.
        for (k in listOf("id", "nombre", "visible", "bloqueada", "opacidad")) if (meta.has(k)) b.put(k, meta.get(k))
        return b
    }
    private fun metaPista(c: JSONObject): JSONObject = JSONObject().apply {
        for (k in listOf("id", "nombre", "visible", "bloqueada", "opacidad")) if (c.has(k)) put(k, c.get(k))
    }
    // Un documento generado por el normalizador ya cumple esta firma de pistas.
    // Claves débiles: no retienen versiones viejas de dibujos tras una edición.
    private val firmasNormalizadas = java.util.WeakHashMap<String, String>()
    private fun firmaPistas(): String = "$pistaActiva:" + pistas.joinToString("|") { it.toString() }
    private fun normalizarPista(texto: String, porPosicion: Boolean = false): String {
        return normalizarDocumentoPista(documentoPista(texto), porPosicion)
    }
    private fun normalizarDocumentoPista(d: JSONObject, porPosicion: Boolean = false): String {
        val anterior = listaPista(d); val nuevo = JSONArray()
        val porId = if (porPosicion) emptyMap() else (0 until anterior.length())
            .mapNotNull { anterior.optJSONObject(it) }.associateBy { it.optString("id") }
        for ((p, meta) in pistas.withIndex()) {
            val c = if (porPosicion) anterior.optJSONObject(p) else porId[meta.optString("id")]
            val destino = c ?: vaciaPista(meta)
            for (k in listOf("id", "nombre", "visible", "bloqueada", "opacidad")) if (meta.has(k)) destino.put(k, meta.get(k))
            nuevo.put(destino)
        }
        d.put("capas", nuevo); d.put("activa", pistas[pistaActiva.coerceIn(pistas.indices)].getString("id"))
        val salida = serialPista(d)
        firmasNormalizadas[salida] = firmaPistas()
        return salida
    }
    private data class Normalizado(val origen: String, val firma: String, val destino: String)
    private val destinosNormalizados = LinkedHashMap<Int, Normalizado>(4, 0.75f, true)
    private fun destinoEditable(n: Int): String {
        val origen = fotogramas[n]
        if (!formatoPistas) return origen
        val firma = firmaPistas()
        // Los proyectos abiertos y los fotogramas nuevos se normalizan antes de publicarse.
        // No volver a parsear ni serializar todos los puntos al cambiar de fotograma.
        if (firmasNormalizadas[origen] == firma) return origen
        destinosNormalizados[n]?.let { if (it.origen === origen && it.firma == firma) return it.destino }
        val salida = normalizarPista(origen)
        val destino = if (salida == origen) origen else salida
        // Conservar la marca en la instancia que realmente vive en la línea de tiempo.
        firmasNormalizadas.remove(salida)
        firmasNormalizadas[destino] = firma
        if (destinosNormalizados.size >= 4) destinosNormalizados.remove(destinosNormalizados.keys.first())
        if (destino === origen || destino.length <= 1_000_000) {
            destinosNormalizados[n] = Normalizado(origen, firma, destino)
        }
        return destino
    }
    private fun documentoPistaAnterior(texto: String): JSONObject {
        val datos = JSONArray(texto)
        val ultimoFormato = datos.optJSONObject(0)?.takeIf { it.optInt("bract_capas") == 1 }
        if (ultimoFormato == null) {
            val prototipo = documentoPista(editor.datosFotogramaVacio())
            listaPista(prototipo).getJSONObject(0).put("trazos", datos)
            return prototipo
        }
        val capas = listaPista(ultimoFormato)
        require(capas.length() in 1..CapasDibujo.LIMITE_CAPAS)
        for (i in 0 until capas.length()) {
            val capa = capas.getJSONObject(i)
            if (capa.optString("id").isEmpty()) capa.put("id", java.util.UUID.randomUUID().toString())
        }
        return ultimoFormato
    }

    private fun prepararPistas(nuevos: MutableList<String>, guardadas: JSONArray?, activa: Int) {
        destinosNormalizados.clear()
        firmasNormalizadas.clear()
        pistas.clear(); miniPistas.clear(); formatoPistas = false; pistaActiva = 0
        try {
            if (guardadas != null && guardadas.length() > 0) {
                for (i in 0 until guardadas.length()) pistas.add(metaPista(guardadas.getJSONObject(i)))
            } else {
                for (texto in nuevos) {
                    val capas = listaPista(documentoPistaAnterior(texto))
                    for (p in pistas.size until capas.length()) pistas.add(metaPista(capas.getJSONObject(p)))
                }
            }
            require(pistas.isNotEmpty() && pistas.map { it.getString("id") }.distinct().size == pistas.size)
            pistaActiva = activa.coerceIn(pistas.indices)
            val convertidos = nuevos.map {
                if (guardadas == null) normalizarDocumentoPista(documentoPistaAnterior(it), porPosicion = true)
                else normalizarPista(it)
            }
            require(convertidos.sumOf { it.length.toLong() } <= maxDatos)
            for (i in nuevos.indices) nuevos[i] = convertidos[i]
            formatoPistas = true
        } catch (_: Exception) { pistas.clear(); pistaActiva = 0 }
        catch (_: OutOfMemoryError) { pistas.clear(); pistaActiva = 0 }
    }
    private fun invalidarMiniPistas() { miniPistas.clear(); for (i in celdas.indices) actualizarCelda(i) }
    private fun invalidarCompuesta(n: Int) {
        vistas[n] = null; vistasHD[n] = null; miniaturasDatos[n] = null
        miniaturasFallidas.remove(n); miniPistas.remove(n)
    }
    // Preparar primero el dibujo activo. Si falla, no se publican cambios en las demás poses.
    private fun aplicarPistas(nuevos: List<String>, destino: Int = indice, recargar: Boolean = true) {
        require(nuevos.sumOf { it.length.toLong() } <= maxDatos) { "Límite de datos de animación" }
        cancelarPreparacionVecinos(); principal.removeCallbacks(cargarVistasPendientes)
        if (recargar) editor.cambiarFotogramaRapido(fotogramas[indice], nuevos[destino])
        val anteriores = fotogramas.toList()
        fotogramas.clear(); fotogramas.addAll(nuevos)
        while (vistas.size < nuevos.size) { vistas.add(null); vistasHD.add(null); miniaturasDatos.add(null) }
        while (vistas.size > nuevos.size) { vistas.removeAt(vistas.lastIndex); vistasHD.removeAt(vistasHD.lastIndex); miniaturasDatos.removeAt(miniaturasDatos.lastIndex) }
        for (n in nuevos.indices) if (anteriores.getOrNull(n) != nuevos[n]) invalidarCompuesta(n)
        fallosVistasHD.clear(); miniPistas.clear(); datosPendientes = false; ordenActualPendiente = false
        ajustarPresupuestoHD(); activarIndice(destino, false); editor.modificado = true
        retirarMovimientosSinCapa(); programarFuentesMovimiento()
        refrescar(); programarCapas(80L); programarVistasPendientes(32L); programarVecino()
    }
    private fun idsPistas(): List<String> = pistas.map { it.getString("id") }

    private fun moverPistaCompleta(origen: Int, destino: Int) {
        if (!formatoPistas || operacionOrdenBloqueada()) return
        val antes = EstadoOrdenCapas(idsPistas(), pistas[pistaActiva].getString("id"))
        val despues = antes.mover(origen, destino) ?: return
        if (aplicarOrdenPistas(despues)) historialOrdenCapas.registrar(antes, despues)
        else aviso("No se pudo mover la capa")
    }

    private fun operacionOrdenBloqueada() =
        enReproduccion || navegando || tocandoTira || dedoEnLienzo || ajustandoOpacidad ||
            exportacionVideo != null || editor.operacionImagenPendiente()

    private fun aplicarOrdenPistas(estado: EstadoOrdenCapas): Boolean {
        if (operacionOrdenBloqueada() || estado.activa !in estado.ids) return false
        val nuevas = ordenarCapasPorId(pistas, estado.ids) { it.getString("id") } ?: return false
        val miniaturasReordenadas = ordenarCapasPorId(datosCapas, estado.ids, VistaCapaBract::id)
            ?.map { it.copy(activa = it.id == estado.activa) }
        val cambioSeleccion = pistas[pistaActiva].getString("id") != estado.activa
        if (!editor.aplicarOrdenCapas(estado)) return false

        pistas.clear()
        pistas.addAll(nuevas)
        pistaActiva = estado.ids.indexOf(estado.activa)
        ordenActualPendiente = true
        ultimoGestoCapas = SystemClock.uptimeMillis()
        destinosNormalizados.clear()
        cancelarPreparacionVecinos()
        principal.removeCallbacks(actualizarMiniatura)
        principal.removeCallbacks(guardarEnReposo)
        // Las vistas compuestas anteriores no son válidas; conservar las miniaturas de capas reutilizables.
        sesionVistas++
        leyendoMiniaturas = false
        codificandoMiniaturas = false
        for (n in fotogramas.indices) {
            vistas[n] = null
            vistasHD[n] = null
            miniaturasDatos[n] = null
        }
        fallosVistasHD.clear()
        miniaturasFallidas.clear()
        vistaPendiente = true
        if (cambioSeleccion) miniPistas.clear()
        limpiarCebolla()
        provisionalMovimiento = null
        mostrarMovimientoActual()
        actualizarTituloPista()
        if (miniaturasReordenadas != null && miniaturasReordenadas.isNotEmpty()) {
            mostrarCapas(miniaturasReordenadas)
        } else programarCapas(0L)
        if (cambioSeleccion) {
            // Actualizar solo las celdas que se preparan o vuelven a mostrarse.
            actualizarCelda(indice)
        }
        if (datosPendientes) principal.postDelayed(guardarEnReposo, 650L)
        programarVistasPendientes(650L)
        return true
    }
    private fun crearPistaCompleta() {
        if (!listo()) return
        if (!formatoPistas) { aviso("No se reconoce el formato de capas del proyecto"); return }
        if (pistas.size >= CapasDibujo.LIMITE_CAPAS) { aviso("Límite de seguridad: ${CapasDibujo.LIMITE_CAPAS} capas"); return }
        val anteriores = pistas.toList(); val activaAnterior = pistaActiva
        try {
            capturarActual(false)
            val meta = metaPista(documentoPista(editor.datosFotogramaVacio()).getJSONArray("capas").getJSONObject(0))
            meta.put("id", java.util.UUID.randomUUID().toString())
            var numero = 1
            while (pistas.any { it.optString("nombre") == "Capa $numero" }) numero++
            meta.put("nombre", "Capa $numero")
            meta.put("visible", true); meta.put("bloqueada", false); meta.put("opacidad", 100)
            pistaActiva = (pistaActiva + 1).coerceAtMost(pistas.size)
            pistas.add(pistaActiva, meta)
            aplicarPistas(fotogramas.map { normalizarPista(it) })
            actualizarTituloPista()
        } catch (e: Exception) {
            pistas.clear(); pistas.addAll(anteriores); pistaActiva = activaAnterior
            aviso(e.message ?: "No se pudo crear la capa")
        } catch (_: OutOfMemoryError) {
            pistas.clear(); pistas.addAll(anteriores); pistaActiva = activaAnterior
            aviso("Memoria insuficiente para crear otra capa")
        }
    }

    private fun seleccionarPistaCompleta(p: Int) {
        if (!formatoPistas) { editor.elegirCapa(p); return }
        if (p !in pistas.indices || p == pistaActiva) return
        try {
            if (!editor.elegirPistaSilenciosa(p)) return
            pistaActiva = p
            ordenActualPendiente = true
            editor.modificado = true
            ultimoGestoCapas = SystemClock.uptimeMillis()
            invalidarMiniPistas()
            programarVistasPendientes(650L)
            if (datosCapas.size == pistas.size) mostrarCapas(datosCapas.mapIndexed { i, capa -> capa.copy(activa = i == p) })
            else programarCapas(0L)
            actualizarTituloPista(); provisionalMovimiento=null; mostrarMovimientoActual()
        } catch (_: Exception) { aviso("No se pudo seleccionar la capa") }
        catch (_: OutOfMemoryError) { aviso("Memoria insuficiente") }
    }
    private fun actualizarTituloPista() {
        tituloPista?.text = if (formatoPistas) "Animación: " + pistas.getOrNull(pistaActiva)?.optString("nombre", "Capa") else "Animación · formato anterior"
    }
    // Importar o crear una capa mediante el motor: agregar su identidad al proyecto.
    private fun recibirDatosPista(datos: JSONArray): String {
        if (!formatoPistas) return datos.toString()
        require(datos.length() == 1) { "Formato de capas no reconocido" }
        val d = datos.getJSONObject(0); val cs = listaPista(d)
        require(d.has("activa") && cs.optJSONObject(0)?.has("id") == true) { "Formato de capas no reconocido" }
        val idActivo = d.optString("activa")
        val seleccionAnterior = pistaActiva
        val cantidadAnterior = pistas.size
        for (i in 0 until cs.length()) {
            val c = cs.getJSONObject(i); val id = c.getString("id")
            if (pistas.none { it.optString("id") == id }) pistas.add(i.coerceAtMost(pistas.size), metaPista(c))
        }
        pistaActiva = pistas.indexOfFirst { it.optString("id") == idActivo }.takeIf { it >= 0 } ?: pistaActiva
        if (cantidadAnterior != pistas.size) {
            for (n in fotogramas.indices) if (n != indice) {
                val nuevo = normalizarPista(fotogramas[n])
                if (nuevo != fotogramas[n]) { fotogramas[n] = nuevo; invalidarCompuesta(n) }
            }
        }
        if (seleccionAnterior != pistaActiva || cantidadAnterior != pistas.size) invalidarMiniPistas()
        return normalizarDocumentoPista(d)
    }
    private fun datosSoloPista(n: Int): JSONArray {
        val d = documentoPista(fotogramas[n]); val id = pistas[pistaActiva].getString("id")
        val cs = listaPista(d)
        val c = (0 until cs.length()).mapNotNull { cs.optJSONObject(it) }.firstOrNull { it.optString("id") == id } ?: vaciaPista(pistas[pistaActiva])
        d.put("capas", JSONArray().put(c)); d.put("activa", id); return JSONArray().put(d)
    }
    private fun prepararMiniPista(): Boolean {
        if (!formatoPistas || pistas.size <= 1) return false
        val n = ordenMiniaturas().firstOrNull { !miniPistas.containsKey(it) } ?: return false
        val datos = fotogramas[n]; val p = pistaActiva; val sesion = sesionVistas
        if (n == indice) {
            miniPistas[n] = editor.miniaturaCapaActual(p); actualizarCelda(n); return true
        }
        val iniciado = editor.solicitarVistaGuardada(datos, 96, pistas[p].getString("id"), false, movimientosPara(n)) { b ->
            if (sesion != sesionVistas || panel == null || fotogramas.getOrNull(n) != datos || pistaActiva != p || n == indice) return@solicitarVistaGuardada
            miniPistas[n] = b; actualizarCelda(n)
        }
        if (!iniciado && !editor.preparandoRaster()) miniPistas[n] = null
        return true
    }
    private fun modificarMetaPista(p: Int, nombre: String? = null, visible: Boolean? = null,
                                   bloqueo: Boolean? = null, opacidad: Int? = null) {
        if (!formatoPistas || p !in pistas.indices || !listo()) return
        val anterior = JSONObject(pistas[p].toString())
        try {
            capturarActual(false, false)
            val m = JSONObject(pistas[p].toString())
            nombre?.let { m.put("nombre", it.trim().take(60).ifBlank { anterior.optString("nombre") }) }
            visible?.let { m.put("visible", it) }
            bloqueo?.let { m.put("bloqueada", it) }
            opacidad?.let { m.put("opacidad", it.coerceIn(0,100)) }
            if (m.toString() == anterior.toString()) return
            pistas[p] = m
            val nuevos = fotogramas.map { normalizarPista(it) }
            require(nuevos.sumOf { it.length.toLong() } <= maxDatos)
            check(editor.aplicarMetaCapa(p, m.optString("nombre"), m.optBoolean("visible",true),
                m.optBoolean("bloqueada",false), m.optInt("opacidad",100)))
            aplicarPistas(nuevos, recargar = false)
            actualizarTituloPista()
        } catch (_: Exception) {
            pistas[p] = anterior
            editor.aplicarMetaCapa(p, anterior.optString("nombre"), anterior.optBoolean("visible",true),
                anterior.optBoolean("bloqueada",false), anterior.optInt("opacidad",100))
            aviso("No se pudieron aplicar las propiedades")
        } catch (_: OutOfMemoryError) {
            pistas[p] = anterior
            editor.aplicarMetaCapa(p, anterior.optString("nombre"), anterior.optBoolean("visible",true),
                anterior.optBoolean("bloqueada",false), anterior.optInt("opacidad",100))
            aviso("Memoria insuficiente")
        }
        finally { programarCapas(0L) }
    }

    private fun eliminarPistaCompleta(p: Int) {
        if (!formatoPistas || !listo() || p !in pistas.indices) return
        if (pistas.size <= 1) { aviso("Debe quedar una capa para dibujar"); return }
        if (pistas[p].optBoolean("bloqueada",false)) { aviso("Desbloquea la capa antes de eliminarla"); return }
        val id = pistas[p].optString("id")
        val nombre = pistas[p].optString("nombre")
        AlertDialog.Builder(contexto).setTitle("Eliminar $nombre")
            .setMessage("Se eliminarán todos los fotogramas de esta capa. Las otras animaciones se conservan.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Eliminar") { _, _ ->
                if (!listo()) return@setPositiveButton
                val pos = pistas.indexOfFirst { it.optString("id") == id }
                if (pos < 0 || pistas.size <= 1 || pistas[pos].optBoolean("bloqueada",false)) return@setPositiveButton
                val anteriores = pistas.toList(); val activaAnterior = pistaActiva
                try {
                    capturarActual(false, false)
                    val seleccion = pistas[pistaActiva].optString("id")
                    pistas.removeAt(pos)
                    pistaActiva = pistas.indexOfFirst { it.optString("id") == seleccion }.takeIf { it >= 0 }
                        ?: pos.coerceAtMost(pistas.lastIndex)
                    aplicarPistas(fotogramas.map { normalizarPista(it) })
                } catch (_: Exception) { pistas.clear(); pistas.addAll(anteriores); pistaActiva = activaAnterior; aviso("No se pudo eliminar la capa") }
                catch (_: OutOfMemoryError) { pistas.clear(); pistas.addAll(anteriores); pistaActiva = activaAnterior; aviso("Memoria insuficiente") }
            }.show()
    }

    private fun eliminarPistasVacias() {
        if (!formatoPistas || !listo() || pistas.size <= 1) return
        try {
            capturarActual(false, false)
            val ocupadas = HashSet<String>()
            for (f in fotogramas) {
                val cs = listaPista(documentoPista(f))
                for (i in 0 until cs.length()) {
                    val c = cs.getJSONObject(i)
                    // Si el contenido es desconocido, conservarlo por seguridad.
                    val trazos = c.optJSONArray("trazos")
                    if (trazos == null || trazos.length() > 0) ocupadas.add(c.getString("id"))
                }
            }
            ocupadas.addAll(tramosObjeto.values.map { it.capa })
            val elegida = pistas[pistaActiva].getString("id")
            val quitar = pistas.filter { it.getString("id") !in ocupadas && !it.optBoolean("bloqueada", false) }
                .map { it.getString("id") }.toMutableSet()
            if (quitar.size == pistas.size) quitar.remove(elegida)
            if (quitar.isEmpty()) { aviso("No hay capas vacías que eliminar"); return }
            val firma = firmaPistas()
            val originales = fotogramas.toList()
            AlertDialog.Builder(contexto).setTitle("Eliminar capas vacías")
                .setMessage("Se quitarán ${quitar.size} capas sin dibujos en ningún fotograma. Las capas con dibujos y las bloqueadas se conservan.")
                .setNegativeButton("Cancelar", null).setPositiveButton("Eliminar") { _, _ ->
                    if (!listo() || firma != firmaPistas() || datosPendientes || originales != fotogramas) {
                        aviso("La animación cambió. Vuelve a comprobar las capas vacías."); return@setPositiveButton
                    }
                    val anteriores = pistas.toList(); val activaAnterior = pistaActiva
                    try {
                        pistas.removeAll { it.getString("id") in quitar }
                        pistaActiva = pistas.indexOfFirst { it.getString("id") == elegida }.takeIf { it >= 0 }
                            ?: activaAnterior.coerceAtMost(pistas.lastIndex)
                        aplicarPistas(fotogramas.map { normalizarPista(it) })
                    } catch (_: Exception) { pistas.clear(); pistas.addAll(anteriores); pistaActiva = activaAnterior; aviso("No se pudieron eliminar las capas") }
                    catch (_: OutOfMemoryError) { pistas.clear(); pistas.addAll(anteriores); pistaActiva = activaAnterior; aviso("Memoria insuficiente") }
                }.show()
        } catch (_: Exception) { aviso("No se pudieron comprobar las capas vacías") }
        catch (_: OutOfMemoryError) { aviso("Memoria insuficiente") }
    }

    private fun menuCapas() {
        if (!formatoPistas || !listo()) return
        val opciones = mutableListOf<Pair<String, () -> Unit>>(
            "Renombrar capa" to ::propiedadesPista,
            "Eliminar capa seleccionada" to { eliminarPistaCompleta(pistaActiva) },
            "Eliminar capas vacías" to ::eliminarPistasVacias,
            "Ajustes de piel de cebolla" to ::ajustesCebolla
        )
        if (historialOrdenCapas.deshacerDisponible(idsPistas())) {
            opciones.add("Deshacer orden de capas" to { historialOrdenCapas.recorrer(idsPistas(), false, ::aplicarOrdenPistas) })
        }
        if (historialOrdenCapas.rehacerDisponible(idsPistas())) {
            opciones.add("Rehacer orden de capas" to { historialOrdenCapas.recorrer(idsPistas(), true, ::aplicarOrdenPistas) })
        }
        AlertDialog.Builder(contexto).setTitle("Capas de animación")
            .setItems(opciones.map { it.first }.toTypedArray()) { _, n -> opciones[n].second() }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun propiedadesPista() {
        if (!formatoPistas || !listo()) return
        val p = pistaActiva; val id = pistas[p].optString("id")
        val caja = LinearLayout(contexto).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16),dp(8),dp(16),dp(8)) }
        val nombre = android.widget.EditText(contexto).apply { setText(pistas[p].optString("nombre")); hint = "Nombre"; setSingleLine(true) }
        caja.addView(nombre)
        AlertDialog.Builder(contexto).setTitle("Propiedades de la capa").setView(caja)
            .setNegativeButton("Cancelar",null)
            .setNeutralButton("Eliminar capa") { _, _ -> eliminarPistaCompleta(pistas.indexOfFirst { it.optString("id") == id }) }
            .setPositiveButton("Guardar") { _, _ -> modificarMetaPista(pistas.indexOfFirst { it.optString("id") == id }, nombre = nombre.text.toString()) }.show()
    }
    fun abrirPanelDeAnimaciones(): Boolean { if (!formatoPistas || panelCapas == null) return false; mostrarPanelCapas(true); return true }


    private fun marcarDestinoCapa(destino: Int) {
        if (destinoCapa == destino) return
        tarjetasCapas.getOrNull(destinoCapa)?.foreground = null
        destinoCapa = destino
        val origen = arrastreCapa?.origen ?: return
        if (origen == destino) return
        tarjetasCapas.getOrNull(destino)?.foreground = android.graphics.drawable.LayerDrawable(
            arrayOf(android.graphics.drawable.ColorDrawable(gris))
        ).apply {
            setLayerHeight(0, dp(2))
            setLayerGravity(0, (if (destino > origen) Gravity.TOP else Gravity.BOTTOM) or Gravity.FILL_HORIZONTAL)
        }
    }

    private fun destinoPorPosicion(y: Float): Int {
        val scroll = scrollCapas ?: return -1
        if (tarjetasCapas.isEmpty()) return -1
        val visible = ((y + scroll.scrollY) / pasoTarjetaCapaUI()).toInt()
        return tarjetasCapas.lastIndex - visible.coerceIn(tarjetasCapas.indices)
    }

    private val avanzarArrastreCapa = object : Runnable {
        @androidx.annotation.MainThread
        override fun run() {
            val scroll = scrollCapas ?: return
            if (arrastreCapa == null || !sobreCapas) return
            val borde = minOf(dp(30), scroll.height / 3).coerceAtLeast(1)
            val intensidad = when {
                posicionArrastre < borde -> (posicionArrastre - borde) / borde
                posicionArrastre > scroll.height - borde -> (posicionArrastre - scroll.height + borde) / borde
                else -> 0f
            }.coerceIn(-1f, 1f)
            val ahora = SystemClock.uptimeMillis()
            val ms = (ahora - ultimoAvanceCapa).coerceIn(8L, 32L)
            ultimoAvanceCapa = ahora
            val paso = (dp(430) * intensidad * ms / 1000f).roundToInt()
            if (paso != 0) {
                scroll.scrollBy(0, paso)
                marcarDestinoCapa(destinoPorPosicion(posicionArrastre))
            }
            scroll.postOnAnimation(this)
        }
    }

    private fun terminarArrastreCapa() {
        scrollCapas?.removeCallbacks(avanzarArrastreCapa)
        tarjetasCapas.getOrNull(arrastreCapa?.origen ?: -1)?.alpha = 1f
        marcarDestinoCapa(-1)
        arrastreCapa = null; sobreCapas = false
        ultimoGestoCapas = SystemClock.uptimeMillis()
        controlesCapas()
        if (datosPendientes) {
            principal.removeCallbacks(guardarEnReposo)
            principal.postDelayed(guardarEnReposo, 650L)
        }
    }

    private fun iniciarArrastreCapa(v: View, origen: Int): Boolean {
        if (!capasDisponibles() || datosCapas.size < 2 || !v.isAttachedToWindow) return false
        val arrastre = ArrastreCapa(indice, origen)
        arrastreCapa = arrastre
        val tarjeta = tarjetasCapas[origen]
        val clip = android.content.ClipData.newPlainText("Capa", "")
        val iniciado = v.startDragAndDrop(clip, View.DragShadowBuilder(tarjeta), arrastre, 0)
        if (!iniciado) terminarArrastreCapa()
        else {
            principal.removeCallbacks(actualizarCapas)
            principal.removeCallbacks(actualizarMiniatura)
            principal.removeCallbacks(guardarEnReposo)
            cancelarPreparacionVecinos()
            principal.removeCallbacks(cargarVistasPendientes)
            tarjeta.alpha = 0.55f
        }
        return iniciado
    }

    private fun eventoArrastreCapa(e: android.view.DragEvent): Boolean {
        val arrastre = e.localState as? ArrastreCapa ?: return false
        if (e.action == android.view.DragEvent.ACTION_DRAG_ENDED) {
            if (arrastreCapa === arrastre) {
                terminarArrastreCapa()
                if (datosPendientes) programarCapas(650L)
                programarVistasPendientes(650L)
            }
            return true
        }
        if (arrastreCapa !== arrastre || arrastre.fotograma != indice || enReproduccion || navegando) return false
        when (e.action) {
            android.view.DragEvent.ACTION_DRAG_STARTED -> return true
            android.view.DragEvent.ACTION_DRAG_ENTERED, android.view.DragEvent.ACTION_DRAG_LOCATION -> {
                posicionArrastre = e.y
                marcarDestinoCapa(destinoPorPosicion(e.y))
                if (!sobreCapas) {
                    sobreCapas = true
                    ultimoAvanceCapa = SystemClock.uptimeMillis()
                    scrollCapas?.postOnAnimation(avanzarArrastreCapa)
                }
            }
            android.view.DragEvent.ACTION_DRAG_EXITED -> {
                sobreCapas = false
                scrollCapas?.removeCallbacks(avanzarArrastreCapa)
                marcarDestinoCapa(-1)
            }
            android.view.DragEvent.ACTION_DROP -> {
                val destino = destinoPorPosicion(e.y)
                if (destino !in datosCapas.indices || editor.operacionImagenPendiente()) return false
                terminarArrastreCapa()
                if (destino != arrastre.origen) {
                    if (formatoPistas) moverPistaCompleta(arrastre.origen, destino)
                    else editor.reordenarCapaDesdeTira(arrastre.origen, destino)
                } else if (datosPendientes) programarCapas(650L)
            }
        }
        return true
    }

    private val actualizarCapas: Runnable = object : Runnable {
        @androidx.annotation.MainThread
        override fun run() {
            if (!capasDesplegadas || tiraCapas == null || !lienzo.isAttachedToWindow) return
            if (enReproduccion || arrastreCapa != null || ajustandoOpacidad) return
            if (navegando || tocandoTira || dedoEnLienzo || editor.operacionImagenPendiente()) {
                principal.postDelayed(this, 120L)
                return
            }
            mostrarCapas()
        }
    }

    private fun programarCapas(espera: Long = 160L) {
        principal.removeCallbacks(actualizarCapas)
        if (capasDesplegadas && tiraCapas != null && !enReproduccion) {
            val inicio = (aperturaHasta - SystemClock.uptimeMillis()).coerceAtLeast(0L)
            principal.postDelayed(actualizarCapas, maxOf(espera, inicio))
        }
    }

    private fun capasDisponibles(): Boolean = capasDesplegadas && panel != null && !enReproduccion &&
            !navegando && !tocandoTira && arrastreCapa == null && capasFotograma == indice && !editor.operacionImagenPendiente()

    private fun ejecutarCapa(accion: () -> Unit) {
        if (!capasDisponibles()) return
        accion()
    }

    private fun mostrarPanelCapas(abrir: Boolean) {
        val contenedor = panelCapas ?: return
        if (capasDesplegadas == abrir || arrastreCapa != null) return
        capasDesplegadas = abrir
        if (!abrir) {
            ajustandoOpacidad = false
            editor.previsualizarOpacidadCapa(-1, null)
        }
        contenedor.visibility = if (abrir) View.VISIBLE else View.GONE
        asaCapas?.text = if (abrir) "⌄" else "⌃"
        asaCapas?.contentDescription = if (abrir) "Ocultar capas" else "Mostrar capas"
        principal.removeCallbacks(actualizarCapas)
        if (abrir) {
            // Nunca mostrar capas de un fotograma anterior.
            capasFotograma = -1
            scrollCapas?.visibility = View.GONE
            controlesCapas()
            programarCapas(0L)
        } else {
            // El panel cerrado no necesita miniaturas ni trabajo de dibujo.
            for (imagen in imagenesCapas) imagen.setImageDrawable(null)
            datosCapas = emptyList()
            capasFotograma = -1
            controlesCapas()
        }
    }

    private fun montarCapas(destino: LinearLayout) {
        capasDesplegadas = false
        val asa = TextView(contexto).apply {
            text = "⌃"; textSize = 18f; gravity = Gravity.CENTER
            setTextColor(gris); contentDescription = "Mostrar capas"
            setBackgroundColor(fondo)
            setOnClickListener { mostrarPanelCapas(!capasDesplegadas) }
            var yInicial = 0f
            var xInicial = 0f
            val umbral = android.view.ViewConfiguration.get(contexto).scaledTouchSlop
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        yInicial = e.rawY; xInicial = e.rawX
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> true
                    MotionEvent.ACTION_UP -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        val dy = e.rawY - yInicial
                        val dx = e.rawX - xInicial
                        if (kotlin.math.abs(dy) >= umbral && kotlin.math.abs(dy) > kotlin.math.abs(dx))
                            mostrarPanelCapas(dy < 0f)
                        else if (kotlin.math.abs(dy) < umbral && kotlin.math.abs(dx) < umbral)
                            v.performClick()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false); true
                    }
                    else -> true
                }
            }
        }
        asaCapas = asa
        destino.addView(asa, LinearLayout.LayoutParams(-1, dp(20)))
        val contenedor = LinearLayout(contexto).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        panelCapas = contenedor
        destino.addView(contenedor, LinearLayout.LayoutParams(-1, -2))
        val encabezado = fila()
        etiquetaCapas = TextView(contexto).apply {
            text = "Capas · frente arriba"; textSize = 10f; setTextColor(gris)
            maxLines = 1; gravity = Gravity.CENTER_VERTICAL
        }
        encabezado.addView(requireNotNull(etiquetaCapas), LinearLayout.LayoutParams(0, dp(30), 1f))
        fun control(texto: String, descripcion: String, accion: () -> Unit): Button {
            val b = boton(texto, descripcion, accion)
            encabezado.addView(b, LinearLayout.LayoutParams(dp(38), dp(30)).apply { marginEnd = dp(2) })
            return b
        }
        crearCapa = control("+", "Nueva capa") { ejecutarCapa {
            if (formatoPistas) crearPistaCompleta()
            else editor.nuevaCapaDesdeTira()
        } }
        capaAnterior = control("↓", "Mover capa hacia el fondo") { ejecutarCapa { if (formatoPistas) moverPistaCompleta(pistaActiva, pistaActiva - 1) else editor.moverCapaDesdeTira(-1) } }
        capaSiguiente = control("↑", "Mover capa hacia el frente") { ejecutarCapa { if (formatoPistas) moverPistaCompleta(pistaActiva, pistaActiva + 1) else editor.moverCapaDesdeTira(1) } }
        ajustesCapas = control("⋯", "Ajustes de capas") { ejecutarCapa { menuCapas() } }
        contenedor.addView(encabezado)
        tiraCapas = LinearLayout(contexto).apply {
            orientation = LinearLayout.VERTICAL
            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        scrollCapas = DesplazamientoCapas(contexto, gris).apply {
            isFillViewport = false
            contentDescription = "Capas. Toca para seleccionar, desliza para recorrer o mantén pulsado para reordenar."
            alContacto = { tocando ->
                tocandoCapas = tocando
                ultimoGestoCapas = SystemClock.uptimeMillis()
            }
            setOnScrollChangeListener { _, _, _, _, _ -> ultimoGestoCapas = SystemClock.uptimeMillis() }
            setOnDragListener { _, evento -> eventoArrastreCapa(evento) }
            visibility = View.GONE
            addView(requireNotNull(tiraCapas), FrameLayout.LayoutParams(-1, -2))
        }
        contenedor.addView(requireNotNull(scrollCapas), LinearLayout.LayoutParams(-1, pasoTarjetaCapaUI() * 2))
    }

    private fun controlesCapas() {
        val habilitado = capasDisponibles()
        val activa = datosCapas.indexOfFirst { it.activa }
        crearCapa?.isEnabled = habilitado && (!formatoPistas || pistas.size < CapasDibujo.LIMITE_CAPAS)
        ajustesCapas?.isEnabled = habilitado
        capaAnterior?.isEnabled = habilitado && activa > 0
        capaSiguiente?.isEnabled = habilitado && activa >= 0 && activa < datosCapas.lastIndex
        for (tarjeta in tarjetasCapas) tarjeta.isEnabled = habilitado
        for (ojo in ojosCapas) ojo.isEnabled = habilitado && formatoPistas
        for (candado in candadosCapas) candado.isEnabled = habilitado && formatoPistas
        for (barra in opacidadesCapas) barra.isEnabled = habilitado && formatoPistas
        for (b in botonesCebolla) b.isEnabled = habilitado && formatoPistas
    }

    private fun mostrarCapas(instantanea: List<VistaCapaBract>? = null) {
        val fila = tiraCapas ?: return
        val nuevas = instantanea ?: try { editor.vistasCapas() }
        catch (_: OutOfMemoryError) { return }
        catch (_: Exception) { return }
        val cambioFotograma = capasFotograma != indice
        val anteriores = datosCapas
        val reconstruir = tarjetasCapas.size != nuevas.size
        capasFotograma = indice
        datosCapas = nuevas
        actualizarTituloPista()
        if (reconstruir) {
            fila.removeAllViews()
            tarjetasCapas.clear(); imagenesCapas.clear(); nombresCapas.clear()
            ojosCapas.clear(); candadosCapas.clear(); opacidadesCapas.clear(); porcentajesCapas.clear(); ajustandoOpacidad = false; botonesCebolla.clear()
            for (i in nuevas.indices) {
                val imagen = ImageView(contexto).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setBackgroundColor(Color.parseColor("#20262D"))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                val nombre = TextView(contexto).apply {
                    textSize = 10f; gravity = Gravity.START or Gravity.CENTER_VERTICAL; maxLines = 1
                    setPadding(dp(3), 0, dp(2), 0)
                    ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(blanco)
                }
                val porcentaje = TextView(contexto).apply { textSize = 10f; setTextColor(blanco); gravity = Gravity.CENTER }
                val barra = android.widget.SeekBar(contexto).apply {
                    max = 100; progress = nuevas[i].opacidad
                    setPadding(dp(7), 0, dp(7), 0)
                    progressTintList = android.content.res.ColorStateList.valueOf(acento)
                    thumbTintList = android.content.res.ColorStateList.valueOf(acento)
                    contentDescription = "Opacidad de ${nuevas[i].nombre}"
                    // El ScrollView no debe quedarse con el gesto de esta barra.
                    setOnTouchListener { v, e ->
                        when (e.actionMasked) {
                            MotionEvent.ACTION_DOWN -> v.parent?.requestDisallowInterceptTouchEvent(true)
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        false
                    }
                    setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                        private var idAjuste: String? = null
                        private var fotogramaAjuste = -1
                        private var ultimoValor = 100
                        override fun onStartTrackingTouch(bar: android.widget.SeekBar?) {
                            if (!capasDisponibles()) return
                            idAjuste = pistas.getOrNull(i)?.optString("id")
                            if (idAjuste == null) return
                            fotogramaAjuste = indice
                            ultimoValor = bar?.progress ?: progress
                            ajustandoOpacidad = true
                            principal.removeCallbacks(actualizarCapas)
                            bar?.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        override fun onProgressChanged(bar: android.widget.SeekBar?, valor: Int, usuario: Boolean) {
                            porcentaje.text = "$valor%"
                            if (!usuario) return
                            if (ajustandoOpacidad && idAjuste != null && fotogramaAjuste == indice &&
                                pistas.getOrNull(i)?.optString("id") == idAjuste) {
                                ultimoValor = valor
                                // Vista provisional: no serializa, no altera las demás capas.
                                editor.previsualizarOpacidadCapa(i, valor)
                            } else if (!ajustandoOpacidad && capasDisponibles()) {
                                modificarMetaPista(i, opacidad = valor)
                            }
                        }
                        override fun onStopTrackingTouch(bar: android.widget.SeekBar?) {
                            val id = idAjuste
                            val mismo = id != null && fotogramaAjuste == indice &&
                                    pistas.getOrNull(i)?.optString("id") == id
                            val valor = bar?.progress ?: ultimoValor
                            idAjuste = null; fotogramaAjuste = -1
                            ajustandoOpacidad = false
                            bar?.parent?.requestDisallowInterceptTouchEvent(false)
                            editor.previsualizarOpacidadCapa(-1, null)
                            if (mismo && !enReproduccion && !navegando && !tocandoTira &&
                                arrastreCapa == null && !editor.operacionImagenPendiente()) {
                                // Confirmar por identidad, incluso si se programó refrescar el panel.
                                modificarMetaPista(i, opacidad = valor)
                            }
                            programarCapas(0L)
                        }
                    })
                }
                val ojo = PanelCapas.iconoCapa(contexto, true, nuevas[i].visible)
                val candado = PanelCapas.iconoCapa(contexto, false, nuevas[i].bloqueada)
                // Usar los botones ya devueltos por PanelCapas, sin inferir un tipo común.
                ojo.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE)
                candado.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE)
                ojo.setPadding(dp(2), dp(2), dp(2), dp(2))
                candado.setPadding(dp(2), dp(2), dp(2), dp(2))
                ojo.tag = nuevas[i].visible; candado.tag = nuevas[i].bloqueada
                ojo.setOnClickListener { ejecutarCapa { datosCapas.getOrNull(i)?.let { modificarMetaPista(i, visible = !it.visible) } } }
                candado.setOnClickListener { ejecutarCapa { datosCapas.getOrNull(i)?.let { modificarMetaPista(i, bloqueo = !it.bloqueada) } } }
                val cebolla = boton("", "Piel de cebolla") { cambiarCebolla(i) }.apply {
                    backgroundTintList = null; background = IconoCebolla(false); tag = false; setPadding(0,0,0,0)
                    setOnLongClickListener { if (capasDisponibles()) ajustesCebolla(); true }
                }
                val tarjeta = LinearLayout(contexto).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(4), dp(1), dp(4), dp(1))
                    background = android.graphics.drawable.StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_selected), superficie(acento))
                        addState(intArrayOf(), superficie(acero))
                    }
                    // Una sola fila por capa: los controles conservan sus listeners.
                    val superior = LinearLayout(contexto).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                    val asa = TextView(contexto).apply { text = "☰"; textSize = 12f; setTextColor(gris); gravity = Gravity.CENTER; contentDescription = "Arrastrar capa" }
                    asa.setOnClickListener { ejecutarCapa { seleccionarPistaCompleta(i) } }
                    asa.setOnLongClickListener { iniciarArrastreCapa(this, i) }
                    superior.addView(asa, LinearLayout.LayoutParams(dp(20), -1))
                    superior.addView(imagen, LinearLayout.LayoutParams(dp(24), dp(24)))
                    superior.addView(nombre, LinearLayout.LayoutParams(0, -1, 1f))
                    superior.addView(barra, LinearLayout.LayoutParams(0, -1, 1.25f))
                    superior.addView(porcentaje, LinearLayout.LayoutParams(dp(32), -1))
                    superior.addView(cebolla, LinearLayout.LayoutParams(dp(34), -1))
                    superior.addView(ojo, LinearLayout.LayoutParams(dp(34), -1))
                    superior.addView(candado, LinearLayout.LayoutParams(dp(34), -1))
                    addView(superior, LinearLayout.LayoutParams(-1, -1))
                    setOnClickListener { ejecutarCapa { seleccionarPistaCompleta(i) } }
                    setOnLongClickListener { v -> iniciarArrastreCapa(v, i) }
                    isFocusable = false; isFocusableInTouchMode = false
                }
                fila.addView(tarjeta, 0, LinearLayout.LayoutParams(-1, altoTarjetaCapaUI()).apply { bottomMargin = dp(2) })
                botonesCebolla.add(cebolla); ojosCapas.add(ojo); candadosCapas.add(candado); opacidadesCapas.add(barra); porcentajesCapas.add(porcentaje)
                tarjetasCapas.add(tarjeta); imagenesCapas.add(imagen); nombresCapas.add(nombre)
            }
        }
        scrollCapas?.layoutParams?.let { p ->
            val altura = nuevas.size.coerceIn(1, 2) * pasoTarjetaCapaUI()
            if (p.height != altura) { p.height = altura; scrollCapas?.layoutParams = p }
        }
        for (i in nuevas.indices) {
            val capa = nuevas[i]
            if (!reconstruir && anteriores.getOrNull(i) == capa) continue
            tarjetasCapas[i].isSelected = capa.activa
            tarjetasCapas[i].contentDescription = "Capa ${i + 1}: ${capa.nombre}" +
                    (if (capa.visible) "" else ", oculta") + (if (capa.bloqueada) ", bloqueada" else "")
            nombresCapas[i].text = (if (capa.bloqueada) "▣ " else "") + capa.nombre
            imagenesCapas[i].setImageBitmap(capa.imagen)
            imagenesCapas[i].alpha = if (capa.visible) 1f else 0.35f
            fun actualizarIcono(b: android.widget.ImageButton, ojo: Boolean, valor: Boolean) {
                if (b.tag == valor) return
                val nuevo = PanelCapas.iconoCapa(contexto, ojo, valor)
                b.setImageDrawable(nuevo.drawable); b.contentDescription = nuevo.contentDescription
                b.tooltipText = nuevo.tooltipText; b.tag = valor
            }
            actualizarIcono(ojosCapas[i], true, capa.visible)
            actualizarIcono(candadosCapas[i], false, capa.bloqueada)
            opacidadesCapas[i].contentDescription = "Opacidad de ${capa.nombre}"
            opacidadesCapas[i].progress = capa.opacidad
            porcentajesCapas[i].text = "${capa.opacidad}%"
        }
        // La capa base es obligatoria para dibujar; no ocupa espacio en la tira
        // hasta que el usuario crea otra. El botón + y los ajustes permanecen.
        scrollCapas?.visibility = if (nuevas.isNotEmpty()) View.VISIBLE else View.GONE
        etiquetaCapas?.text = "Capas (${nuevas.size}) · frente arriba"
        actualizarBotonesCebolla()
        controlesCapas()
        if (cambioFotograma) {
            val activa = nuevas.indexOfFirst { it.activa }
            val tarjeta = tarjetasCapas.getOrNull(activa)
            scrollCapas?.post {
                val d = scrollCapas ?: return@post
                if (capasFotograma != indice || tarjeta?.parent !== tiraCapas) return@post
                val v = tarjeta ?: return@post
                if (v.top < d.scrollY || v.bottom > d.scrollY + d.height) d.scrollTo(0, v.top)
            }
        }
    }

    /** Montaje conservador: no sustituye ni elimina herramientas de MainActivity. */
    fun montar(): Boolean {
        // Si se vuelve a adjuntar el mismo lienzo, retirar primero su panel antiguo.
        limpiezaPanelPendiente?.let { limpieza ->
            principal.removeCallbacks(limpieza)
            limpieza.run()
        }
        if (panel?.parent != null) return true
        val raiz = lienzo.parent as? LinearLayout ?: return false
        if (raiz.orientation != LinearLayout.VERTICAL) return false
        val posicion = raiz.indexOfChild(lienzo)
        if (posicion < 0) return false
        // Durante la salida no se reconstruye el dibujo si la reproducción estaba
        // preparando otra pose. Restaurarlo solo al volver a abrir este mismo lienzo.
        if (editorDesplazado) {
            if (!cargarIndice(indice)) return false
            editorDesplazado = false
        }
        // El editor existente añade su panel de color/ajustes después del lienzo.
        // Se conservan sus vistas y callbacks; solo se cambia su visibilidad.
        controlesOriginales.clear()
        for (i in posicion + 1 until raiz.childCount) {
            val v = raiz.getChildAt(i)
            controlesOriginales.add(v to v.visibility)
        }
        if (!fpsCargados) {
            // Recupera el FPS mostrado en el encabezado del proyecto anterior, si existe.
            val anterior = (0 until posicion).mapNotNull { buscarFps(raiz.getChildAt(it)) }.firstOrNull()
            if (anterior != null) fps = anterior.coerceIn(1, 30)
        }
        val nuevo = LinearLayout(contexto).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(fondo)
            setPadding(dp(3), dp(1), dp(3), dp(1))
        }
        val cuerpoTiempo = LinearLayout(contexto).apply { orientation = LinearLayout.VERTICAL }
        val herramientas = fila()
        // Encabezado compacto y siempre visible, incluso con la tira plegada.
        val encabezadoTiempo = LinearLayout(contexto).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        relojAnimacion = TextView(contexto).apply {
            setTextColor(blanco); textSize = 12f; maxLines = 1
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        etiqueta = TextView(contexto).apply {
            setTextColor(gris); textSize = 10f; maxLines = 1
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        encabezadoTiempo.addView(requireNotNull(relojAnimacion), LinearLayout.LayoutParams(-1, -2))
        encabezadoTiempo.addView(requireNotNull(etiqueta), LinearLayout.LayoutParams(-1, -2))
        herramientas.addView(encabezadoTiempo, LinearLayout.LayoutParams(0, dp(40), 1f))
        motorAudio.montarBotones(herramientas)
        val plegar = boton("⌄", "Ocultar línea de tiempo") {}.apply { textSize=18f }
        plegar.setOnClickListener {
            if (tocandoTira || dedoEnLienzo || arrastreCapa != null || ajustandoOpacidad) return@setOnClickListener
            val ocultar = cuerpoTiempo.visibility == View.VISIBLE
            if (ocultar) {
                barraObjeto?.cancelarArrastre()
                mostrarPanelCapas(false)
            }
            cuerpoTiempo.visibility = if (ocultar) View.GONE else View.VISIBLE
            plegar.text = if (ocultar) "⌃" else "⌄"
            plegar.contentDescription = if (ocultar) "Mostrar línea de tiempo" else "Ocultar línea de tiempo"
            if (!ocultar) cuerpoTiempo.post {
                if (panel === nuevo && !navegando && !tocandoTira) {
                    ajustarAnchoTira()
                    desplazarASeleccion(if (reproduciendo) cursor else indice)
                    barraObjeto?.invalidate(); motorAudio.invalidarBarrasAudio()
                }
            }
        }
        herramientas.agregarBoton(plegar,40)
        nuevo.addView(herramientas)
        nuevo.addView(cuerpoTiempo, LinearLayout.LayoutParams(-1,-2))
        etiquetaDiagnostico = TextView(contexto).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#E8B95F"))
            maxLines = 3
            gravity = Gravity.CENTER_VERTICAL
            text = "Diagnóstico · cambia de fotograma"
            visibility = View.GONE
        }
        cuerpoTiempo.addView(requireNotNull(etiquetaDiagnostico), LinearLayout.LayoutParams(-1, -2))
        encabezadoTiempo.setOnLongClickListener {
            if (cuerpoTiempo.visibility == View.VISIBLE) etiquetaDiagnostico?.let {
                it.visibility = if (it.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
            true
        }
        encabezadoTiempo.contentDescription = "Tiempo de animación. Mantén pulsado para mostrar u ocultar diagnóstico."
        val transporte = fila()
        val previo = boton("|◀", "Fotograma anterior") { cambiar(indice - 1) }
        val siguiente = boton("▶|", "Fotograma siguiente") { cambiar(indice + 1) }
        botonPlay = boton("▶", "Reproducir o pausar") { if (enReproduccion) pausar() else reproducir() }
        val parar = boton("■", "Detener reproducción") { detener() }
        // Etapa 1: solo identificación. El motor previo se conserva para reproducir proyectos antiguos.
        botonMovimiento = boton("◇", "Identificar objeto con lazo") {
            if (listo()) editor.alternarIdentificacionObjeto()
        }.apply {
            textSize = 18f; setOnLongClickListener {
            if (listo()) editor.listarObjetosIdentificados()
            true
        }
        }
        botonQuitarClaveObjeto = boton("◇−", "Eliminar clave del objeto en este fotograma") {
            quitarClaveDesdeBarra()
        }.apply {
            textSize = 16f
            setTextColor(violetaMovimiento)
            visibility = View.GONE
        }
        botonAccionObjeto=boton("Animar", "Animar objeto seleccionado") {
            if(listo()) editor.accionObjetoSeleccionado()
        }.apply { setTextColor(violetaMovimiento); visibility=View.GONE }
        val crear = boton("+", "Crear fotograma vacío") { agregar(false) }
        val duplicar = boton("Duplicar", "Duplicar fotograma") { agregar(true) }
        val eliminar = boton("Eliminar", "Eliminar fotograma") { confirmarEliminar() }
        botonFps = boton("$fps FPS", "Cambiar velocidad") { elegirFps() }
        botonesEdicion.clear()
        botonesEdicion.addAll(listOf(previo, siguiente, crear, duplicar, eliminar, botonFps!!))
        for (b in listOf(previo, botonPlay!!, parar, siguiente, botonMovimiento!!, botonQuitarClaveObjeto!!, botonAccionObjeto!!, crear, duplicar, eliminar, botonFps!!)) {
            val icono = b === previo || b === botonPlay || b === parar || b === siguiente || b === botonMovimiento || b === botonQuitarClaveObjeto || b === crear
            transporte.agregarBoton(b, if (icono) 40 else -2)
        }
        cuerpoTiempo.addView(HorizontalScrollView(contexto).apply {
            isHorizontalScrollBarEnabled = false; addView(transporte)
        })
        tituloPista = TextView(contexto).apply { textSize = 10f; includeFontPadding = false; setTextColor(gris); text = "Animación" }
        cuerpoTiempo.addView(tituloPista)
        actualizarTituloPista()
        tira = fila().apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        desplazador = TiraDeslizable(contexto).apply {
            isHorizontalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            contentDescription = "Desliza horizontalmente para elegir un fotograma; hacia arriba para mostrar capas, hacia abajo para ocultarlas"
            alGestoVertical = { abrir -> mostrarPanelCapas(abrir) }
            isFillViewport = false
            isSmoothScrollingEnabled = true
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            addView(requireNotNull(tira), FrameLayout.LayoutParams(-2, -1))
            alTocar = { tocando ->
                tocandoTira = tocando
                ultimoDesplazamiento = SystemClock.uptimeMillis()
                if (tocando) {
                    confirmacionDirecta = false
                    principal.removeCallbacks(confirmarNavegacion)
                    cancelarPreparacionVecinos()
                    principal.removeCallbacks(cargarVistasPendientes)
                    principal.removeCallbacks(actualizarMiniatura)
                    principal.removeCallbacks(guardarEnReposo)
                    // Si se interrumpe una inercia, no perder el candidato ya mostrado.
                    desplazamientoUsuario = navegando
                } else {
                    programarConfirmacion()
                    programarVistasPendientes(32L)
                    if (vistaPendiente) principal.postDelayed(actualizarMiniatura, 650L)
                    if (datosPendientes) principal.postDelayed(guardarEnReposo, 750L)
                    programarVecino()
                }
            }
            alDesplazar = {
                barraObjeto?.invalidate(); motorAudio.invalidarBarrasAudio()
                if (!confirmacionDirecta && !centrando && !enReproduccion && (tocandoTira || desplazamientoUsuario)) {
                    desplazamientoUsuario = true
                    ultimoDesplazamiento = SystemClock.uptimeMillis()
                    mostrarCandidato(candidatoCentral())
                    cancelarPreparacionVecinos()
                    principal.removeCallbacks(cargarVistasPendientes)
                    principal.removeCallbacks(actualizarMiniatura)
                    principal.removeCallbacks(guardarEnReposo)
                    programarConfirmacion()
                }
            }
            addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
                if (r - l != or - ol) {
                    ajustarAnchoTira()
                    post { if (!navegando && !tocandoTira) desplazarASeleccion(indice) }
                }
            }
        }
        val marcoTira = FrameLayout(contexto)
        marcoTira.addView(requireNotNull(desplazador), FrameLayout.LayoutParams(-1, -1))
        centroIndicador = View(contexto).apply {
            setBackgroundColor(Color.parseColor("#E8B95F"))
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        marcoTira.addView(requireNotNull(centroIndicador), FrameLayout.LayoutParams(dp(2), dp(10), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        cuerpoTiempo.addView(marcoTira, LinearLayout.LayoutParams(-1, dp(altoFotogramaUI + 2)))
        motorAudio.montarPanel(cuerpoTiempo)
        barraObjeto = BarraObjeto().apply { visibility = View.GONE }
        cuerpoTiempo.addView(requireNotNull(barraObjeto), LinearLayout.LayoutParams(-1, dp(26)))
        tira?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> barraObjeto?.invalidate(); motorAudio.invalidarBarrasAudio() }
        montarCapas(cuerpoTiempo)
        raiz.addView(nuevo, LinearLayout.LayoutParams(-1, -2))
        panel = nuevo
        compactarControlesSuperiores(raiz, posicion)
        instalarCompartirVideo(raiz, posicion)
        aperturaHasta = SystemClock.uptimeMillis() + 650L
        programarCapas(700L)
        instalarColoresFlotantes(raiz)
        instalarGestosGrosor(raiz)
        // En caso de que no haya controles originales, no crear un botón vacío.
        asegurarInicial()
        refrescar(centrarSeleccion = true)
        // Permitir el primer dibujo de la interfaz antes de iniciar las tareas.
        // La lectura de miniaturas guardadas sigue siendo asíncrona.
        lienzo.postOnAnimation {
            if (panel === nuevo && lienzo.isAttachedToWindow) {
                mostrarMovimientoActual(); programarFuentesMovimiento(48L)
                programarVecino()
                programarVistasPendientes(32L)
            }
        }
        return true
    }

    /** Reduce controles existentes sin sustituir sus acciones, iconos ni padres.
     * Solo filas reconocibles del editor, nunca el lienzo, ni ventanas o paletas. */
    private fun compactarControlesSuperiores(raiz: LinearLayout, posicion: Int) {
        restaurarUICompacta.clear()
        fun compactarFila(f: LinearLayout) {
            if (f.orientation != LinearLayout.HORIZONTAL) return
            if ((0 until f.childCount).none { f.getChildAt(it) is Button }) return
            val izq=f.paddingLeft; val sup=f.paddingTop; val der=f.paddingRight; val inf=f.paddingBottom
            restaurarUICompacta.add { f.setPadding(izq,sup,der,inf) }
            f.setPadding(minOf(izq,dp(4)),minOf(sup,dp(2)),minOf(der,dp(4)),minOf(inf,dp(2)))
            for (i in 0 until f.childCount) {
                val b=f.getChildAt(i) as? Button ?: continue
                val lp=b.layoutParams as? LinearLayout.LayoutParams ?: continue
                // Si una fila usa pesos o parámetros especiales, conservarlos.
                if (lp.weight > 0f || lp.width == -1 || lp.height == 0) continue
                val minW=b.minimumWidth; val minH=b.minimumHeight
                val minTextoW=b.minWidth; val minTextoH=b.minHeight
                val pl=b.paddingLeft; val pt=b.paddingTop; val pr=b.paddingRight; val pb=b.paddingBottom
                val px=b.textSize
                val iconos=b.compoundDrawables
                val limites=iconos.map { it?.let { d -> android.graphics.Rect(d.bounds) } }
                restaurarUICompacta.add {
                    b.layoutParams=lp; b.minimumWidth=minW; b.minimumHeight=minH
                    b.minWidth=minTextoW; b.minHeight=minTextoH
                    b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px)
                    b.setPadding(pl,pt,pr,pb)
                    for (j in iconos.indices) limites[j]?.let { iconos[j]?.setBounds(it) }
                    b.setCompoundDrawables(iconos[0],iconos[1],iconos[2],iconos[3])
                }
                val compacto=LinearLayout.LayoutParams(lp)
                compacto.height=dp(if (b.text.isNotEmpty() && (iconos[1]!=null || iconos[3]!=null)) 46 else 40)
                if (compacto.width>0 && b.text.length<=2) compacto.width=maxOf(dp(40),minOf(compacto.width,dp(56)))
                compacto.marginEnd=minOf(lp.marginEnd,dp(3))
                b.layoutParams=compacto
                b.minimumHeight=0; b.minHeight=0
                b.minimumWidth=dp(40); b.minWidth=dp(40)
                b.setPadding(minOf(pl,dp(5)),0,minOf(pr,dp(5)),0)
                b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,minOf(px,12f*contexto.resources.displayMetrics.scaledDensity))
                for (d in iconos) if(d!=null) {
                    val w=d.bounds.width(); val h=d.bounds.height()
                    if(w>0 && h>0) {
                        val factor=minOf(1f,dp(22).toFloat()/maxOf(w,h))
                        d.setBounds(0,0,(w*factor).roundToInt().coerceAtLeast(1),(h*factor).roundToInt().coerceAtLeast(1))
                    }
                }
                b.setCompoundDrawables(iconos[0],iconos[1],iconos[2],iconos[3])
            }
        }
        var filasSuperiores = 0
        for (i in 0 until posicion) {
            // getChildAt puede devolver null: conservar una referencia no nula.
            val v: View = raiz.getChildAt(i) ?: continue
            val f = when (v) {
                is LinearLayout -> v
                is HorizontalScrollView -> v.getChildAt(0) as? LinearLayout
                else -> null
            } ?: continue
            if (f.orientation != LinearLayout.HORIZONTAL ||
                (0 until f.childCount).none { f.getChildAt(it) is Button }) continue
            compactarFila(f)
            filasSuperiores++
            if (filasSuperiores == 2) {
                // Separar herramientas del encabezado, no del borde de la pantalla.
                val original = v.layoutParams as? LinearLayout.LayoutParams
                if (original != null) {
                    val ajustado = LinearLayout.LayoutParams(original)
                    ajustado.setMargins(original.leftMargin, original.topMargin + dp(8),
                        original.rightMargin, original.bottomMargin)
                    ajustado.marginStart = original.marginStart
                    ajustado.marginEnd = original.marginEnd
                    restaurarUICompacta.add { v.layoutParams = original }
                    v.layoutParams = ajustado
                }
            }
        }
    }

    /** Icono nativo en el encabezado; no ocupa espacio en el lienzo ni en la tira. */
    private fun instalarCompartirVideo(raiz: LinearLayout, posicionLienzo: Int) {
        if (botonCompartirVideo?.parent != null) return
        val encabezado = if (posicionLienzo > 0) raiz.getChildAt(0) as? LinearLayout else null
        val destino = if (encabezado != null && encabezado.orientation == LinearLayout.HORIZONTAL) {
            // Separación adicional debajo de los insets del sistema, sin cambiar el padding de la raíz.
            val filaSuperior: LinearLayout = encabezado
            val original = filaSuperior.layoutParams as? LinearLayout.LayoutParams
            if (original != null) {
                val ajustado = LinearLayout.LayoutParams(original)
                ajustado.setMargins(original.leftMargin, original.topMargin + dp(6),
                    original.rightMargin, original.bottomMargin)
                // Conservar también los márgenes relativos de la fila original.
                ajustado.marginStart = original.marginStart
                ajustado.marginEnd = original.marginEnd
                restaurarUICompacta.add { filaSuperior.layoutParams = original }
                filaSuperior.layoutParams = ajustado
            }
            encabezado
        } else {
            fila().apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setBackgroundColor(fondo)
                setPadding(dp(6), 0, dp(6), 0)
                val parametrosFila = LinearLayout.LayoutParams(-1, dp(42))
                parametrosFila.setMargins(0, dp(6), 0, 0)
                raiz.addView(this, 0, parametrosFila)
                filaCompartirPropia = this
            }
        }
        val b = boton("", "Compartir o exportar vídeo") { mostrarMenuVideo() }.apply {
            backgroundTintList = null
            setPadding(0, 0, 0, 0)
            background = object : android.graphics.drawable.Drawable() {
                private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                private var alfa = 255
                override fun draw(c: android.graphics.Canvas) {
                    val estado = c.save()
                    c.translate(bounds.exactCenterX(), bounds.exactCenterY())
                    val lado = minOf(bounds.width(), bounds.height()) / 48f
                    c.scale(lado, lado)
                    p.color = acero; p.alpha = alfa; p.style = android.graphics.Paint.Style.FILL
                    c.drawRoundRect(-21f,-21f,21f,21f,10f,10f,p)
                    p.color = blanco; p.alpha = alfa; p.strokeWidth = 2.2f
                    p.strokeCap = android.graphics.Paint.Cap.ROUND
                    c.drawLine(-8f,0f,9f,-10f,p); c.drawLine(-8f,0f,9f,10f,p)
                    c.drawCircle(-8f,0f,3.5f,p); c.drawCircle(9f,-10f,3.5f,p); c.drawCircle(9f,10f,3.5f,p)
                    c.restoreToCount(estado)
                }
                override fun setAlpha(alpha: Int) { alfa=alpha; invalidateSelf() }
                override fun setColorFilter(filtro: android.graphics.ColorFilter?) { p.colorFilter=filtro; invalidateSelf() }
                @Suppress("DEPRECATION")
                override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
            }
        }
        botonCompartirVideo=b
        destino.addView(b, LinearLayout.LayoutParams(dp(40),dp(40)).apply { marginStart=dp(3) })
        botonesEdicion.add(b)
    }

    private fun mostrarMenuVideo() {
        if (exportacionVideo != null || enReproduccion) return
        val ancla = botonCompartirVideo ?: return
        val ultimo = ultimoVideoExportado
        val menu = android.widget.PopupMenu(contexto, ancla)
        menu.menu.add(0, 1, 0, "Exportar vídeo MP4")
        menu.menu.add(0, 2, 1, "Compartir último vídeo").isEnabled = ultimo != null
        menu.menu.add(0, 3, 2, "Ver último vídeo").isEnabled = ultimo != null
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> opcionesVideo()
                2 -> ultimo?.let { abrirVideoExportado(it, true) }
                3 -> ultimo?.let { abrirVideoExportado(it, false) }
            }
            true
        }
        menu.show()
    }

    /** El sistema concede acceso temporal al MP4 publicado en MediaStore. */
    private fun abrirVideoExportado(uri: android.net.Uri, compartir: Boolean) {
        try {
            val intento = android.content.Intent(if (compartir) android.content.Intent.ACTION_SEND else android.content.Intent.ACTION_VIEW).apply {
                if (compartir) {
                    type = "video/mp4"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                } else setDataAndType(uri, "video/mp4")
                clipData = android.content.ClipData.newRawUri("Vídeo MP4", uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val selector = android.content.Intent.createChooser(intento, if(compartir) "Compartir vídeo" else "Ver vídeo").apply {
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (contexto !is android.app.Activity) addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            contexto.startActivity(selector)
        } catch (_: android.content.ActivityNotFoundException) { aviso("No hay una aplicación disponible para abrir este vídeo") }
        catch (_: Exception) { aviso("No se pudo abrir el vídeo. Comprueba que siga en la galería") }
    }

    private fun mostrarVideoTerminado(uri: android.net.Uri, nombre: String, w: Int, h: Int, fpsSalida: Int) {
        AlertDialog.Builder(contexto)
            .setTitle("Vídeo listo · 100%")
            .setMessage("$nombre.mp4\n$w × $h · $fpsSalida FPS\nGuardado en Galería / BractAnimovia2D.")
            .setPositiveButton("Compartir") { _,_ -> abrirVideoExportado(uri,true) }
            .setNeutralButton("Ver vídeo") { _,_ -> abrirVideoExportado(uri,false) }
            .setNegativeButton("Continuar",null)
            .show()
    }

    private fun buscarFps(v: View): Int? {
        if (v is TextView) Regex("(\\d+)\\s*FPS", RegexOption.IGNORE_CASE).find(v.text.toString())
            ?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) {
            buscarFps(v.getChildAt(i))?.let { return it }
        }
        return null
    }

    /** Reutiliza los controles de MainActivity, incluidas sus acciones originales.
     * No reparentar Lienzo: hacerlo activaría su desmontaje y el cierre del editor. */
    private fun instalarColoresFlotantes(raiz: LinearLayout) {
        if (controlesOriginales.isEmpty()) return
        ubicacionesColor.clear()
        for ((v, visibilidad) in controlesOriginales) {
            if (v.parent !== raiz) continue
            ubicacionesColor.add(ControlColorOriginal(v, visibilidad, raiz,
                raiz.indexOfChild(v), v.layoutParams))
        }
        if (ubicacionesColor.isEmpty()) return
        val contenido = LinearLayout(contexto).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(6))
            background = superficie(fondo)
        }
        val encabezado = fila()
        encabezado.addView(TextView(contexto).apply {
            text = "Colores y pincel"; textSize = 13f; setTextColor(blanco)
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        encabezado.addView(boton("×", "Cerrar paleta") { ventanaPaleta?.dismiss() },
            LinearLayout.LayoutParams(dp(44), dp(40)))
        contenido.addView(encabezado)
        contenedorPaleta = contenido
        val scroll = android.widget.ScrollView(contexto).apply {
            isFillViewport = false
            addView(contenido, FrameLayout.LayoutParams(-1, -2))
        }
        contenidoPaleta = scroll
        // Las vistas conservan sus listeners y estado: selección, colores propios y ajustes.
        for (ubicacion in ubicacionesColor) {
            raiz.removeView(ubicacion.vista)
            contenido.addView(ubicacion.vista, LinearLayout.LayoutParams(-1,
                if (ubicacion.parametros.height == 0) -2 else ubicacion.parametros.height))
            ubicacion.vista.visibility = ubicacion.visibilidad
        }
        ventanaPaleta = android.widget.PopupWindow(scroll, dp(280), -2, true).apply {
            setBackgroundDrawable(superficie(fondo))
            isOutsideTouchable = true
            isTouchable = true
            isClippingEnabled = true
            elevation = dp(6).toFloat()
            inputMethodMode = android.widget.PopupWindow.INPUT_METHOD_NEEDED
            setOnDismissListener { botonColores?.isSelected = false; actualizarAspectoColor() }
        }
        val b = TextView(contexto).apply {
            gravity = Gravity.CENTER
            contentDescription = "Paleta de colores. Arrastra hacia arriba o abajo"
            isClickable = true; isFocusable = true
            setOnClickListener { alternarColores() }
            // Icono dibujado, sin depender de emojis ni de tipografías del dispositivo.
            text = ""
        }
        botonColores = b
        actualizarAspectoColor()
        val umbral = android.view.ViewConfiguration.get(contexto).scaledTouchSlop
        var inicioY = 0f
        var inicioPosicion = 0f
        var moviendo = false
        b.setOnTouchListener { v, e ->
            if (!v.isEnabled) return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    inicioY = e.rawY
                    inicioPosicion = posicionColor
                    moviendo = false
                    v.isPressed = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val delta = e.rawY - inicioY
                    if (kotlin.math.abs(delta) > umbral) moviendo = true
                    if (moviendo) {
                        ventanaPaleta?.dismiss()
                        val recorrido = (lienzo.height - dp(52)).coerceAtLeast(1)
                        posicionColor = (inicioPosicion + delta / recorrido).coerceIn(0f, 1f)
                        colocarBotonColor()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.isPressed = false
                    if (!moviendo) v.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> { v.isPressed = false; true }
                else -> true
            }
        }
        ventanaColor = android.widget.PopupWindow(b, dp(44), dp(44), false).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            isTouchable = true
            isOutsideTouchable = false
            isClippingEnabled = true
            elevation = dp(4).toFloat()
            inputMethodMode = android.widget.PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
        lienzo.addOnLayoutChangeListener(alCambiarMarcoColor)
        lienzo.post { colocarBotonColor() }
    }

    private fun actualizarAspectoColor() {
        val b = botonColores ?: return
        val activo = b.isSelected
        b.background = object : android.graphics.drawable.Drawable() {
            private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun draw(c: android.graphics.Canvas) {
                val guardado = c.save()
                c.translate(bounds.left.toFloat(), bounds.top.toFloat())
                c.scale(bounds.width() / 48f, bounds.height() / 48f)
                p.style = android.graphics.Paint.Style.FILL
                p.color = if (activo) acento else acero
                c.drawRoundRect(1f, 1f, 47f, 47f, 13f, 13f, p)
                // Paleta de cuatro muestras de color y un pequeño tirador.
                val muestras = intArrayOf(Color.parseColor("#F5CB62"), Color.parseColor("#E57878"),
                    Color.parseColor("#76C9A1"), Color.parseColor("#80ABEA"))
                for (i in muestras.indices) {
                    p.color = muestras[i]
                    c.drawCircle(17f + (i % 2) * 14f, 14f + (i / 2) * 14f, 5f, p)
                }
                p.color = blanco
                c.drawRoundRect(17f, 39f, 31f, 41f, 1f, 1f, p)
                c.restoreToCount(guardado)
            }
            override fun setAlpha(alpha: Int) { p.alpha = alpha }
            override fun setColorFilter(filtro: android.graphics.ColorFilter?) { p.colorFilter = filtro }
            @Suppress("DEPRECATION")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }
    }

    private fun yBotonColor(): Int = dp(4) +
            ((lienzo.height - dp(52)).coerceAtLeast(0) * posicionColor).roundToInt()

    private fun colocarBotonColor() {
        val w = ventanaColor ?: return
        if (panel == null || !lienzo.isAttachedToWindow || lienzo.windowVisibility != View.VISIBLE ||
            lienzo.width < dp(52) || lienzo.height < dp(52)) {
            if (w.isShowing) w.dismiss()
            return
        }
        val x = lienzo.width - dp(48)
        val y = yBotonColor() - lienzo.height
        try {
            if (w.isShowing) w.update(lienzo, x, y, dp(44), dp(44))
            else w.showAsDropDown(lienzo, x, y, Gravity.LEFT)
        } catch (_: android.view.WindowManager.BadTokenException) {
            // La Activity está cerrando; no intentar abrir otra ventana.
        }
    }

    private fun colocarPaleta(abrir: Boolean) {
        val w = ventanaPaleta ?: return
        val scroll = contenidoPaleta ?: return
        if (panel == null || !lienzo.isAttachedToWindow || enReproduccion) return
        val anchoDisponible = lienzo.width - dp(60)
        val alturaDisponible = lienzo.height - dp(8)
        if (anchoDisponible < dp(100) || alturaDisponible < dp(48)) {
            if (abrir) aviso("Amplía el espacio del lienzo para abrir la paleta")
            else w.dismiss()
            return
        }
        val ancho = minOf(dp(320), anchoDisponible)
        scroll.measure(View.MeasureSpec.makeMeasureSpec(ancho, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(alturaDisponible, View.MeasureSpec.AT_MOST))
        val alto = scroll.measuredHeight.coerceIn(dp(48), alturaDisponible)
        val x = (lienzo.width - dp(52) - ancho).coerceAtLeast(dp(4))
        val y = yBotonColor().coerceIn(dp(4), lienzo.height - alto - dp(4)) - lienzo.height
        try {
            if (w.isShowing) w.update(lienzo, x, y, ancho, alto)
            else if (abrir) {
                w.width = ancho; w.height = alto
                w.showAsDropDown(lienzo, x, y, Gravity.LEFT)
                botonColores?.isSelected = true
                actualizarAspectoColor()
            }
        } catch (_: android.view.WindowManager.BadTokenException) { }
    }

    private fun alternarColores() {
        if (enReproduccion) return
        if (ventanaPaleta?.isShowing == true) ventanaPaleta?.dismiss()
        else colocarPaleta(true)
    }

    /** Busca el control original de grosor, no el de opacidad ni los de capas. */
    private fun controlGrosorOriginal(): ControlGrosor? {
        fun buscar(v: View): ControlGrosor? {
            if (v !is android.view.ViewGroup) return null
            var titulo: TextView? = null
            var barra: android.widget.SeekBar? = null
            for (i in 0 until v.childCount) {
                val hijo = v.getChildAt(i)
                if (hijo is TextView && hijo.text.toString().trim().startsWith("Grosor", true)) titulo = hijo
                if (hijo is android.widget.SeekBar) barra = hijo
            }
            val b = barra
            val t = titulo
            if (b != null && t != null) {
                val numero = Regex("[0-9]+").find(t.text.toString())?.value?.toIntOrNull()
                val minimo = if (numero != null) numero - b.progress else 1
                // Evitar rangos incorrectos si un control personalizado tiene otra etiqueta.
                return ControlGrosor(b, minimo.coerceAtLeast(0))
            }
            for (i in 0 until v.childCount) buscar(v.getChildAt(i))?.let { return it }
            return null
        }
        for (u in ubicacionesColor) buscar(u.vista)?.let { return it }
        return null
    }

    private fun mostrarGrosorRapido(nombre: String, valor: Int) {
        if (panel == null || !lienzo.isAttachedToWindow || lienzo.windowVisibility != View.VISIBLE) return
        if (etiquetaGrosor == null) {
            val texto = TextView(contexto).apply {
                gravity = Gravity.CENTER
                textSize = 13f
                setTextColor(blanco)
                setPadding(dp(8), dp(4), dp(8), dp(4))
                background = superficie(acero)
            }
            etiquetaGrosor = texto
            ventanaGrosor = android.widget.PopupWindow(texto, dp(166), dp(54), false).apply {
                isTouchable = false
                isOutsideTouchable = false
                isClippingEnabled = true
                inputMethodMode = android.widget.PopupWindow.INPUT_METHOD_NOT_NEEDED
                setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                elevation = dp(3).toFloat()
            }
        }
        etiquetaGrosor?.text = "$nombre · $valor px\n↑ Aumentar    ↓ Reducir"
        val w = ventanaGrosor ?: return
        if (!w.isShowing && lienzo.width > 0 && lienzo.height > dp(60)) {
            try {
                w.showAsDropDown(lienzo, ((lienzo.width - dp(166)) / 2).coerceAtLeast(0),
                    -lienzo.height + dp(8), Gravity.LEFT)
            } catch (_: android.view.WindowManager.BadTokenException) { }
        }
    }

    /** El toque corto conserva exactamente el onClick de MainActivity.
     * Solo una pulsación sostenida activa el ajuste vertical. No se reconstruyen dibujos. */
    private fun instalarGestosGrosor(raiz: LinearLayout) {
        val umbral = android.view.ViewConfiguration.get(contexto).scaledTouchSlop
        val espera = android.view.ViewConfiguration.getLongPressTimeout().toLong()
        val paso = dp(4).coerceAtLeast(1).toFloat()
        fun conectar(b: View, nombre: String) {
            var presion = false
            var ajustando = false
            var movido = false
            var inicioX = 0f
            var inicioY = 0f
            var ultimoY = 0f
            var origenY = 0f
            var grosorInicial = 8f
            var control: ControlGrosor? = null
            val activar = Runnable {
                if (presion && !movido && panel != null && !enReproduccion && b.isAttachedToWindow) {
                    ajustando = true
                    origenY = ultimoY
                    grosorInicial = editor.grosor
                    control = controlGrosorOriginal()
                    b.parent?.requestDisallowInterceptTouchEvent(true)
                    b.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    mostrarGrosorRapido(nombre, editor.grosor.roundToInt())
                }
            }
            fun terminar(guardar: Boolean) {
                principal.removeCallbacks(activar)
                if (ajustando && guardar) {
                    // El control de la paleta sigue sincronizado con el grosor nuevo.
                    // Se actualiza una sola vez, no con cada movimiento del dedo.
                    val valor = editor.grosor
                    control?.let { c ->
                        c.barra.progress = (valor.roundToInt() - c.minimo).coerceIn(0, c.barra.max)
                    }
                    editor.grosor = valor
                }
                if (ajustando) ventanaGrosor?.dismiss()
                presion = false; ajustando = false; movido = false; control = null
                b.isPressed = false
                b.parent?.requestDisallowInterceptTouchEvent(false)
            }
            b.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        if (!v.isEnabled || enReproduccion || panel == null) return@setOnTouchListener false
                        terminar(false)
                        presion = true
                        inicioX = e.rawX; inicioY = e.rawY; ultimoY = e.rawY
                        v.isPressed = true
                        principal.postDelayed(activar, espera)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!presion) return@setOnTouchListener false
                        ultimoY = e.rawY
                        if (ajustando) {
                            val c = control
                            val minimo = (c?.minimo ?: 1).coerceAtLeast(1)
                            val maximo = ((c?.let { it.minimo + it.barra.max } ?: 80)
                                .coerceAtLeast(minimo))
                            val valor = (grosorInicial + (origenY - ultimoY) / paso)
                                .roundToInt().coerceIn(minimo, maximo)
                            if (editor.grosor != valor.toFloat()) {
                                editor.grosor = valor.toFloat()
                                mostrarGrosorRapido(nombre, valor)
                            }
                        } else if (kotlin.math.abs(e.rawX - inicioX) > umbral ||
                            kotlin.math.abs(e.rawY - inicioY) > umbral) {
                            // No robar un desplazamiento horizontal de la barra de herramientas.
                            movido = true
                            v.isPressed = false
                            principal.removeCallbacks(activar)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!presion) return@setOnTouchListener false
                        val click = !ajustando && !movido
                        terminar(true)
                        if (click) v.performClick()
                        true
                    }
                    MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                        val consumido = presion
                        terminar(true)
                        consumido
                    }
                    else -> presion
                }
            }
            limpiarGestosGrosor.add {
                // No quitar vistas ni cerrar ventanas durante el detach de Android.
                principal.removeCallbacks(activar)
                presion = false; ajustando = false; movido = false; control = null
                b.setOnTouchListener(null)
                b.isPressed = false
                b.parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        fun recorrer(v: View) {
            if (v === lienzo) return
            val descripcion = v.contentDescription?.toString().orEmpty()
            val texto = (v as? TextView)?.text?.toString().orEmpty()
            val nombre = sequenceOf(descripcion, texto).map { it.trim().lowercase(java.util.Locale.ROOT) }
                .mapNotNull { d -> when (d) {
                    "pincel", "pinceles", "lápiz", "lapiz", "tipo de pincel" -> "Lápiz"
                    "borrador", "goma", "goma de borrar" -> "Borrador"
                    "figura", "figuras", "figuras geométricas", "figuras geometricas" -> "Figuras"
                    else -> null
                } }.firstOrNull()
            if (v.isClickable && nombre != null) {
                conectar(v, nombre)
                return
            }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) recorrer(v.getChildAt(i))
        }
        val posicion = raiz.indexOfChild(lienzo)
        for (i in 0 until posicion) recorrer(raiz.getChildAt(i))
    }

    private fun asegurarInicial() {
        if (fotogramas.isNotEmpty()) return
        val inicial = arrayListOf(editor.datosFotograma().toString())
        prepararPistas(inicial, null, 0)
        fotogramas.add(inicial[0]); actualizarTituloPista()
        vistas.add(null)
        miniaturasDatos.add(null)
        vistasHD.add(null)
        ajustarPresupuestoHD()
        datosPendientes = false
        vistaPendiente = true
    }

    // Se llama tras editar un dibujo, no al cambiar de fotograma ni al guardar.
    // Agrupa los cambios para no crear una imagen en cada movimiento del dedo.
    fun edicionRealizada() {
        revisionCebollaActual++
        marcarFuenteEditada(indice)
        programarCapas(180L)
        cancelarSaltoPendiente()
        if (enReproduccion) return
        cancelarPreparacionVecinos()
        datosPendientes = true
        vistaPendiente = true
        miniPistas.remove(indice)
        principal.removeCallbacks(actualizarMiniatura)
        if (indice in vistasHD.indices) vistasHD[indice] = null
        if (indice in miniaturasDatos.indices) miniaturasDatos[indice] = null
        miniaturasFallidas.remove(indice)
        principal.removeCallbacks(cargarVistasPendientes)
        principal.removeCallbacks(guardarEnReposo)
        if (panel != null) {
            principal.postDelayed(actualizarMiniatura, 180L)
            principal.postDelayed(guardarEnReposo, 400L)
            programarVecino()
            programarVistasPendientes(500L)
        }
    }

    private val actualizarMiniatura: Runnable = object : Runnable {
        @androidx.annotation.MainThread
        override fun run() {
            if (panel == null || enReproduccion || editor.operacionImagenPendiente()) return
            if (navegando || tocandoTira || esperaEdicion() || SystemClock.uptimeMillis() - ultimoDesplazamiento < 150L ||
                !editor.enReposoParaVistas()) {
                principal.postDelayed(this, 350L)
                return
            }
            asegurarInicial()
            actualizarVistaActual()
        }
    }

    private val guardarEnReposo: Runnable = object : Runnable {
        @androidx.annotation.MainThread
        override fun run() {
            if (panel == null || enReproduccion || !datosPendientes) return
            if (navegando || tocandoTira || esperaEdicion() || tocandoCapas || arrastreCapa != null || ajustandoOpacidad ||
                SystemClock.uptimeMillis() - ultimoGestoCapas < 600L ||
                SystemClock.uptimeMillis() - ultimoDesplazamiento < 150L || !editor.enReposoParaVistas()) {
                principal.postDelayed(this, 200L)
                return
            }
            try {
                val datos = editor.datosFotogramaEnReposo() ?: return
                if (indice in fotogramas.indices) {
                    fotogramas[indice] = recibirDatosPista(datos); actualizarTituloPista()
                    datosPendientes = false
                    ordenActualPendiente = false
                    fuenteEditada()
                    sincronizarCebolla()
                }
            } catch (_: OutOfMemoryError) { }
            catch (_: Exception) { }
        }
    }

    // Solo se comprime una tanda a la vez; los bitmaps de vista previa son copias.
    // El hilo auxiliar no consulta el editor, la interfaz ni las listas mutables.
    private var codificandoMiniaturas = false
    private val fallosCodificacion = java.util.WeakHashMap<Bitmap, Boolean>()

    private fun programarCodificacion() {
        if (panel == null || codificandoMiniaturas) return
        val lote = vistas.indices.asSequence().filter { i ->
            i !in vistasConObjetosPlay && miniaturasDatos[i] == null && (i != indice || !vistaPendiente)
        }.mapNotNull { i ->
            vistasHD[i]?.takeUnless { fallosCodificacion.containsKey(it) }
                ?: vistas[i]?.takeUnless { fallosCodificacion.containsKey(it) }
        }.distinct().take(4).toList()
        if (lote.isEmpty()) return
        codificandoMiniaturas = true
        val handler = principal
        val limite = maxMiniaturaTexto
        val sesion = sesionVistas
        val entregar: (List<Pair<Bitmap, String?>>) -> Unit = entregar@ { resultado ->
            if (sesion != sesionVistas || panel == null) return@entregar
            codificandoMiniaturas = false
            for ((bitmap, texto) in resultado) {
                if (texto == null) fallosCodificacion[bitmap] = true
                else for (i in vistas.indices) {
                    // Verificar identidad: el usuario pudo editar, mover o borrar una pose.
                    val preferida = vistasHD[i]?.takeUnless { fallosCodificacion.containsKey(it) }
                        ?: vistas[i]
                    if (preferida === bitmap && miniaturasDatos[i] == null &&
                        (i != indice || !vistaPendiente)) {
                        miniaturasDatos[i] = texto
                        editor.modificado = true
                    }
                }
            }
            if (panel != null && resultado.isNotEmpty()) programarCodificacion()
        }
        try {
            Thread(object : Runnable {
                @androidx.annotation.WorkerThread
                override fun run() {
                    val resultado = try {
                        lote.map { b -> b to codificarMiniatura(b, limite) }
                    } catch (_: OutOfMemoryError) {
                        emptyList<Pair<Bitmap, String?>>()
                    } catch (_: Exception) {
                        emptyList<Pair<Bitmap, String?>>()
                    }
                    handler.post(object : Runnable {
                        @androidx.annotation.MainThread
                        override fun run() { entregar(resultado) }
                    })
                }
            }, "Bract-CodificarMiniaturas").start()
        } catch (_: Exception) {
            codificandoMiniaturas = false
        } catch (_: OutOfMemoryError) {
            codificandoMiniaturas = false
        }
    }

    // Primero lo que se ve en pantalla; después los vecinos y el resto.
    private fun ordenMiniaturas(): List<Int> {
        val d = desplazador
        if (d == null || d.width <= 0) return vistas.indices.sortedBy { kotlin.math.abs(it - indice) }
        val centro = d.scrollX.toLong() + d.width / 2L
        return vistas.indices.sortedBy { i ->
            val celda = celdas.getOrNull(i)
            val x = if (celda != null && celda.width > 0) {
                celda.left.toLong() + celda.width / 2L
            } else i.toLong() * (dp(anchoFotogramaUI) + dp(separacionFotogramaUI)) + dp(anchoFotogramaUI) / 2
            kotlin.math.abs(x - centro)
        }
    }

    // Leer pequeños lotes en un hilo auxiliar. El dibujo y los ImageView solo
    // se modifican en el hilo principal. Una sola tarea de lectura a la vez.
    private fun recuperarGuardadas(): Boolean {
        if (panel == null || enReproduccion) return false
        if (leyendoMiniaturas) return true
        val lote = ordenMiniaturas().asSequence().filter { i ->
            vistas[i] == null && miniaturasDatos[i] != null && (i != indice || !datosPendientes)
        }.take(if (SystemClock.uptimeMillis() < aperturaHasta) 2 else 4)
            .map { it to requireNotNull(miniaturasDatos[it]) }.toList()
        if (lote.isEmpty()) return false
        leyendoMiniaturas = true
        val handler = principal
        val lado = ladoVista
        val objetivoHD = ladoHD.coerceAtLeast(1)
        val limite = maxMiniaturaTexto
        val sesion = sesionVistas
        val entregar: (List<Triple<Int, String, Pair<Bitmap, Bitmap?>?>>) -> Unit = entregar@ { resultado ->
            if (sesion != sesionVistas || panel == null) return@entregar
            leyendoMiniaturas = false
            if (panel != null) {
                if (resultado.isEmpty()) {
                    for ((i, texto) in lote) if (i in miniaturasDatos.indices && miniaturasDatos[i] == texto) {
                        miniaturasDatos[i] = null
                    }
                }
                for ((i, texto, resultadoVista) in resultado) {
                    // Una edición, inserción o borrado puede haber cambiado este índice.
                    if (i !in vistas.indices || miniaturasDatos[i] != texto || vistas[i] != null ||
                        (i == indice && datosPendientes)) continue
                    if (resultadoVista != null) {
                        vistas[i] = resultadoVista.first
                        val hd = resultadoVista.second
                        if (hd != null && objetivoHD == ladoHD && vistasHD[i] == null &&
                            MemoriaBract.disponible() > MemoriaBract.margen) {
                            vistasHD[i] = hd
                            hd.prepareToDraw()
                        }
                        if (i == indice) vistaPendiente = false
                        actualizarCelda(i)
                        if (navegando && candidato == i) mostrarVistaCandidato(i)
                    } else miniaturasDatos[i] = null
                }
                if (!recuperarGuardadas()) programarVistasPendientes(16L)
            }
        }
        try {
            Thread(object : Runnable {
                @androidx.annotation.WorkerThread
                override fun run() {
                    val resultado = try {
                        lote.map { (i, texto) ->
                            val b = leerMiniaturaGuardada(texto, maxOf(lado, objetivoHD), limite)
                            val par = b?.let {
                                val mini = reducirVista(it, lado)
                                val hd = if (maxOf(it.width, it.height) >= objetivoHD)
                                    reducirVista(it, objetivoHD) else null
                                mini to hd
                            }
                            Triple(i, texto, par)
                        }
                    } catch (_: OutOfMemoryError) {
                        emptyList<Triple<Int, String, Pair<Bitmap, Bitmap?>?>>()
                    }
                    handler.post(object : Runnable {
                        @androidx.annotation.MainThread
                        override fun run() { entregar(resultado) }
                    })
                }
            }, "Bract-Miniaturas").start()
        } catch (_: Exception) {
            leyendoMiniaturas = false
            // Alternativa si Android no puede crear el hilo.
            for ((i, _) in lote) miniaturasDatos[i] = null
            return false
        } catch (_: OutOfMemoryError) {
            leyendoMiniaturas = false
            return false
        }
        return true
    }

    private fun programarVistasPendientes(demora: Long = 100L) {
        sincronizarCebolla()
        principal.removeCallbacks(cargarVistasPendientes)
        if (panel != null && !enReproduccion) {
            principal.postDelayed(cargarVistasPendientes, demora)
            if (requiereCapasSeparadas()) {
                principal.removeCallbacks(prepararPlayEnReposo)
                principal.postDelayed(prepararPlayEnReposo, maxOf(demora, 350L))
            }
        }
    }

    private val cargarVistasPendientes: Runnable = object : Runnable {
        @androidx.annotation.MainThread
        override fun run() {
            if (panel == null || enReproduccion || exportacionVideo != null || !lienzo.isAttachedToWindow ||
                lienzo.windowVisibility != View.VISIBLE) return
            // Evitar competir con el primer trazo por CPU o actualizaciones de ImageView.
            if (dedoEnLienzo || navegando || tocandoTira || tocandoCapas || arrastreCapa != null || ajustandoOpacidad) {
                principal.postDelayed(this, 250L)
                return
            }
            if (recuperarGuardadas()) return
            if (editor.preparandoRaster() || vecinosPendientes || fuentesPendientes.isNotEmpty()) {
                principal.postDelayed(this, 250L); return
            }
            // Las vistas guardadas se recuperan primero. Solo la reconstrucción
            // de dibujos que faltan espera a que termine la apertura del editor.
            val esperaApertura = aperturaHasta - SystemClock.uptimeMillis()
            if (esperaApertura > 0L) {
                principal.postDelayed(this, esperaApertura)
                return
            }
            // No reconstruir dibujos ni preparar HD durante un gesto o desplazamiento.
            if (navegando || tocandoTira || esperaEdicion() || SystemClock.uptimeMillis() - ultimoDesplazamiento < 150L ||
                !editor.enReposoParaVistas()) {
                principal.postDelayed(this, 250L)
                return
            }
            if (indice !in vistas.indices) return
            try {
                if (vistaPendiente || vistas[indice] == null) {
                    actualizarVistaActual(SystemClock.uptimeMillis() >= pausaVistasHDHasta)
                    if (formatoPistas && pistas.size > 1) { miniPistas[indice] = editor.miniaturaCapaActual(pistaActiva); actualizarCelda(indice) }
                    if (!vistaPendiente && vistas[indice] != null) editor.modificado = true
                }
                // Priorizar la vista de reproducción y derivar de ella la miniatura.
                // No reconstruir el mismo documento dos veces a resoluciones diferentes.
                val ahora = SystemClock.uptimeMillis()
                val hdPosible = ahora >= pausaVistasHDHasta &&
                        MemoriaBract.disponible() >= MemoriaBract.margen + ladoHD.toLong() * ladoHD * 4L
                if (hdPosible && vistasHD[indice] == null) {
                    capturarHD(indice)
                }
                val orden = ordenMiniaturas()
                val vecino = if (hdPosible) orden.firstOrNull {
                    it != indice && vistasHD[it] == null && fotogramas[it] !in fallosVistasHD
                } else null
                if (vecino != null) {
                    val datos = fotogramas[vecino]
                    val igual = fotogramas.indices.firstOrNull {
                        it != vecino && vistasHD[it] != null && fotogramas[it] == datos && movimientosPara(it) == movimientosPara(vecino) &&
                                (it != indice || !datosPendientes)
                    }
                    val sesion = sesionVistas
                    val publicar: (Bitmap?) -> Unit = publicar@{ vista ->
                        if (sesion != sesionVistas || panel == null || fotogramas.getOrNull(vecino) != datos ||
                            (vecino == indice && datosPendientes)) return@publicar
                        if (vista != null && vistasHD[vecino] == null && maxOf(vista.width, vista.height) <= ladoHD.coerceAtLeast(1)) {
                            registrarVistaHD(vecino, vista)
                            if (vistas[vecino] == null) {
                                vistas[vecino] = reducirVista(vista, ladoVista)
                                actualizarCelda(vecino)
                            }
                            programarCodificacion()
                        } else if (vista == null && vistasHD[vecino] == null) fallosVistasHD.add(datos)
                    }
                    if (igual != null) publicar(vistasHD[igual])
                    else if (!editor.solicitarVistaGuardada(datos, ladoHD.coerceAtLeast(1), null,
                            kotlin.math.abs(vecino - indice) <= 1, movimientosPara(vecino), idsPistas(), publicar) && !editor.preparandoRaster()) {
                        fallosVistasHD.add(datos)
                    }
                    // Dejar espacio para la entrada táctil entre reconstrucciones completas.
                    principal.postDelayed(this, 300L)
                    return
                }
                // Alternativa para proyectos que no tienen memoria para una vista HD.
                val faltante = orden.firstOrNull {
                    it != indice && vistas[it] == null && it !in miniaturasFallidas
                }
                if (faltante != null) {
                    val datos = fotogramas[faltante]; val sesion = sesionVistas
                    if (!editor.solicitarVistaGuardada(datos, ladoVista, null, false, movimientosPara(faltante), idsPistas()) { b ->
                            if (sesion != sesionVistas || panel == null || fotogramas.getOrNull(faltante) != datos ||
                                (faltante == indice && datosPendientes)) return@solicitarVistaGuardada
                            miniaturasFallidas.add(faltante)
                            if (b != null) {
                                vistas[faltante] = b
                                miniaturasDatos[faltante] = null
                                actualizarCelda(faltante)
                                programarCodificacion()
                            }
                        } && !editor.preparandoRaster()) miniaturasFallidas.add(faltante)
                    principal.postDelayed(this, 300L)
                } else if (prepararMiniPista()) {
                    principal.postDelayed(this, 300L)
                } else if (ahora < pausaVistasHDHasta) {
                    principal.postDelayed(this, (pausaVistasHDHasta - ahora).coerceAtLeast(16L))
                }
            } catch (_: OutOfMemoryError) { }
            catch (_: Exception) { }
        }
    }

    // El presupuesto cuenta todos los fotogramas, incluso si son duplicados.
    // Se conserva la calidad original si cabe; en proyectos largos se reduce gradualmente.
    private fun ajustarPresupuestoHD() {
        val pixeles = (presupuestoHD / 4L / fotogramas.size.coerceAtLeast(1)).coerceAtLeast(1L)
        val maximo = minOf(ladoHDLimitado, editor.ladoVistaReproduccion(Long.MAX_VALUE))
        val posible = minOf(maximo, editor.ladoVistaReproduccion(pixeles))
        // Escalones para no redimensionar toda la caché al agregar cada fotograma.
        val escalones = intArrayOf(2048, 1920, 1600, 1440, 1280, 1080, 960,
            800, 720, 640, 512, 500, 480, 384, 320, 256, 224, 160, 128, 96, 64)
        val nuevoLado = if (posible == maximo) posible
        else escalones.firstOrNull { it <= posible } ?: posible
        if (nuevoLado == ladoHD) return
        val aumentar = nuevoLado > ladoHD && ladoHD > 0
        ladoHD = nuevoLado
        val reducidas = java.util.IdentityHashMap<Bitmap, Bitmap>()
        for (i in vistasHD.indices) {
            val b = vistasHD[i] ?: continue
            if (maxOf(b.width, b.height) <= ladoHD) {
                // Después de eliminar fotogramas puede haber espacio para recuperar calidad.
                if (aumentar && maxOf(b.width, b.height) < ladoHD) vistasHD[i] = null
                continue
            }
            vistasHD[i] = try {
                reducidas[b] ?: run {
                    val escala = ladoHD.toFloat() / maxOf(b.width, b.height)
                    val reducida = Bitmap.createScaledBitmap(b,
                        (b.width * escala).roundToInt().coerceAtLeast(1),
                        (b.height * escala).roundToInt().coerceAtLeast(1), true)
                    reducida.prepareToDraw()
                    reducidas[b] = reducida
                    reducida
                }
            } catch (_: OutOfMemoryError) { null }
            catch (_: Exception) { null }
        }
    }

    private fun registrarVistaHD(n: Int, b: Bitmap) {
        vistasHD[n] = b
        b.prepareToDraw()
        // Reemplazar la copia persistida de 128 px con la vista de reproducción.
        // Se conserva el formato anterior de guardado y su límite de texto.
        miniaturasDatos[n] = null
        if (navegando && candidato == n) mostrarVistaCandidato(n)
    }

    private fun capturarHD(n: Int): Bitmap {
        vistasHD[n]?.let { return it }
        if (ladoHD == 0) ajustarPresupuestoHD()
        val lado = ladoHD.coerceAtLeast(1)
        if (MemoriaBract.disponible() < MemoriaBract.margen + lado.toLong() * lado * 4L) {
            throw OutOfMemoryError("Memoria insuficiente para preparar la vista")
        }
        val b = editor.capturarVistaFotograma(lado)
        registrarVistaHD(n, b)
        programarCodificacion()
        return b
    }

    private fun actualizarVistaActual(altaCalidad: Boolean = true) {
        if (indice !in vistas.indices) return
        try {
            if (altaCalidad && vistasHD[indice] == null) {
                try { capturarHD(indice) } catch (_: OutOfMemoryError) { }
                catch (_: Exception) { }
            }
            if (vistaPendiente || vistas[indice] == null) {
                vistas[indice] = vistasHD[indice]?.let { reducirVista(it, ladoVista) }
                    ?: editor.capturarVistaFotograma(ladoVista)
                miniaturasDatos[indice] = null
                vistaPendiente = false
                actualizarCelda(indice)
                programarCodificacion()
            }
            programarCodificacion()
        } catch (_: OutOfMemoryError) {
            // Las miniaturas y el dibujo permanecen intactos.
            vistasHD[indice] = null
        } catch (_: Exception) {
            vistasHD[indice] = null
        }
    }

    private fun capturarActual(altaCalidad: Boolean = true, capturarMiniatura: Boolean = true) {
        if (enReproduccion) return
        asegurarInicial()
        principal.removeCallbacks(actualizarMiniatura)
        principal.removeCallbacks(guardarEnReposo)
        if (datosPendientes) {
            // datosFotograma aplica una selección pendiente antes de serializar.
            fotogramas[indice] = recibirDatosPista(editor.datosFotograma()); actualizarTituloPista()
            datosPendientes = false
            fuenteEditada()
        } else if (ordenActualPendiente && indice in fotogramas.indices) {
            // La próxima navegación puede guardar el documento vivo en la caché.
            // Asociarlo a la versión con el orden correcto, nunca a su clave anterior.
            fotogramas[indice] = destinoEditable(indice)
        }
        ordenActualPendiente = false
        principal.removeCallbacks(actualizarMiniatura)
        principal.removeCallbacks(guardarEnReposo)
        if (capturarMiniatura) {
            actualizarVistaActual(altaCalidad)
        } else if (vistaPendiente) {
            // Guardar los trazos ahora; la vista se regenerará fuera del salto.
            invalidarCompuesta(indice)
            actualizarCelda(indice)
        }
    }

    private fun activarIndice(n: Int, prepararVista: Boolean = true) {
        editor.previsualizarOpacidadCapa(-1, null)
        ajustandoOpacidad = false
        indice = n
        provisionalMovimiento = null; mostrarMovimientoActual(); programarFuentesMovimiento()
        actualizarReloj(n)
        if (arrastreCapa != null) terminarArrastreCapa()
        capasFotograma = -1
        // Conservar la altura del panel: ocultarlo y mostrarlo en cada salto
        // cambia las dimensiones del lienzo y provoca otra composición de Android.
        controlesCapas()
        programarCapas(120L)
        datosPendientes = false
        vistaPendiente = vistas[n] == null
        if (prepararVista) actualizarVistaActual()
        sincronizarCebolla()
    }
    private fun listo(): Boolean {
        if (arrastreCapa != null || exportacionVideo != null) return false
        cancelarSaltoPendiente()
        if (enReproduccion) return false
        if (editor.operacionImagenPendiente()) { aviso("Espera a que termine la importación o la copia"); return false }
        return true
    }
    private fun cargarIndice(n: Int): Boolean {
        return try {
            editor.cargarFotograma(JSONArray(if (formatoPistas) normalizarPista(fotogramas[n]) else fotogramas[n]))
            editor.mostrarMovimientos(movimientosPara(n))
            true
        } catch (_: OutOfMemoryError) {
            aviso("Memoria insuficiente para este fotograma"); false
        } catch (_: Exception) {
            aviso("No se pudo abrir el fotograma"); false
        }
    }
    private fun cambiar(n: Int, centrar: Boolean = true) {
        if (!listo() || n !in fotogramas.indices || n == indice) {
            inicioSolicitudDirecta = -1L
            return
        }
        cancelarPreparacionVecinos()
        principal.removeCallbacks(cargarVistasPendientes)
        val anterior = indice
        val inicioCambio = SystemClock.uptimeMillis()
        val esperaToque = if (inicioSolicitudDirecta >= 0L) inicioCambio - inicioSolicitudDirecta else -1L
        inicioSolicitudDirecta = -1L
        try {
            // Guardar los trazos, pero no generar imágenes antes de abrir el destino.
            capturarActual(altaCalidad = false, capturarMiniatura = false)
            val finGuardado = SystemClock.uptimeMillis()
            val destino = destinoEditable(n)
            val finNormalizado = SystemClock.uptimeMillis()
            editor.cambiarFotogramaRapido(fotogramas[anterior], destino)
            val finCarga = SystemClock.uptimeMillis()
            fotogramas[n] = destino
            activarIndice(n, prepararVista = false)
            editor.modificado = true
            actualizarCelda(anterior)
            actualizarCelda(n)
            etiqueta?.text = "${n + 1}/${fotogramas.size} · $fps FPS"
            if (centrar && !tocandoTira) desplazarASeleccion(n)
            val finCambio = SystemClock.uptimeMillis()
            val toque = if (esperaToque >= 0L) " · Toque ${esperaToque}ms" else ""
            mostrarDiagnostico("F${n + 1} · Total ${finCambio - inicioCambio}ms$toque\nGuardar ${finGuardado - inicioCambio} · JSON ${finNormalizado - finGuardado} · Carga ${finCarga - finNormalizado} · UI ${finCambio - finCarga} ms\n${editor.diagnosticoCarga()}")
        } catch (_: OutOfMemoryError) {
            mostrarDiagnostico("F${n + 1} · Memoria insuficiente")
            aviso("Memoria insuficiente")
        }
        catch (e: Exception) {
            mostrarDiagnostico("F${n + 1} · Error: ${e.javaClass.simpleName}")
            android.util.Log.w("BractRendimiento", "Error al cambiar", e)
            aviso("No se pudo cambiar de fotograma")
        }
        finally {
            ultimoSalto = SystemClock.uptimeMillis()
            principal.removeCallbacks(actualizarMiniatura)
            principal.postDelayed(actualizarMiniatura, 180L)
            programarVecino()
            programarVistasPendientes(650L)
        }
    }

    private fun ajustarAnchoTira() {
        val fila = tira ?: return
        val d = desplazador ?: return
        val lateral = ((d.width - dp(anchoFotogramaUI)) / 2).coerceAtLeast(0)
        val derecho = (lateral - dp(separacionFotogramaUI)).coerceAtLeast(0)
        if (fila.paddingLeft != lateral || fila.paddingRight != derecho) {
            fila.setPadding(lateral, 0, derecho, 0)
        }
        val anchoContenido = fotogramas.size * (dp(anchoFotogramaUI) + dp(separacionFotogramaUI)) + lateral + derecho
        fila.minimumWidth = anchoContenido
        val parametros = fila.layoutParams
        if (parametros != null && parametros.width != anchoContenido) {
            parametros.width = anchoContenido
            fila.layoutParams = parametros
        }
    }

    private fun desplazarASeleccion(n: Int, suave: Boolean = false) {
        val d = desplazador ?: return
        val celda = celdas.getOrNull(n) ?: return
        if (d.width <= 0 || celda.width <= 0) return
        val destino = (celda.left + celda.width / 2 - d.width / 2).coerceAtLeast(0)
        if (d.scrollX == destino) return
        centrando = true
        try {
            // El ajuste automático no selecciona otros dibujos durante su recorrido.
            if (suave && !tocandoTira) d.smoothScrollTo(destino, 0)
            else d.scrollTo(destino, 0)
        } finally { centrando = false }
    }
    private fun agregar(duplicar: Boolean) {
        if (!listo()) return
        try {
            capturarActual()
            if (fotogramas.size >= maxFotogramas) { aviso("Límite inicial: $maxFotogramas fotogramas"); return }
            val datos = if (duplicar) fotogramas[indice] else if (formatoPistas) normalizarPista(editor.datosFotogramaVacio()) else editor.datosFotogramaVacio()
            if (fotogramas.fold(0L) { total, f -> total + f.length.toLong() } + datos.length + textoObjetos() > maxDatos) {
                aviso("Límite de datos de animación. Usa menos imágenes o fotogramas"); return
            }
            val nuevo = indice + 1
            val vistaDuplicada = if (duplicar) vistas[indice] else null
            fotogramas.add(nuevo, datos)
            miniPistas.clear()
            vistas.add(nuevo, vistaDuplicada)
            miniaturasDatos.add(nuevo, if (duplicar) miniaturasDatos[indice] else null)
            miniaturasFallidas.clear()
            vistasHD.add(nuevo, if (duplicar) vistasHD[indice] else null)
            ajustarPresupuestoHD()
            if (duplicar) {
                // El dibujo ya está en memoria: no reconstruirlo para duplicarlo.
                editor.prepararDuplicado()
            } else {
                try {
                    editor.cambiarFotogramaRapido(fotogramas[indice], datos)
                } catch (e: OutOfMemoryError) {
                    fotogramas.removeAt(nuevo); vistas.removeAt(nuevo); vistasHD.removeAt(nuevo)
                    miniaturasDatos.removeAt(nuevo); ajustarPresupuestoHD()
                    throw e
                } catch (e: Exception) {
                    fotogramas.removeAt(nuevo); vistas.removeAt(nuevo); vistasHD.removeAt(nuevo)
                    miniaturasDatos.removeAt(nuevo); ajustarPresupuestoHD()
                    throw e
                }
            }
            desplazarClaves(nuevo, false)
            desplazarTramosObjeto(nuevo,false)
            activarIndice(nuevo, prepararVista = movimientos.isEmpty())
            if (movimientos.isNotEmpty()) invalidarMovimiento()
            editor.modificado = true
            refrescar(centrarSeleccion = true)
            programarVecino()
            programarVistasPendientes(500L)
        } catch (_: OutOfMemoryError) { aviso("Memoria insuficiente") }
        catch (_: Exception) { aviso("No se pudo crear el fotograma") }
    }
    // Eliminar una posición de tiempo completa, no solamente vaciar una capa.
    private fun confirmarEliminar(n: Int = indice) {
        if (!listo() || n !in fotogramas.indices || panel == null) return
        if (fotogramas.size <= 1) { aviso("Debe quedar al menos un fotograma"); return }
        if (formatoPistas && pistas.any { it.optBoolean("bloqueada", false) }) {
            aviso("Desbloquea las capas antes de eliminar un fotograma completo"); return
        }
        val cantidad = fotogramas.size
        val panelOrigen = panel
        AlertDialog.Builder(contexto).setTitle("Eliminar fotograma ${n + 1}")
            .setMessage("Se quitará este fotograma completo, incluidos sus dibujos en todas las capas. Los siguientes se desplazarán una posición. Esta acción no se puede deshacer." + if (movimientos.values.any { it.origen == n } || tramosObjeto.values.any { it.inicio == n }) " También se quitará el movimiento que utiliza este dibujo como origen." else "")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Eliminar") { _, _ ->
                if (panel !== panelOrigen || panel == null || !listo() ||
                    fotogramas.size != cantidad || n !in fotogramas.indices) return@setPositiveButton
                eliminarFotogramaCompleto(n)
            }.show()
    }

    private fun eliminarFotogramaCompleto(n: Int) {
        if (n !in fotogramas.indices || fotogramas.size <= 1) return
        if (formatoPistas && pistas.any { it.optBoolean("bloqueada", false) }) {
            aviso("Desbloquea las capas antes de eliminar un fotograma completo"); return
        }
        cancelarPreparacionVecinos()
        principal.removeCallbacks(cargarVistasPendientes)
        principal.removeCallbacks(actualizarMiniatura)
        principal.removeCallbacks(guardarEnReposo)
        principal.removeCallbacks(actualizarCapas)
        val actualAnterior = indice
        try {
            capturarActual(altaCalidad = false, capturarMiniatura = false)
            // Preparar el reemplazo antes de quitar datos. Si falla la carga,
            // el fotograma que se quería borrar sigue en la secuencia.
            if (n == actualAnterior) {
                val reemplazo = if (n < fotogramas.lastIndex) n + 1 else n - 1
                val destino = destinoEditable(reemplazo)
                editor.cambiarFotogramaRapido(fotogramas[actualAnterior], destino)
                fotogramas[reemplazo] = destino
            }
        } catch (_: OutOfMemoryError) {
            aviso("Memoria insuficiente; no se eliminó el fotograma")
            programarVecino(); programarVistasPendientes(); return
        } catch (_: Exception) {
            aviso("No se pudo eliminar el fotograma")
            programarVecino(); programarVistasPendientes(); return
        }
        // Invalidar resultados asíncronos que se refieren a índices anteriores.
        sesionVistas++
        leyendoMiniaturas = false; codificandoMiniaturas = false
        val teniaMovimientos = movimientos.isNotEmpty()
        desplazarClaves(n, true)
        desplazarTramosObjeto(n,true)
        fotogramas.removeAt(n)
        vistas.removeAt(n); vistasHD.removeAt(n); miniaturasDatos.removeAt(n)
        miniPistas.clear(); destinosNormalizados.clear()
        miniaturasFallidas.clear(); fallosVistasHD.clear()
        val destino = when {
            n < actualAnterior -> actualAnterior - 1
            n == actualAnterior -> n.coerceAtMost(fotogramas.lastIndex)
            else -> actualAnterior
        }
        ajustarPresupuestoHD()
        activarIndice(destino, prepararVista = false)
        if (teniaMovimientos) invalidarMovimiento()
        editor.modificado = true
        refrescar(centrarSeleccion = true)
        programarVecino()
        programarVistasPendientes(32L)
        aviso("Fotograma eliminado")
    }
    private fun elegirFps() {
        if (!listo()) return
        val valores = intArrayOf(6, 8, 12, 15, 24, 30)
        AlertDialog.Builder(contexto).setTitle("Fotogramas por segundo")
            .setSingleChoiceItems(valores.map { "$it FPS" }.toTypedArray(), valores.indexOf(fps)) { dialogo, n ->
                fps = valores[n]; fpsCargados = true; editor.modificado = true
                dialogo.dismiss(); refrescar()
            }.setNegativeButton("Cancelar", null).show()
    }

    // Play continuo: los dibujos se exponen a los FPS del proyecto; solo las
    // matrices de las claves se actualizan a la frecuencia de pantalla.
    // Un raster por contenido distinto. No se almacenan poses subfotograma.
    private data class SolicitudPlay(val datos: String, val posicion: Int)
    private data class EntradaPlay(val id: String, val opacidad: Int,
                                   val matriz: android.graphics.Matrix?, val fuente: Bitmap?, val clave: String?)
    private data class ClavePlay(
        val fotogramas: List<String>,
        val capas: List<String>,
        val movimientos: String,
        val fuentes: Map<FuenteClave, Bitmap>,
        val capasConObjetos: Set<String>
    )

    private data class EscenasPreparadas(val clave: ClavePlay, val escenas: List<List<CapaPlayBract>>)

    private class PreparacionPlay(val clave: ClavePlay, val presupuesto: Long) {
        val planes = ArrayList<List<EntradaPlay>>()
        val solicitudes = LinkedHashMap<String, SolicitudPlay>()
        val imagenes = HashMap<String, Bitmap>()
        var bytes = 0L
        var lado = 0
    }
    private var preparacionPlay: PreparacionPlay? = null
    private var escenasPlay: List<List<CapaPlayBract>>? = null
    private var escenasPreparadas: EscenasPreparadas? = null
    private var preparacionEnReposoFallida: ClavePlay? = null
    private val vistasConObjetosPlay = HashSet<Int>()

    fun objetosHorneadosEnPlay(): Boolean = fotogramaObjetoVisible(true) in vistasConObjetosPlay

    private fun requiereCapasSeparadas(): Boolean {
        if (tramosObjeto.isEmpty()) return false
        val frente = pistas.lastOrNull { it.optBoolean("visible", true) && it.optInt("opacidad", 100) > 0 }
            ?.optString("id") ?: return false
        return tramosObjeto.values.any { it.capa != frente && opacidadTramoObjeto(it.capa) > 0 }
    }

    private fun clavePlay(): ClavePlay = ClavePlay(
        fotogramas.toList(), pistas.map(JSONObject::toString), serializarMovimientos().toString(),
        fuentesMovimiento.toMap(), tramosObjeto.values.map { it.capa }.toSet()
    )

    private fun iniciarPreparacionPlay(clave: ClavePlay) {
        val presupuesto = minOf(24L * MemoriaBract.MIB, presupuestoHD,
            (MemoriaBract.disponible() - MemoriaBract.margen - 2L * editor.bytesFuenteMovimiento()).coerceAtLeast(0L))
        preparacionPlay = PreparacionPlay(clave, presupuesto)
    }

    private fun cederPreparacionPlay(): Boolean =
        dedoEnLienzo || navegando || tocandoTira || tocandoCapas || arrastreCapa != null ||
            ajustandoOpacidad || datosPendientes || exportacionVideo != null ||
            motorAudio.importandoAudio || editor.operacionImagenPendiente() ||
            SystemClock.uptimeMillis() < aperturaHasta || esperaEdicion()

    private val prepararPlayEnReposo = object : Runnable {
        override fun run() {
            if (panel == null || enReproduccion || !requiereCapasSeparadas() || !lienzo.isAttachedToWindow ||
                lienzo.windowVisibility != View.VISIBLE) return
            if (cederPreparacionPlay() || hayFuentesPendientes()) {
                principal.postDelayed(this, 350L)
                return
            }
            val clave = clavePlay()
            if (escenasPreparadas?.clave == clave || preparacionPlay?.clave == clave ||
                preparacionEnReposoFallida == clave) return
            escenasPreparadas = null
            iniciarPreparacionPlay(clave)
            principal.removeCallbacks(prepararPlayContinuo)
            principal.post(prepararPlayContinuo)
        }
    }

    private fun soltarPlayContinuo() {
        principal.removeCallbacks(prepararPlayContinuo)
        lienzo.removeCallbacks(pasoReproduccion)
        preparacionPlay = null
        escenasPlay = null
        for (n in vistasConObjetosPlay) if (n in vistasHD.indices) vistasHD[n] = null
        vistasConObjetosPlay.clear()
        editor.mostrarEscenaPlay(null)
        // No reciclar: el RenderThread puede seguir usando la última imagen.
    }

    private fun iniciarPlayContinuo(): Boolean {
        if (!formatoPistas || (movimientos.isEmpty() && !requiereCapasSeparadas()) ||
            fuentesFallidas.isNotEmpty()) return false
        val clave = clavePlay()
        val preparada = escenasPreparadas
        cursor = 0
        editorDesplazado = false
        if (preparada?.clave == clave) {
            escenasPlay = preparada.escenas
            iniciarReproduccion()
            return true
        }
        escenasPreparadas = null
        if (preparacionPlay?.clave != clave) iniciarPreparacionPlay(clave)
        preparando = true
        refrescar()
        principal.removeCallbacks(prepararPlayContinuo)
        principal.post(prepararPlayContinuo)
        return true
    }

    private fun prepararPlanPlay(p: PreparacionPlay, n: Int) {
        val datos = p.clave.fotogramas[n]
        val lista = listaPista(documentoPista(datos))
        val porId = HashMap<String, Pair<Int, JSONObject>>()
        for (i in 0 until lista.length()) lista.optJSONObject(i)?.let { porId[it.optString("id")] = i to it }
        val entradas = ArrayList<EntradaPlay>()
        val capasConObjetos = p.clave.capasConObjetos
        for (meta in pistas) {
            val id = meta.optString("id")
            val alpha = meta.optInt("opacidad",100).coerceIn(0,100)
            if (!meta.optBoolean("visible",true) || alpha == 0) continue
            val par = porId[id]
            val c = par?.second
            val trazos = c?.optJSONArray("trazos")
            val pista = movimientos[id]
            val pose = pista?.pose(n)
            val fuente = if (pose != null && pista != null) fuentesMovimiento[FuenteClave(id,pista.origenEn(n))] else null
            if (trazos == null || trazos.length() == 0) {
                // El origen se hereda únicamente si no hay dibujo propio.
                if (fuente != null && !fuente.isRecycled) entradas.add(EntradaPlay(id,alpha,null,fuente,null))
                else if (id in capasConObjetos) entradas.add(EntradaPlay(id,alpha,null,null,null))
                continue
            }
            // Un vaciado explícito no debe volver a mostrar la fuente heredada.
            if ((0 until trazos.length()).all { trazos.optJSONObject(it)?.optString("tipo") == "vacio_animado" }) {
                if (id in capasConObjetos) entradas.add(EntradaPlay(id,alpha,null,null,null))
                continue
            }
            val matriz = editor.matrizCapaPlay(c?.optJSONObject("transformacion"))
            if (fuente != null && !fuente.isRecycled && pista?.origenEn(n) == n && matriz.isIdentity) {
                entradas.add(EntradaPlay(id,alpha,null,fuente,null)); continue
            }
            // Misma lista de trazos = mismo raster puro, aun si sus matrices
            // de capa o sus poses difieren. No conservar copias del JSON.
            val hash = java.security.MessageDigest.getInstance("SHA-256")
                .digest(trazos.toString().toByteArray(Charsets.UTF_8))
            val clave = android.util.Base64.encodeToString(hash,android.util.Base64.NO_WRAP)
            if (!p.solicitudes.containsKey(clave)) p.solicitudes[clave] = SolicitudPlay(datos,requireNotNull(par).first)
            entradas.add(EntradaPlay(id,alpha,matriz, null, clave))
        }
        p.planes.add(entradas)
    }

    private fun fallbackPlayContinuo() {
        if (!preparando) {
            preparacionEnReposoFallida = preparacionPlay?.clave
            preparacionPlay = null
            principal.removeCallbacks(prepararPlayContinuo)
            return
        }
        soltarPlayContinuo()
        preparando = false
        aviso("Reproducción normal: no se pudo preparar la vista suave")
        iniciarPreparacionDiscreta()
    }

    private val prepararPlayContinuo: Runnable = object : Runnable {
        override fun run() {
            val p = preparacionPlay ?: return
            if (panel == null || !lienzo.isAttachedToWindow || reproduciendo ||
                lienzo.windowVisibility != View.VISIBLE) return
            if (!preparando && cederPreparacionPlay()) {
                principal.postDelayed(this, 240L)
                return
            }
            try {
                if (p.planes.size < p.clave.fotogramas.size) {
                    prepararPlanPlay(p,p.planes.size)
                    if (preparando) etiqueta?.text = "Preparando movimiento ${p.planes.size}/${fotogramas.size}"
                    principal.postDelayed(this, if (preparando) 1L else 16L)
                    return
                }
                if (p.lado == 0) {
                    val cantidad = p.solicitudes.size
                    if (cantidad > 0) {
                        val pixeles = p.presupuesto / (4L*cantidad)
                        p.lado = minOf(960,editor.ladoVistaReproduccion(pixeles.coerceAtLeast(1L)))
                        if (p.lado < 192) { fallbackPlayContinuo(); return }
                    } else p.lado = 1
                }
                val pendiente = p.solicitudes.entries.firstOrNull { it.key !in p.imagenes }
                if (pendiente == null) {
                    if (!preparando && p.clave != clavePlay()) {
                        preparacionPlay = null
                        programarVistasPendientes(350L)
                        return
                    }
                    val escenas = p.planes.map { lista -> lista.map { e ->
                        CapaPlayBract(e.id, e.fuente ?: e.clave?.let { requireNotNull(p.imagenes[it]) }, e.opacidad, e.matriz)
                    } }
                    escenasPreparadas = EscenasPreparadas(p.clave, escenas)
                    preparacionPlay = null
                    if (preparando) {
                        escenasPlay = escenas
                        iniciarReproduccion()
                    }
                    return
                }
                if (editor.preparandoRaster()) { principal.postDelayed(this,32L); return }
                if (MemoriaBract.disponible() < MemoriaBract.margen + 2L*editor.bytesFuenteMovimiento()) {
                    fallbackPlayContinuo(); return
                }
                val (clave,solicitud) = pendiente
                val iniciado = editor.solicitarCapaPlay(solicitud.datos,solicitud.posicion,p.lado) { b ->
                    if (preparacionPlay !== p || panel == null) return@solicitarCapaPlay
                    if (b == null || b.isRecycled || p.bytes + b.allocationByteCount > p.presupuesto) {
                        fallbackPlayContinuo(); return@solicitarCapaPlay
                    }
                    try {
                        p.bytes += b.allocationByteCount.toLong()
                        b.prepareToDraw(); p.imagenes[clave] = b
                        if (preparando) etiqueta?.text = "Preparando capas ${p.imagenes.size}/${p.solicitudes.size}"
                        principal.removeCallbacks(prepararPlayContinuo)
                        principal.postDelayed(prepararPlayContinuo, if (preparando) 1L else 16L)
                    } catch (_: OutOfMemoryError) { fallbackPlayContinuo() }
                    catch (_: Exception) { fallbackPlayContinuo() }
                }
                if (!iniciado) {
                    if (editor.preparandoRaster()) principal.postDelayed(this,32L) else fallbackPlayContinuo()
                } else if (preparacionPlay === p && clave !in p.imagenes) {
                    // Si un raster cancelado no publica, volver a intentarlo.
                    principal.postDelayed(this,500L)
                }
            } catch (_: OutOfMemoryError) { fallbackPlayContinuo() }
            catch (_: Exception) { fallbackPlayContinuo() }
        }
    }

    /** Los fotogramas editados ya tienen vista previa antes de pulsar Play. */
    private fun opcionesVideo() {
        if (!listo() || exportacionVideo != null) return
        if(motorAudio.importandoAudio) { aviso("Termina de importar el audio"); return }
        if (android.os.Build.VERSION.SDK_INT < 29) { aviso("Exportar a galería requiere Android 10 o posterior"); return }
        asegurarInicial()
        if (editor.preparandoRaster()) { aviso("Espera a que termine la preparación del fotograma"); return }
        editor.cancelarIdentificacionObjeto()
        try { capturarActual(false,false) } catch (_: Throwable) { aviso("No se pudo preparar el proyecto"); return }
        if (hayFuentesPendientes()) { programarFuentesMovimiento(0L); aviso("Preparando dibujos de origen. Vuelve a pulsar Compartir y exportar"); return }
        if (fuentesFallidas.isNotEmpty()) { aviso("Falta un dibujo de origen. No se exportará incompleto"); return }
        val caja = LinearLayout(contexto).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(8)) }
        fun texto(s: String) { caja.addView(TextView(contexto).apply { text=s; textSize=14f; setPadding(0,dp(10),0,dp(4)) }) }
        fun opciones(valores: List<String>): android.widget.Spinner = android.widget.Spinner(contexto).apply {
            adapter=android.widget.ArrayAdapter(contexto,android.R.layout.simple_spinner_dropdown_item,valores)
            caja.addView(this)
        }
        texto("Nombre del video")
        val nombre=android.widget.EditText(contexto).apply { setSingleLine(true); setText("BractAnimovia_"+java.text.SimpleDateFormat("yyyyMMdd_HHmmss",java.util.Locale.US).format(java.util.Date())); caja.addView(this) }
        texto("Resolución · respeta el formato del proyecto")
        val resolucion=opciones(listOf("1080p · Full HD", "720p · HD"))
        texto("Fotogramas por segundo del video")
        val valores=listOf(fps,24,30,60).distinct()
        val velocidad=opciones(valores.map { "$it FPS" + if(it==fps) " · proyecto" else " · interpolado" })
        if (fps<24) velocidad.setSelection(valores.indexOf(24))
        texto("MP4 / H.264 · sin audio · fondo transparente se guarda blanco. El proyecto no cambia." +
                if(motorAudio.hayAudio) " Las pistas se escuchan en el editor; todavía no se incluyen en el MP4." else "")
        AlertDialog.Builder(contexto).setTitle("Exportar video").setView(caja).setNegativeButton("Cancelar",null)
            .setPositiveButton("Exportar") { _,_ ->
                val nom=nombre.text.toString().trim().removeSuffix(".mp4").replace(Regex("[^\\p{L}\\p{N} ._-]"),"_").take(80).ifBlank { "BractAnimovia" }
                iniciarVideo(nom,if(resolucion.selectedItemPosition==0) 1080 else 720,valores[velocidad.selectedItemPosition])
            }.show()
    }

    private fun iniciarVideo(nombre: String, calidad: Int, fpsSalida: Int) {
        if (!listo() || editor.preparandoRaster()) { aviso("El editor está preparando un fotograma"); return }
        val cancelado=java.util.concurrent.atomic.AtomicBoolean(false)
        val datos: List<String>
        val ordenCapas: List<String>
        val objetos: List<ObjetoVideoBract>
        val antiguos: Map<String,PistaMovimiento>
        val fuentes: Map<FuenteClave,Bitmap>
        try {
            capturarActual(false,false)
            datos = fotogramas.toList()
            ordenCapas = idsPistas()
            objetos=tramosObjeto.values.map { o ->
                val copia=TramoObjetoBract(o.id,o.capa,o.nombre,o.inicio,o.fin,o.x,o.y,o.png,o.imagen)
                copia.claves.clear(); copia.claves.putAll(o.claves)
                for ((n,lista) in o.borrados) check(copia.prepararRecorte(n,lista)) { "No se pudo recuperar el borrado de un objeto" }
                ObjetoVideoBract(copia,opacidadTramoObjeto(o.capa))
            }
            antiguos=movimientos.mapValues { (_,p) -> PistaMovimiento(p.origen,p.curva,java.util.TreeMap(p.claves),java.util.TreeMap(p.tramos)) }
            fuentes=HashMap(fuentesMovimiento)
        } catch (_: OutOfMemoryError) { aviso("Memoria insuficiente para exportar"); return }
        catch (e: Exception) { aviso(e.message ?: "No se pudo preparar el video"); return }
        val (w0,h0)=editor.dimensionesVideo()
        val escala=minOf(calidad.toDouble()/minOf(w0,h0), (calidad*16.0/9.0)/maxOf(w0,h0))
        val w=(w0*escala/2).roundToInt().coerceAtLeast(1)*2
        val h=(h0*escala/2).roundToInt().coerceAtLeast(1)*2
        val fpsOrigen=fps
        val total= ((datos.size.toLong()*fpsSalida+fpsOrigen-1)/fpsOrigen).toInt().coerceAtLeast(1)
        exportacionVideo=cancelado
        cancelarPreparacionVecinos()
        principal.removeCallbacks(cargarVistasPendientes); principal.removeCallbacks(actualizarMiniatura)
        principal.removeCallbacks(guardarEnReposo); principal.removeCallbacks(prepararFuentesMovimiento)
        val panelProgreso=LinearLayout(contexto).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(14),dp(20),dp(14)) }
        val mensaje=TextView(contexto).apply { text="$w × $h · $fpsSalida FPS\nPreparando video" }
        val progreso=android.widget.ProgressBar(contexto,null,android.R.attr.progressBarStyleHorizontal).apply { max=100 }
        panelProgreso.addView(mensaje); panelProgreso.addView(progreso)
        val ventana=AlertDialog.Builder(contexto).setTitle("Exportando MP4").setView(panelProgreso)
            .setCancelable(false).setNegativeButton("Cancelar",null).create()
        ventana.show()
        ventana.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setOnClickListener { cancelado.set(true); mensaje.text="Cancelando…"; it.isEnabled=false }
        ventana.setOnDismissListener { cancelado.set(true) }
        val ui=Handler(Looper.getMainLooper())
        val app=contexto.applicationContext
        val panelExportacion=panel
        val terminar: (String?,android.net.Uri?)->Unit = { error,uri ->
            ui.post {
                val vigente = exportacionVideo===cancelado
                if (vigente) exportacionVideo=null
                ventana.setOnDismissListener(null)
                if (ventana.isShowing) ventana.dismiss()
                if (uri != null) ultimoVideoExportado=uri
                if (vigente && panel === panelExportacion && panel != null && lienzo.isAttachedToWindow) {
                    if (uri != null) mostrarVideoTerminado(uri,nombre,w,h,fpsSalida)
                    else aviso(error ?: "Exportación cancelada")
                    programarVistasPendientes(250L)
                }
            }
        }
        try { Thread({
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                val uri = editor.crearRenderVideo(ordenCapas).use { render ->
                    check(android.os.Build.VERSION.SDK_INT >= 29) { "Exportar a galería requiere Android 10 o posterior" }
                    CodificadorVideoBract.exportar(app,nombre,w,h,fpsSalida,total,cancelado,
                        pintar={ i,b ->
                            val tiempo=(i.toDouble()*fpsOrigen/fpsSalida).toFloat()
                            val n=tiempo.toInt().coerceIn(0,datos.lastIndex)
                            val poses=LinkedHashMap<String,MovimientoCapaBract>()
                            for ((id,p) in antiguos) p.pose(tiempo)?.let { poses[id]=MovimientoCapaBract(it,fuentes[FuenteClave(id,p.origenEn(n))]) }
                            render.render(datos[n],b,poses,objetos,n,tiempo)
                        }, avance={ n -> if(n==total || n%maxOf(1,fpsSalida/4)==0) ui.post {
                            if(ventana.isShowing && !cancelado.get()) {
                                val porcentaje=(n.toLong()*100/total).toInt().coerceAtMost(99)
                                progreso.progress=porcentaje
                                mensaje.text=if(n==total) "$w × $h · $fpsSalida FPS\n99% · Finalizando y guardando…"
                                else "$w × $h · $fpsSalida FPS\n$porcentaje% · $n / $total fotogramas"
                            }
                        } })
                }
                terminar(null,uri)
            } catch (e: java.util.concurrent.CancellationException) { terminar(null,null) }
            catch (_: OutOfMemoryError) { terminar("Memoria insuficiente. Prueba 720p",null) }
            catch (e: Exception) { android.util.Log.e("BractVideo","Exportación",e); terminar("No se pudo exportar: "+(e.message ?: "error del codificador"),null) }
        },"Bract-ExportarMP4").start() } catch (_: Throwable) { terminar("No se pudo iniciar la exportación",null) }
    }

    private fun reproducir() {
        if (!listo()) return
        if(motorAudio.importandoAudio) { aviso("Termina de importar el audio"); return }
        editor.cancelarIdentificacionObjeto()
        try { capturarActual() }
        catch (_: OutOfMemoryError) { aviso("Memoria insuficiente"); return }
        catch (_: Exception) { aviso("No se pudo preparar el fotograma"); return }
        if (fotogramas.size < 2) { aviso("Crea al menos dos fotogramas"); return }
        if (hayFuentesPendientes()) {
            programarFuentesMovimiento(0L); aviso("Preparando dibujos de movimiento; vuelve a pulsar ▶"); return
        }
        if (fuentesFallidas.isNotEmpty()) aviso("Algún dibujo de origen no está disponible; se reproducirán las capas disponibles")
        cancelarPreparacionVecinos()
        principal.removeCallbacks(cargarVistasPendientes)
        // Evitar que dos decodificadores compitan mientras suena el audio.
        // Una onda completa se conserva; si estaba calculándose se reanuda
        // desde refrescar() al detener la reproducción.
        if(motorAudio.calculandoOndas) motorAudio.cancelarOndasAudio()
        if(motorAudio.hayAudio) motorAudio.prepararAudioPlay()
        if (iniciarPlayContinuo()) return
        principal.removeCallbacks(prepararPlayContinuo)
        preparacionPlay = null
        iniciarPreparacionDiscreta()
    }

    private fun iniciarPreparacionDiscreta() {
        // Con memoria limitada, componer los objetos en su capa en las poses discretas.
        if (requiereCapasSeparadas()) {
            for (o in tramosObjeto.values) for (n in (o.inicio + 1)..minOf(o.fin, vistasHD.lastIndex)) {
                vistasConObjetosPlay.add(n)
                vistasHD[n] = null
            }
        }
        if (vistasHD.all { it != null }) {
            iniciarReproduccion()
            return
        }
        // Proyectos abiertos de disco: preparar únicamente vistas que falten.
        preparando = true
        cursor = 0
        editorDesplazado = false
        editor.mostrarVistaFotograma(vistasHD[indice])
        refrescar()
        principal.post(prepararSiguiente)
    }

    private fun iniciarReproduccion() {
        preparando = false
        reproduciendo = true
        cursor = 0
        ultimoMostrado = -1
        refrescar()
        inicioReproduccion = SystemClock.uptimeMillis()
        // Mostrar el primer fotograma inmediatamente, sin reconstruir sus capas.
        pasoReproduccion.run()
    }

    private val prepararSiguiente: Runnable = object : Runnable {
        @androidx.annotation.MainThread
        override fun run() {
            if (!preparando) return
            try {
                while (cursor < vistasHD.size && vistasHD[cursor] != null) cursor++
                if (cursor >= vistasHD.size) {
                    if (editorDesplazado && !cargarIndice(indice)) { detener(); return }
                    editorDesplazado = false
                    iniciarReproduccion()
                    return
                }
                // Una sola reconstrucción por iteración para ceder el hilo a la interfaz.
                editorDesplazado = true
                if (!cargarIndice(cursor)) { detener(); return }
                if (cursor in vistasConObjetosPlay) {
                    val hd = editor.capturarVistaFotograma(ladoHD.coerceAtLeast(1), cursor)
                    hd.prepareToDraw()
                    vistasHD[cursor] = hd
                } else {
                    val hd = capturarHD(cursor)
                    if (vistas[cursor] == null) vistas[cursor] = reducirVista(hd, ladoVista)
                    programarCodificacion()
                }
                actualizarCelda(cursor)
                cursor++
                etiqueta?.text = "Preparando $cursor/${fotogramas.size}"
                principal.postDelayed(this, 16L)
            } catch (_: OutOfMemoryError) {
                // Reintentar con un presupuesto más conservador, sin recurrir a la miniatura.
                if (ladoHD > 320) {
                    ladoHDLimitado = (ladoHD * 0.7f).roundToInt().coerceAtLeast(320)
                    ajustarPresupuestoHD()
                    cursor = 0
                    if (!avisoCalidad) {
                        avisoCalidad = true
                        aviso("Memoria limitada: ajustando calidad de reproducción")
                    }
                    principal.postDelayed(this, 40L)
                } else { detener(); aviso("Memoria insuficiente para reproducir") }
            }
            catch (_: Exception) { detener(); aviso("No se pudo preparar la reproducción") }
        }
    }
    private val pasoReproduccion: Runnable = object : Runnable {
        @androidx.annotation.MainThread
        override fun run() {
            if (!reproduciendo || fotogramas.isEmpty()) return
            val transcurrido = (SystemClock.uptimeMillis() - inicioReproduccion).coerceAtLeast(0L)
            val relojFrames = transcurrido * fps
            if(motorAudio.hayAudio) motorAudio.sincronizarAudioPlay(relojFrames)
            val paso = relojFrames / 1000L
            cursor = (paso % fotogramas.size).toInt()
            // Una sola muestra del reloj para la exposición y las matrices.
            val tiempo = cursor + (relojFrames % 1000L) / 1000f
            tiempoObjetosPlay = tiempo
            val escenas = escenasPlay
            if (escenas != null) {
                // Evitar deriva: partir siempre del tiempo transcurrido real.
                val poses = LinkedHashMap<String, PoseClaveBract>()
                for ((id,pista) in movimientos) pista.pose(tiempo)?.let { poses[id]=it }
                editor.mostrarEscenaPlay(escenas[cursor],poses)
            }
            if (cursor != ultimoMostrado) {
                val anterior = ultimoMostrado
                ultimoMostrado = cursor
                if (escenas == null) editor.mostrarVistaFotograma(vistasHD[cursor])
                etiqueta?.text = "▶ ${cursor + 1}/${fotogramas.size} · $fps FPS"
                actualizarReloj(cursor)
                actualizarCelda(anterior)
                actualizarCelda(cursor)
                if (tramosObjeto.isNotEmpty()) lienzo.invalidate()
            }
            val interpolando = cursor !in vistasConObjetosPlay && tramosObjeto.values.any { o ->
                cursor > o.inicio && cursor < o.fin && o.claves.higherKey(cursor) != null &&
                    opacidadTramoObjeto(o.capa) > 0 && !o.imagen.isRecycled
            }
            if (interpolando) lienzo.invalidate()
            if (escenas != null || interpolando) lienzo.postOnAnimation(this)
            else {
                // Redondear al siguiente milisegundo, no despertarse antes de la frontera.
                val siguiente = inicioReproduccion + ((paso + 1) * 1000L + fps - 1L) / fps
                principal.postDelayed(this, (siguiente - SystemClock.uptimeMillis()).coerceAtLeast(1L))
            }
        }
    }
    private fun pausar() {
        val destino = if (reproduciendo) cursor else indice
        detener()
        if (destino != indice) cambiar(destino)
    }
    fun detener() {
        motorAudio.soltarAudio()
        val restaurar = editorDesplazado
        principal.removeCallbacks(prepararSiguiente); principal.removeCallbacks(pasoReproduccion)
        soltarPlayContinuo()
        preparando = false; reproduciendo = false
        editorDesplazado = false
        ultimoMostrado = -1
        editor.mostrarVistaFotograma(null)
        if (restaurar && indice in fotogramas.indices) cargarIndice(indice)
        mostrarMovimientoActual()
        // Las vistas siguen disponibles para la próxima reproducción y las miniaturas.
        refrescar()
        programarVistasPendientes()
    }
    // Solo descartar vistas derivadas; nunca los dibujos ni las miniaturas persistentes.
    fun liberarVistasReproduccion() {
        if (enReproduccion) return
        descartarEscenasPreparadas()
        limpiarCebolla()
        for (i in vistasHD.indices) vistasHD[i] = null
        pausaVistasHDHasta = SystemClock.uptimeMillis() + 3000L
        fallosVistasHD.clear()
        cancelarPreparacionVecinos()
        principal.removeCallbacks(cargarVistasPendientes)
        principal.removeCallbacks(actualizarMiniatura)
    }

    fun reanudarVistas() {
        fuentesFallidas.clear(); mostrarMovimientoActual(); programarFuentesMovimiento()
        if (panel == null || enReproduccion) return
        colocarBotonColor()
        programarVecino()
        programarVistasPendientes(500L)
        if (datosPendientes) principal.postDelayed(guardarEnReposo, 650L)
    }

    private fun descartarEscenasPreparadas() {
        principal.removeCallbacks(prepararPlayEnReposo)
        principal.removeCallbacks(prepararPlayContinuo)
        preparacionPlay = null
        escenasPreparadas = null
        preparacionEnReposoFallida = null
    }

    fun desconectar() {
        descartarEscenasPreparadas()
        motorAudio.desconectar()
        exportacionVideo?.set(true)
        // Android está recorriendo los hijos del contenedor en onDetachedFromWindow.
        // No quitar hermanos, modificar sus visibilidades ni reconstruir el panel aquí.
        val panelAnterior = panel
        val compartirAnterior = botonCompartirVideo
        val filaCompartirAnterior = filaCompartirPropia
        botonCompartirVideo = null; filaCompartirPropia = null
        val controlesAnteriores = controlesOriginales.toList()
        val restauracionesAnteriores = restaurarUICompacta.toList()
        restaurarUICompacta.clear()
        if (panelAnterior == null && limpiezaPanelPendiente != null) return
        val ubicacionesAnteriores = ubicacionesColor.toList()
        val paletaAnterior = ventanaPaleta
        val colorAnterior = ventanaColor
        val grosorAnterior = ventanaGrosor
        for (limpiar in limpiarGestosGrosor) limpiar()
        limpiarGestosGrosor.clear()
        ventanaGrosor = null; etiquetaGrosor = null
        lienzo.removeOnLayoutChangeListener(alCambiarMarcoColor)
        ventanaPaleta = null; ventanaColor = null
        contenidoPaleta = null; contenedorPaleta = null
        ubicacionesColor.clear()
        panel = null
        modoMovimiento=false; limpiarFuentesMovimiento(); editor.mostrarMovimientos(emptyMap()); botonMovimiento=null; botonAccionObjeto=null; botonQuitarClaveObjeto=null; marcasMovimiento.clear()
        sesionVistas++
        limpiarCebolla()
        // El Handler pertenece exclusivamente a esta línea de tiempo.
        limpiezaPanelPendiente?.let { principal.removeCallbacks(it) }
        principal.removeCallbacksAndMessages(null)
        (desplazador as? TiraDeslizable)?.let {
            it.alTocar = null; it.alDesplazar = null; it.alGestoVertical = null
        }
        scrollCapas?.removeCallbacks(avanzarArrastreCapa)
        arrastreCapa = null; sobreCapas = false; destinoCapa = -1; tocandoCapas = false
        editor.previsualizarOpacidadCapa(-1, null)
        navegando = false; confirmacionDirecta = false; candidato = -1
        desplazamientoUsuario = false; centrando = false
        preparando = false; reproduciendo = false; ultimoMostrado = -1
        soltarPlayContinuo()
        editor.mostrarVistaFotograma(null)
        leyendoMiniaturas = false; codificandoMiniaturas = false
        // Conservar JSON y miniaturas comprimidas; soltar solo imágenes derivadas.
        for (i in vistas.indices) vistas[i] = null
        for (i in vistasHD.indices) vistasHD[i] = null
        miniPistas.clear(); destinosNormalizados.clear(); fallosVistasHD.clear(); miniaturasFallidas.clear()
        fallosCodificacion.clear()
        vistaPendiente = true
        panelCapas = null; asaCapas = null; capasDesplegadas = false
        tiraCapas = null; scrollCapas = null; etiquetaCapas = null
        capaAnterior = null; capaSiguiente = null; crearCapa = null; ajustesCapas = null
        tarjetasCapas.clear(); imagenesCapas.clear(); nombresCapas.clear()
        ojosCapas.clear(); candadosCapas.clear(); opacidadesCapas.clear(); porcentajesCapas.clear(); ajustandoOpacidad = false; botonesCebolla.clear()
        datosCapas = emptyList(); capasFotograma = -1
        aperturaHasta = 0L
        tira = null
        tocandoTira = false; dedoEnLienzo = false
        barraObjeto?.cancelarArrastre(); barraObjeto=null
        desplazador = null; centroIndicador = null
        etiqueta = null; relojAnimacion = null; tituloPista = null
        etiquetaDiagnostico = null; inicioSolicitudDirecta = -1L
        botonPlay = null; botonFps = null; botonColores = null
        botonesEdicion.clear(); controlesOriginales.clear()
        celdas.clear(); miniaturas.clear()

        // Retirar el panel antiguo únicamente después del recorrido de Android.
        // Si se reutiliza el lienzo, montar() también ejecuta esta limpieza antes de añadir otro.
        val limpieza = object : Runnable {
            override fun run() {
                if (limpiezaPanelPendiente !== this) return
                limpiezaPanelPendiente = null
                paletaAnterior?.setOnDismissListener(null)
                paletaAnterior?.dismiss()
                colorAnterior?.dismiss()
                grosorAnterior?.dismiss()
                compartirAnterior?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
                filaCompartirAnterior?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
                if (panelAnterior != null) {
                    (panelAnterior.parent as? android.view.ViewGroup)?.removeView(panelAnterior)
                }
                // Restaurar la ubicación original después del detach, nunca durante el recorrido.
                for (u in ubicacionesAnteriores.sortedBy { it.posicion }) {
                    (u.vista.parent as? android.view.ViewGroup)?.removeView(u.vista)
                    u.padre.addView(u.vista, u.posicion.coerceIn(0, u.padre.childCount), u.parametros)
                }
                for ((v, visibilidad) in controlesAnteriores) v.visibility = visibilidad
                for (restaurar in restauracionesAnteriores.asReversed()) restaurar()
            }
        }
        limpiezaPanelPendiente = limpieza
        principal.post(limpieza)
    }

    private fun menuFotograma(ancla: View, n: Int) {
        if (enReproduccion || n !in fotogramas.indices || arrastreCapa != null) return
        val menu = android.widget.PopupMenu(contexto, ancla)
        menu.menu.add(0, 1, 0, "Copiar fotograma")
        menu.menu.add(0, 2, 1, "Pegar fotograma").isEnabled = copiaFotograma != null
        menu.menu.add(0, 3, 2, "Vaciar fotograma")
        menu.menu.add(0, 4, 3, "Eliminar fotograma completo").isEnabled = fotogramas.size > 1
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> editarFotograma(n, 1)
                4 -> confirmarEliminar(n)
                2, 3 -> {
                    val accion = item.itemId
                    AlertDialog.Builder(contexto)
                        .setTitle(if (accion == 2) "Pegar en fotograma ${n + 1}" else "Vaciar fotograma ${n + 1}")
                        .setMessage("Solo se sustituirá el dibujo de la capa seleccionada. Las demás capas se conservan.")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton(if (accion == 2) "Pegar" else "Vaciar") { _, _ -> editarFotograma(n, accion) }
                        .show()
                }
            }
            true
        }
        menu.show()
    }

    private fun editarFotograma(n: Int, accion: Int) {
        if (!listo() || n !in fotogramas.indices) return
        if (accion != 1 && formatoPistas && pistas[pistaActiva].optBoolean("bloqueada",false)) {
            aviso("Desbloquea la capa para modificar el fotograma"); return
        }
        try {
            capturarActual(altaCalidad = false)
            if (accion == 1) {
                copiaFotograma = if (formatoPistas) datosSoloPista(n).getJSONObject(0).getJSONArray("capas").getJSONObject(0).toString() else fotogramas[n]
                aviso("Fotograma copiado")
                return
            }
            val nuevo = if (formatoPistas) {
                val d = documentoPista(normalizarPista(fotogramas[n])); val cs = listaPista(d); val meta = pistas[pistaActiva]
                val contenido = if (accion == 2) JSONObject(copiaFotograma ?: return) else vaciaPista(meta).apply {
                    if (poseEn(n,meta.optString("id")) != null) put("trazos", JSONArray().put(JSONObject()
                        .put("color",Color.BLACK).put("grosor",1).put("opacidad",100).put("borrar",false)
                        .put("tipo","vacio_animado").put("pincel","tinta").put("relleno",false).put("puntos",JSONArray().put(0).put(0))))
                }
                for (k in listOf("id", "nombre", "visible", "bloqueada", "opacidad")) if (meta.has(k)) contenido.put(k,meta.get(k))
                cs.put(pistaActiva,contenido); serialPista(d)
            } else if (accion == 2) copiaFotograma ?: return else editor.datosFotogramaVacio()
            val total = fotogramas.indices.fold(0L) { suma, i -> suma + (if (i == n) nuevo else fotogramas[i]).length }
            if (total + textoObjetos() > maxDatos) { aviso("Límite de datos de la animación"); return }
            if (nuevo == fotogramas[n]) return
            cancelarPreparacionVecinos()
            principal.removeCallbacks(cargarVistasPendientes)
            principal.removeCallbacks(actualizarCapas)
            if (n == indice) editor.cambiarFotogramaRapido(fotogramas[n], nuevo)
            fotogramas[n] = nuevo
            marcarFuenteEditada(n); fuenteEditada()
            vistas[n] = null; vistasHD[n] = null; miniaturasDatos[n] = null
            miniaturasFallidas.remove(n); fallosVistasHD.clear(); miniPistas.remove(n)
            if (n == indice) {
                datosPendientes = false; vistaPendiente = true
                capasFotograma = -1; scrollCapas?.visibility = View.GONE
                controlesCapas(); programarCapas(80L)
            }
            editor.modificado = true
            actualizarCelda(n)
            programarVistasPendientes(32L); programarVecino()
            aviso(if (accion == 2) "Fotograma pegado" else "Fotograma vacío")
        } catch (_: OutOfMemoryError) { aviso("Memoria insuficiente") }
        catch (_: Exception) { aviso("No se pudo editar el fotograma") }
    }

    private fun actualizarCelda(i: Int) {
        if (i !in celdas.indices || i !in vistas.indices) return
        val seleccion = if (reproduciendo && ultimoMostrado >= 0) ultimoMostrado
        else if (navegando && candidato >= 0) candidato else indice
        val celda = celdas[i]
        val activa = i == seleccion
        if (celda.isSelected != activa) celda.isSelected = activa
        celda.isEnabled = !enReproduccion
        marcasMovimiento.getOrNull(i)?.let { marca ->
            val clave = idMovimiento()?.let { movimientos[it]?.claves?.containsKey(i) } == true ||
                    tramosObjeto.values.any { it.capa == pistas.getOrNull(pistaActiva)?.optString("id") && it.claves.containsKey(i) }
            marca.visibility = if (clave) View.VISIBLE else View.GONE
        }
        val imagen = miniaturas[i]
        val vista = if (formatoPistas && pistas.size > 1) miniPistas[i] else vistas[i]
        if ((imagen.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap !== vista) {
            imagen.setImageBitmap(vista)
        }
    }

    private fun refrescar(centrarSeleccion: Boolean = false) {
        sincronizarCebolla()
        controlesCapas()
        if (!enReproduccion) programarCapas(160L)
        botonPlay?.text = if (enReproduccion) "Ⅱ" else "▶"
        botonFps?.text = "$fps FPS"
        motorAudio.actualizarAudioUI()
        actualizarBotonMovimiento()
        botonColores?.isEnabled = !enReproduccion
        if (enReproduccion) ventanaPaleta?.dismiss()
        for (b in botonesEdicion) b.isEnabled = !enReproduccion
        val posicionTiempo = when {
            reproduciendo -> cursor
            navegando && candidato in fotogramas.indices -> candidato
            else -> indice
        }
        actualizarReloj(posicionTiempo)
        etiqueta?.text = if (preparando) "Preparando…" else "${posicionTiempo + 1}/${fotogramas.size.coerceAtLeast(1)} · $fps FPS"
        val fila = tira ?: return
        ajustarAnchoTira()
        // No recrear toda la tira cada vez que se cambia de fotograma.
        if (celdas.size != fotogramas.size) {
            fila.removeAllViews()
            celdas.clear(); miniaturas.clear(); marcasMovimiento.clear()
            for (i in fotogramas.indices) {
                val imagen = ImageView(contexto).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setBackgroundColor(Color.parseColor("#20262D"))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                val numero = TextView(contexto).apply {
                    text = "${i + 1}"; textSize = 10f; gravity = Gravity.CENTER
                    setTextColor(blanco)
                }
                val celda = LinearLayout(contexto).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(2), dp(2), dp(2), dp(1))
                    contentDescription = "Fotograma ${i + 1}"
                    background = android.graphics.drawable.StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_selected), superficie(acento))
                        addState(intArrayOf(), superficie(acero))
                    }
                    addView(imagen, LinearLayout.LayoutParams(-1, 0, 1f))
                    val pie = fila()
                    pie.addView(numero, LinearLayout.LayoutParams(0, -1, 1f))
                    val marca = TextView(contexto).apply {
                        text="◆"; textSize=10f; gravity=Gravity.CENTER; setTextColor(violetaMovimiento)
                        visibility=View.GONE; contentDescription="Fotograma clave"
                    }
                    marcasMovimiento.add(marca)
                    pie.addView(marca, LinearLayout.LayoutParams(dp(11), -1))
                    val opciones = TextView(contexto).apply {
                        text = "⋯"; textSize = 18f; gravity = Gravity.CENTER; setTextColor(blanco)
                        contentDescription = "Opciones del fotograma ${i + 1}"
                        isFocusable = false
                        setOnClickListener {
                            val ancla = this
                            principal.post {
                                if (!ancla.isAttachedToWindow || tocandoTira || enReproduccion) return@post
                                cancelarSaltoPendiente()
                                menuFotograma(ancla, i)
                            }
                        }
                    }
                    pie.addView(opciones, LinearLayout.LayoutParams(dp(22), -1))
                    addView(pie, LinearLayout.LayoutParams(-1, dp(20)))
                    setOnClickListener { solicitarCambio(i) }
                    // Pulsación mantenida nativa (~medio segundo). El scroll de
                    // Android cancela el gesto al arrastrar horizontal o verticalmente.
                    setOnLongClickListener {
                        if (!isAttachedToWindow || enReproduccion || arrastreCapa != null) false
                        else {
                            cancelarSaltoPendiente()
                            confirmarEliminar(i)
                            true
                        }
                    }
                    isFocusable = false
                    isFocusableInTouchMode = false
                }
                fila.addView(celda, LinearLayout.LayoutParams(dp(anchoFotogramaUI), dp(altoFotogramaUI)).apply { marginEnd = dp(separacionFotogramaUI) })
                celdas.add(celda); miniaturas.add(imagen)
            }
        }
        for (i in celdas.indices) actualizarCelda(i)
        actualizarBarraObjeto()
        val seleccionada = celdas.getOrNull(indice) ?: return
        if (centrarSeleccion && !enReproduccion) desplazador?.post(object : Runnable {
            @androidx.annotation.MainThread
            override fun run() {
                val d = desplazador ?: return
                if (seleccionada.parent !== tira || tocandoTira || seleccionada !== celdas.getOrNull(indice)) return
                if (!navegando) desplazarASeleccion(indice)
            }
        })
    }

    /** Compatible con el antiguo guardado JSONArray: un dibujo antiguo es el fotograma 1. */
    fun serializar(): JSONArray {
        cancelarSaltoPendiente()
        // Guardar los trazos sin generar nuevas imágenes justo antes de salir.
        // Si la reproducción preparaba otra pose, sus datos originales ya están guardados.
        if (!editorDesplazado) capturarActual(altaCalidad = false, capturarMiniatura = false)
        val lista = JSONArray()
        // El orden global se guarda en capas_animacion; cada dibujo conserva el ID de su capa.
        for (datos in fotogramas) lista.put(datos)
        // Conservar las miniaturas persistentes existentes; las demás se regeneran al abrir.
        val mini = JSONArray()
        for (i in fotogramas.indices) mini.put(miniaturasDatos[i] ?: "")
        return JSONArray().put(JSONObject().apply {
            put("bract_linea_tiempo", 1); put("fps", fps); put("actual", indice); put("fotogramas", lista)
            put("miniaturas", mini)
            put("movimientos", serializarMovimientos())
            motorAudio.guardarEn(this)
            put("tramos_objeto_v1",JSONArray().apply { tramosObjeto.values.forEach { put(it.json()) } })
            put("piel_cebolla", JSONObject().apply {
                put("general", cebollaGeneral)
                put("capas", JSONArray().apply { capasCebolla.forEach { put(it) } })
                put("antes", cebollaAntes); put("despues", cebollaDespues)
                put("alpha_antes", cebollaAlphaAntes); put("alpha_despues", cebollaAlphaDespues); put("color", cebollaColor)
            })
            if (formatoPistas) { put("capas_animacion", JSONArray().apply { for (p in pistas) put(p) }); put("capa_animacion_activa", pistaActiva) }
        })
    }
    fun cargar(datos: JSONArray) {
        descartarEscenasPreparadas()
        motorAudio.limpiarProyecto()
        historialOrdenCapas.limpiar()
        ordenActualPendiente = false
        limpiarCebolla(); capasCebolla.clear()
        cebollaGeneral = true
        cebollaAntes = 1; cebollaDespues = 1; cebollaAlphaAntes = 30; cebollaAlphaDespues = 20; cebollaColor = true
        copiaFotograma = null
        if (arrastreCapa != null) terminarArrastreCapa()
        cancelarSaltoPendiente()
        cancelarPreparacionVecinos()
        detener()
        val objeto = datos.optJSONObject(0)
        val esAnimacion = datos.length() == 1 && objeto?.optInt("bract_linea_tiempo", 0) == 1
        if(esAnimacion && objeto!=null) motorAudio.cargarDe(objeto)
        val nuevos = ArrayList<String>()
        var nuevoIndice = 0
        if (esAnimacion && objeto != null) {
            val lista = objeto.getJSONArray("fotogramas")
            require(lista.length() in 1..maxFotogramas) { "Cantidad de fotogramas inválida" }
            for (i in 0 until lista.length()) nuevos.add(lista.getString(i))
            nuevoIndice = objeto.optInt("actual", 0).coerceIn(0, nuevos.lastIndex)
            fps = objeto.optInt("fps", 24).coerceIn(1, 30)
            fpsCargados = true
        } else {
            nuevos.add(datos.toString())
            fpsCargados = false
        }
        // Migración por posición; proyectos nuevos guardan identidades estables.
        val antesDeNormalizar = nuevos.toList()
        prepararPistas(nuevos, objeto?.optJSONArray("capas_animacion"), objeto?.optInt("capa_animacion_activa", 0) ?: 0)
        cargarMovimientos(if (esAnimacion) objeto?.optJSONArray("movimientos") else null, nuevos.size)
        cargarTramosObjeto(if(esAnimacion) objeto?.optJSONArray("tramos_objeto_v1") else null,nuevos.size)
        if (esAnimacion) objeto?.optJSONObject("piel_cebolla")?.let { c ->
            cebollaGeneral = c.optBoolean("general", true)
            cebollaAntes = c.optInt("antes",1).coerceIn(0,2); cebollaDespues = c.optInt("despues",1).coerceIn(0,2)
            cebollaAlphaAntes = c.optInt("alpha_antes",30).coerceIn(0,80)
            cebollaAlphaDespues = c.optInt("alpha_despues",20).coerceIn(0,80); cebollaColor = c.optBoolean("color",true)
            c.optJSONArray("capas")?.let { a -> for (i in 0 until a.length()) {
                val id = a.optString(i); if (pistas.any { it.optString("id") == id }) capasCebolla.add(id)
            } }
        }
        actualizarTituloPista()
        // Primero cargar, después sustituir el historial del documento.
        editor.cargarFotograma(JSONArray(nuevos[nuevoIndice]))
        fotogramas.clear(); fotogramas.addAll(nuevos)
        vistas.clear(); vistasHD.clear(); miniaturasDatos.clear(); miniaturasFallidas.clear()
        pausaVistasHDHasta = 0L
        fallosVistasHD.clear()
        val mini = if (esAnimacion) objeto?.optJSONArray("miniaturas") else null
        repeat(nuevos.size) { i ->
            vistas.add(null); vistasHD.add(null)
            miniaturasDatos.add(mini?.optString(i, "")?.takeIf { movimientos.isEmpty() && antesDeNormalizar[i] == nuevos[i] && it.isNotEmpty() && it.length <= maxMiniaturaTexto })
        }
        ladoHD = 0; ladoHDLimitado = 500; avisoCalidad = false
        ajustarPresupuestoHD()
        activarIndice(nuevoIndice, false)
        editor.modificado = false
        refrescar(centrarSeleccion = true)
        recuperarGuardadas()
        programarVecino()
        programarVistasPendientes(500L)
    }
}




