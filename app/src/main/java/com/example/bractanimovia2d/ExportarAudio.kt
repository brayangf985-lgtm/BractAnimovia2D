package com.example.bractanimovia2d

import android.content.Context
import android.media.*
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.CancellationException
import kotlin.math.min

/** Mezcla por bloques en disco: no carga grabaciones completas en RAM. */
internal object ExportadorAudio {
    private const val RATE = 44100
    private fun comprobar(c: AtomicBoolean) {
        if (c.get()) throw CancellationException()
    }
    private fun pista(e: MediaExtractor, tipo: String): Int =
        (0 until e.trackCount).firstOrNull {
            e.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(tipo) == true
        } ?: error("No se encontró pista $tipo")

    fun incorporar(contexto: Context, video: File, proyecto: JSONObject,
                   duracionUs: Long, cancelar: AtomicBoolean): File {
        val clips = proyecto.optJSONArray("audio_v2") ?: return video
        val activos = (0 until clips.length()).mapNotNull { clips.optJSONObject(it) }.filter {
            !it.optBoolean("silenciado") && it.optInt("volumen",100)>0 &&
                    it.optLong("inicio")*1000 < duracionUs
        }
        if (activos.isEmpty()) return video
        val frames = (duracionUs * RATE + 999999)/1000000
        val pcm = File.createTempFile("mezcla_", ".pcm", contexto.cacheDir)
        val aac = File.createTempFile("audio_", ".m4a", contexto.cacheDir)
        val salida = File.createTempFile("final_", ".mp4", contexto.cacheDir)
        var exito = false
        try {
            RandomAccessFile(pcm,"rw").use { mezcla ->
                mezcla.setLength(frames*8)
                for (clip in activos) {
                    comprobar(cancelar)
                    val nombre = clip.getString("archivo")
                    check(nombre.matches(Regex("[a-f0-9-]{36}\\.audio")))
                    val f = File(File(contexto.filesDir,"bract_audio"),nombre)
                    check(f.isFile) { "Falta el audio: "+clip.optString("nombre") }
                    mezclar(f, clip, mezcla, frames, cancelar)
                }
            }
            codificar(pcm,aac,frames,cancelar)
            unir(video,aac,salida,duracionUs,cancelar)
            exito = true
            return salida
        } finally {
            pcm.delete(); aac.delete()
            if (!exito) salida.delete()
        }
    }
    private fun mezclar(f: File, clip: JSONObject, mezcla: RandomAccessFile,
                        frames: Long, cancelar: AtomicBoolean) {
        val e = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            e.setDataSource(f.absolutePath)
            val p = pista(e,"audio/")
            val fmt = e.getTrackFormat(p)
            e.selectTrack(p)
            val origen = e.sampleTime.coerceAtLeast(0)
            val entrada = clip.optLong("entrada")*1000
            val salida = clip.optLong("salida",clip.optLong("duracion"))*1000
            val inicio = clip.optLong("inicio")*1000
            val volumen = clip.optInt("volumen",100).coerceIn(0,100)/100f
            val d = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = d
            d.configure(fmt,null,null,0); d.start()
            var tasa = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var canales = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = 2
            val info = MediaCodec.BufferInfo()
            var finEntrada = false; var fin = false
            var actividad = SystemClock.elapsedRealtime()
            while (!fin) {
                comprobar(cancelar)
                if (!finEntrada) {
                    val i = d.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val b = d.getInputBuffer(i)!!; b.clear()
                        val n = e.readSampleData(b,0)
                        if (n < 0) {
                            d.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            finEntrada = true
                        } else {
                            d.queueInputBuffer(i,0,n,e.sampleTime,0); e.advance()
                        }
                        actividad = SystemClock.elapsedRealtime()
                    }
                }
                val i = d.dequeueOutputBuffer(info,10000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val o = d.outputFormat
                    tasa = o.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    canales = o.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    encoding = if(o.containsKey(MediaFormat.KEY_PCM_ENCODING)) o.getInteger(MediaFormat.KEY_PCM_ENCODING) else 2
                    check(encoding == 2 || encoding == 4) { "PCM no compatible" }
                } else if (i >= 0) {
                    try {
                        val b = d.getOutputBuffer(i)!!
                        b.position(info.offset); b.limit(info.offset+info.size)
                        val pcm = b.slice().order(ByteOrder.nativeOrder())
                        val bytes = if(encoding==4) 4 else 2
                        val n = info.size/(canales*bytes)
                        val t = info.presentationTimeUs-origen
                        val primero = maxOf(0L, ((t-entrada+inicio)*RATE+999999)/1000000, (inicio*RATE+999999)/1000000)
                        val ultimo = minOf(frames, ( (t+n*1000000L/tasa-entrada+inicio)*RATE+999999)/1000000,
                            ((inicio+salida-entrada)*RATE+999999)/1000000)
                        if (n>0 && ultimo>primero) {
                            val raw = ByteArray(((ultimo-primero)*8).toInt())
                            mezcla.seek(primero*8); mezcla.readFully(raw)
                            val mix = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                            for (j in primero until ultimo) {
                                val src = (((j*1000000L/RATE-inicio+entrada-t)*tasa)/1000000).toInt().coerceIn(0,n-1)
                                for (ch in 0..1) {
                                    val pos = (src*canales+min(ch,canales-1))*bytes
                                    val valor = if(encoding==4) pcm.getFloat(pos) else pcm.getShort(pos)/32768f
                                    val k = ((j-primero)*8+ch*4).toInt()
                                    mix.putFloat(k,mix.getFloat(k)+valor*volumen)
                                }
                            }
                            mezcla.seek(primero*8); mezcla.write(raw)
                        }
                        fin = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    } finally { d.releaseOutputBuffer(i,false) }
                    actividad = SystemClock.elapsedRealtime()
                }
                check(SystemClock.elapsedRealtime()-actividad<30000) { "El decodificador de audio no responde" }
            }
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }; e.release()
        }
    }

    private fun codificar(pcm: File, destino: File, frames: Long, cancelar: AtomicBoolean) {
        val fmt = MediaFormat.createAudioFormat("audio/mp4a-latm",RATE,2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE,128000)
        }
        val c = MediaCodec.createEncoderByType("audio/mp4a-latm")
        var m: MediaMuxer? = null
        var iniciado = false
        try {
            val mux = MediaMuxer(destino.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); m=mux
            c.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE); c.start()
            RandomAccessFile(pcm,"r").use { r ->
                var pos=0L; var eos=false; var fin=false; var pista=-1
                val info=MediaCodec.BufferInfo()
                var actividad=SystemClock.elapsedRealtime()
                while(!fin) {
                    comprobar(cancelar)
                    if(!eos) {
                        val i=c.dequeueInputBuffer(10000)
                        if(i>=0) {
                            val b=c.getInputBuffer(i)!!; b.clear(); b.order(ByteOrder.nativeOrder())
                            val n=minOf(1024L,frames-pos,b.remaining().toLong()/4).toInt()
                            if(pos==frames) {
                                c.queueInputBuffer(i,0,0,pos*1000000/RATE,MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos=true
                            } else {
                                check(n>0)
                                val raw=ByteArray(n*8); r.readFully(raw)
                                val v=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                                repeat(n*2) { b.putShort((v.getFloat().coerceIn(-1f,1f)*32767).toInt().toShort()) }
                                c.queueInputBuffer(i,0,n*4,pos*1000000/RATE,0); pos+=n
                            }
                            actividad=SystemClock.elapsedRealtime()
                        }
                    }
                    val i=c.dequeueOutputBuffer(info,10000)
                    if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        pista=mux.addTrack(c.outputFormat); mux.start(); iniciado=true
                    } else if(i>=0) {
                        try {
                            if(info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0) {
                                val b=c.getOutputBuffer(i)!!; b.position(info.offset); b.limit(info.offset+info.size)
                                mux.writeSampleData(pista,b,info)
                            }
                            fin=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0
                        } finally { c.releaseOutputBuffer(i,false) }
                        actividad=SystemClock.elapsedRealtime()
                    }
                    check(SystemClock.elapsedRealtime()-actividad<30000) { "El codificador AAC no responde" }
                }
            }
            mux.stop(); iniciado=false
        } finally {
            runCatching { c.stop() }; runCatching { c.release() }
            if(iniciado) runCatching { m?.stop() }
            runCatching { m?.release() }
        }
    }
    private fun unir(video: File,audio: File,salida: File,duracionUs: Long,cancelar: AtomicBoolean) {
        val v=MediaExtractor(); val a=MediaExtractor()
        var m: MediaMuxer?=null; var iniciado=false
        try {
            v.setDataSource(video.absolutePath); a.setDataSource(audio.absolutePath)
            val vp=pista(v,"video/"); val ap=pista(a,"audio/")
            v.selectTrack(vp); a.selectTrack(ap)
            val mux=MediaMuxer(salida.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); m=mux
            val vt=mux.addTrack(v.getTrackFormat(vp)); val at=mux.addTrack(a.getTrackFormat(ap))
            mux.start(); iniciado=true
            var b=ByteBuffer.allocate(256*1024)
            val info=MediaCodec.BufferInfo()
            while(v.sampleTime>=0 || (a.sampleTime>=0 && a.sampleTime<duracionUs)) {
                comprobar(cancelar)
                val audioValido=a.sampleTime>=0 && a.sampleTime<duracionUs
                val usarAudio=audioValido && (v.sampleTime<0 || a.sampleTime<=v.sampleTime)
                val e=if(usarAudio) a else v
                val size=e.sampleSize
                check(size in 0..Int.MAX_VALUE.toLong())
                if(size>b.capacity()) b=ByteBuffer.allocate(size.toInt())
                b.clear()
                val n=e.readSampleData(b,0); check(n>=0)
                info.set(0,n,e.sampleTime,if(e.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC!=0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                b.position(0); b.limit(n)
                mux.writeSampleData(if(usarAudio) at else vt,b,info); e.advance()
            }
            mux.stop(); iniciado=false
        } finally {
            if(iniciado) runCatching { m?.stop() }
            runCatching { m?.release() }; v.release(); a.release()
        }
    }
}



