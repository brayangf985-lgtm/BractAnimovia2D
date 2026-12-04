







package com.example.bractanimovia2d

import android.graphics.Bitmap

/** MP4 H.264 sin dependencias externas. Un bitmap reutilizado y búferes YUV por filas. */
internal object CodificadorVideoBract {
    private fun comprobar(c: java.util.concurrent.atomic.AtomicBoolean) {
        if(c.get()) throw java.util.concurrent.CancellationException()
    }
    // BT.709, rango limitado. Promediar crominancia en bloques 2x2 (YUV420).
    private class Conversor(val w: Int,val h: Int) {
        private val a=IntArray(w); private val b=IntArray(w)
        private val y0=ByteArray(w); private val y1=ByteArray(w)
        private val u=ByteArray(w/2); private val v=ByteArray(w/2)
        private fun y(c: Int): Byte = (16+((47*((c shr 16) and 255)+157*((c shr 8) and 255)+16*(c and 255)+128) shr 8)).coerceIn(16,235).toByte()
        private fun fila(p: android.media.Image.Plane, n: Int, datos: ByteArray) {
            val buf=p.buffer
            val base=n*p.rowStride
            if(p.pixelStride==1) { buf.position(base); buf.put(datos) }
            else for(i in datos.indices) buf.put(base+i*p.pixelStride,datos[i])
        }
        fun llenar(bmp: Bitmap, imagen: android.media.Image, cancelar: java.util.concurrent.atomic.AtomicBoolean) {
            val p=imagen.planes
            check(p.size==3 && imagen.cropRect.left==0 && imagen.cropRect.top==0) { "Formato YUV del dispositivo no compatible" }
            for(j in 0 until h step 2) {
                if(j%32==0) comprobar(cancelar)
                bmp.getPixels(a,0,w,0,j,w,1); bmp.getPixels(b,0,w,0,j+1,w,1)
                for(i in 0 until w step 2) {
                    val c0=a[i]; val c1=a[i+1]; val c2=b[i]; val c3=b[i+1]
                    y0[i]=y(c0); y0[i+1]=y(c1); y1[i]=y(c2); y1[i+1]=y(c3)
                    val r=(((c0 shr 16) and 255)+((c1 shr 16) and 255)+((c2 shr 16) and 255)+((c3 shr 16) and 255)+2)/4
                    val g=(((c0 shr 8) and 255)+((c1 shr 8) and 255)+((c2 shr 8) and 255)+((c3 shr 8) and 255)+2)/4
                    val z=((c0 and 255)+(c1 and 255)+(c2 and 255)+(c3 and 255)+2)/4
                    u[i/2]=(128+((-26*r-87*g+112*z+128) shr 8)).coerceIn(16,240).toByte()
                    v[i/2]=(128+((112*r-102*g-10*z+128) shr 8)).coerceIn(16,240).toByte()
                }
                fila(p[0],j,y0); fila(p[0],j+1,y1); fila(p[1],j/2,u); fila(p[2],j/2,v)
            }
        }
    }
    @androidx.annotation.RequiresApi(29)
    fun exportar(contexto: android.content.Context,nombre: String,w: Int,h: Int,fps: Int,total: Int,
                 cancelar: java.util.concurrent.atomic.AtomicBoolean,pintar: (Int,Bitmap)->Unit,avance: (Int)->Unit): android.net.Uri {
        val tipo="video/avc"
        val formato=android.media.MediaFormat.createVideoFormat(tipo,w,h).apply {
            setInteger(android.media.MediaFormat.KEY_COLOR_FORMAT,android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(android.media.MediaFormat.KEY_BIT_RATE,(w.toLong()*h*fps/5).coerceIn(2_000_000L,24_000_000L).toInt())
            setInteger(android.media.MediaFormat.KEY_FRAME_RATE,fps)
            setInteger(android.media.MediaFormat.KEY_I_FRAME_INTERVAL,2)
            setInteger(android.media.MediaFormat.KEY_COLOR_STANDARD,android.media.MediaFormat.COLOR_STANDARD_BT709)
            setInteger(android.media.MediaFormat.KEY_COLOR_RANGE,android.media.MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(android.media.MediaFormat.KEY_COLOR_TRANSFER,android.media.MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        val nombreCodec=android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).findEncoderForFormat(formato)
            ?: error("Resolución o FPS no compatibles; prueba 720p o menos FPS")
        val temp=java.io.File.createTempFile("bract_video_",".mp4",contexto.cacheDir)
        var uri: android.net.Uri?=null
        try {
            val codec=android.media.MediaCodec.createByCodecName(nombreCodec)
            var mux: android.media.MediaMuxer?=null
            var iniciado=false; var muxIniciado=false
            var bitmap: Bitmap?=null
            try {
                val m=android.media.MediaMuxer(temp.absolutePath,android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); mux=m
                codec.configure(formato,null,null,android.media.MediaCodec.CONFIGURE_FLAG_ENCODE); codec.start(); iniciado=true
                val b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888); bitmap=b
                val conversor=Conversor(w,h)
                val info=android.media.MediaCodec.BufferInfo()
                var pista=-1; var entrada=0; var eosEntrada=false; var eosSalida=false
                var muestras=0; var actividad=android.os.SystemClock.elapsedRealtime()
                while(!eosSalida) {
                    comprobar(cancelar)
                    if(!eosEntrada) {
                        val idx=codec.dequeueInputBuffer(10_000L)
                        if(idx>=0) {
                            if(entrada<total) {
                                pintar(entrada,b)
                                val imagen=codec.getInputImage(idx) ?: error("El codificador no admite entrada YUV flexible")
                                conversor.llenar(b,imagen,cancelar)
                                // El codec conserva la propiedad de la imagen hasta queueInputBuffer.
                                codec.queueInputBuffer(idx,0,w*h*3/2,entrada*1_000_000L/fps,0)
                                entrada++; avance(entrada)
                            } else {
                                codec.queueInputBuffer(idx,0,0,total*1_000_000L/fps,android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); eosEntrada=true
                            }
                            actividad=android.os.SystemClock.elapsedRealtime()
                        }
                    }
                    // Drenar después de cada entrada: evita llenar las colas del codec.
                    val idx=codec.dequeueOutputBuffer(info,10_000L)
                    when {
                        idx==android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { check(!muxIniciado); pista=m.addTrack(codec.outputFormat); m.start(); muxIniciado=true; actividad=android.os.SystemClock.elapsedRealtime() }
                        idx>=0 -> {
                            try {
                                val buffer=codec.getOutputBuffer(idx) ?: error("Salida de video no disponible")
                                if(info.size>0 && info.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0) {
                                    check(muxIniciado); buffer.position(info.offset); buffer.limit(info.offset+info.size); m.writeSampleData(pista,buffer,info); muestras++
                                }
                                eosSalida=info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM !=0
                            } finally { codec.releaseOutputBuffer(idx,false) }
                            actividad=android.os.SystemClock.elapsedRealtime()
                        }
                    }
                    check(android.os.SystemClock.elapsedRealtime()-actividad<30_000L) { "El codificador dejó de responder" }
                }
                check(muxIniciado && muestras==total) { "El codificador no generó todos los fotogramas" }
                m.stop(); muxIniciado=false
            } finally {
                bitmap?.recycle()
                if(iniciado) runCatching { codec.stop() }
                runCatching { codec.release() }
                if(muxIniciado) runCatching { mux?.stop() }
                runCatching { mux?.release() }
            }
            comprobar(cancelar)
            val resolver=contexto.contentResolver
            val valores=android.content.ContentValues().apply {
                put(android.provider.MediaStore.Video.Media.DISPLAY_NAME,"$nombre.mp4")
                put(android.provider.MediaStore.Video.Media.MIME_TYPE,"video/mp4")
                put(android.provider.MediaStore.Video.Media.RELATIVE_PATH,"Movies/BractAnimovia2D")
                put(android.provider.MediaStore.Video.Media.IS_PENDING,1)
            }
            val destino=resolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,valores) ?: error("No se pudo crear el archivo en la galería")
            uri=destino
            requireNotNull(resolver.openOutputStream(destino,"w")).use { salida -> temp.inputStream().use { entrada ->
                val buffer=ByteArray(256*1024)
                while(true) { comprobar(cancelar); val n=entrada.read(buffer); if(n<0) break; salida.write(buffer,0,n) }
            } }
            comprobar(cancelar)
            check(resolver.update(destino,android.content.ContentValues().apply { put(android.provider.MediaStore.Video.Media.IS_PENDING,0) },null,null)>0) { "No se pudo publicar el video" }
            uri=null // El video publicado se conserva.
            return destino
        } finally {
            uri?.let { runCatching { contexto.contentResolver.delete(it,null,null) } }
            temp.delete()
        }
    }
}




