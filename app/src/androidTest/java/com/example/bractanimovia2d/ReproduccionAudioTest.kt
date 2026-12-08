package com.example.bractanimovia2d

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioManager
import android.os.SystemClock
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class ReproduccionAudioTest {
    @Test
    fun reproduceFotogramasConAudioYDetieneAmbosEnLasDosRutas() {
        val contexto = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(contexto.filesDir, "bract_audio")
        check(dir.isDirectory || dir.mkdirs())
        val archivo = File(dir, "${UUID.randomUUID()}.audio")
        escribirTono(archivo)
        try {
            comprobarEscena(contexto, archivo.name, objetoEnCapaInferior = false)
            comprobarEscena(contexto, archivo.name, objetoEnCapaInferior = true)
        } finally {
            archivo.delete()
        }
    }

    private fun comprobarEscena(contexto: Context, archivo: String, objetoEnCapaInferior: Boolean) {
        val audio = contexto.getSystemService(AudioManager::class.java)
        val escena = proyecto(archivo, objetoEnCapaInferior)
        ActivityScenario.launch(MainActivity::class.java).use { actividad ->
            actividad.onActivity { app ->
                val contenedor = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL }
                val lienzo = Lienzo(app, 48, 48, Color.WHITE)
                contenedor.addView(lienzo, LinearLayout.LayoutParams(-1, 0, 1f))
                app.setContentView(contenedor)
                lienzo.cargar(escena)
            }
            assertTrue("Aparece el botón de reproducción", esperar(2_000) {
                buscar(actividad, "Reproducir o pausar") != null
            })
            val pruebas = if (objetoEnCapaInferior) 2 else 1
            repeat(pruebas) { intento ->
                val comienzo = SystemClock.elapsedRealtime()
                actividad.onActivity { app ->
                    requireNotNull(buscar(app.window.decorView, "Reproducir o pausar")).performClick()
                }
                var primerFotograma: Long? = null
                var fotogramaConAudio: Int? = null
                var anterior: Int? = null
                var consecutivos = 0
                assertTrue("Avanzan los fotogramas consecutivos y se oye el audio", esperar(8_000) {
                    var actual: Int? = null
                    actividad.onActivity { app ->
                        actual = fotograma(app.window.decorView)?.removePrefix("▶ ")?.substringBefore('/')?.toIntOrNull()
                    }
                    actual?.let { n ->
                        if (primerFotograma == null) primerFotograma = SystemClock.elapsedRealtime() - comienzo
                        if (n != anterior) {
                            consecutivos = if (anterior?.let { it % 8 + 1 } == n) consecutivos + 1 else 1
                            anterior = n
                        }
                        if (fotogramaConAudio == null && audio.isMusicActive) fotogramaConAudio = n
                    }
                    consecutivos >= 4 && fotogramaConAudio != null
                })
                assertTrue("El tono de 250 ms empieza en el fotograma 4, con margen para la salida de audio: $fotogramaConAudio",
                    fotogramaConAudio in 4..7)
                android.util.Log.i("PruebaBractPlay",
                    "capas=$objetoEnCapaInferior intento=${intento + 1} primeraVistaMs=$primerFotograma audioEn=$fotogramaConAudio")
                actividad.onActivity { app ->
                    requireNotNull(buscar(app.window.decorView, "Detener reproducción")).performClick()
                }
                assertTrue("Detener corta la animación y el audio", esperar(3_000) {
                    var reproduciendo = true
                    actividad.onActivity { reproduciendo = fotograma(it.window.decorView) != null }
                    !reproduciendo && !audio.isMusicActive
                })
            }
        }
    }

    private fun proyecto(archivo: String, conObjeto: Boolean): JSONArray {
        val fotogramas = JSONArray()
        repeat(8) { n ->
            fun capa(id: String, color: Int): JSONObject {
                val trazo = Trazo(color, 1f, 100, false, tipo = "rectangulo", relleno = true).apply {
                    agregar(8f, 8f)
                    agregar(35f, 35f)
                }
                return JSONObject().put("id", id).put("nombre", id).put("visible", true)
                    .put("bloqueada", false).put("opacidad", 100)
                    .put("trazos", JSONArray().put(trazo.serializar()))
            }
            val base = capa("fondo", Color.RED)
            val frente = capa("frente", if (n % 2 == 0) Color.BLUE else Color.GREEN)
            fotogramas.put(JSONArray().put(JSONObject().put("bract_capas", 1).put("activa", "fondo")
                .put("capas", JSONArray().put(base).put(frente))).toString())
        }
        val doc = JSONObject().put("bract_linea_tiempo", 1).put("fps", 12).put("fotogramas", fotogramas)
            .put("audio_v2", JSONArray().put(JSONObject().put("archivo", archivo).put("id", archivo)
                .put("nombre", "Tono de prueba").put("duracion", 1200).put("inicio", 250)))
        if (conObjeto) {
            val bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) }
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val objeto = TramoObjetoBract("prueba", "fondo", "Objeto de prueba", 0, 7, 10, 10,
                Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP), bitmap)
            objeto.claves[7] = PoseClaveBract(x = 10f)
            doc.put("tramos_objeto_v1", JSONArray().put(objeto.json()))
            bitmap.recycle()
        }
        return JSONArray().put(doc)
    }

    private fun escribirTono(archivo: File) {
        val muestras = 9_600
        val bytes = ByteBuffer.allocate(44 + muestras * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + muestras * 2).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(muestras * 2)
        repeat(muestras) { i -> bytes.putShort((1500 * sin(i * 2 * Math.PI * 440 / 8000)).toInt().toShort()) }
        archivo.writeBytes(bytes.array())
    }

    private fun esperar(ms: Long, condicion: () -> Boolean): Boolean {
        val limite = SystemClock.elapsedRealtime() + ms
        do {
            if (condicion()) return true
            SystemClock.sleep(25)
        } while (SystemClock.elapsedRealtime() < limite)
        return false
    }

    private fun buscar(actividad: ActivityScenario<MainActivity>, descripcion: String): View? {
        var vista: View? = null
        actividad.onActivity { vista = buscar(it.window.decorView, descripcion) }
        return vista
    }

    private fun buscar(vista: View, descripcion: String): View? {
        if (vista.contentDescription == descripcion) return vista
        if (vista is ViewGroup) for (i in 0 until vista.childCount) {
            buscar(vista.getChildAt(i), descripcion)?.let { return it }
        }
        return null
    }

    private fun fotograma(vista: View): String? {
        if (vista is TextView && vista.text.startsWith("▶ ") && '/' in vista.text) return vista.text.toString()
        if (vista is ViewGroup) for (i in 0 until vista.childCount) {
            fotograma(vista.getChildAt(i))?.let { return it }
        }
        return null
    }
}
