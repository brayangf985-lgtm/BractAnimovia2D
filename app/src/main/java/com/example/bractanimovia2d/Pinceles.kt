
package com.example.bractanimovia2d

import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import android.util.LruCache
import java.util.Random
import kotlin.math.*

// PROPIEDADES DE PINCELES

internal data class AjustePincel(
    val textura: Int,
    val flujo: Int,
    val dureza: Int,
    val espacio: Int,
    val angulo: Int,
    val punta: String
)

internal data class PerfilPincel(
    val id: String,
    val nombre: String,
    val grupo: String,
    val grosor: Int,
    val opacidad: Int,
    val textura: Int,
    val flujo: Int,
    val dureza: Int,
    val espacio: Int,
    val angulo: Int = 0,
    val punta: String = "redonda",
    val grano: Int = 0
) {

    fun ajuste() = AjustePincel(
        textura, flujo, dureza,
        espacio, angulo, punta
    )
}

// BIBLIOTECA DE PINCELES

internal object Pinceles {

    private val fondo = Color.parseColor("#181C20")
    private val panel = Color.parseColor("#252B31")
    private val acero = Color.parseColor("#303840")
    private val principal = Color.parseColor("#426E69")
    private val blanco = Color.parseColor("#E8EAED")
    private val gris = Color.parseColor("#A5ADB5")
    private val acento = Color.parseColor("#A7C5BE")

    val biblioteca = listOf(

        // DELINEADO

        PerfilPincel(
            "tinta", "Tinta digital", "Delineado",
            8, 100, 0, 100, 100, 10
        ),

        PerfilPincel(
            "tecnica", "Pluma técnica", "Delineado",
            3, 100, 0, 100, 100, 8
        ),

        PerfilPincel(
            "estilografica", "Pluma estilográfica", "Delineado",
            10, 100, 0, 100, 98, 10, 35, "plana"
        ),

        PerfilPincel(
            "caligrafia", "Pincel caligráfico", "Delineado",
            22, 100, 5, 100, 95, 8, 45, "plana"
        ),

        // BOCETOS

        PerfilPincel(
            "lapiz", "Lápiz HB", "Bocetos",
            4, 85, 65, 55, 90, 15
        ),

        PerfilPincel(
            "lapiz2b", "Lápiz 2B", "Bocetos",
            8, 90, 75, 75, 80, 15
        ),

        PerfilPincel(
            "lapiz6b", "Lápiz 6B", "Bocetos",
            15, 95, 85, 90, 65, 18
        ),

        PerfilPincel(
            "portaminas", "Portaminas", "Bocetos",
            2, 90, 25, 80, 100, 10
        ),

        // MARCADORES

        PerfilPincel(
            "marcador", "Marcador redondo", "Marcadores",
            25, 65, 5, 80, 95, 10
        ),

        PerfilPincel(
            "marcador_plano", "Marcador plano", "Marcadores",
            35, 65, 8, 90, 100, 10, 35, "plana"
        ),

        PerfilPincel(
            "resaltador", "Resaltador", "Marcadores",
            45, 35, 0, 95, 100, 10, 20, "plana"
        ),

        // PINTURA ARTISTICA

        PerfilPincel(
            "acuarela", "Acuarela", "Pintura artística",
            48, 55, 55, 25, 35, 20, grano = 3
        ),

        PerfilPincel(
            "acuarela_plana", "Acuarela plana", "Pintura artística",
            45, 50, 45, 30, 45, 18, 30, "plana", 3
        ),

        PerfilPincel(
            "gouache", "Gouache", "Pintura artística",
            35, 100, 25, 85, 85, 15, grano = 3
        ),

        PerfilPincel(
            "acrilico", "Acrílico", "Pintura artística",
            35, 100, 35, 95, 90, 15, 30, "plana", 2
        ),

        // TEXTURAS

        PerfilPincel(
            "carboncillo", "Carboncillo", "Texturas",
            30, 90, 95, 75, 55, 25, grano = 1
        ),

        PerfilPincel(
            "tiza", "Tiza", "Texturas",
            25, 90, 85, 60, 65, 30, grano = 1
        ),

        PerfilPincel(
            "pastel", "Pastel seco", "Texturas",
            40, 85, 75, 65, 50, 20, grano = 1
        ),

        PerfilPincel(
            "seco", "Pincel seco", "Texturas",
            35, 90, 95, 60, 80, 20, 25, "plana", 2
        ),

        // SOMBREADO

        PerfilPincel(
            "aerografo", "Aerógrafo", "Sombreado",
            65, 65, 0, 25, 0, 12
        )
    )

    private fun dp(
        context: Context,
        valor: Int
    ): Int {

        return (
                valor *
                        context.resources.displayMetrics.density
                ).roundToInt()
    }

    private fun superficie(
        context: Context,
        color: Int,
        radio: Int,
        borde: Int? = null
    ): GradientDrawable {

        return GradientDrawable().apply {

            setColor(color)

            cornerRadius =
                dp(context, radio).toFloat()

            borde?.let {
                setStroke(dp(context, 1), it)
            }
        }
    }

    fun perfil(clave: String): PerfilPincel {

        val id = clave.substringBefore("|")

        return biblioteca.firstOrNull {
            it.id == id
        } ?: biblioteca.first()
    }

    fun nombre(clave: String): String =
        perfil(clave).nombre

    fun codificar(
        p: PerfilPincel,
        a: AjustePincel
    ): String {

        return listOf(
            p.id,
            a.textura,
            a.flujo,
            a.dureza,
            a.espacio,
            a.angulo,
            a.punta
        ).joinToString("|")
    }

    fun leer(clave: String): AjustePincel {

        val p = perfil(clave)

        val partes = clave.split("|")

        if (partes.size != 7) {
            return p.ajuste()
        }

        return AjustePincel(

            partes[1].toIntOrNull()
                ?.coerceIn(0, 100) ?: p.textura,

            partes[2].toIntOrNull()
                ?.coerceIn(1, 100) ?: p.flujo,

            partes[3].toIntOrNull()
                ?.coerceIn(0, 100) ?: p.dureza,

            partes[4].toIntOrNull()
                ?.coerceIn(5, 100) ?: p.espacio,

            partes[5].toIntOrNull()
                ?.coerceIn(0, 180) ?: p.angulo,

            if (partes[6] == "plana")
                "plana"
            else
                "redonda"
        )
    }

    // ICONOS DE LOS 20 PINCELES

    private fun crearIcono(
        perfil: PerfilPincel
    ): Bitmap {

        val imagen = Bitmap.createBitmap(
            96, 96,
            Bitmap.Config.ARGB_8888
        )

        val c = Canvas(imagen)

        c.rotate(35f, 48f, 48f)

        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        fun rect(
            x1: Float,
            y1: Float,
            x2: Float,
            y2: Float,
            color: String,
            radio: Float = 3f
        ) {

            p.style = Paint.Style.FILL

            p.color = Color.parseColor(color)

            c.drawRoundRect(
                x1, y1, x2, y2,
                radio, radio, p
            )
        }

        fun linea(
            x1: Float,
            y1: Float,
            x2: Float,
            y2: Float,
            color: String,
            grosor: Float = 1.5f
        ) {

            p.style = Paint.Style.STROKE

            p.strokeWidth = grosor

            p.strokeCap = Paint.Cap.ROUND

            p.color = Color.parseColor(color)

            c.drawLine(
                x1, y1, x2, y2, p
            )

            p.style = Paint.Style.FILL
        }

        fun poligono(
            color: String,
            vararg puntos: Float
        ) {

            val camino = Path()

            camino.moveTo(
                puntos[0], puntos[1]
            )

            for (
            i in 2 until puntos.size step 2
            ) {

                camino.lineTo(
                    puntos[i], puntos[i + 1]
                )
            }

            camino.close()

            p.style = Paint.Style.FILL

            p.color = Color.parseColor(color)

            c.drawPath(camino, p)
        }

        fun lapiz(
            cuerpo: String,
            punta: Float
        ) {

            rect(
                39f, 8f, 57f, 68f,
                cuerpo, 1f
            )

            rect(
                40f, 8f, 44f, 68f,
                "#80FFFFFF", 0f
            )

            poligono(
                "#D6BB91",
                39f, 68f,
                57f, 68f,
                48f, 89f
            )

            poligono(
                "#303030",
                48f - punta, 80f,
                48f + punta, 80f,
                48f, 89f
            )
        }

        fun pluma(
            cuerpo: String,
            anchoPunta: Float
        ) {

            rect(
                39f, 8f, 57f, 64f,
                cuerpo, 5f
            )

            rect(
                42f, 11f, 46f, 57f,
                "#55FFFFFF", 2f
            )

            rect(
                39f, 57f, 57f, 67f,
                "#B8C3CA"
            )

            poligono(
                "#C4CDD2",
                48f - anchoPunta, 66f,
                48f + anchoPunta, 66f,
                48f, 88f
            )

            linea(
                48f, 70f,
                48f, 84f,
                "#444444"
            )
        }

        fun brocha(
            mango: String,
            cerdas: String,
            plana: Boolean,
            ancho: Float
        ) {

            rect(
                42f, 6f, 54f, 51f,
                mango, 5f
            )

            rect(
                48f - ancho, 46f,
                48f + ancho, 62f,
                "#B3BDC5", 2f
            )

            if (plana) {

                poligono(
                    cerdas,
                    48f - ancho, 62f,
                    48f + ancho, 62f,
                    48f + ancho, 84f,
                    48f - ancho, 80f
                )

            } else {

                val r = Path().apply {

                    moveTo(
                        48f - ancho, 62f
                    )

                    cubicTo(
                        48f - ancho, 76f,
                        46f, 83f,
                        48f, 89f
                    )

                    cubicTo(
                        54f, 84f,
                        48f + ancho, 74f,
                        48f + ancho, 62f
                    )

                    close()
                }

                p.style = Paint.Style.FILL

                p.color = Color.parseColor(cerdas)

                c.drawPath(r, p)
            }

            for (i in -2..2) {

                linea(
                    48f + i * ancho / 3f,
                    64f,
                    48f + i * ancho / 4f,
                    if (plana) 79f else 76f,
                    "#443B2B",
                    0.7f
                )
            }
        }

        fun marcador(
            color: String,
            plana: Boolean
        ) {

            rect(
                33f, 7f, 63f, 67f,
                "#D7DDE0", 5f
            )

            rect(
                33f, 7f, 63f, 22f,
                color, 5f
            )

            rect(
                33f, 55f, 63f, 67f,
                color, 2f
            )

            rect(
                38f, 27f, 42f, 51f,
                "#FFFFFF", 2f
            )

            if (plana) {

                poligono(
                    color,
                    38f, 67f,
                    58f, 67f,
                    58f, 78f,
                    38f, 87f
                )

            } else {

                rect(
                    41f, 66f, 55f, 87f,
                    color, 7f
                )
            }
        }

        when (perfil.id) {

            "tinta" -> {

                pluma("#536D79", 4f)
            }

            "tecnica" -> {

                pluma("#343B40", 2f)

                rect(
                    46f, 84f, 50f, 92f,
                    "#343B40", 1f
                )
            }

            "estilografica" -> {

                pluma("#6F4B38", 9f)
            }

            "caligrafia" -> {

                pluma("#805D80", 10f)

                poligono(
                    "#D6BA76",
                    39f, 68f,
                    57f, 68f,
                    57f, 83f,
                    39f, 88f
                )
            }

            "lapiz" -> {

                lapiz("#D9A641", 3f)
            }

            "lapiz2b" -> {

                lapiz("#557F64", 4f)
            }

            "lapiz6b" -> {

                lapiz("#343940", 5f)
            }

            "portaminas" -> {

                pluma("#537AAB", 3f)

                rect(
                    47f, 85f, 49f, 94f,
                    "#333333", 0f
                )
            }

            "marcador" -> {

                marcador("#368DA1", false)
            }

            "marcador_plano" -> {

                marcador("#A75B70", true)
            }

            "resaltador" -> {

                marcador("#E5CA45", true)
            }

            "acuarela" -> {

                brocha(
                    "#638B81",
                    "#C0A17C",
                    false,
                    8f
                )
            }

            "acuarela_plana" -> {

                brocha(
                    "#507C91",
                    "#D2B78D",
                    true,
                    12f
                )
            }

            "gouache" -> {

                brocha(
                    "#916B9B",
                    "#E2D1B5",
                    false,
                    11f
                )
            }

            "acrilico" -> {

                brocha(
                    "#A36A42",
                    "#B99A6B",
                    true,
                    14f
                )
            }

            "seco" -> {

                brocha(
                    "#715A43",
                    "#96794E",
                    true,
                    12f
                )
            }

            "carboncillo", "tiza", "pastel" -> {

                val color = when (perfil.id) {

                    "carboncillo" -> "#353535"

                    "tiza" -> "#E2DED2"

                    else -> "#BF8275"
                }

                rect(
                    35f, 8f,
                    61f, 85f,
                    color, 2f
                )

                rect(
                    35f, 18f,
                    61f, 57f,
                    "#AAE0DDD5", 1f
                )

                linea(
                    39f, 25f,
                    57f, 25f,
                    "#777777"
                )

                linea(
                    39f, 50f,
                    57f, 50f,
                    "#777777"
                )
            }

            "aerografo" -> {

                rect(
                    40f, 13f, 56f, 78f,
                    "#B4BEC6", 6f
                )

                rect(
                    44f, 17f, 48f, 73f,
                    "#E8ECEF", 2f
                )

                rect(
                    43f, 78f, 53f, 87f,
                    "#66747D", 1f
                )

                rect(
                    22f, 38f, 40f, 54f,
                    "#8B99A3", 3f
                )

                rect(
                    23f, 34f, 39f, 40f,
                    "#D2D8DC", 3f
                )

                rect(
                    55f, 42f, 67f, 48f,
                    "#9CAAB3", 2f
                )
            }
        }

        return imagen
    }

    // MUESTRA REAL DEL TRAZO

    private fun dibujarMuestra(
        canvas: Canvas,
        ancho: Int,
        alto: Int,
        motor: MotorPinceles,
        perfil: PerfilPincel,
        ajuste: AjustePincel,
        grosor: Float,
        opacidad: Int,
        color: Int
    ) {

        if (ancho <= 0 || alto <= 0) return

        val t = Trazo(
            color,
            grosor,
            opacidad,
            false,
            "pincel",
            codificar(perfil, ajuste),
            false
        )

        val margen = min(
            grosor / 2f + 6f,
            ancho / 4f
        )

        val amplitud = min(
            alto * 0.19f,
            (alto - grosor)
                .coerceAtLeast(4f) / 2f
        )

        for (i in 0..80) {

            val x =
                margen +
                        (ancho - margen * 2f) *
                        i / 80f

            val y =
                alto / 2f +
                        sin(i / 80.0 * PI * 3)
                            .toFloat() * amplitud

            t.agregar(x, y)
        }

        motor.pintar(canvas, t)
    }

    private fun imagenMuestra(
        motor: MotorPinceles,
        p: PerfilPincel,
        a: AjustePincel,
        grosor: Int,
        opacidad: Int
    ): Bitmap {

        val imagen = Bitmap.createBitmap(
            264, 64,
            Bitmap.Config.ARGB_8888
        )

        val c = Canvas(imagen)

        c.drawColor(
            Color.parseColor("#F4F2ED")
        )

        dibujarMuestra(
            c,
            imagen.width,
            imagen.height,
            motor,
            p,
            a,
            (grosor * 0.65f)
                .coerceIn(1f, 34f),
            opacidad,
            Color.parseColor("#252525")
        )

        return imagen
    }

    // BIBLIOTECA VISUAL

    fun abrir(
        context: Context,
        lienzo: Lienzo,
        actualizar: () -> Unit
    ) {

        val preferencias =
            context.getSharedPreferences(
                "bract_pinceles",
                Context.MODE_PRIVATE
            )

        val motor = MotorPinceles()

        val contenido = LinearLayout(context).apply {

            orientation = LinearLayout.VERTICAL

            setBackgroundColor(fondo)

            setPadding(
                dp(context, 12),
                dp(context, 8),
                dp(context, 12),
                dp(context, 12)
            )
        }

        val scroll = ScrollView(context).apply {

            addView(contenido)

            isFillViewport = true
        }

        val dialogo = AlertDialog.Builder(context)

            .setTitle("Biblioteca de pinceles")

            .setView(scroll)

            .setNegativeButton("Cerrar", null)

            .create()

        contenido.addView(

            TextView(context).apply {

                text =
                    "20 pinceles · Selecciona uno para configurarlo"

                textSize = 13f

                setTextColor(gris)

                setPadding(
                    0,
                    dp(context, 5),
                    0,
                    dp(context, 8)
                )
            }
        )

        for (
        (grupo, lista) in
        biblioteca.groupBy { it.grupo }
        ) {

            contenido.addView(

                TextView(context).apply {

                    text = grupo

                    textSize = 18f

                    setTextColor(acento)

                    setTypeface(
                        Typeface.DEFAULT,
                        Typeface.BOLD
                    )

                    setPadding(
                        dp(context, 5),
                        dp(context, 16),
                        0,
                        dp(context, 8)
                    )
                }
            )

            for (p in lista) {

                val seleccionado =
                    perfil(lienzo.tipoPincel).id == p.id

                val clave =
                    if (seleccionado) {

                        lienzo.tipoPincel

                    } else {

                        preferencias.getString(
                            p.id, p.id
                        ) ?: p.id
                    }

                val ajuste = leer(clave)

                val grosor = if (seleccionado) {

                    lienzo.grosor.roundToInt()

                } else {

                    preferencias.getInt(
                        "${p.id}_grosor",
                        p.grosor
                    )
                }

                val opacidad = if (seleccionado) {

                    lienzo.opacidad

                } else {

                    preferencias.getInt(
                        "${p.id}_opacidad",
                        p.opacidad
                    )
                }

                val tarjeta = LinearLayout(context).apply {

                    orientation = LinearLayout.HORIZONTAL

                    gravity = Gravity.CENTER_VERTICAL

                    background = superficie(
                        context,
                        if (seleccionado)
                            principal
                        else
                            panel,
                        10,
                        if (seleccionado)
                            acento
                        else
                            null
                    )

                    setPadding(
                        dp(context, 6),
                        dp(context, 6),
                        dp(context, 8),
                        dp(context, 6)
                    )

                    contentDescription = p.nombre

                    isFocusable = true

                    isClickable = true
                }

                // IMAGEN DE LA HERRAMIENTA

                val icono = ImageView(context).apply {

                    setImageBitmap(
                        crearIcono(p)
                    )

                    scaleType =
                        ImageView.ScaleType.FIT_CENTER

                    importantForAccessibility =
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }

                tarjeta.addView(

                    icono,

                    LinearLayout.LayoutParams(
                        dp(context, 56),
                        dp(context, 70)
                    )
                )

                // NOMBRE Y TRAZO

                val informacion =
                    LinearLayout(context).apply {

                        orientation =
                            LinearLayout.VERTICAL
                    }

                informacion.addView(

                    TextView(context).apply {

                        text =
                            if (seleccionado)
                                "✓ ${p.nombre}"
                            else
                                p.nombre

                        textSize = 14f

                        setTextColor(blanco)

                        setTypeface(
                            Typeface.DEFAULT,
                            Typeface.BOLD
                        )
                    }
                )

                val muestra = ImageView(context).apply {

                    setImageBitmap(

                        imagenMuestra(
                            motor,
                            p,
                            ajuste,
                            grosor,
                            opacidad
                        )
                    )

                    scaleType =
                        ImageView.ScaleType.FIT_CENTER

                    background = superficie(
                        context,
                        Color.parseColor("#F4F2ED"),
                        5
                    )
                }

                informacion.addView(

                    muestra,

                    LinearLayout.LayoutParams(
                        -1,
                        dp(context, 42)
                    ).apply {

                        topMargin = dp(context, 5)
                    }
                )

                tarjeta.addView(

                    informacion,

                    LinearLayout.LayoutParams(
                        0, -2, 1f
                    )
                )

                tarjeta.addView(

                    TextView(context).apply {

                        text = "›"

                        textSize = 24f

                        setTextColor(gris)

                        setPadding(
                            dp(context, 8),
                            0, 0, 0
                        )
                    }
                )

                tarjeta.setOnClickListener {

                    dialogo.dismiss()

                    configurar(
                        context,
                        lienzo,
                        p,
                        actualizar
                    )
                }

                contenido.addView(

                    tarjeta,

                    LinearLayout.LayoutParams(
                        -1, -2
                    ).apply {

                        bottomMargin = dp(context, 6)
                    }
                )
            }
        }

        dialogo.show()
    }

    // EDITOR DE PROPIEDADES

    private fun configurar(
        context: Context,
        lienzo: Lienzo,
        p: PerfilPincel,
        actualizar: () -> Unit,
        restaurar: Boolean = false
    ) {

        val preferencias =
            context.getSharedPreferences(
                "bract_pinceles",
                Context.MODE_PRIVATE
            )

        val seleccionado =
            perfil(lienzo.tipoPincel).id == p.id

        val guardado =
            preferencias.getString(
                p.id, p.id
            ) ?: p.id

        var a = when {

            restaurar -> p.ajuste()

            seleccionado ->
                leer(lienzo.tipoPincel)

            else -> leer(guardado)
        }

        var grosor = when {

            restaurar -> p.grosor

            seleccionado ->
                lienzo.grosor.roundToInt()

            else -> preferencias.getInt(
                "${p.id}_grosor", p.grosor
            )

        }.coerceIn(1, 80)

        var opacidad = when {

            restaurar -> p.opacidad

            seleccionado -> lienzo.opacidad

            else -> preferencias.getInt(
                "${p.id}_opacidad", p.opacidad
            )

        }.coerceIn(1, 100)

        val contenido = LinearLayout(context).apply {

            orientation = LinearLayout.VERTICAL

            setBackgroundColor(fondo)

            setPadding(
                dp(context, 16),
                dp(context, 10),
                dp(context, 16),
                dp(context, 12)
            )
        }

        val encabezado = LinearLayout(context).apply {

            orientation = LinearLayout.HORIZONTAL

            gravity = Gravity.CENTER_VERTICAL
        }

        encabezado.addView(

            ImageView(context).apply {

                setImageBitmap(crearIcono(p))

                scaleType =
                    ImageView.ScaleType.FIT_CENTER
            },

            LinearLayout.LayoutParams(
                dp(context, 64),
                dp(context, 64)
            )
        )

        encabezado.addView(

            TextView(context).apply {

                text =
                    "${p.nombre}\n${p.grupo}"

                textSize = 16f

                setTextColor(blanco)

                setTypeface(
                    Typeface.DEFAULT,
                    Typeface.BOLD
                )
            }
        )

        contenido.addView(encabezado)

        val motor = MotorPinceles()

        // VISTA PREVIA EN TIEMPO REAL

        val muestra = object : View(context) {

            override fun onDraw(canvas: Canvas) {

                super.onDraw(canvas)

                val color = lienzo.colorPincel

                val luminosidad = (

                        Color.red(color) +
                                Color.green(color) +
                                Color.blue(color)

                        ) / 3

                canvas.drawColor(

                    if (luminosidad > 220)

                        Color.DKGRAY

                    else

                        Color.parseColor("#F4F2ED")
                )

                dibujarMuestra(
                    canvas,
                    width,
                    height,
                    motor,
                    p,
                    a,
                    grosor.toFloat(),
                    opacidad,
                    color
                )
            }
        }

        contenido.addView(

            muestra,

            LinearLayout.LayoutParams(
                -1,
                dp(context, 115)
            )
        )

        contenido.addView(

            TextView(context).apply {

                text = "Vista previa del pincel"

                textSize = 12f

                setTextColor(gris)

                gravity = Gravity.CENTER

                setPadding(
                    0,
                    dp(context, 5),
                    0,
                    dp(context, 8)
                )
            }
        )

        fun control(
            titulo: String,
            minimo: Int,
            maximo: Int,
            valor: Int,
            unidad: String,
            cambio: (Int) -> Unit
        ) {

            val etiqueta =
                TextView(context).apply {

                    text =
                        "$titulo: $valor$unidad"

                    textSize = 14f

                    setTextColor(blanco)

                    setPadding(
                        0,
                        dp(context, 8),
                        0, 0
                    )
                }

            contenido.addView(etiqueta)

            val barra = SeekBar(context).apply {

                max = maximo - minimo

                progress = (
                        valor - minimo
                        ).coerceIn(0, max)

                progressTintList =
                    android.content.res.ColorStateList
                        .valueOf(acento)

                thumbTintList =
                    android.content.res.ColorStateList
                        .valueOf(acento)

                setOnSeekBarChangeListener(

                    object :
                        SeekBar.OnSeekBarChangeListener {

                        override fun onProgressChanged(
                            seekBar: SeekBar?,
                            progress: Int,
                            fromUser: Boolean
                        ) {

                            val v =
                                progress + minimo

                            etiqueta.text =
                                "$titulo: $v$unidad"

                            cambio(v)

                            muestra.invalidate()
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

            contenido.addView(barra)
        }

        control(
            "Grosor",
            1, 80, grosor, " px"
        ) {

            grosor = it
        }

        control(
            "Opacidad",
            1, 100, opacidad, "%"
        ) {

            opacidad = it
        }

        control(
            "Textura",
            0, 100, a.textura, "%"
        ) {

            a = a.copy(textura = it)
        }

        control(
            "Flujo",
            1, 100, a.flujo, "%"
        ) {

            a = a.copy(flujo = it)
        }

        control(
            "Dureza",
            0, 100, a.dureza, "%"
        ) {

            a = a.copy(dureza = it)
        }

        control(
            "Espaciado",
            5, 100, a.espacio, "%"
        ) {

            a = a.copy(espacio = it)
        }

        control(
            "Ángulo",
            0, 180, a.angulo, "°"
        ) {

            a = a.copy(angulo = it)
        }

        contenido.addView(

            Switch(context).apply {

                text = "Punta plana"

                setTextColor(blanco)

                isChecked = a.punta == "plana"

                setOnCheckedChangeListener {
                        _, valor ->

                    a = a.copy(

                        punta =
                            if (valor)

                                "plana"

                            else

                                "redonda"
                    )

                    muestra.invalidate()
                }
            }
        )

        val scroll = ScrollView(context).apply {

            addView(contenido)
        }

        AlertDialog.Builder(context)

            .setTitle("Configurar pincel")

            .setView(scroll)

            .setPositiveButton(
                "Aplicar y guardar"
            ) { _, _ ->

                val clave = codificar(p, a)

                lienzo.tipoPincel = clave

                lienzo.grosor = grosor.toFloat()

                lienzo.opacidad = opacidad

                lienzo.herramienta = "pincel"

                preferencias.edit()

                    .putString(
                        p.id, clave
                    )

                    .putInt(
                        "${p.id}_grosor",
                        grosor
                    )

                    .putInt(
                        "${p.id}_opacidad",
                        opacidad
                    )

                    .apply()

                actualizar()
            }

            .setNeutralButton(
                "Restablecer"
            ) { _, _ ->

                configurar(
                    context,
                    lienzo,
                    p,
                    actualizar,
                    true
                )
            }

            .setNegativeButton(
                "Cancelar", null
            )

            .show()
    }
}

// MOTOR DE PINCELES

internal class MotorPinceles {

    private val pintura = Paint(
        Paint.ANTI_ALIAS_FLAG or
                Paint.FILTER_BITMAP_FLAG
    )

    private val medida = PathMeasure()

    private val matriz = Matrix()

    private val posicion = FloatArray(2)

    private val limites = RectF()

    private val cache =
        LruCache<String, Bitmap>(24)

    // GENERAR TEXTURAS Y PUNTAS

    private fun punta(
        p: PerfilPincel,
        a: AjustePincel
    ): Bitmap {

        val clave =
            "${p.grano}_${a.textura}_${a.dureza}_${a.punta}"

        cache.get(clave)?.let {

            return it
        }

        val n = 64

        val pixeles = IntArray(n * n)

        val random = Random(
            738L + p.grano
        )

        for (y in 0 until n) {

            for (x in 0 until n) {

                val nx =
                    (x + 0.5f - n / 2f) /
                            (n / 2f)

                val ny =
                    (y + 0.5f - n / 2f) /
                            (n / 2f)

                val distancia =

                    if (a.punta == "plana")

                        max(abs(nx), abs(ny))

                    else

                        hypot(nx, ny)

                val borde = (

                        (1f - distancia) /

                                (1f - a.dureza / 100f)
                                    .coerceAtLeast(0.035f)

                        ).coerceIn(0f, 1f)

                val ruido = when (p.grano) {

                    1 -> random.nextFloat()
                        .pow(2)

                    2 -> (

                            sin(x * 2.5f) + 1f

                            ) / 2f * 0.7f +

                            random.nextFloat() * 0.3f

                    3 -> (

                            sin(x * 0.4f) *
                                    cos(y * 0.4f) + 1f

                            ) / 2f

                    else -> random.nextFloat()
                }

                val intensidad =
                    a.textura / 100f

                val textura =

                    1f - intensidad +

                            intensidad * ruido

                val alpha = (

                        borde * textura * 255f

                        ).roundToInt().coerceIn(0, 255)

                pixeles[y * n + x] =

                    Color.argb(
                        alpha,
                        255, 255, 255
                    )
            }
        }

        val bitmap = Bitmap.createBitmap(

            pixeles,

            n,

            n,

            Bitmap.Config.ARGB_8888
        )

        cache.put(clave, bitmap)

        return bitmap
    }

    // DIBUJAR PINCEL


    fun pintar(
        canvas: Canvas,
        t: Trazo
    ): Boolean {

        if (t.borrar || t.tipo != "pincel") {
            return false
        }

        if (t.puntos.isEmpty()) {
            return false
        }

        val p = Pinceles.perfil(t.pincel)
        val a = Pinceles.leer(t.pincel)

        val imagen = punta(p, a)

        val diametro = t.grosor.coerceAtLeast(0.5f)

        val espacio = (
                diametro * a.espacio / 100f
                ).coerceAtLeast(0.5f)

        val primero = t.puntos.first()

        // OPACIDAD REAL DEL TRAZO

        val alphaTrazo = (
                t.opacidad.coerceIn(0, 100) *
                        255f / 100f
                ).roundToInt()

        if (alphaTrazo == 0) return true

        t.camino.computeBounds(limites, true)

        if (t.puntos.size == 1) {

            limites.set(
                primero.x,
                primero.y,
                primero.x,
                primero.y
            )
        }

        limites.inset(
            -diametro,
            -diametro
        )

        val estado = if (alphaTrazo < 255) {

            canvas.saveLayerAlpha(
                limites,
                alphaTrazo
            )

        } else {

            canvas.save()
        }

        try {

            // BASE SOLIDA DEL PINCEL

            val base = Paint(Paint.ANTI_ALIAS_FLAG).apply {

                color = t.color or Color.BLACK

                alpha = 255

                style = Paint.Style.STROKE

                strokeCap = Paint.Cap.ROUND

                strokeJoin = Paint.Join.ROUND
            }

            val cobertura = when {

                p.id == "aerografo" -> 0.25f

                a.punta == "plana" -> 0.35f

                a.textura >= 70 -> 0.65f

                a.dureza < 50 -> 0.55f

                a.textura <= 8 &&
                        a.dureza >= 90 -> 0.98f

                else -> 0.85f
            }

            base.strokeWidth = (
                    diametro * cobertura
                    ).coerceAtLeast(0.5f)

            if (t.puntos.size == 1) {

                base.style = Paint.Style.FILL

                canvas.drawCircle(
                    primero.x,
                    primero.y,
                    base.strokeWidth / 2f,
                    base
                )

            } else {

                canvas.drawPath(
                    t.camino,
                    base
                )
            }

            // TEXTURA Y FORMA DE LA PUNTA

            pintura.reset()

            pintura.isAntiAlias = true

            pintura.isFilterBitmap = true

            pintura.colorFilter =
                PorterDuffColorFilter(
                    t.color or Color.BLACK,
                    PorterDuff.Mode.SRC_IN
                )

            pintura.alpha = if (
                a.textura <= 8 &&
                a.dureza >= 90
            ) {

                255

            } else {

                (
                        255f *
                                a.flujo / 100f *
                                (a.espacio / 100f * 3f)
                                    .coerceIn(0.1f, 1f)
                        ).roundToInt().coerceIn(1, 255)
            }

            fun sello(x: Float, y: Float) {

                val sx = diametro / imagen.width

                val sy = if (a.punta == "plana") {

                    sx * 0.38f

                } else {

                    sx
                }

                matriz.reset()

                matriz.setTranslate(
                    -imagen.width / 2f,
                    -imagen.height / 2f
                )

                matriz.postScale(sx, sy)

                matriz.postRotate(
                    a.angulo.toFloat()
                )

                matriz.postTranslate(x, y)

                canvas.drawBitmap(
                    imagen,
                    matriz,
                    pintura
                )
            }

            if (t.puntos.size == 1) {

                sello(
                    primero.x,
                    primero.y
                )

            } else {

                medida.setPath(
                    t.camino,
                    false
                )

                val largo = medida.length

                if (largo <= 0f) {

                    sello(
                        primero.x,
                        primero.y
                    )

                } else {

                    var d = 0f

                    val paso = max(
                        espacio,
                        largo / 12000f
                    )

                    while (d < largo) {

                        if (
                            medida.getPosTan(
                                d,
                                posicion,
                                null
                            )
                        ) {

                            sello(
                                posicion[0],
                                posicion[1]
                            )
                        }

                        d += paso
                    }

                    if (
                        medida.getPosTan(
                            largo,
                            posicion,
                            null
                        )
                    ) {

                        sello(
                            posicion[0],
                            posicion[1]
                        )
                    }
                }
            }

        } finally {

            canvas.restoreToCount(estado)
        }

        return true
    }
}
