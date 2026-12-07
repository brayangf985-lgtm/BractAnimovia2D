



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

/** Audio del editor. Todas las llamadas de UI se realizan en el hilo principal. */
internal class MotorAudio(
    private val lienzo: View,
    private val cantidadFotogramas: () -> Int,
    private val obtenerIndice: () -> Int,
    private val obtenerFps: () -> Int,
    private val estaEnReproduccion: () -> Boolean,
    private val estaReproduciendo: () -> Boolean,
    private val obtenerInicioReproduccion: () -> Long,
    private val montado: () -> Boolean,
    private val exportando: () -> Boolean,
    private val listo: () -> Boolean,
    private val marcarModificado: () -> Unit,
    private val obtenerCeldas: () -> List<View>,
    private val obtenerDesplazador: () -> HorizontalScrollView?,
    private val desplazarProtegido: (Int) -> Unit,
    private val separacionFotogramaUI: Int
) {
    /** Un documento editable por vez; las demás poses se guardan como datos JSON. */
    private data class ClipAudioBract(val archivo: String, val nombre: String, val duracion: Int,
                                      val inicio: Int = 0, val entrada: Int = 0, val salida: Int = duracion, val volumen: Int = 100,
                                      val id: String = archivo, val silenciado: Boolean = false, val pista: Int = -1) {
        fun posicion(t: Long): Int? {
            val p = t - inicio.toLong() + entrada.toLong()
            return if (t >= inicio && p < salida && p >= entrada) p.toInt() else null
        }
        fun json() = JSONObject().apply {
            put("archivo",archivo); put("nombre",nombre); put("duracion",duracion)
            put("inicio",inicio); put("entrada",entrada); put("salida",salida); put("volumen",volumen)
            put("id",id); put("silenciado",silenciado); put("pista",pista)
        }
        companion object {
            fun leer(o: JSONObject): ClipAudioBract? {
                val a=o.optString("archivo")
                if (!a.matches(Regex("[a-f0-9-]{36}\\.audio"))) return null
                val d=o.optInt("duracion",0)
                if(d !in 1..600000) return null
                val e=o.optInt("entrada",0).coerceIn(0,d-1)
                return ClipAudioBract(a,o.optString("nombre","Audio").take(120),d,
                    o.optInt("inicio",0).coerceIn(0,600000),e,
                    o.optInt("salida",d).coerceIn(e+1,d),o.optInt("volumen",100).coerceIn(0,100),
                    o.optString("id",a).takeIf { it.matches(Regex("[a-f0-9-]{36}\\.audio")) } ?: a,
                    o.optBoolean("silenciado",false),o.optInt("pista",-1).coerceAtLeast(-1))
            }
        }
    }

    /** Dos instancias independientes del mismo archivo; no copiar PCM ni ficheros. */
    private fun dividirAudioBract(a: ClipAudioBract, tiempo: Int, idNuevo: String): Pair<ClipAudioBract,ClipAudioBract>? {
        val punto=a.posicion(tiempo.toLong()) ?: return null
        if(punto<=a.entrada || punto>=a.salida || idNuevo==a.id) return null
        return a.copy(salida=punto) to a.copy(id=idNuevo,inicio=tiempo,entrada=punto)
    }

    /** Recorte no destructivo. El extremo izquierdo conserva el tiempo final. */
    private fun ajustarAudioArrastre(a: ClipAudioBract, modo: Int, delta: Int, maxInicio: Int): ClipAudioBract {
        val limite = maxOf(1, minOf(20, a.salida-a.entrada))
        return when (modo) {
            1 -> a.copy(inicio=(a.inicio+delta).coerceIn(0,maxOf(a.inicio,maxInicio)))
            2 -> {
                val d=delta.coerceIn(-minOf(a.inicio,a.entrada),a.salida-a.entrada-limite)
                a.copy(inicio=a.inicio+d,entrada=a.entrada+d)
            }
            3 -> a.copy(salida=(a.salida+delta).coerceIn(a.entrada+limite,a.duracion))
            else -> a
        }
    }

    /** Pico PCM real por intervalo. Memoria fija, no guarda el PCM completo. */
    private object OndasAudioBract {
        const val BINS=4096
        fun leer(f: java.io.File, duracion: Int, cancelar: java.util.concurrent.atomic.AtomicBoolean): FloatArray? {
            val extractor=android.media.MediaExtractor()
            var codec: android.media.MediaCodec?=null
            try {
                extractor.setDataSource(f.absolutePath)
                var pista=-1
                for(i in 0 until extractor.trackCount) {
                    if(extractor.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/")==true) { pista=i; break }
                }
                if(pista<0) return null
                val formato=extractor.getTrackFormat(pista)
                val mime=formato.getString(android.media.MediaFormat.KEY_MIME) ?: return null
                extractor.selectTrack(pista)
                val dec=android.media.MediaCodec.createDecoderByType(mime)
                codec=dec
                dec.configure(formato,null,null,0); dec.start()
                val picos=FloatArray(BINS)
                val info=android.media.MediaCodec.BufferInfo()
                var canales=formato.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                var tasa=formato.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                var pcm=android.media.AudioFormat.ENCODING_PCM_16BIT
                var entradaFin=false; var salidaFin=false; var muestras=false
                var progreso=android.os.SystemClock.elapsedRealtime()
                val totalUs=duracion.toLong()*1000L
                while(!salidaFin && !cancelar.get()) {
                    if(!entradaFin) {
                        val i=dec.dequeueInputBuffer(5000L)
                        if(i>=0) {
                            val b=dec.getInputBuffer(i) ?: return null
                            b.clear()
                            val n=extractor.readSampleData(b,0)
                            if(n<0) { dec.queueInputBuffer(i,0,0,0L,android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); entradaFin=true }
                            else { dec.queueInputBuffer(i,0,n,extractor.sampleTime.coerceAtLeast(0L),0); extractor.advance() }
                            progreso=android.os.SystemClock.elapsedRealtime()
                        }
                    }
                    val o=dec.dequeueOutputBuffer(info,5000L)
                    if(o==android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val fmt=dec.outputFormat
                        canales=fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        tasa=fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                        pcm=if(fmt.containsKey("pcm-encoding")) fmt.getInteger("pcm-encoding") else android.media.AudioFormat.ENCODING_PCM_16BIT
                        progreso=android.os.SystemClock.elapsedRealtime()
                    } else if(o>=0) {
                        try {
                            val b=dec.getOutputBuffer(o)
                            if(b!=null && info.size>0 && info.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                val bytes=when(pcm) {
                                    android.media.AudioFormat.ENCODING_PCM_8BIT -> 1
                                    android.media.AudioFormat.ENCODING_PCM_16BIT -> 2
                                    android.media.AudioFormat.ENCODING_PCM_FLOAT -> 4
                                    else -> return null
                                }
                                b.limit(info.offset+info.size); b.position(info.offset); b.order(java.nio.ByteOrder.nativeOrder())
                                var n=0L
                                while(b.remaining()>=bytes*canales && !cancelar.get()) {
                                    var pico=0f
                                    repeat(canales) {
                                        val v=when(bytes) {
                                            1 -> kotlin.math.abs((b.get().toInt() and 255)-128)/128f
                                            2 -> kotlin.math.abs(b.getShort().toInt())/32768f
                                            else -> kotlin.math.abs(b.getFloat()).let { if(it.isFinite()) it.coerceIn(0f,1f) else 0f }
                                        }
                                        pico=maxOf(pico,v)
                                    }
                                    val t=info.presentationTimeUs+n*1000000L/tasa
                                    if(t in 0 until totalUs) {
                                        val k=(t*BINS/totalUs).toInt().coerceIn(0,BINS-1)
                                        picos[k]=maxOf(picos[k],pico); muestras=true
                                    }
                                    n++
                                }
                            }
                            salidaFin=info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        } finally { dec.releaseOutputBuffer(o,false) }
                        progreso=android.os.SystemClock.elapsedRealtime()
                    }
                    if(android.os.SystemClock.elapsedRealtime()-progreso>8000L) return null
                }
                return if(muestras && !cancelar.get()) picos else null
            } catch(_: Exception) { return null }
            catch(_: OutOfMemoryError) { return null }
            finally { try { codec?.release() } catch(_: Exception) {}; try { extractor.release() } catch(_: Exception) {} }
        }
    }

    private val contexto = lienzo.context
    private val indice get() = obtenerIndice()
    private val fps get() = obtenerFps()
    private val enReproduccion get() = estaEnReproduccion()
    private val reproduciendo get() = estaReproduciendo()
    private val inicioReproduccion get() = obtenerInicioReproduccion()
    private val celdas get() = obtenerCeldas()
    private val desplazador get() = obtenerDesplazador()
    private val acero = Color.parseColor("#303840")
    private val blanco = Color.parseColor("#E8EAED")
    private val gris = Color.parseColor("#A5ADB5")
    private fun dp(n: Int) = (n * contexto.resources.displayMetrics.density).roundToInt()
    private fun aviso(t: String) = Toast.makeText(contexto, t, Toast.LENGTH_SHORT).show()
    val hayAudio get() = clipsAudio.isNotEmpty()
    // Audio independiente: los tiempos se guardan en milisegundos, no en dibujos.
    // Pista = fila; clip = fragmento independiente. No se concatenan archivos.
    private val maxClipsAudio = 120
    private val pistaVoz = 0
    private val pistasImportacion = 1..3
    private val clipsAudio = ArrayList<ClipAudioBract>()
    private var botonAudio: Button? = null
    private var panelAudio: LinearLayout? = null
    private var listaAudioUI: LinearLayout? = null
    private var botonAgregarAudio: Button? = null
    private var botonUndoAudio: Button? = null
    private var audioSeleccionado: String? = null
    private val historialAudio=ArrayList<List<ClipAudioBract>>()
    private val barrasAudio = LinkedHashMap<Int, BarraAudio>()
    private var audioPlegado = false
    private val ondasAudio = HashMap<String, FloatArray>()
    private val ondasNoDisponibles = HashSet<String>()
    private var archivoOndas: String? = null
    private var cancelOndas: java.util.concurrent.atomic.AtomicBoolean? = null
    val calculandoOndas: Boolean get() = cancelOndas != null
    private var selectorAudio: androidx.activity.result.ActivityResultLauncher<Array<String>>? = null
    var importandoAudio = false
        private set
    private var sesionAudio = 0L
    private class EstadoAudio(val clip: ClipAudioBract, val reproductor: android.media.MediaPlayer) {
        var preparado = false
        var buscando = false
        var sonando = false
        var ciclo = -1L
        var agotado = -1L
    }
    private val reproductoresAudio = LinkedHashMap<String, EstadoAudio>()
    private fun finClip(a: ClipAudioBract): Int = a.inicio + a.salida - a.entrada
    private fun finAudioMs(): Int = clipsAudio.maxOfOrNull { finClip(it) } ?: 0

    private var recorridoAudio: android.widget.SeekBar?=null
    private var extraAudio=0
    private var ultimoScroll=-1
    private var ultimoIndice=-1
    private var ajustandoBarra=false

    private fun posicionAudioPx(): Int = (desplazador?.scrollX ?: 0)+extraAudio

    private fun actualizarRecorrido() {
        val d=desplazador ?: return
        val barra=recorridoAudio ?: return
        if(ultimoScroll!=d.scrollX || ultimoIndice!=indice || enReproduccion || audioPlegado) extraAudio=0
        ultimoScroll=d.scrollX; ultimoIndice=indice
        val primera=celdas.firstOrNull()
        if(primera==null || primera.width<=0 || d.width<=0) return
        val paso=celdas.getOrNull(1)?.let { it.left-primera.left } ?: (primera.width+dp(separacionFotogramaUI))
        val fin=finAudioMs()
        val maximo=(primera.left+(fin.toDouble()*fps*paso/1000.0).roundToInt()-d.width+dp(18)).coerceAtLeast(0)
        val mostrar=fin.toLong()*fps>cantidadFotogramas().toLong()*1000 && maximo>0
        if(!mostrar) extraAudio=0
        else if(extraAudio!=0) extraAudio=posicionAudioPx().coerceIn(0,maximo)-d.scrollX
        ajustandoBarra=true
        try {
            barra.visibility=if(mostrar) View.VISIBLE else View.GONE
            barra.isEnabled=!enReproduccion
            barra.max=maximo
            barra.progress=posicionAudioPx().coerceIn(0,maximo)
        } finally { ajustandoBarra=false }
    }
    private fun moverVistaAudio(delta: Int) {
        val d=desplazador ?: return
        val barra=recorridoAudio
        if(barra==null || barra.visibility!=View.VISIBLE) { desplazarProtegido(delta); return }
        extraAudio=(posicionAudioPx()+delta).coerceIn(0,barra.max)-d.scrollX
        invalidarBarrasAudio()
    }
    private fun limiteInicioAudio(): Int {
        val duracion=(cantidadFotogramas().toLong()*1000L/fps.coerceAtLeast(1)).coerceAtMost(600000L).toInt()
        return maxOf(duracion,finAudioMs()).coerceAtMost(600000)
    }
    private fun enfocarClip(a: ClipAudioBract) {
        val d=desplazador ?: return
        d.post {
            d.postOnAnimation {
                if(desplazador!==d || !d.isAttachedToWindow || audioSeleccionado!=a.id || enReproduccion) return@postOnAnimation
                val primera=celdas.firstOrNull() ?: return@postOnAnimation
                if(primera.width<=0 || d.width<=0) return@postOnAnimation
                val paso=celdas.getOrNull(1)?.let { it.left-primera.left } ?: (primera.width+dp(separacionFotogramaUI))
                if(paso<=0) return@postOnAnimation
                val x=primera.left+(a.inicio.toDouble()*fps*paso/1000.0).roundToInt()
                actualizarRecorrido()
                val visible=x-posicionAudioPx()
                if(visible<0 || visible>d.width-dp(32)) moverVistaAudio(visible-dp(18))
                invalidarBarrasAudio()
            }
        }
    }
    private fun nombrePista(pista: Int): String = when(pista) {
        pistaVoz -> "Voz"
        else -> "Audio $pista"
    }
    private fun libreEnPista(a: ClipAudioBract): Boolean =
        clipsAudio.none { it.id != a.id && it.pista == a.pista &&
                it.inicio < finClip(a) && a.inicio < finClip(it) }

    // Primer hueco a partir del cursor; nunca sobrescribir ni mezclar dos tomas en la misma fila.
    private fun primerHueco(a: ClipAudioBract, pista: Int): Int {
        var t = a.inicio
        val largo = a.salida-a.entrada
        for (otro in clipsAudio.filter { it.pista == pista && it.id != a.id }.sortedBy { it.inicio }) {
            if (t+largo <= otro.inicio) break
            if (t < finClip(otro)) t = finClip(otro)
        }
        return t
    }
    private fun colocarNuevoAudio(a: ClipAudioBract, voz: Boolean): ClipAudioBract? {
        val pista = if (voz) pistaVoz else {
            val preferida = audioSeleccionado?.let { clipPorArchivo(it)?.pista }?.takeIf { it in pistasImportacion }
            val candidatas = listOfNotNull(preferida) + pistasImportacion.filter { it != preferida }
            candidatas.firstOrNull { libreEnPista(a.copy(pista=it)) }
                ?: candidatas.minByOrNull { primerHueco(a,it) } ?: 1
        }
        val inicio = primerHueco(a,pista)
        if(inicio > 600000) { aviso("No hay espacio temporal para otro clip en esta pista"); return null }
        return a.copy(pista=pista,inicio=inicio)
    }
    private fun avisarPosicion(a: ClipAudioBract, solicitado: Int, mensaje: String) {
        val fuera = a.inicio.toLong()*fps >= cantidadFotogramas().toLong()*1000L
        enfocarClip(a)
        aviso(when {
            fuera -> "$mensaje · Visible al continuar la línea de tiempo. Añade dibujos o mueve el clip para escucharlo."
            a.inicio!=solicitado -> "$mensaje · Colocado en el siguiente hueco libre"
            else -> mensaje
        })
    }
    private fun formatoTiempo(ms: Long): String {
        val minutos = (ms / 60000L).toString().padStart(2, '0')
        val segundos = (ms / 1000L % 60L).toString().padStart(2, '0')
        val milisegundos = (ms % 1000L).toString().padStart(3, '0')
        return "$minutos:$segundos.$milisegundos"
    }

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
            marginEnd = dp(3)
        })
    }

    private fun archivoAudio(nombre: String): java.io.File =
        java.io.File(java.io.File(contexto.filesDir,"bract_audio"),nombre)

    // Un solo decodificador de ondas; la cancelación se confirma al terminar el hilo.
    fun cancelarOndasAudio(limpiar: Boolean = false) {
        cancelOndas?.set(true)
        if(limpiar) { ondasAudio.clear(); ondasNoDisponibles.clear() }
    }
    private fun prepararOndasAudio() {
        if(enReproduccion || !montado() || audioPlegado || importandoAudio || cancelOndas!=null || reproductoresAudio.isNotEmpty() || exportando()) return
        val a=clipsAudio.firstOrNull { it.archivo !in ondasAudio && it.archivo !in ondasNoDisponibles } ?: return
        val f=archivoAudio(a.archivo)
        if(!f.isFile) { ondasNoDisponibles.add(a.archivo); prepararOndasAudio(); return }
        val token=java.util.concurrent.atomic.AtomicBoolean(false)
        archivoOndas=a.archivo; cancelOndas=token
        try {
            Thread({
                val picos=try {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                    OndasAudioBract.leer(f,a.duracion,token)
                } catch(_: Exception) { null } catch(_: OutOfMemoryError) { null }
                Handler(Looper.getMainLooper()).post {
                    if(cancelOndas===token) {
                        cancelOndas=null; archivoOndas=null
                        if(!token.get() && clipsAudio.any { it.archivo==a.archivo }) {
                            if(picos!=null) ondasAudio[a.archivo]=picos else ondasNoDisponibles.add(a.archivo)
                        }
                        invalidarBarrasAudio()
                        prepararOndasAudio()
                    }
                }
            },"Bract-OndasAudio").start()
        } catch(_: Throwable) { cancelOndas=null; archivoOndas=null; ondasNoDisponibles.add(a.archivo) }
    }
    fun actualizarAudioUI() {
        val ids=clipsAudio.map { it.id }
        if(audioSeleccionado !in ids) audioSeleccionado=null
        val pistas=clipsAudio.map { it.pista }.distinct().sorted()
        if(barrasAudio.keys.toList()!=pistas) {
            listaAudioUI?.let { caja ->
                caja.removeAllViews(); barrasAudio.clear()
                for(pista in pistas) {
                    val barra=BarraAudio(pista)
                    barrasAudio[pista]=barra
                    caja.addView(barra,LinearLayout.LayoutParams(-1,dp(32)))
                }
            }
        }
        val visible=clipsAudio.isNotEmpty() && !audioPlegado
        val editable=!enReproduccion && !importandoAudio && !exportando()
        // La selección no añade filas: el editor conserva su altura.
        panelAudio?.visibility=if(visible) View.VISIBLE else View.GONE
        botonAudio?.apply {
            text="♫ +"
            contentDescription="Añadir audio: importar, grabar o mostrar/ocultar pistas. ${clipsAudio.size} clips"
            setTextColor(if(clipsAudio.isEmpty()) blanco else Color.parseColor("#72D1D1"))
            isEnabled=editable
        }
        botonAgregarAudio?.apply {
            visibility=View.GONE
            isEnabled=editable
        }
        botonUndoAudio?.apply {
            visibility=if(!audioPlegado && historialAudio.isNotEmpty()) View.VISIBLE else View.GONE
            isEnabled=editable
        }
        invalidarBarrasAudio()
        prepararOndasAudio()
    }
    fun invalidarBarrasAudio() { actualizarRecorrido(); barrasAudio.values.forEach { it.invalidate() } }
    // ID de instancia, no el nombre del recurso compartido.
    private fun clipPorArchivo(id: String): ClipAudioBract? = clipsAudio.firstOrNull { it.id==id }
    private fun recordarEdicionAudio() {
        historialAudio.add(clipsAudio.toList())
        if(historialAudio.size>20) historialAudio.removeAt(0)
    }
    private fun deshacerEdicionAudio() {
        if(!listo() || importandoAudio || historialAudio.isEmpty()) return
        soltarAudio()
        clipsAudio.clear(); clipsAudio.addAll(historialAudio.removeAt(historialAudio.lastIndex))
        audioSeleccionado=audioSeleccionado?.takeIf { id -> clipsAudio.any { it.id==id } } ?: clipsAudio.firstOrNull()?.id
        marcarModificado(); actualizarAudioUI()
    }
    private fun seleccionarAudio(id: String?) {
        if(enReproduccion || importandoAudio || exportando()) return
        val nuevo=id?.takeIf { clipPorArchivo(it)!=null }
        if(audioSeleccionado==nuevo) return
        audioSeleccionado=nuevo
        invalidarBarrasAudio()
    }
    private fun cambiarClipAudio(anterior: ClipAudioBract?, nuevo: ClipAudioBract?): Boolean {
        val i=if(anterior==null) -1 else clipsAudio.indexOfFirst { it===anterior }
        if(anterior!=null && i<0) return false
        if(anterior==null && (nuevo==null || clipsAudio.size>=maxClipsAudio)) return false
        if(anterior==nuevo) return false
        if(nuevo!=null && (nuevo.pista<0 || nuevo.inicio !in 0..600000)) {
            aviso("Posición del clip fuera del límite de tiempo")
            return false
        }
        if(nuevo!=null && (anterior==null || anterior.inicio!=nuevo.inicio ||
                    finClip(anterior)!=finClip(nuevo) || anterior.pista!=nuevo.pista) && !libreEnPista(nuevo)) {
            aviso("Hay otro clip en esa posición. Busca un hueco libre.")
            return false
        }
        recordarEdicionAudio(); soltarAudio()
        if(i>=0) {
            if(nuevo==null) clipsAudio.removeAt(i) else clipsAudio[i]=nuevo
            if(nuevo?.archivo!=anterior?.archivo && clipsAudio.none { it.archivo==anterior?.archivo }) {
                anterior?.let { ondasAudio.remove(it.archivo); ondasNoDisponibles.remove(it.archivo) }
                if(archivoOndas==anterior?.archivo) cancelarOndasAudio()
            }
        } else if(nuevo!=null) clipsAudio.add(nuevo)
        audioSeleccionado=nuevo?.id ?: clipsAudio.getOrNull(i.coerceAtLeast(0))?.id
        marcarModificado()
        actualizarAudioUI()
        return true
    }
    private fun nuevoIdAudio(): String=java.util.UUID.randomUUID().toString()+".audio"
    private fun tiempoCursorAudio(): Int=(indice.toLong()*1000/fps).toInt()
    private fun dividirAudio(a: ClipAudioBract) {
        if(!listo() || importandoAudio || clipPorArchivo(a.id)!==a) return
        if(clipsAudio.size>=maxClipsAudio) { aviso("Límite de $maxClipsAudio clips"); return }
        val partes=dividirAudioBract(a,tiempoCursorAudio(),nuevoIdAudio()) ?: run { aviso("Sitúa el fotograma dentro del audio para dividirlo"); return }
        recordarEdicionAudio(); soltarAudio()
        val i=clipsAudio.indexOf(a); clipsAudio[i]=partes.first; clipsAudio.add(i+1,partes.second)
        audioSeleccionado=partes.second.id; marcarModificado(); actualizarAudioUI()
    }
    private fun duplicarAudio(a: ClipAudioBract) {
        if(!listo() || importandoAudio || clipPorArchivo(a.id)!==a) return
        if(clipsAudio.size>=maxClipsAudio) { aviso("Máximo $maxClipsAudio clips"); return }
        val solicitado=tiempoCursorAudio()
        val copia=a.copy(id=nuevoIdAudio(),inicio=solicitado)
        val nuevo=copia.copy(inicio=primerHueco(copia,a.pista))
        if(nuevo.inicio<=600000 && cambiarClipAudio(null,nuevo)) avisarPosicion(nuevo,solicitado,"Clip duplicado")
        else if(nuevo.inicio>600000) aviso("No hay espacio temporal para duplicar")
    }
    private fun cancelarImportacionAudio() {
        sesionAudio++
        cancelarGrabacion()
        selectorAudio?.unregister(); selectorAudio=null
        importandoAudio=false
    }
    private fun importarAudio(reemplazar: ClipAudioBract? = null) {
        if (!listo() || importandoAudio) return
        if(reemplazar==null && clipsAudio.size>=maxClipsAudio) { aviso("Máximo $maxClipsAudio clips de audio"); return }
        if(reemplazar!=null && clipsAudio.none { it===reemplazar }) return
        cancelarOndasAudio()
        var c=contexto
        while (c is android.content.ContextWrapper && c !is androidx.activity.ComponentActivity) {
            val base=c.baseContext
            if(base===c) break
            c=base
        }
        val a=c as? androidx.activity.ComponentActivity ?: run { aviso("No se pudo abrir el selector de audio"); return }
        val token=++sesionAudio
        importandoAudio=true; actualizarAudioUI()
        try {
            selectorAudio=a.activityResultRegistry.register("bract.audio."+java.util.UUID.randomUUID().toString(),
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
                if(token!=sesionAudio) return@register
                selectorAudio?.unregister(); selectorAudio=null
                if(uri==null || !montado()) { importandoAudio=false; actualizarAudioUI(); return@register }
                val app=contexto.applicationContext
                val archivo=archivoAudio(java.util.UUID.randomUUID().toString()+".audio")
                aviso("Importando audio…")
                try { Thread({
                    var nuevo: ClipAudioBract?=null
                    var error: String?=null
                    try {
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                        val carpeta=archivo.parentFile ?: kotlin.error("Carpeta inválida")
                        check(carpeta.isDirectory || carpeta.mkdirs()) { "No se pudo crear el archivo de audio" }
                        var nombre="Audio"
                        app.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { q ->
                            if(q.moveToFirst()) nombre=(q.getString(0) ?: "Audio").take(120)
                        }
                        val limite=32L*1024*1024
                        val entrada=app.contentResolver.openInputStream(uri) ?: kotlin.error("No se pudo leer el audio")
                        entrada.use { stream -> archivo.outputStream().use { salida ->
                            val buf=ByteArray(65536); var total=0L
                            while(true) {
                                val n=stream.read(buf); if(n<0) break
                                total+=n; check(total<=limite) { "Audio demasiado grande (máximo 32 MB)" }
                                salida.write(buf,0,n)
                            }
                        } }
                        val meta=android.media.MediaMetadataRetriever()
                        val d: Int
                        try {
                            meta.setDataSource(archivo.absolutePath)
                            check(meta.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes") { "El archivo no contiene audio compatible" }
                            d=meta.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
                        } finally { meta.release() }
                        check(d in 1..600000) { "Audio inválido o superior a 10 minutos" }
                        nuevo=ClipAudioBract(archivo.name,nombre,d)
                    } catch(e: Exception) { error=e.message ?: "No se pudo importar el audio" }
                    catch(_: OutOfMemoryError) { error="Memoria insuficiente para importar audio" }
                    val clip=nuevo; val fallo=error
                    if(clip==null) archivo.delete()
                    // Handler independiente: si se cerró el editor, eliminar la copia no utilizada.
                    Handler(Looper.getMainLooper()).post {
                        if(token!=sesionAudio || !montado() || !lienzo.isAttachedToWindow) { archivo.delete(); return@post }
                        importandoAudio=false
                        if(clip!=null && !enReproduccion && !exportando() &&
                            (if(reemplazar==null) clipsAudio.size<maxClipsAudio else clipsAudio.any { it===reemplazar })) {
                            audioPlegado=false
                            val solicitado=reemplazar?.inicio ?: tiempoCursorAudio()
                            val base=clip.copy(inicio=solicitado,volumen=reemplazar?.volumen ?: 100,
                                silenciado=reemplazar?.silenciado ?: false,id=reemplazar?.id ?: clip.id)
                            val colocado=if(reemplazar!=null) base.copy(pista=reemplazar.pista)
                            else colocarNuevoAudio(base,false)
                            if(colocado!=null && cambiarClipAudio(reemplazar,colocado)) avisarPosicion(colocado,solicitado,"Audio importado")
                            else archivo.delete()
                        } else { archivo.delete(); aviso(fallo ?: "Importación cancelada") }
                        actualizarAudioUI()
                    }
                },"Bract-ImportarAudio").start() } catch (_: Throwable) {
                    importandoAudio=false; actualizarAudioUI(); aviso("No se pudo iniciar la importación")
                }
            }
            selectorAudio?.launch(arrayOf("audio/*"))
        } catch(e: Exception) { cancelarImportacionAudio(); actualizarAudioUI(); aviso(e.message ?: "No se pudo abrir el audio") }
    }

    private fun menuAudio() {
        if (!listo() || importandoAudio || enReproduccion || exportando()) return
        val caja=LinearLayout(contexto).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(10),dp(20),dp(8))
        }
        val disponible=clipsAudio.size<maxClipsAudio
        val resumen=TextView(contexto).apply {
            text=if(disponible) "${clipsAudio.size} clips · ${clipsAudio.map { it.pista }.distinct().size} pistas · Fotograma ${indice+1}"
            else "Límite de $maxClipsAudio clips. Puedes reemplazar o eliminar uno."
            textSize=13f; setPadding(0,0,0,dp(10))
        }
        caja.addView(resumen)
        val ventana=AlertDialog.Builder(contexto).setTitle("Audio").setView(android.widget.ScrollView(contexto).apply { addView(caja) })
            .setNegativeButton("Cerrar",null).create()
        fun opcion(t: String, detalle: String, color: Int, habilitada: Boolean, accion: ()->Unit) {
            val b=boton(t,detalle) {
                ventana.dismiss()
                if(listo() && !importandoAudio && !enReproduccion && !exportando()) accion()
            }.apply {
                textSize=15f; gravity=Gravity.CENTER_VERTICAL or Gravity.START
                setPadding(dp(16),0,dp(12),0); background=superficie(color)
                isEnabled=habilitada; alpha=if(habilitada) 1f else 0.45f
            }
            caja.addView(b,LinearLayout.LayoutParams(-1,dp(48)).apply { bottomMargin=dp(5) })
            caja.addView(TextView(contexto).apply {
                text=detalle; textSize=12f; setPadding(dp(4),0,dp(4),dp(9))
            })
        }
        opcion("♫   Importar audio", "Elige música, voces o efectos de tu teléfono", Color.parseColor("#315D61"), disponible) { importarAudio() }
        opcion("●   Grabar mi voz", "Graba con el micrófono y escucha antes de añadir", Color.parseColor("#783D45"), disponible) { solicitarMicrofono() }
        val seleccionado=audioSeleccionado?.let { clipPorArchivo(it) }
        if(seleccionado!=null) {
            opcion("Editar clip seleccionado", seleccionado.nombre, acero,true) {
                mostrarAccionesClip(seleccionado)
            }
        }
        if(clipsAudio.isNotEmpty()) {
            opcion(if(audioPlegado) "⌃   Mostrar pistas" else "⌄   Ocultar pistas",
                "No cambia la reproducción ni elimina sonidos", acero,true) {
                audioPlegado=!audioPlegado
                if(audioPlegado) audioSeleccionado=null
                actualizarAudioUI()
            }
        }
        ventana.show()
    }
    private fun quitarAudio(a: ClipAudioBract) {
        AlertDialog.Builder(contexto).setTitle("¿Eliminar ${a.nombre}?")
            .setMessage("Solo se elimina este clip. Puedes deshacerlo con la flecha de audio.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Eliminar") { _,_ ->
                if(listo() && !importandoAudio) cambiarClipAudio(a,null)
            }.show()
    }
    private fun volumenAudio(a: ClipAudioBract) {
        val caja=LinearLayout(contexto).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(12),dp(20),dp(8)) }
        val texto=TextView(contexto).apply { text="${a.volumen}%"; gravity=Gravity.CENTER; textSize=20f }
        val barra=android.widget.SeekBar(contexto).apply { max=100; progress=a.volumen }
        caja.addView(texto); caja.addView(barra)
        barra.setOnSeekBarChangeListener(object: android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: android.widget.SeekBar?, p: Int, usuario: Boolean) { texto.text="$p%" }
            override fun onStartTrackingTouch(b: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(b: android.widget.SeekBar?) {}
        })
        AlertDialog.Builder(contexto).setTitle("Volumen · ${a.nombre}").setView(caja)
            .setNegativeButton("Cancelar",null).setPositiveButton("Aplicar") { _,_ ->
                if(listo() && !importandoAudio) cambiarClipAudio(a,a.copy(volumen=barra.progress,silenciado=false))
            }.show()
    }
    private fun menuPistaAudio(clip: ClipAudioBract) {
        if (!listo() || importandoAudio || clipPorArchivo(clip.id)!==clip) return
        AlertDialog.Builder(contexto).setTitle(clip.nombre)
            .setItems(arrayOf("Ajustes precisos de tiempo", "Situar en este fotograma", "Recortar inicio aquí", "Recortar final aquí", "Restaurar recorte", "Duplicar aquí", "Cambiar nombre")) { _, n ->
                if (!listo() || importandoAudio || clipPorArchivo(clip.id)!==clip) return@setItems
                val t=tiempoCursorAudio()
                when(n) {
                    0 -> ajustesAudio(clip)
                    1 -> cambiarClipAudio(clip,clip.copy(inicio=t))
                    2,3 -> {
                        val punto=clip.posicion(t.toLong())
                        if(punto==null || punto<=clip.entrada) aviso("Sitúa el fotograma dentro del audio")
                        else cambiarClipAudio(clip,if(n==2) clip.copy(inicio=t,entrada=punto) else clip.copy(salida=punto))
                    }
                    4 -> cambiarClipAudio(clip,clip.copy(entrada=0,salida=clip.duracion))
                    5 -> duplicarAudio(clip)
                    6 -> {
                        val campo=android.widget.EditText(contexto).apply { setSingleLine(true); setText(clip.nombre); selectAll() }
                        AlertDialog.Builder(contexto).setTitle("Nombre de audio").setView(campo).setNegativeButton("Cancelar",null)
                            .setPositiveButton("Guardar") { _,_ ->
                                val nombre=campo.text.toString().trim().take(120)
                                if(nombre.isNotEmpty() && listo() && !importandoAudio) cambiarClipAudio(clip,clip.copy(nombre=nombre))
                            }.show()
                    }
                }
            }.setNegativeButton("Cerrar",null).show()
    }
    /** Menú contextual flotante: no modifica el tamaño del lienzo ni de la línea de tiempo. */
    private fun mostrarAccionesClip(a: ClipAudioBract) {
        if(!listo() || importandoAudio || enReproduccion || exportando() || clipPorArchivo(a.id)!==a) return
        val ancla=barrasAudio[a.pista]?.takeIf { it.isShown && it.isAttachedToWindow }
            ?: botonAudio?.takeIf { it.isShown && it.isAttachedToWindow } ?: return
        val menu=android.widget.PopupMenu(contexto,ancla)
        menu.menu.add(0,1,0,"Recortar")
        menu.menu.add(0,2,1,"Volumen")
        menu.menu.add(0,3,2,if(a.silenciado) "Activar sonido" else "Silenciar")
        menu.menu.add(0,4,3,"Dividir aquí").isEnabled=clipsAudio.size<maxClipsAudio
        menu.menu.add(0,5,4,"Cambiar archivo")
        menu.menu.add(0,6,5,"Más opciones")
        menu.menu.add(0,7,6,"Borrar clip")
        menu.menu.add(0,8,7,"Quitar selección")
        menu.setOnMenuItemClickListener { item ->
            if(!listo() || importandoAudio || enReproduccion || exportando() || clipPorArchivo(a.id)!==a) {
                false
            } else {
                when(item.itemId) {
                    1 -> ajustesAudio(a)
                    2 -> volumenAudio(a)
                    3 -> cambiarClipAudio(a,a.copy(silenciado=!a.silenciado))
                    4 -> dividirAudio(a)
                    5 -> importarAudio(a)
                    6 -> menuPistaAudio(a)
                    7 -> quitarAudio(a)
                    8 -> seleccionarAudio(null)
                }
                true
            }
        }
        menu.show()
    }
    private fun ajustesAudio(clip: ClipAudioBract) {
        val caja=LinearLayout(contexto).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(8)) }
        fun campo(t: String, v: Int, max: Int, formato: (Int)->String): Pair<TextView,android.widget.SeekBar> {
            val texto=TextView(contexto).apply { text="$t: ${formato(v)}" }
            val barra=android.widget.SeekBar(contexto).apply { this.max=max.coerceAtLeast(1); progress=v.coerceIn(0,this.max) }
            caja.addView(texto); caja.addView(barra)
            barra.setOnSeekBarChangeListener(object: android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: android.widget.SeekBar?, p: Int, usuario: Boolean) { texto.text="$t: ${formato(p)}" }
                override fun onStartTrackingTouch(b: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(b: android.widget.SeekBar?) {}
            })
            return texto to barra
        }
        val duracionProyecto=limiteInicioAudio().coerceAtLeast(1)
        val tiempo: (Int)->String={ formatoTiempo(it.toLong()) }
        val inicio=campo("Inicio en la animación",clip.inicio,maxOf(clip.inicio,duracionProyecto-1),tiempo).second
        val entrada=campo("Recortar desde",clip.entrada,clip.duracion-1,tiempo).second
        val salida=campo("Recortar hasta",clip.salida,clip.duracion,tiempo).second
        val volumen=campo("Volumen",clip.volumen,100){ "$it%" }.second
        caja.addView(TextView(contexto).apply { text="El audio no crea fotogramas. Si dura más que la animación, se detiene al terminar el ciclo."; textSize=12f })
        val ventana=AlertDialog.Builder(contexto).setTitle("Editar audio").setView(android.widget.ScrollView(contexto).apply { addView(caja) })
            .setNegativeButton("Cancelar",null).setPositiveButton("Aplicar",null).create()
        ventana.show()
        ventana.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            if(entrada.progress>=salida.progress) { aviso("El final debe ser posterior al inicio"); return@setOnClickListener }
            val nuevo=clip.copy(inicio=inicio.progress,entrada=entrada.progress,salida=salida.progress,volumen=volumen.progress)
            if(listo() && !importandoAudio && (nuevo==clip || cambiarClipAudio(clip,nuevo))) ventana.dismiss()
        }
    }

    /** Una fila por pista, varios clips seleccionables y recortables. */
    private inner class BarraAudio(private val pista: Int): View(contexto) {
        private val p=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val fondo=Color.parseColor("#315D61")
        private val onda=Color.parseColor("#72D1D1")
        private val claro=Color.parseColor("#D4F4F0")
        private var original: ClipAudioBract?=null
        private var previo: ClipAudioBract?=null
        private var modo=0 // 1 mover, 2 entrada, 3 salida
        private var xInicio=0f; private var yInicio=0f; private var xDedo=0f; private var scrollInicio=0
        private var movido=false
        private var tocaClip=false
        private val umbral=maxOf(android.view.ViewConfiguration.get(contexto).scaledTouchSlop,dp(12))
        init { isClickable=true; contentDescription="${nombrePista(pista)}. Toca para seleccionar, vuelve a tocar para editar. Arrastra horizontalmente para mover o recortar." }
        private var desplazaVacio=false
        private fun paso(): Float {
            val primera=celdas.firstOrNull() ?: return 0f
            if(primera.width<=0) return 0f
            return (celdas.getOrNull(1)?.let { it.left-primera.left } ?: (primera.width+dp(separacionFotogramaUI))).toFloat()
        }
        private fun x0(): Float=((celdas.firstOrNull()?.left ?: 0)-posicionAudioPx()).toFloat()
        private fun xMs(ms: Int, paso: Float): Float=x0()+ms*fps/1000f*paso
        private fun fin(a: ClipAudioBract)=a.inicio+a.salida-a.entrada
        private fun recalcular() {
            val a=original ?: return
            val paso=paso(); if(paso<=0f) return
            val deltaPx=xDedo-xInicio+posicionAudioPx()-scrollInicio
            val delta=(deltaPx*1000f/(paso*fps)).roundToInt()
            val maxInicio=limiteInicioAudio()
            val candidato=ajustarAudioArrastre(a,modo,delta,maxInicio)
            if(libreEnPista(candidato)) previo=candidato
            invalidate()
        }
        private val avanzarBorde=object: Runnable {
            override fun run() {
                if(original==null || !movido || enReproduccion || barrasAudio[pista]!==this@BarraAudio) return
                if(desplazador==null) return
                val dx=when { xDedo<dp(22) -> -dp(9); xDedo>width-dp(22) -> dp(9); else -> 0 }
                if(dx!=0) {
                    moverVistaAudio(dx)
                    recalcular()
                }
                postDelayed(this,32L)
            }
        }
        private fun cancelarGesto() {
            original=null; previo=null; modo=0; movido=false; desplazaVacio=false
            removeCallbacks(avanzarBorde); parent?.requestDisallowInterceptTouchEvent(false); invalidate()
        }
        override fun performClick(): Boolean { super.performClick(); return true }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if(e.actionMasked==MotionEvent.ACTION_DOWN) {
                if(enReproduccion || importandoAudio || exportando()) return false
                val paso=paso(); if(paso<=0f) return false
                xInicio=e.x; yInicio=e.y; xDedo=e.x
                val candidatos=clipsAudio.filter { it.pista==pista }
                val a=candidatos.firstOrNull { e.x>=xMs(it.inicio,paso) && e.x<xMs(fin(it),paso) }
                    ?: candidatos.minByOrNull { minOf(kotlin.math.abs(e.x-xMs(it.inicio,paso)),kotlin.math.abs(e.x-xMs(fin(it),paso))) }
                        ?.takeIf { e.x>=xMs(it.inicio,paso)-dp(5) && e.x<=xMs(fin(it),paso)+dp(5) }
                if(a==null) {
                    desplazaVacio=true; movido=false
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                val l=xMs(a.inicio,paso); val r=xMs(fin(a),paso)
                val radio=minOf(dp(10).toFloat(),(r-l)/3f).coerceAtLeast(1f)
                tocaClip=e.x>=l-dp(5) && e.x<=r+dp(5)
                modo=when {
                    !tocaClip -> 0
                    audioSeleccionado==a.id && kotlin.math.abs(e.x-l)<=radio && l in 0f..width.toFloat() -> 2
                    audioSeleccionado==a.id && kotlin.math.abs(e.x-r)<=radio && r in 0f..width.toFloat() -> 3
                    else -> 1
                }
                // No redimensionar el panel durante el gesto; la selección se aplica al soltar.
                original=a; previo=a; xInicio=e.x; xDedo=e.x; scrollInicio=posicionAudioPx(); movido=false
                parent?.requestDisallowInterceptTouchEvent(true); return true
            }
            if(desplazaVacio) {
                when(e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        if(enReproduccion || importandoAudio || exportando()) { cancelarGesto(); return true }
                        val dx=kotlin.math.abs(e.x-xInicio); val dy=kotlin.math.abs(e.y-yInicio)
                        if(!movido && dy>umbral && dy>=dx) { cancelarGesto(); return true }
                        if(!movido && dx>umbral && dx>dy*1.2f) movido=true
                        if(movido) {
                            val delta=(xDedo-e.x).roundToInt()
                            if(delta!=0) { moverVistaAudio(delta); xDedo-=delta }
                        }
                    }
                    MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cancelarGesto()
                }
                return true
            }
            val a=original ?: return false
            when(e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if(enReproduccion || clipPorArchivo(a.id)!==a) { cancelarGesto(); return true }
                    xDedo=e.x
                    if(!movido) {
                        val dx=kotlin.math.abs(xDedo-xInicio)
                        val dy=kotlin.math.abs(e.y-yInicio)
                        if(dy>umbral && dy>=dx) { cancelarGesto(); return true }
                        if(dx>umbral && dx>dy*1.2f) {
                            movido=true
                            if(modo!=0) postDelayed(avanzarBorde,32L)
                        }
                    }
                    if(movido && modo!=0) recalcular()
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> cancelarGesto()
                MotionEvent.ACTION_UP -> {
                    val arrastre=movido; val nuevo=previo; val tocado=tocaClip
                    val toqueQuieto=kotlin.math.abs(e.x-xInicio)<=umbral && kotlin.math.abs(e.y-yInicio)<=umbral
                    cancelarGesto()
                    if(clipPorArchivo(a.id)===a && !enReproduccion && !importandoAudio && !exportando()) {
                        if(arrastre) {
                            if(nuevo!=null && nuevo!=a && listo()) cambiarClipAudio(a,nuevo)
                            else if(tocado) seleccionarAudio(a.id)
                        } else if(tocado && toqueQuieto) {
                            performClick()
                            if(audioSeleccionado==a.id || e.eventTime-e.downTime>=android.view.ViewConfiguration.getLongPressTimeout()) {
                                seleccionarAudio(a.id); mostrarAccionesClip(a)
                            } else seleccionarAudio(a.id)
                        }
                    }
                }
            }
            return true
        }
        override fun onDetachedFromWindow() { cancelarGesto(); super.onDetachedFromWindow() }
        override fun onDraw(c: android.graphics.Canvas) {
            super.onDraw(c)
            val paso=paso(); if(paso<=0f) return
            // El área que supera los dibujos sigue siendo editable, no se sustituye por una lista.
            val finDibujos=x0()+cantidadFotogramas()*paso
            if(finDibujos<width) {
                p.color=0x183DA5A5
                c.drawRect(finDibujos.coerceAtLeast(0f),0f,width.toFloat(),height.toFloat(),p)
            }
            for(clip in clipsAudio) {
                if(clip.pista!=pista) continue
                val a=previo?.takeIf { it.id==clip.id } ?: clip
                dibujarClip(c,a,paso)
            }
            if(finDibujos in 0f..width.toFloat()) {
                p.color=gris; p.strokeWidth=1f
                c.drawLine(finDibujos,0f,finDibujos,height.toFloat(),p)
            }
            val seleccionado=audioSeleccionado?.let { clipPorArchivo(it)?.pista==pista } == true
            if(seleccionado && !enReproduccion) {
                val cursorX=x0()+indice*paso
                if(cursorX in 0f..width.toFloat()) {
                    p.color=Color.parseColor("#E8B95F"); p.strokeWidth=dp(1).toFloat().coerceAtLeast(1f)
                    c.drawLine(cursorX,0f,cursorX,height.toFloat(),p)
                }
            }
        }
        private fun dibujarClip(c: android.graphics.Canvas, a: ClipAudioBract, paso: Float) {
            val l=xMs(a.inicio,paso); val rReal=xMs(fin(a),paso)
            val r=rReal
            val top=dp(2).toFloat(); val bottom=height-top; val centro=(top+bottom)/2f
            val seleccionado=audioSeleccionado==a.id || (movido && modo!=0 && original?.id==a.id)
            p.color=if(a.silenciado) Color.parseColor("#414A50") else fondo
            if(r>l && r>0 && l<width) {
                c.drawRoundRect(l,top,r,bottom,dp(4).toFloat(),dp(4).toFloat(),p)
                val estado=c.save(); val izq=maxOf(0f,l); val der=minOf(width.toFloat(),r)
                c.clipRect(izq,top,der,bottom)
                val datos=ondasAudio[a.archivo]
                if(datos!=null) {
                    p.color=onda; p.strokeWidth=dp(1).toFloat().coerceAtLeast(1f)
                    val dx=dp(3).coerceAtLeast(2).toFloat()
                    val factor=1000f/(paso*fps)
                    var x=izq+dx/2f
                    while(x<der) {
                        val ms=a.entrada+(x-l)*factor
                        val i=((ms-dx/2f*factor)*datos.size/a.duracion).toInt().coerceIn(0,datos.lastIndex)
                        val j=((ms+dx/2f*factor)*datos.size/a.duracion).toInt().coerceIn(i,datos.lastIndex)
                        var pico=0f; for(k in i..j) pico=maxOf(pico,datos[k])
                        val h=maxOf(0.5f,pico*(bottom-top)*0.25f)
                        c.drawLine(x,centro-h,x,centro+h,p); x+=dx
                    }
                } else {
                    p.color=claro; p.textSize=dp(10).toFloat()
                    val texto=if(archivoOndas==a.archivo && calculandoOndas) "Calculando ondas…" else "♫ "+a.nombre
                    c.drawText(texto,izq+dp(5),centro-(p.ascent()+p.descent())/2f,p)
                }
                if(der-izq>dp(26)) {
                    p.color=if(a.silenciado) Color.parseColor("#414A50") else fondo
                    c.drawRect(izq+dp(5),top,der-dp(5),top+dp(12),p)
                    p.color=claro; p.textSize=dp(10).toFloat()
                    val titulo="${if(a.pista==pistaVoz && !a.nombre.startsWith("Voz")) "Voz · " else ""}${a.nombre}${if(a.silenciado) " · Mudo" else ""}"
                    val maxTexto=(der-izq-dp(15)).coerceAtLeast(0f)
                    val cantidad=p.breakText(titulo,true,maxTexto,null)
                    if(cantidad>0) c.drawText(titulo.substring(0,cantidad),izq+dp(7),top+dp(10),p)
                }
                p.color=if(seleccionado) Color.WHITE else claro
                val mango=if(seleccionado) dp(4) else dp(2)
                if(seleccionado && l>=0f && l<width) c.drawRoundRect(l+dp(2),top+dp(3),l+dp(2)+mango,bottom-dp(3),2f,2f,p)
                if(seleccionado && rReal<=r+0.1f && rReal<=width) c.drawRoundRect(rReal-dp(2)-mango,top+dp(3),rReal-dp(2),bottom-dp(3),2f,2f,p)
                c.restoreToCount(estado)
                if(seleccionado) {
                    p.color=Color.WHITE; p.style=android.graphics.Paint.Style.STROKE; p.strokeWidth=dp(1).toFloat().coerceAtLeast(1f)
                    c.drawRoundRect(l+1f,top+1f,r-1f,bottom-1f,dp(4).toFloat(),dp(4).toFloat(),p)
                    p.style=android.graphics.Paint.Style.FILL
                }
            }
        }
    }

    // Mantener solo los activos y el siguiente clip de cada pista.
    private val deseadosAudio=LinkedHashSet<String>()
    private val siguienteAudio=LinkedHashMap<Int,ClipAudioBract>()
    private val audioFallidos=HashSet<String>()
    private val liberarAudio=ArrayList<String>()
    fun prepararAudioPlay() {
        soltarAudio()
        // Con hasta tres clips, conservar la preparación que ya funcionaba.
        if(clipsAudio.size<=3) clipsAudio.forEach { prepararClipAudio(it) }
        else actualizarReproductores(0L)
    }
    private fun actualizarReproductores(tiempo: Long) {
        if(clipsAudio.size<=3) return
        val duracion=(cantidadFotogramas().toLong()*1000L+fps-1)/fps
        if(duracion<=0) return
        deseadosAudio.clear(); siguienteAudio.clear()
        for(a in clipsAudio) {
            if(a.inicio>=duracion || a.id in audioFallidos || a.silenciado || a.volumen==0) continue
            if(a.posicion(tiempo)!=null) deseadosAudio.add(a.id)
            else {
                val distancia=if(a.inicio>tiempo) a.inicio-tiempo else duracion-tiempo+a.inicio
                if(distancia<=600L) {
                    val anterior=siguienteAudio[a.pista]
                    val dAnterior=anterior?.let { if(it.inicio>tiempo) it.inicio-tiempo else duracion-tiempo+it.inicio }
                    if(dAnterior==null || distancia<dAnterior) siguienteAudio[a.pista]=a
                }
            }
        }
        for(a in siguienteAudio.values) deseadosAudio.add(a.id)
        liberarAudio.clear()
        for(id in reproductoresAudio.keys) if(id !in deseadosAudio) liberarAudio.add(id)
        for(id in liberarAudio) soltarPistaAudio(id)
        for(a in clipsAudio) if(a.id in deseadosAudio && a.id !in reproductoresAudio) prepararClipAudio(a)
    }
    private fun prepararClipAudio(a: ClipAudioBract) {
        val f=archivoAudio(a.archivo)
        if(!f.isFile) { audioFallidos.add(a.id); aviso("Audio no disponible: ${a.nombre}"); return }
        try {
            val m=android.media.MediaPlayer()
            val e=EstadoAudio(a,m)
            reproductoresAudio[a.id]=e
            m.setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            m.setOnPreparedListener { listo ->
                if(reproductoresAudio[a.id]!==e) return@setOnPreparedListener
                e.preparado=true
                try { val v=if(a.silenciado) 0f else a.volumen/100f; listo.setVolume(v,v); sincronizarAudioAhora() }
                catch(_: Exception) { audioFallidos.add(a.id); soltarPistaAudio(a.id); aviso("No se pudo reproducir ${a.nombre}") }
            }
            m.setOnSeekCompleteListener {
                if(reproductoresAudio[a.id]===e) { e.buscando=false; sincronizarAudioAhora() }
            }
            m.setOnCompletionListener { if(reproductoresAudio[a.id]===e) { e.sonando=false; e.agotado=e.ciclo } }
            m.setOnErrorListener { _,_,_ ->
                if(reproductoresAudio[a.id]===e) { audioFallidos.add(a.id); soltarPistaAudio(a.id); aviso("Audio no compatible: ${a.nombre}") }
                true
            }
            m.setDataSource(f.absolutePath); m.prepareAsync()
        } catch(_: Exception) { audioFallidos.add(a.id); soltarPistaAudio(a.id); aviso("No se pudo abrir ${a.nombre}") }
    }
    private fun sincronizarAudioAhora() {
        if(!reproduciendo || cantidadFotogramas()==0) return
        val transcurrido=(SystemClock.uptimeMillis()-inicioReproduccion).coerceAtLeast(0L)
        sincronizarAudioPlay(transcurrido*fps)
    }
    fun sincronizarAudioPlay(relojFrames: Long) {
        if(cantidadFotogramas()==0 || clipsAudio.isEmpty()) return
        val longitud=cantidadFotogramas().toLong()*1000L
        val ciclo=relojFrames/longitud
        val tiempo=(relojFrames%longitud)/fps
        actualizarReproductores(tiempo)
        // Cada pista conserva el mecanismo de 0.13.5: sin seeks periódicos.
        // Usar índices de clips evita asignaciones de listas en cada actualización.
        for(i in clipsAudio.indices) {
            val a=clipsAudio[i]
            val e=reproductoresAudio[a.id] ?: continue
            if(!e.preparado || e.buscando) continue
            val m=e.reproductor
            val objetivo=a.posicion(tiempo)
            try {
                if(objetivo==null) {
                    if(e.sonando) m.pause()
                    e.sonando=false
                    continue
                }
                if(e.agotado==ciclo) continue
                if(e.ciclo!=ciclo) {
                    if(e.sonando) m.pause()
                    e.sonando=false
                    e.ciclo=ciclo
                    val actual=m.currentPosition
                    if(kotlin.math.abs(actual-objetivo)>35) {
                        e.buscando=true
                        if(android.os.Build.VERSION.SDK_INT>=26) m.seekTo(objetivo.toLong(),android.media.MediaPlayer.SEEK_CLOSEST)
                        else m.seekTo(objetivo)
                        continue
                    }
                }
                if(!e.sonando) { m.start(); e.sonando=true }
            } catch(_: Exception) { audioFallidos.add(a.id); soltarPistaAudio(a.id); aviso("Se detuvo ${a.nombre}") }
        }
    }
    private fun soltarPistaAudio(id: String) {
        val e=reproductoresAudio.remove(id) ?: return
        try { e.reproductor.release() } catch(_: Exception) {}
    }
    fun soltarAudio() {
        for(e in reproductoresAudio.values) try { e.reproductor.release() } catch(_: Exception) {}
        reproductoresAudio.clear()
        audioFallidos.clear()
    }

    // Añadir sonido: archivos del dispositivo o una grabación propia.
    private var permisoMicro: androidx.activity.result.ActivityResultLauncher<String>? = null
    private var cancelarVoz: (() -> Unit)? = null

    private fun menuAgregarAudio() { menuAudio() }

    private fun cancelarGrabacion() {
        permisoMicro?.unregister(); permisoMicro = null
        val cancelar = cancelarVoz; cancelarVoz = null; cancelar?.invoke()
    }

    private fun solicitarMicrofono() {
        if (!listo() || importandoAudio || clipsAudio.size >= maxClipsAudio) return
        val permiso = android.Manifest.permission.RECORD_AUDIO
        if (contexto.checkSelfPermission(permiso) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            grabarVoz(); return
        }
        var c = contexto
        while (c is android.content.ContextWrapper && c !is androidx.activity.ComponentActivity) {
            val base = c.baseContext; if (base === c) break; c = base
        }
        val actividad = c as? androidx.activity.ComponentActivity ?: run { aviso("No se pudo solicitar el micrófono"); return }
        val token = ++sesionAudio
        importandoAudio = true; actualizarAudioUI()
        try {
            permisoMicro = actividad.activityResultRegistry.register("bract.micro."+java.util.UUID.randomUUID(),
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { concedido ->
                if (token != sesionAudio) return@register
                permisoMicro?.unregister(); permisoMicro = null
                importandoAudio = false; actualizarAudioUI()
                if (concedido && montado() && lienzo.isAttachedToWindow) grabarVoz()
                else aviso("Permite el micrófono para grabar tu voz")
            }
            permisoMicro?.launch(permiso)
        } catch (_: Exception) { cancelarImportacionAudio(); actualizarAudioUI(); aviso("No se pudo solicitar el permiso de micrófono") }
    }

    @Suppress("DEPRECATION")
    private fun grabarVoz() {
        if (!listo() || importandoAudio || !montado() || clipsAudio.size >= maxClipsAudio) return
        cancelarOndasAudio(); soltarAudio()
        val archivo = archivoAudio(nuevoIdAudio())
        val carpeta = archivo.parentFile ?: return
        if (!carpeta.isDirectory && !carpeta.mkdirs()) { aviso("No se pudo preparar la grabación"); return }
        val inicioClip = tiempoCursorAudio()
        val ui = Handler(Looper.getMainLooper())
        var grabador: android.media.MediaRecorder? = null
        var escucha: android.media.MediaPlayer? = null
        var inicio = 0L
        var duracion = 0
        var aceptado = false
        val caja = LinearLayout(contexto).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20),dp(14),dp(20),dp(8)) }
        val estado = TextView(contexto).apply { text = "Pulsa Grabar para empezar"; gravity=Gravity.CENTER; textSize=16f }
        val reloj = TextView(contexto).apply { text="00:00.000"; gravity=Gravity.CENTER; textSize=28f }
        val grabar = Button(contexto).apply {
            text="●  Grabar"; isAllCaps=false; textSize=17f; setTextColor(Color.WHITE)
            background=superficie(Color.parseColor("#C04450"))
        }
        val oir = Button(contexto).apply {
            text="▶  Escuchar"; isAllCaps=false; isEnabled=false; textSize=15f
            setTextColor(blanco); background=superficie(acero)
        }
        caja.addView(estado); caja.addView(reloj,LinearLayout.LayoutParams(-1,dp(56)))
        caja.addView(grabar,LinearLayout.LayoutParams(-1,dp(54)).apply { bottomMargin=dp(8) })
        caja.addView(oir,LinearLayout.LayoutParams(-1,dp(46)))
        val ventana = AlertDialog.Builder(contexto).setTitle("Grabar mi voz").setView(caja)
            .setNegativeButton("Cancelar",null).setPositiveButton("Añadir",null).create()
        fun soltarEscucha() { runCatching { escucha?.release() }; escucha=null; oir.text="▶ Escuchar" }
        val tic = object: Runnable {
            override fun run() {
                if(grabador==null) return
                reloj.text=formatoTiempo(SystemClock.elapsedRealtime()-inicio)
                ui.postDelayed(this,100L)
            }
        }
        fun detenerGrabacion() {
            val r=grabador ?: return
            grabador=null; ui.removeCallbacks(tic)
            val ok=runCatching { r.stop() }.isSuccess
            runCatching { r.release() }
            duracion=0
            if(ok) {
                val meta=android.media.MediaMetadataRetriever()
                try { meta.setDataSource(archivo.absolutePath); duracion=meta.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull()?.takeIf { it in 1..600000 } ?: 0 }
                catch(_: Exception) { duracion=0 } finally { runCatching { meta.release() } }
            }
            if(duracion<=0) { archivo.delete(); estado.text="Grabación demasiado corta o inválida. Intenta otra vez." }
            else estado.text="Grabación lista. Escúchala o añádela."
            reloj.text=formatoTiempo(duracion.toLong()); grabar.text="● Grabar de nuevo"; grabar.background=superficie(Color.parseColor("#C04450"))
            oir.isEnabled=duracion>0
            ventana.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.isEnabled=duracion>0
        }
        // Nunca seguir usando el micrófono al salir de la pantalla o de la app.
        var c = contexto
        while(c is android.content.ContextWrapper && c !is androidx.activity.ComponentActivity) {
            val base=c.baseContext; if(base===c) break; c=base
        }
        val ciclo=(c as? androidx.activity.ComponentActivity)?.lifecycle
        var cerrado=false
        var observador: androidx.lifecycle.LifecycleEventObserver? = null
        fun limpiarGrabacion(refrescar: Boolean) {
            if(cerrado) return
            cerrado=true; cancelarVoz=null; ui.removeCallbacks(tic); soltarEscucha()
            observador?.let { ciclo?.removeObserver(it) }; observador=null
            val r=grabador; grabador=null
            if(r!=null) { runCatching { r.stop() }; runCatching { r.release() } }
            if(!aceptado) archivo.delete()
            importandoAudio=false
            if(refrescar && montado() && lienzo.isAttachedToWindow) actualizarAudioUI()
        }
        importandoAudio=true; actualizarAudioUI()
        ventana.setOnDismissListener { limpiarGrabacion(true) }
        cancelarVoz={ limpiarGrabacion(false); ventana.dismiss() }
        try { ventana.show() } catch(_: Exception) { limpiarGrabacion(true); return }
        observador=androidx.lifecycle.LifecycleEventObserver { _, evento ->
            if(evento==androidx.lifecycle.Lifecycle.Event.ON_STOP || evento==androidx.lifecycle.Lifecycle.Event.ON_DESTROY) {
                limpiarGrabacion(true); ventana.dismiss()
            }
        }
        observador?.let { ciclo?.addObserver(it) }
        ventana.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled=false
        grabar.setOnClickListener {
            if(grabador!=null) { detenerGrabacion(); return@setOnClickListener }
            soltarEscucha(); archivo.delete(); duracion=0; oir.isEnabled=false
            ventana.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled=false
            try {
                val r=android.media.MediaRecorder(); grabador=r
                r.setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
                r.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
                r.setAudioChannels(1); r.setAudioSamplingRate(44100); r.setAudioEncodingBitRate(96000)
                r.setOutputFile(archivo.absolutePath); r.setMaxDuration(600000)
                r.setOnInfoListener { quien, que, _ -> if(quien===grabador && que==android.media.MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) detenerGrabacion() }
                r.setOnErrorListener { quien, _, _ -> if(quien===grabador) { detenerGrabacion(); estado.text="Error del micrófono" } }
                r.prepare(); r.start(); inicio=SystemClock.elapsedRealtime()
                estado.text="Grabando…"; grabar.text="■ Detener"; grabar.background=superficie(Color.parseColor("#783D45")); ui.post(tic)
            } catch(_: Exception) {
                runCatching { grabador?.release() }; grabador=null; archivo.delete(); estado.text="No se pudo iniciar el micrófono"
            }
        }
        oir.setOnClickListener {
            if(escucha!=null) { soltarEscucha(); return@setOnClickListener }
            if(duracion<=0 || grabador!=null) return@setOnClickListener
            try {
                val m=android.media.MediaPlayer(); escucha=m
                m.setDataSource(archivo.absolutePath); m.setOnCompletionListener { if(escucha===m) soltarEscucha() }
                m.setOnErrorListener { _,_,_ -> soltarEscucha(); true }
                m.prepare(); m.start(); oir.text="■ Detener escucha"
            } catch(_: Exception) { soltarEscucha(); aviso("No se pudo escuchar la grabación") }
        }
        ventana.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            if(duracion<=0 || grabador!=null || !archivo.isFile || !montado() || clipsAudio.size>=maxClipsAudio) return@setOnClickListener
            val nombre="Voz "+java.text.SimpleDateFormat("HHmmss",java.util.Locale.US).format(java.util.Date())+".m4a"
            soltarEscucha()
            val nuevo=colocarNuevoAudio(ClipAudioBract(archivo.name,nombre,duracion,inicio=inicioClip),true)
                ?: return@setOnClickListener
            audioPlegado=false; importandoAudio=false
            if(cambiarClipAudio(null,nuevo)) {
                aceptado=true
                ventana.dismiss()
                avisarPosicion(nuevo,inicioClip,"Voz añadida")
            } else { importandoAudio=true; actualizarAudioUI() }
        }
    }
    fun montarBotones(herramientas: LinearLayout) {
        botonAudio=boton("♫ +","Añadir audio o grabar voz") { menuAudio() }.apply { textSize=16f }
        herramientas.agregarBoton(requireNotNull(botonAudio),52)
        botonAgregarAudio=boton("+♫","Añadir audio o grabar voz") { menuAgregarAudio() }.apply { visibility=View.GONE }
        herramientas.agregarBoton(requireNotNull(botonAgregarAudio),38)
        botonUndoAudio=boton("↶","Deshacer edición de audio") { deshacerEdicionAudio() }.apply { visibility=View.GONE; textSize=17f }
        herramientas.agregarBoton(requireNotNull(botonUndoAudio),34)
    }
    fun montarPanel(cuerpoTiempo: LinearLayout) {
        panelAudio=LinearLayout(contexto).apply { orientation=LinearLayout.VERTICAL; visibility=View.GONE }
        panelAudio?.let { audio ->
            val lista=LinearLayout(contexto).apply { orientation=LinearLayout.VERTICAL }
            listaAudioUI=lista; audio.addView(lista,LinearLayout.LayoutParams(-1,-2))
            val barra=android.widget.SeekBar(contexto).apply {
                contentDescription="Recorrer las pistas de audio"
                visibility=View.GONE
                setOnSeekBarChangeListener(object: android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(b: android.widget.SeekBar?, valor: Int, usuario: Boolean) {
                        if(usuario && !ajustandoBarra && !enReproduccion) {
                            extraAudio=valor-(desplazador?.scrollX ?: 0)
                            barrasAudio.values.forEach { it.invalidate() }
                        }
                    }
                    override fun onStartTrackingTouch(b: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(b: android.widget.SeekBar?) {}
                })
            }
            recorridoAudio=barra
            audio.addView(barra,LinearLayout.LayoutParams(-1,dp(28)))

        }
        cuerpoTiempo.addView(requireNotNull(panelAudio),LinearLayout.LayoutParams(-1,-2))
    }
    fun desconectar() {
        soltarAudio(); cancelarImportacionAudio(); cancelarOndasAudio(true); barrasAudio.clear(); panelAudio=null; botonAudio=null
        recorridoAudio=null; extraAudio=0; ultimoScroll=-1; ultimoIndice=-1
        listaAudioUI=null; botonAgregarAudio=null; botonUndoAudio=null
    }
    fun limpiarProyecto() {
        cancelarImportacionAudio(); soltarAudio(); cancelarOndasAudio(true); clipsAudio.clear(); audioPlegado=false; audioSeleccionado=null; historialAudio.clear()
    }
    fun guardarEn(objeto: JSONObject) {
        objeto.put("audio_v2",JSONArray().apply { clipsAudio.forEach { put(it.json()) } })
        clipsAudio.firstOrNull()?.let { objeto.put("audio_v1",it.json()) }
    }
    fun cargarDe(objeto: JSONObject) {
        val listaAudio=objeto.optJSONArray("audio_v2")
        fun cargarClip(a: ClipAudioBract) {
            if(clipsAudio.any { it.id==a.id }) return
            // Proyectos viejos: identificar las tomas antiguas por su nombre automático.
            // No cambiar tiempo ni perder clips superpuestos: conservarlos en otra fila.
            val preferida=if(a.pista>=0) a.pista else if(a.nombre.startsWith("Voz ")) pistaVoz else 1
            var candidato=a.copy(pista=preferida)
            if(!libreEnPista(candidato)) {
                var alternativa=1
                while(!libreEnPista(a.copy(pista=alternativa))) alternativa++
                candidato=a.copy(pista=alternativa)
            }
            clipsAudio.add(candidato)
        }
        if(listaAudio!=null) {
            for(i in 0 until listaAudio.length()) {
                val a=listaAudio.optJSONObject(i)?.let { ClipAudioBract.leer(it) } ?: continue
                cargarClip(a)
            }
        } else objeto.optJSONObject("audio_v1")?.let { ClipAudioBract.leer(it) }?.let { cargarClip(it) }
    }
}




