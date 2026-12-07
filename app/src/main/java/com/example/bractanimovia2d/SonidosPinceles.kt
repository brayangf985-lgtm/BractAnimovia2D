package com.example.bractanimovia2d

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import java.io.File
import java.io.DataOutputStream
import java.util.Random
import kotlin.math.*

internal class SonidosPinceles(contexto: Context) {
    private val contexto = contexto.applicationContext
    private val prefs = contexto.getSharedPreferences("bract_sonidos_pincel", Context.MODE_PRIVATE)
    private val ui = Handler(Looper.getMainLooper())
    private val pool = SoundPool.Builder().setMaxStreams(1)
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val muestras = HashMap<Int, Int>()
    private val listos = HashSet<Int>()
    private val archivos = HashMap<Int, File>()
    private var cerrado = false
    private var activo = false
    private var grupo = 0
    private var stream = 0
    private var streamRelleno = 0
    private val finRelleno = Runnable { streamRelleno = 0 }
    private var x = 0f
    private var y = 0f
    private var tiempo = 0L
    private var volumen = 0f
    private var objetivo = 0f
    private var ganancia = 0f
    private var velocidadSuave = 0f
    private val silencio = Runnable { objetivo = 0f }
    private val pulso = object : Runnable {
        override fun run() {
            if (cerrado || !activo) return
            ganancia += (objetivo - ganancia) * 0.28f
            if (objetivo == 0f && ganancia < 0.008f) {
                ganancia = 0f
                pararStream()
                return
            }
            if (stream != 0) pool.setVolume(stream, ganancia, ganancia)
            ui.postDelayed(this, 20L)
        }
    }

    init {
        pool.setOnLoadCompleteListener { _, id, estado ->
            archivos.remove(id)?.delete()
            if (!cerrado && estado == 0) {
                listos.add(id)
            } else if (estado != 0) {
                Log.w("BractSonidos", "No se pudo cargar muestra: $estado")
            }
        }
        Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            for (i in listOf(21, 22, 23) + (0..20)) {
                val archivo = runCatching { if (i >= 21) generarRelleno(i) else generar(i) }.getOrNull() ?: continue
                ui.post {
                    if (cerrado) {
                        archivo.delete()
                    } else {
                        val id = runCatching {
                            pool.load(archivo.absolutePath, 1)
                        }.getOrDefault(0)
                        if (id > 0) {
                            muestras[i] = id
                            archivos[id] = archivo
                        } else {
                            archivo.delete()
                            Log.w("BractSonidos", "SoundPool rechazó la muestra $i")
                        }
                    }
                }
            }
        }.apply { name = "Bract-Sonidos"; isDaemon = true; start() }
    }

    fun iniciar(pincel: String, borrar: Boolean, px: Float, py: Float, t: Long) {
        detener()
        if (cerrado || !prefs.getBoolean("activo", true)) return
        grupo = if (borrar) 20 else tipos.indexOf(pincel.substringBefore("|")).let {
            if (it < 0) 0 else it
        }
        velocidadSuave = 0f
        activo = true
        volumen = prefs.getInt("volumen", 35).coerceIn(0, 100) / 100f
        x = px; y = py; tiempo = t
    }

    fun mover(px: Float, py: Float, t: Long) {
        if (!activo || cerrado || volumen <= 0f) return
        val dt = (t - tiempo).coerceAtLeast(1L)
        if (dt < 16L) return
        val distancia = hypot(px - x, py - y)
        x = px; y = py; tiempo = t
        if (distancia < 0.25f) return
        val velocidad = (distancia / dt).coerceIn(0f, 4f)
        velocidadSuave += (velocidad - velocidadSuave) * 0.2f
        objetivo = (volumen * (0.35f + 0.65f * sqrt(velocidadSuave / 4f))).coerceIn(0f, 1f)
        val id = muestras[grupo] ?: return
        if (id !in listos) return
        if (stream == 0) {
            ganancia = 0f
            stream = pool.play(id, 0f, 0f, 1, -1, 1f)
            if (stream == 0) return
            ui.removeCallbacks(pulso)
            ui.post(pulso)
        }
        ui.removeCallbacks(silencio)
        ui.postDelayed(silencio, 240L)
    }

    fun reproducirRelleno(pixeles: Int, total: Long) {
        if (pixeles <= 0 || total <= 0L) return
        detener()
        if (cerrado || !prefs.getBoolean("activo", true)) return
        val proporcion = pixeles.toDouble() / total
        val tipo = when {
            proporcion < 0.02 -> 21
            proporcion < 0.20 -> 22
            else -> 23
        }
        val id = muestras[tipo] ?: return
        if (id !in listos) return
        val nivel = prefs.getInt("volumen", 35).coerceIn(0, 100) / 100f
        if (nivel > 0f) {
            streamRelleno = pool.play(id, nivel, nivel, 1, 0, 1f)
            if (streamRelleno != 0) {
                ui.postDelayed(finRelleno, when (tipo) { 21 -> 300L; 22 -> 500L; else -> 950L })
            }
        }
    }

    private fun pararStream() {
        if (stream != 0 && !cerrado) pool.stop(stream)
        stream = 0
    }

    fun detener() {
        activo = false
        ui.removeCallbacks(silencio)
        ui.removeCallbacks(pulso)
        objetivo = 0f
        ganancia = 0f
        pararStream()
        ui.removeCallbacks(finRelleno)
        if (streamRelleno != 0 && !cerrado) pool.stop(streamRelleno)
        streamRelleno = 0
    }

    fun cerrar() {
        if (cerrado) return
        detener()
        cerrado = true
        pool.release()
        archivos.values.forEach { it.delete() }
        archivos.clear()
    }

    // Sonidos procedurales originales de los pinceles.
    private fun generar(tipo: Int): File {
        val frecuencia = 22050
        val n = frecuencia * 2
        val cruce = 512
        val random = Random(713L + tipo)
        // Cada perfil tiene su propia mezcla de fricción, graves y grano.
        val perfil = perfiles[tipo]
        val bruto = FloatArray(n + cruce)
        val datos = ShortArray(n)
        var lento = 0f
        var medio = 0f
        var anterior = 0f
        var grano = 0f
        for (i in bruto.indices) {
            val ruido = random.nextFloat() * 2f - 1f
            lento += (ruido - lento) * perfil[3]
            medio += (ruido - medio) * 0.35f
            val agudo = (ruido - anterior) * 0.5f
            anterior = ruido
            grano += (random.nextFloat() - grano) * perfil[4]
            bruto[i] = (perfil[0] * agudo + perfil[1] * (medio - lento) +
                    perfil[2] * lento) * (0.65f + 0.7f * grano)
        }
        // Fundido circular: sin silencio periódico ni golpe al repetir.
        for (i in 0 until n) {
            val v = if (i < cruce) {
                val f = i.toFloat() / (cruce - 1)
                bruto[n + i] * (1f - f) + bruto[i] * f
            } else bruto[i]
            datos[i] = (v * 20000f).coerceIn(-30000f, 30000f).toInt().toShort()
        }
        // Suavizar únicamente las frecuencias más altas del ruido de fricción.
        // Filtro circular: conserva el carácter de cada perfil y el bucle continuo.
        val mezcla = (0.06 + 0.14 * perfil[0]).coerceIn(0.06, 0.20)
        val filtrados = DoubleArray(n)
        for (i in 0 until n) {
            val previo = datos[if (i == 0) n - 1 else i - 1].toDouble()
            val siguiente = datos[if (i == n - 1) 0 else i + 1].toDouble()
            filtrados[i] = datos[i] * (1.0 - mezcla) + (previo + siguiente) * mezcla * 0.5
        }
        val rms = sqrt(filtrados.sumOf { it * it } / n)
        // Mantener un nivel cercano al original, con margen para el grabador.
        val amplificar = (7800.0 / rms.coerceAtLeast(1.0)).coerceIn(0.0, 8.0)
        val umbral = 14000.0
        val margen = 10000.0
        for (i in datos.indices) {
            val v = filtrados[i] * amplificar
            val magnitud = abs(v)
            // Limitación suave: evita el recorte duro de la versión anterior.
            val limitada = if (magnitud <= umbral) magnitud
            else umbral + margen * tanh((magnitud - umbral) / margen)
            datos[i] = (if (v < 0.0) -limitada else limitada).roundToInt().toShort()
        }
        return guardarWav(datos, frecuencia)
    }

    // Audio original extraído de los tres vídeos proporcionados.
    private fun generarRelleno(tipo: Int): File {
        val datos = android.util.Base64.decode(audiosRelleno[tipo - 21], android.util.Base64.DEFAULT)
        val archivo = File.createTempFile("bract_relleno_", ".ogg", contexto.cacheDir)
        archivo.writeBytes(datos)
        return archivo
    }

    private fun guardarWav(datos: ShortArray, frecuencia: Int): File {
        val n = datos.size
        val archivo = File.createTempFile("bract_sonido_", ".wav", contexto.cacheDir)
        DataOutputStream(archivo.outputStream().buffered()).use { out ->
            fun entero(v: Int) = out.writeInt(Integer.reverseBytes(v))
            fun corto(v: Int) = out.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt())
            out.writeBytes("RIFF"); entero(36+n*2); out.writeBytes("WAVE")
            out.writeBytes("fmt "); entero(16); corto(1); corto(1)
            entero(frecuencia); entero(frecuencia*2); corto(2); corto(16)
            out.writeBytes("data"); entero(n*2)
            for (v in datos) corto(v.toInt())
        }
        return archivo
    }

    companion object {
        private val audiosRelleno = arrayOf(
            """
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
QQghhBBCCCGEjDHnoIMQQgillFJKKRljzkEIIYQQSiilhBI656CDEEIJpZRSSimldM45CCGEEEoppZRSSukghBBCCKWUUkoppZTS
QQghhFBKKaWUUkopJYQQQgillFJKKaWUUkoIIYQQSimllFJKKaWUEEIIpZRSSimllFJKKSGEEEoppZRSSimllFJCCKWUUkoppZRS
SimlhBBKKaWUUkoppZRSSgmhlFJKKaWUUkoppZQSSimllFJKKaWUUkopJZRSSimllFJKKaWUUkoopZRSSimllFJKKaWUUEoppZRS
SimllFJKKaGUUkoppZRSSimllFIKAAA6cAAACDCi0kLsNOPKI3BEIcMEVGjISgAgHAAAQAQ6CCGEEEIIEXMQQgghhBBCiJiDEEII
IYQQQgghhBBCCKWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkop
pZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaUUAHWZ4QAYPWHjDCtJZ4WjwYWGrAQA0gIAAGMYY4wpyKSz
FmOtDWMQQgedhBRqqCWmhjEIIXRQSkottlhzBqGkUkpJLcZYg809g1BKKaWkFmOtORfjQUglpdRiq7XnHIzuIJSSUkox1ppz7r1o
0ElJqbVac+49B188CKWk1lqMPQcfjDCilJZirLHWHHwRRhhRSkstxpp7zb0YY4RKKcZae86551yMET6lFmOuufcefC7C+OJizDn3
4oMPPghhjJAx5thz8L0XY4wPwshccy7CGOOLMML4IGytuQdfjBFGGGN87zX4oHsxwggjjDHCCN1z0UX4YowxRhhfhAEAuREOAIgL
RhJSZxlWGnHjCRgikEJDVgEAMQAABDHGIKSQUkopxRhjjDHGGGOMMcYYY4wxxpxjzjnnnAAAwAQHAIAAK9iVWVq1UdzUSV70QeAT
OmIzMuRSKmZyIuiRGmqxEuzQCm7wArDQkJUAABkAAOSklJRaLRpCykFpNYjIIOUkxSQiY5CC0oKnkDGIScodYwohBal20DGFFKMa
UgqZUgpqqjmGjjGoMSfhUgmlBgAAQBAAICAkAMAAQcEMADA4QBg5EOgIIHBoAwAMRMhMYFAIDQ4yAeABIkIqAEhMUJQudEEIEaSL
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
            """,
            """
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
QQghhBBCCCGEjDHnoIMQQgillFJKKRljzkEIIYQQSiilhBI656CDEEIJpZRSSimldM45CCGEEEoppZRSSukghBBCCKWUUkoppZTS
QQghhFBKKaWUUkopJYQQQgillFJKKaWUUkoIIYQQSimllFJKKaWUEEIIpZRSSimllFJKKSGEEEoppZRSSimllFJCCKWUUkoppZRS
SimlhBBKKaWUUkoppZRSSgmhlFJKKaWUUkoppZQSSimllFJKKaWUUkopJZRSSimllFJKKaWUUkoopZRSSimllFJKKaWUUEoppZRS
SimllFJKKaGUUkoppZRSSimllFIKAAA6cAAACDCi0kLsNOPKI3BEIcMEVGjISgAgHAAAQAQ6CCGEEEIIEXMQQgghhBBCiJiDEEII
IYQQQgghhBBCCKWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkop
pZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaUUAHWZ4QAYPWHjDCtJZ4WjwYWGrAQA0gIAAGMYY4wpyKSz
FmOtDWMQQgedhBRqqCWmhjEIIXRQSkottlhzBqGkUkpJLcZYg809g1BKKaWkFmOtORfjQUglpdRiq7XnHIzuIJSSUkox1ppz7r1o
0ElJqbVac+49B188CKWk1lqMPQcfjDCilJZirLHWHHwRRhhRSkstxpp7zb0YY4RKKcZae86551yMET6lFmOuufcefC7C+OJizDn3
4oMPPghhjJAx5thz8L0XY4wPwshccy7CGOOLMML4IGytuQdfjBFGGGN87zX4oHsxwggjjDHCCN1z0UX4YowxRhhfhAEAuREOAIgL
RhJSZxlWGnHjCRgikEJDVgEAMQAABDHGIKSQUkopxRhjjDHGGGOMMcYYY4wxxpxjzjnnnAAAwAQHAIAAK9iVWVq1UdzUSV70QeAT
OmIzMuRSKmZyIuiRGmqxEuzQCm7wArDQkJUAABkAAOSklJRaLRpCykFpNYjIIOUkxSQiY5CC0oKnkDGIScodYwohBal20DGFFKMa
UgqZUgpqqjmGjjGoMSfhUgmlBgAAQBAAICAkAMAAQcEMADA4QBg5EOgIIHBoAwAMRMhMYFAIDQ4yAeABIkIqAEhMUJQudEEIEaSL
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
            """,
            """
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
QQghhBBCCCGEjDHnoIMQQgillFJKKRljzkEIIYQQSiilhBI656CDEEIJpZRSSimldM45CCGEEEoppZRSSukghBBCCKWUUkoppZTS
QQghhFBKKaWUUkopJYQQQgillFJKKaWUUkoIIYQQSimllFJKKaWUEEIIpZRSSimllFJKKSGEEEoppZRSSimllFJCCKWUUkoppZRS
SimlhBBKKaWUUkoppZRSSgmhlFJKKaWUUkoppZQSSimllFJKKaWUUkopJZRSSimllFJKKaWUUkoopZRSSimllFJKKaWUUEoppZRS
SimllFJKKaGUUkoppZRSSimllFIKAAA6cAAACDCi0kLsNOPKI3BEIcMEVGjISgAgHAAAQAQ6CCGEEEIIEXMQQgghhBBCiJiDEEII
IYQQQgghhBBCCKWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkop
pZRSSimllFJKKaWUUkoppZRSSimllFJKKaWUUkoppZRSSimllFJKKaUUAHWZ4QAYPWHjDCtJZ4WjwYWGrAQA0gIAAGMYY4wpyKSz
FmOtDWMQQgedhBRqqCWmhjEIIXRQSkottlhzBqGkUkpJLcZYg809g1BKKaWkFmOtORfjQUglpdRiq7XnHIzuIJSSUkox1ppz7r1o
0ElJqbVac+49B188CKWk1lqMPQcfjDCilJZirLHWHHwRRhhRSkstxpp7zb0YY4RKKcZae86551yMET6lFmOuufcefC7C+OJizDn3
4oMPPghhjJAx5thz8L0XY4wPwshccy7CGOOLMML4IGytuQdfjBFGGGN87zX4oHsxwggjjDHCCN1z0UX4YowxRhhfhAEAuREOAIgL
RhJSZxlWGnHjCRgikEJDVgEAMQAABDHGIKSQUkopxRhjjDHGGGOMMcYYY4wxxpxjzjnnnAAAwAQHAIAAK9iVWVq1UdzUSV70QeAT
OmIzMuRSKmZyIuiRGmqxEuzQCm7wArDQkJUAABkAAOSklJRaLRpCykFpNYjIIOUkxSQiY5CC0oKnkDGIScodYwohBal20DGFFKMa
UgqZUgpqqjmGjjGoMSfhUgmlBgAAQBAAICAkAMAAQcEMADA4QBg5EOgIIHBoAwAMRMhMYFAIDQ4yAeABIkIqAEhMUJQudEEIEaSL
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
/48lx94fPdwXQzj38uYezVPzjlC5GdLf4jHKaSHb/LtNMVs8zulTI2Nb9nxFXX9pb9GcCtc5RffPD2Om9PTkn+RxoyIUPzNUo29Q
G8BEFBddI+3CeWY8iMlG5shdtqHtHhmGCjuMTqm9IdiK5/qKnLRhIORVxZLT6zXO9rKjU7T9ydnZk1W1QiMP1V/meCDXDIsqjyYq
iizHYolu86bFqYwNW322eNrX0/j4iJPGTk7qqPT17HWi0RQcPRgO1ZhjALw7FYi2aTvA0u7vj6217daRVb5VmG2/0dA0hZTWjrOJ
7SNLp78YpELiqWilPJbb7v3i//+i33q1PFl/eqOfbZoLl3sfZfbQVIVDKp2JNW23dT219eRjvaufr8cY2/RCcwVX17NG34kpGklb
SI+vGAEMOS3iRrsDLhXYmCLVHy51Wu1EIycNP1r5uxTNfrbUjbrSkbW3O2+4Zob3RQLBTA5LMr/raxvR2zWvo/VXgrsI86ro99XN
6UVtSaGC8DZtejwhvWozJ8lgTQ+iUjuH76v9V9nVHkbo98fsOqVxVukTDD2N8WS5JLCe42ovN4LJEEAx9dWlvYuRneZ6o28IYkmZ
4Otq1bZXqxjWr2eMjvA0SzN8LzhK9jJWr/339FP+7XlfxzsHh7zn4+N9wRyOXKMpqXQdgFkW23u/vWqigf6VqqFihHxmMK+b369U
SuMejTQCBD3F+/CL7uidEYAR0mjvmvltuvrGru1b1/5cvX9w4Fa8vK3OuazsDgJ5OXVFe/P1U/eHBybsZlrv6sv1Xr/cZP9SH7Y0
8zi/SLMZvdJ5c3+O+0GPuTn6PP3JmOHzdk81s81+faUNK3Q/ZGbKPLmxWy0teley/UafmE0BHDtJWeHj9znAWI1IZno7LKuk7ggl
CvXCidFrmq3nnctez9N64qd57uqPHs302qqzN1uY02fPF6I/O1t2cnZdIs/r6+JT0qkYNBitdPnk3Vuqli5T5OB6oGL2tCMDpumx
yi3d59btjYsXcpwMUyH8JAA0tT0VKzgoVNkBexHGoqlZ+tPVNYj8xaC1mvg57qiXO6MIy4zq7mc8Oe93KcJPD3enVCTszwym/lDX
eY+cqtxt3r+4NP2SVjabM/coGP/8WHuu3VU2vm66Cvn63naXRa3EUmpo4vIMOvWGZWH7SI8vmlGo0UuQSDS3ezSZOUvIqmwBLL/+
PhFV1QPZA0aiBVPe56tTOFpcMUhCN6bcee4TLsTcTGPoPf7n2nzh3Y0J719U+bDTL4VJ0A1ZpsysNJClXyW2JdiXrSfNzJZV1Y5w
0VSduiv+Utm7cqhnKt8sG1EoLupgEOywcZSN8gf317h3AShMV8mKtw8Jv2g7Yztyy8PC67tRs7TdUnXuWopBunhkTkPNBNphMgxi
bF1xb5tK/uQc8mmtaSuNWZuW9EPT13x/daZen5fVRb8xnFxpBK0ezhUPa93arpWMRr1MbHyfh5YKhirsrhGVYBN4a9a/LqHXMMIs
ITGmu7598SdZciagMV8+eG5Z9abzlIZ125/+quk8ZA7T0LaTdMW0PrHUmfnp6DUz6Vf6wbzO89lGS8NhFpjavph5cVVjZpdY8tav
y8a64TGepYmrX8ap0ZQwe+1bz6w1uy9x6fSwQbKyzXDyxqYUr9at6PFMfqCis/Qhf963v208aX7bz6l5Wud7k0areeOQjQEXVvAq
1i/p+f80tu3jol/oJk0sStwrq2DbLGK4d1ro6xmPJyeM52m+CZa5/IiLZA62YR+xXr6s9X1ijCl77VAlf8kTISUcNxayGSr4n+Qd
BkD67UibD11Nq9lXetZ1fzJf3f20Dt4ziw7pq7mO1ppMr//u91cPF4p263eGpcHd4Z/Wp7jQzfmdHfu1yCbK7IPE9pmWCoevWhzd
LwfTsB2ZBONFsre0emVsdXb25n+ZA6yNNKyiqPGdMk9JawYfDDcNiUfSUQohMROCoYvlu5iYSKaPQ4BoOKzUek8tsS5u4jNKk+0i
PHG3zL98VWso5BWHFYv9uh311VESlj9Z23XoxsVfaOtcLDdkniWqUrRmeNm3fW51qDhb5tp7vYgyXu2v6Y4Z8Obvj8mo1b9Rz+ZO
dspc3nbSKCwYpf5g0THvAMsSKbQrVDneooVCABAxRkKhmVOKRr+anF1jlpZ3qiuIaHZy147VoTLhJ0EYyiRdWjxm7CBnWeWfnOPs
QI2xTeasmpnr7TZ3+qREiUmZjh7z2phlPZ1WlTMOPIp7Yr3vaISpXdu2oUeJ99y1BQ8t2PdkbQ/paRoupn5atLl5UB2lSZJC51ge
o/N07DxsAfS20DSvD/DPTx6WyPMzQSpYdeEIGEUTzbKmanXldDL+li30Q8HUS2X//7173kZIj4ks52SsMsjq9ymfM9Yw67xiZZ0N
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
            """
        )

        private val tipos = listOf(
            "tinta", "tecnica", "estilografica", "caligrafia",
            "lapiz", "lapiz2b", "lapiz6b", "portaminas",
            "marcador", "marcador_plano", "resaltador", "acuarela",
            "acuarela_plana", "gouache", "acrilico", "carboncillo",
            "tiza", "pastel", "seco", "aerografo"
        )
        private val perfiles = arrayOf(
            floatArrayOf(0.12f,0.65f,0.30f,0.09f,0.05f),
            floatArrayOf(0.65f,0.20f,0.08f,0.18f,0.09f),
            floatArrayOf(0.32f,0.74f,0.15f,0.06f,0.12f),
            floatArrayOf(0.08f,0.32f,0.80f,0.04f,0.03f),
            floatArrayOf(0.70f,0.60f,0.18f,0.12f,0.16f),
            floatArrayOf(0.47f,0.76f,0.35f,0.09f,0.20f),
            floatArrayOf(0.24f,0.65f,0.65f,0.06f,0.24f),
            floatArrayOf(0.94f,0.22f,0.04f,0.25f,0.10f),
            floatArrayOf(0.07f,0.60f,0.83f,0.15f,0.02f),
            floatArrayOf(0.16f,0.30f,0.92f,0.08f,0.04f),
            floatArrayOf(0.05f,0.24f,0.85f,0.04f,0.03f),
            floatArrayOf(0.02f,0.15f,0.95f,0.025f,0.02f),
            floatArrayOf(0.04f,0.28f,0.92f,0.035f,0.03f),
            floatArrayOf(0.10f,0.56f,0.75f,0.06f,0.10f),
            floatArrayOf(0.20f,0.72f,0.56f,0.08f,0.15f),
            floatArrayOf(0.81f,0.90f,0.45f,0.10f,0.45f),
            floatArrayOf(0.95f,0.42f,0.23f,0.17f,0.55f),
            floatArrayOf(0.38f,0.88f,0.65f,0.07f,0.35f),
            floatArrayOf(0.86f,0.73f,0.20f,0.12f,0.65f),
            floatArrayOf(0.45f,0.92f,0.08f,0.20f,0.01f),
            floatArrayOf(0.06f,0.26f,0.95f,0.075f,0.14f)
        )

        fun agregarControles(contexto: Context, destino: LinearLayout) {
            val prefs = contexto.getSharedPreferences("bract_sonidos_pincel", Context.MODE_PRIVATE)
            val blanco = android.graphics.Color.parseColor("#E8EAED")
            val etiqueta = TextView(contexto).apply {
                setTextColor(blanco)
                text = "Volumen del sonido: ${prefs.getInt("volumen", 35)}%"
            }
            val barra = SeekBar(contexto).apply {
                max = 100
                progress = prefs.getInt("volumen", 35)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, valor: Int, usuario: Boolean) {
                        etiqueta.text = "Volumen del sonido: $valor%"
                        if (usuario) prefs.edit().putInt("volumen", valor).apply()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            }
            destino.addView(Switch(contexto).apply {
                text = "Sonido al dibujar"
                setTextColor(blanco)
                isChecked = prefs.getBoolean("activo", true)
                setOnCheckedChangeListener { _, valor -> prefs.edit().putBoolean("activo", valor).apply() }
            })
            destino.addView(etiqueta)
            destino.addView(barra)
        }
    }
}



