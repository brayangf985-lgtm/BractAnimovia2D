package com.example.bractanimovia2d

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.io.File
import kotlin.math.roundToInt

/** Una ventana de grabación. El grabador y la lectura de metadatos usan el mismo hilo. */
internal class GrabacionVoz(
    private val contexto: Context,
    private val ciclo: Lifecycle,
    private val formatoTiempo: (Long) -> String,
    private val crearArchivo: () -> File,
    private val guardarToma: (File, Int) -> Boolean,
    private val alCerrar: () -> Unit
) {
    private enum class Estado { LISTA, INICIANDO, GRABANDO, GUARDANDO, GUARDADA, CERRADA }

    private val principal = Handler(Looper.getMainLooper())
    private var hilo: HandlerThread? = null
    private var trabajo: Handler? = null
    // Estos dos campos solo se consultan en el hilo de grabación.
    private var grabador: MediaRecorder? = null
    private var archivoActual: File? = null

    private var estado = Estado.LISTA
    private var inicio = 0L
    private var ultimaToma: File? = null
    private var duracionUltimaToma = 0
    private var escucha: MediaPlayer? = null
    private val mensaje = TextView(contexto).apply {
        gravity = Gravity.CENTER
        textSize = 16f
        accessibilityLiveRegion = TextView.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val reloj = TextView(contexto).apply { gravity = Gravity.CENTER; textSize = 28f }
    private val accion = Button(contexto).apply { isAllCaps = false; textSize = 17f }
    private val oir = Button(contexto).apply { isAllCaps = false; text = "▶  Escuchar" }
    private val ventana: AlertDialog
    private val observador = LifecycleEventObserver { _, evento ->
        if (evento == Lifecycle.Event.ON_STOP || evento == Lifecycle.Event.ON_DESTROY) cerrar()
    }
    private val tic = object : Runnable {
        override fun run() {
            if (estado != Estado.GRABANDO) return
            reloj.text = formatoTiempo(SystemClock.elapsedRealtime() - inicio)
            principal.postDelayed(this, 200L)
        }
    }

    init {
        val caja = LinearLayout(contexto).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(8))
            addView(mensaje)
            addView(reloj, LinearLayout.LayoutParams(-1, dp(56)))
            addView(accion, LinearLayout.LayoutParams(-1, dp(52)))
            addView(oir, LinearLayout.LayoutParams(-1, dp(48)))
        }
        ventana = AlertDialog.Builder(contexto).setTitle("Grabar mi voz").setView(caja)
            .setNegativeButton("Cerrar", null).create()
        ventana.setOnDismissListener { cerrar() }
        accion.setOnClickListener {
            when (estado) {
                Estado.LISTA, Estado.GUARDADA -> iniciar()
                Estado.GRABANDO -> {
                    prepararGuardado()
                    trabajo?.post { finalizar() }
                }
                else -> Unit
            }
        }
        oir.setOnClickListener {
            if (escucha != null) soltarEscucha() else escuchar()
        }
        reloj.text = formatoTiempo(0)
        mostrarEstado(Estado.LISTA, "Pulsa Grabar para empezar")
    }

    fun mostrar() {
        if (!ciclo.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            cerrar()
            return
        }
        try {
            ventana.show()
            ciclo.addObserver(observador)
        } catch (_: Exception) {
            cerrar()
        }
    }

    fun cerrar() {
        if (estado == Estado.CERRADA) return
        estado = Estado.CERRADA
        principal.removeCallbacks(tic)
        ciclo.removeObserver(observador)
        soltarEscucha()
        trabajo?.post {
            // release detiene una toma descartada sin intentar conservar el contenedor.
            liberarGrabador()
            archivoActual?.delete()
            archivoActual = null
            hilo?.quitSafely()
        }
        ventana.dismiss()
        alCerrar()
    }

    private fun iniciar() {
        soltarEscucha()
        if (trabajo == null) {
            val nuevoHilo = HandlerThread("Bract-GrabacionVoz")
            nuevoHilo.start()
            hilo = nuevoHilo
            trabajo = Handler(nuevoHilo.looper)
        }
        reloj.text = formatoTiempo(0)
        mostrarEstado(Estado.INICIANDO, "Preparando micrófono…")
        trabajo?.post {
            try {
                val archivo = crearArchivo()
                archivoActual = archivo
                val carpeta = checkNotNull(archivo.parentFile)
                check(carpeta.isDirectory || carpeta.mkdirs())
                val recorder = nuevoGrabador()
                grabador = recorder
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioChannels(1)
                recorder.setAudioSamplingRate(44100)
                recorder.setAudioEncodingBitRate(96000)
                recorder.setOutputFile(archivo.absolutePath)
                recorder.setMaxDuration(DURACION_MAXIMA_MS)
                recorder.setOnInfoListener { quien, que, _ ->
                    if (quien === grabador && que == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                        finalizar()
                    }
                }
                recorder.setOnErrorListener { quien, _, _ ->
                    if (quien === grabador) descartar("Error del micrófono. Intenta otra vez.")
                }
                recorder.prepare()
                recorder.start()
                val desde = SystemClock.elapsedRealtime()
                principal.post {
                    if (estado == Estado.INICIANDO) {
                        inicio = desde
                        mostrarEstado(Estado.GRABANDO, "Grabando…")
                        principal.post(tic)
                    }
                }
            } catch (_: Exception) {
                descartar("No se pudo iniciar el micrófono")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun nuevoGrabador(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= 31) MediaRecorder(contexto) else MediaRecorder()

    private fun finalizar() {
        val recorder = grabador ?: return
        val archivo = checkNotNull(archivoActual)
        principal.post {
            if (estado == Estado.GRABANDO) prepararGuardado()
        }
        val detenido = runCatching { recorder.stop() }.isSuccess
        liberarGrabador()
        val duracion = if (detenido) leerDuracion(archivo) else null
        archivoActual = null
        if (duracion == null) archivo.delete()
        principal.post {
            if (estado == Estado.CERRADA) {
                if (duracion != null) archivo.delete()
            } else if (duracion != null && guardarToma(archivo, duracion)) {
                ultimaToma = archivo
                duracionUltimaToma = duracion
                reloj.text = formatoTiempo(duracion.toLong())
                mostrarEstado(Estado.GUARDADA, "Voz guardada en la línea de tiempo")
            } else {
                if (duracion != null) archivo.delete()
                mostrarFallo(if (duracion == null) "Grabación demasiado corta o inválida" else "No se pudo añadir la toma")
            }
        }
    }

    private fun leerDuracion(archivo: File): Int? = runCatching {
        val meta = MediaMetadataRetriever()
        try {
            meta.setDataSource(archivo.absolutePath)
            meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toIntOrNull()?.takeIf { it in 1..DURACION_MAXIMA_MS }
        } finally {
            meta.release()
        }
    }.getOrNull()

    private fun descartar(motivo: String) {
        liberarGrabador()
        archivoActual?.delete()
        archivoActual = null
        principal.post { if (estado != Estado.CERRADA) mostrarFallo(motivo) }
    }

    private fun liberarGrabador() {
        val recorder = grabador
        grabador = null
        runCatching { recorder?.release() }
    }

    private fun prepararGuardado() {
        principal.removeCallbacks(tic)
        mostrarEstado(Estado.GUARDANDO, "Guardando grabación…")
    }

    private fun mostrarFallo(motivo: String) {
        principal.removeCallbacks(tic)
        reloj.text = formatoTiempo(duracionUltimaToma.toLong())
        mostrarEstado(if (ultimaToma == null) Estado.LISTA else Estado.GUARDADA, motivo)
    }

    private fun mostrarEstado(nuevo: Estado, texto: String) {
        estado = nuevo
        mensaje.text = texto
        accion.text = when (nuevo) {
            Estado.GRABANDO -> "■  Detener y guardar"
            Estado.GUARDADA -> "●  Volver a grabar"
            else -> "●  Grabar"
        }
        accion.isEnabled = nuevo == Estado.LISTA || nuevo == Estado.GRABANDO || nuevo == Estado.GUARDADA
        oir.isEnabled = nuevo == Estado.GUARDADA
    }

    private fun escuchar() {
        val archivo = ultimaToma ?: return
        if (estado != Estado.GUARDADA) return
        try {
            val reproductor = MediaPlayer()
            escucha = reproductor
            oir.text = "■  Detener escucha"
            reproductor.setDataSource(archivo.absolutePath)
            reproductor.setOnPreparedListener { if (escucha === it) it.start() }
            reproductor.setOnCompletionListener { if (escucha === it) soltarEscucha() }
            reproductor.setOnErrorListener { quien, _, _ ->
                if (escucha === quien) errorEscucha()
                true
            }
            reproductor.prepareAsync()
        } catch (_: Exception) {
            errorEscucha()
        }
    }

    private fun errorEscucha() {
        soltarEscucha()
        mensaje.text = "No se pudo escuchar la toma"
    }

    private fun soltarEscucha() {
        val reproductor = escucha
        escucha = null
        runCatching { reproductor?.release() }
        oir.text = "▶  Escuchar"
    }

    private fun dp(n: Int) = (n * contexto.resources.displayMetrics.density).roundToInt()

    private companion object {
        const val DURACION_MAXIMA_MS = 600_000
    }
}
