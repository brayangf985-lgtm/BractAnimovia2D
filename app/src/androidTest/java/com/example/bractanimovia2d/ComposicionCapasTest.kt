package com.example.bractanimovia2d

import android.graphics.Bitmap
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComposicionCapasTest {
    @Test
    fun lienzoExportadorYAperturaRespetanElOrdenDeLasMismasCapas() {
        val prueba = InstrumentationRegistry.getInstrumentation()
        val estadoNuevo = EstadoOrdenCapas(listOf("azul", "rojo"), "rojo")
        val modelo = CapasDibujo(48, 48, Color.WHITE).apply { cargar(documentoOriginal()) }
        val rojo = modelo.capas.first()
        val raster = rojo.bitmap
        assertTrue(modelo.aplicarOrden(estadoNuevo))
        assertSame(rojo, modelo.capas.last())
        assertSame(raster, modelo.activa.bitmap)
        assertTrue(modelo.capas.first().bloqueada)
        assertEquals(100, modelo.activa.opacidad)
        val metadatos = modelo.serializar().getJSONObject(0).getJSONArray("capas")
        modelo.seleccionar(modelo.capas.first())
        assertTrue(modelo.nueva())
        assertSame(modelo.activa, modelo.capas[1])
        assertSame(rojo, modelo.capas.last())
        rojo.reciclarRasterPrivado()

        lateinit var lienzo: Lienzo
        prueba.runOnMainSync {
            lienzo = Lienzo(prueba.targetContext, 48, 48, Color.WHITE)
            lienzo.cargarFotograma(documentoOriginal())
            assertEquals(Color.BLUE, pixelEnLienzo(lienzo))
            assertTrue(lienzo.aplicarOrdenCapas(estadoNuevo))
            assertEquals(Color.RED, pixelEnLienzo(lienzo))

            val guardado = JSONArray().put(JSONObject()
                .put("bract_linea_tiempo", 1)
                .put("fotogramas", JSONArray().put(documentoOriginal().toString()))
                .put("capas_animacion", metadatos)
                .put("capa_animacion_activa", 1))
            val reabierto = Lienzo(prueba.targetContext, 48, 48, Color.WHITE)
            reabierto.cargar(guardado)
            assertEquals(Color.RED, pixelEnLienzo(reabierto))
        }
        val salida = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        try {
            lienzo.crearRenderVideo(estadoNuevo.ids).use {
                it.render(documentoOriginal().toString(), salida, emptyMap(), emptyList(), 0, 0f)
            }
            assertEquals(Color.RED, salida.getPixel(24, 24))
        } finally {
            salida.recycle()
        }
    }

    @Test
    fun barraArrastrableLlegaAlFinalSinAumentarLaAlturaDelPanel() {
        val prueba = InstrumentationRegistry.getInstrumentation()
        prueba.runOnMainSync {
            val contexto = prueba.targetContext
            val lista = LinearLayout(contexto).apply { orientation = LinearLayout.VERTICAL }
            repeat(24) { lista.addView(View(contexto), LinearLayout.LayoutParams(300, 44)) }
            val panel = DesplazamientoCapas(contexto, Color.GRAY).apply { addView(lista) }
            panel.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(88, View.MeasureSpec.EXACTLY))
            panel.layout(0, 0, 320, 88)
            val inicio = android.os.SystemClock.uptimeMillis()
            for ((accion, y) in listOf(MotionEvent.ACTION_DOWN to 4f, MotionEvent.ACTION_MOVE to 87f, MotionEvent.ACTION_UP to 87f)) {
                val evento = MotionEvent.obtain(inicio, inicio, accion, 319f, y, 0)
                try { assertTrue(panel.dispatchTouchEvent(evento)) } finally { evento.recycle() }
            }
            assertEquals(88, panel.height)
            assertEquals(lista.height - panel.height, panel.scrollY)
        }
    }

    private fun pixelEnLienzo(lienzo: Lienzo): Int {
        val imagen = lienzo.capturarVistaFotograma(48)
        return try { imagen.getPixel(24, 24) } finally { imagen.recycle() }
    }

    private fun documentoOriginal(): JSONArray {
        fun capa(id: String, color: Int, bloqueada: Boolean): JSONObject {
            val trazo = Trazo(color, 1f, 100, false, tipo = "rectangulo", relleno = true).apply {
                agregar(3f, 3f)
                agregar(45f, 45f)
            }
            return JSONObject().put("id", id).put("nombre", id).put("visible", true)
                .put("bloqueada", bloqueada).put("opacidad", 100)
                .put("trazos", JSONArray().put(trazo.serializar()))
        }
        val capas = JSONArray().put(capa("rojo", Color.RED, false)).put(capa("azul", Color.BLUE, true))
        return JSONArray().put(JSONObject().put("bract_capas", 1).put("activa", "azul").put("capas", capas))
    }
}
