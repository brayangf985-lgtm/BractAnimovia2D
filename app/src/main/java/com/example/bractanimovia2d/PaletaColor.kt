
package com.example.bractanimovia2d

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import kotlin.math.*

internal object PaletaColor {

    private val fondo = Color.parseColor("#181C20")
    private val panel = Color.parseColor("#252B31")
    private val blanco = Color.parseColor("#E8EAED")
    private val acento = Color.parseColor("#A7C5BE")

    private fun dp(context: Context, n: Int): Int {
        return (n * context.resources.displayMetrics.density)
            .roundToInt()
    }

    private fun superficie(
        context: Context,
        color: Int,
        borde: Int = Color.GRAY
    ) = GradientDrawable().apply {

        setColor(color)
        cornerRadius = dp(context, 9).toFloat()
        setStroke(dp(context, 1), borde)
    }

    private fun hex(color: Int): String {
        return String.format(
            "#%06X", color and 0xFFFFFF
        )
    }

    fun abrir(
        context: Context,
        inicial: Int,
        aplicar: (Int) -> Unit
    ) {

        val hsv = FloatArray(3)
        Color.colorToHSV(inicial, hsv)

        val prefs = context.getSharedPreferences(
            "bract_colores",
            Context.MODE_PRIVATE
        )

        val guardados = ArrayList<Int>()

        try {

            val datos = JSONArray(
                prefs.getString("favoritos", "[]") ?: "[]"
            )

            for (i in 0 until datos.length()) {
                guardados.add(datos.getInt(i))
            }

        } catch (_: Exception) {}

        fun guardarFavoritos() {

            val datos = JSONArray()

            for (color in guardados) {
                datos.put(color)
            }

            prefs.edit()
                .putString("favoritos", datos.toString())
                .apply()
        }

        val contenido = LinearLayout(context).apply {

            orientation = LinearLayout.VERTICAL
            setBackgroundColor(fondo)

            setPadding(
                dp(context, 16),
                dp(context, 12),
                dp(context, 16),
                dp(context, 12)
            )
        }

        // RUEDA CROMATICA

        val rueda = RuedaColor(context)

        contenido.addView(
            rueda,
            LinearLayout.LayoutParams(
                -1, dp(context, 240)
            )
        )

        // COLOR SELECCIONADO

        val filaColor = LinearLayout(context).apply {

            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            setPadding(
                0, dp(context, 10),
                0, dp(context, 10)
            )
        }

        val muestra = View(context)

        filaColor.addView(
            muestra,
            LinearLayout.LayoutParams(
                dp(context, 55),
                dp(context, 48)
            )
        )

        val entradaHex = EditText(context).apply {

            setText(hex(inicial))
            setTextColor(blanco)
            setSingleLine(true)

            textSize = 18f
            gravity = Gravity.CENTER
        }

        filaColor.addView(
            entradaHex,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        val bHex = Button(context).apply {

            text = "Usar HEX"
            isAllCaps = false
        }

        filaColor.addView(bHex)
        contenido.addView(filaColor)

        // BARRAS DE AJUSTE

        val nombres = arrayOf(
            "Tono",
            "Saturación",
            "Luminosidad"
        )

        val etiquetas = ArrayList<TextView>()
        val barras = ArrayList<SeekBar>()

        for (i in 0..2) {

            val etiqueta = TextView(context).apply {

                setTextColor(blanco)
                textSize = 14f
            }

            etiquetas.add(etiqueta)
            contenido.addView(etiqueta)

            val barra = SeekBar(context).apply {

                max = if (i == 0) 359 else 100

                progressTintList =
                    ColorStateList.valueOf(acento)

                thumbTintList =
                    ColorStateList.valueOf(acento)
            }

            barras.add(barra)
            contenido.addView(barra)
        }

        var sincronizando = false

        fun actualizar() {

            sincronizando = true

            val color = Color.HSVToColor(hsv)

            muestra.background = superficie(
                context, color, blanco
            )

            entradaHex.setText(hex(color))
            entradaHex.error = null

            barras[0].progress =
                hsv[0].roundToInt().coerceIn(0, 359)

            barras[1].progress =
                (hsv[1] * 100).roundToInt()

            barras[2].progress =
                (hsv[2] * 100).roundToInt()

            etiquetas[0].text =
                "${nombres[0]}: ${barras[0].progress}°"

            etiquetas[1].text =
                "${nombres[1]}: ${barras[1].progress}%"

            etiquetas[2].text =
                "${nombres[2]}: ${barras[2].progress}%"

            rueda.poner(hsv)

            sincronizando = false
        }

        for (i in 0..2) {

            barras[i].setOnSeekBarChangeListener(

                object : SeekBar.OnSeekBarChangeListener {

                    override fun onProgressChanged(
                        seekBar: SeekBar?,
                        progress: Int,
                        fromUser: Boolean
                    ) {

                        if (sincronizando) return

                        hsv[i] = if (i == 0) {
                            progress.toFloat()
                        } else {
                            progress / 100f
                        }

                        actualizar()
                    }

                    override fun onStartTrackingTouch(
                        seekBar: SeekBar?
                    ) {}

                    override fun onStopTrackingTouch(
                        seekBar: SeekBar?
                    ) {}
                }
            )
        }

        // SELECCION TACTIL

        rueda.alCambiar = { tono, saturacion ->

            hsv[0] = tono
            hsv[1] = saturacion

            if (hsv[2] == 0f) {
                hsv[2] = 1f
            }

            actualizar()
        }

        fun leerHex(): Boolean {

            val codigo =
                entradaHex.text.toString().trim()

            if (!codigo.matches(
                    Regex("#[0-9a-fA-F]{6}")
                )
            ) {

                entradaHex.error = "Ejemplo: #FF0000"
                return false
            }

            Color.colorToHSV(
                Color.parseColor(codigo),
                hsv
            )

            actualizar()
            return true
        }

        bHex.setOnClickListener {
            leerHex()
        }

        // COLORES FAVORITOS

        contenido.addView(

            TextView(context).apply {

                text = "Mis colores"
                textSize = 18f

                setTextColor(acento)

                setTypeface(
                    Typeface.DEFAULT,
                    Typeface.BOLD
                )

                setPadding(
                    0, dp(context, 16),
                    0, dp(context, 6)
                )
            }
        )

        val favoritos = LinearLayout(context).apply {

            orientation = LinearLayout.VERTICAL
        }

        contenido.addView(favoritos)

        fun mostrarFavoritos() {

            favoritos.removeAllViews()

            val cantidad = guardados.size + 1
            val filas = (cantidad + 5) / 6

            for (f in 0 until filas) {

                val fila = LinearLayout(context).apply {

                    orientation = LinearLayout.HORIZONTAL
                }

                for (col in 0..5) {

                    val indice = f * 6 + col

                    val celda = TextView(context).apply {

                        gravity = Gravity.CENTER
                        textSize = 26f
                        setTextColor(blanco)
                    }

                    if (indice == 0) {

                        celda.text = "+"

                        celda.background = superficie(
                            context, panel, acento
                        )

                        celda.contentDescription =
                            "Guardar color"

                        celda.setOnClickListener {

                            if (!leerHex()) {
                                return@setOnClickListener
                            }

                            val color = Color.HSVToColor(hsv)

                            if (guardados.contains(color)) {

                                Toast.makeText(
                                    context,
                                    "Este color ya está guardado",
                                    Toast.LENGTH_SHORT
                                ).show()

                            } else if (guardados.size >= 48) {

                                Toast.makeText(
                                    context,
                                    "Máximo 48 colores",
                                    Toast.LENGTH_SHORT
                                ).show()

                            } else {

                                guardados.add(color)

                                guardarFavoritos()
                                mostrarFavoritos()
                            }
                        }

                    } else if (indice < cantidad) {

                        val color = guardados[indice - 1]

                        celda.background = superficie(
                            context, color
                        )

                        celda.contentDescription = hex(color)

                        celda.setOnClickListener {

                            Color.colorToHSV(color, hsv)

                            actualizar()
                        }

                        celda.setOnLongClickListener {

                            AlertDialog.Builder(context)

                                .setTitle("Eliminar color")

                                .setMessage(hex(color))

                                .setPositiveButton("Eliminar") {
                                        _, _ ->

                                    guardados.remove(color)

                                    guardarFavoritos()
                                    mostrarFavoritos()
                                }

                                .setNegativeButton(
                                    "Cancelar", null
                                )

                                .show()

                            true
                        }

                    } else {

                        celda.visibility = View.INVISIBLE
                    }

                    fila.addView(

                        celda,

                        LinearLayout.LayoutParams(
                            0, dp(context, 44), 1f
                        ).apply {

                            setMargins(
                                dp(context, 3),
                                dp(context, 3),
                                dp(context, 3),
                                dp(context, 3)
                            )
                        }
                    )
                }

                favoritos.addView(fila)
            }
        }

        mostrarFavoritos()

        contenido.addView(

            TextView(context).apply {

                text =
                    "Pulsa + para guardar un color. " +
                            "Mantén presionado un favorito para eliminarlo."

                textSize = 12f

                setTextColor(acento)

                setPadding(
                    0, dp(context, 8), 0, 0
                )
            }
        )

        actualizar()

        val scroll = ScrollView(context).apply {
            addView(contenido)
        }

        val dialogo = AlertDialog.Builder(context)

            .setTitle("Paleta de colores")

            .setView(scroll)

            .setPositiveButton("Aplicar", null)

            .setNegativeButton("Cancelar", null)

            .create()

        dialogo.show()

        dialogo.getButton(
            AlertDialog.BUTTON_POSITIVE
        ).setOnClickListener {

            if (leerHex()) {

                aplicar(Color.HSVToColor(hsv))

                dialogo.dismiss()
            }
        }
    }
}

// MOTOR DE LA RUEDA CROMATICA

private class RuedaColor(
    context: Context
) : View(context) {

    var alCambiar: ((Float, Float) -> Unit)? = null

    private val hsv = floatArrayOf(
        0f, 1f, 1f
    )

    private val pintura = Paint(
        Paint.ANTI_ALIAS_FLAG
    )

    private var cx = 0f
    private var cy = 0f
    private var radio = 1f

    private var tonos: SweepGradient? = null
    private var saturacion: RadialGradient? = null

    fun poner(valores: FloatArray) {

        for (i in 0..2) {

            hsv[i] = valores[i]
        }

        invalidate()
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int
    ) {

        super.onSizeChanged(w, h, oldw, oldh)

        cx = w / 2f
        cy = h / 2f

        radio = (
                min(w, h) / 2f -
                        12f * resources.displayMetrics.density
                ).coerceAtLeast(1f)

        tonos = SweepGradient(

            cx, cy,

            intArrayOf(
                Color.RED,
                Color.YELLOW,
                Color.GREEN,
                Color.CYAN,
                Color.BLUE,
                Color.MAGENTA,
                Color.RED
            ),

            null
        )

        saturacion = RadialGradient(

            cx, cy, radio,

            Color.WHITE,

            0x00FFFFFF,

            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {

        super.onDraw(canvas)

        pintura.style = Paint.Style.FILL
        pintura.color = Color.WHITE
        pintura.alpha = 255

        // ESPECTRO DE COLORES

        pintura.shader = tonos

        canvas.drawCircle(
            cx, cy, radio, pintura
        )

        // MEZCLA HACIA EL BLANCO

        pintura.shader = saturacion

        canvas.drawCircle(
            cx, cy, radio, pintura
        )

        pintura.shader = null

        // INDICADOR DE SELECCION

        val angulo = Math.toRadians(
            hsv[0].toDouble()
        )

        val distancia = radio * hsv[1]

        val x =
            cx + cos(angulo).toFloat() * distancia

        val y =
            cy + sin(angulo).toFloat() * distancia

        val r =
            7f * resources.displayMetrics.density

        pintura.style = Paint.Style.FILL

        pintura.color = Color.HSVToColor(hsv)

        canvas.drawCircle(x, y, r, pintura)

        pintura.style = Paint.Style.STROKE
        pintura.color = Color.BLACK
        pintura.strokeWidth = 5f

        canvas.drawCircle(x, y, r, pintura)

        pintura.color = Color.WHITE
        pintura.strokeWidth = 3f

        canvas.drawCircle(x, y, r, pintura)
    }

    private fun seleccionar(
        x: Float,
        y: Float
    ) {

        val dx = x - cx
        val dy = y - cy

        var tono = Math.toDegrees(

            atan2(
                dy.toDouble(),
                dx.toDouble()
            )

        ).toFloat()

        if (tono < 0f) {
            tono += 360f
        }

        val sat = (
                hypot(dx, dy) / radio
                ).coerceIn(0f, 1f)

        hsv[0] = tono
        hsv[1] = sat

        alCambiar?.invoke(tono, sat)

        invalidate()
    }

    override fun onTouchEvent(
        event: MotionEvent
    ): Boolean {

        when (event.actionMasked) {

            MotionEvent.ACTION_DOWN -> {

                parent.requestDisallowInterceptTouchEvent(
                    true
                )

                seleccionar(event.x, event.y)
            }

            MotionEvent.ACTION_MOVE -> {

                seleccionar(event.x, event.y)
            }

            MotionEvent.ACTION_UP -> {

                seleccionar(event.x, event.y)

                parent.requestDisallowInterceptTouchEvent(
                    false
                )

                performClick()
            }

            MotionEvent.ACTION_CANCEL -> {

                parent.requestDisallowInterceptTouchEvent(
                    false
                )
            }
        }

        return true
    }

    override fun performClick(): Boolean {

        super.performClick()

        return true
    }
}
