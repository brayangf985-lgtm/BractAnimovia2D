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
    val punta: String,
    val inicio: Int = 100,
    val finalTrazo: Int = 100,
    val longitudAfinado: Int = 25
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
    ).map { perfil ->
        // Predeterminados firmes: la transparencia y el grano se activan manualmente.
        perfil.copy(opacidad = 100, flujo = 100, textura = 0,
            dureza = 100, espacio = 8)
    }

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

        val id = MotorSimetria.base(clave).substringBefore("|")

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
            a.punta,
            a.inicio,
            a.finalTrazo,
            a.longitudAfinado
        ).joinToString("|")
    }

    fun leer(clave: String): AjustePincel {

        val p = perfil(clave)

        val partes = MotorSimetria.base(clave).split("|")

        if (partes.size != 7 && partes.size != 10) {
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
                "redonda",

            partes.getOrNull(7)?.toIntOrNull()?.coerceIn(5, 100) ?: 100,
            partes.getOrNull(8)?.toIntOrNull()?.coerceIn(5, 100) ?: 100,
            partes.getOrNull(9)?.toIntOrNull()?.coerceIn(5, 50) ?: 25
        )
    }

    // Caché acotada: las imágenes no guardan referencias a Activity ni al lienzo.
    private val iconos = LruCache<String, Bitmap>(20)
    private data class ClaveMuestra(
        val id: String, val ajuste: AjustePincel, val grosor: Int, val opacidad: Int
    )
    private val muestras = LruCache<ClaveMuestra, Bitmap>(20)
    private val renderizador = java.util.concurrent.Executors.newSingleThreadExecutor { tarea ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            tarea.run()
        }, "Bract-Muestras").apply { isDaemon = true }
    }

    private fun iconoEnCache(p: PerfilPincel): Bitmap =
        iconos.get(p.id) ?: crearIcono(p).also { iconos.put(p.id, it) }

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
                "bract_pinceles_firmes_v2",
                Context.MODE_PRIVATE
            )

        // Migración única: todos los pinceles empiezan opacos.
        // Los cambios manuales posteriores se conservan.
        if (!preferencias.getBoolean("opacidad_100_v3", false)) {
            val editor = preferencias.edit()
            for (p in biblioteca) {
                val clave = preferencias.getString(p.id, p.id) ?: p.id
                editor.putInt("${p.id}_opacidad", 100)
                editor.putString(p.id, codificar(p, leer(clave).copy(flujo = 100)))
            }
            val activo = perfil(lienzo.tipoPincel)
            lienzo.tipoPincel = codificar(activo, leer(lienzo.tipoPincel).copy(flujo = 100))
            lienzo.opacidad = 100
            editor.putBoolean("opacidad_100_v3", true).apply()
            actualizar()
        }

        val pendientes = mutableListOf<Pair<ClaveMuestra, ImageView>>()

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

        SonidosPinceles.agregarControles(context, contenido)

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
                        iconoEnCache(p)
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

                    val claveMuestra = ClaveMuestra(p.id, ajuste, grosor, opacidad)
                    val existente = muestras.get(claveMuestra)
                    if (existente != null) setImageBitmap(existente)
                    else pendientes.add(claveMuestra to this)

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
        // Mostrar primero; únicamente los trazos ausentes se calculan fuera de la UI.
        if (pendientes.isNotEmpty()) {
            val ui = android.os.Handler(android.os.Looper.getMainLooper())
            val cancelado = java.util.concurrent.atomic.AtomicBoolean(false)
            val tarea = renderizador.submit {
                val motor = MotorPinceles()
                for ((clave, vista) in pendientes) {
                    if (cancelado.get()) break
                    val imagen = muestras.get(clave) ?: runCatching {
                        imagenMuestra(motor, perfil(clave.id), clave.ajuste, clave.grosor, clave.opacidad)
                    }.getOrNull()?.also { muestras.put(clave, it) }
                    if (imagen != null && !cancelado.get()) ui.post {
                        if (!cancelado.get() && dialogo.isShowing) vista.setImageBitmap(imagen)
                    }
                }
            }
            dialogo.setOnDismissListener {
                cancelado.set(true)
                tarea.cancel(false)
            }
        }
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
                "bract_pinceles_firmes_v2",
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

                setImageBitmap(iconoEnCache(p))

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
            private var imagen: Bitmap? = null
            private var claveAnterior: List<Any>? = null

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

                if (width <= 0 || height <= 0) return
                val clave = listOf(width, height, a, grosor, opacidad, color)
                if (clave != claveAnterior) {
                    val bitmap = imagen?.takeIf { it.width == width && it.height == height }
                        ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.TRANSPARENT)
                    dibujarMuestra(Canvas(bitmap), width, height, motor, p, a,
                        grosor.toFloat(), opacidad, color)
                    imagen = bitmap
                    claveAnterior = clave
                }
                imagen?.let { canvas.drawBitmap(it, 0f, 0f, null) }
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
            "Grosor inicial",
            5, 100, a.inicio, "%"
        ) {
            a = a.copy(inicio = it)
        }

        control(
            "Grosor final",
            5, 100, a.finalTrazo, "%"
        ) {
            a = a.copy(finalTrazo = it)
        }

        control(
            "Longitud del afinado",
            5, 50, a.longitudAfinado, "%"
        ) {
            a = a.copy(longitudAfinado = it)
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



