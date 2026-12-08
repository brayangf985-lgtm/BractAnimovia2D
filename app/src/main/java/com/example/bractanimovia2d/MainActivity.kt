package com.example.bractanimovia2d

import android.os.Bundle
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.text.InputType
import android.util.AtomicFile
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.app.AlertDialog
import androidx.activity.enableEdgeToEdge
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.*

class MainActivity : AppCompatActivity() {

    private val fondo = Color.parseColor("#181C20")
    private val panel = Color.parseColor("#252B31")
    private val acero = Color.parseColor("#303840")
    private val principal = Color.parseColor("#426E69")
    private val blanco = Color.parseColor("#E8EAED")
    private val gris = Color.parseColor("#A5ADB5")
    private val acento = Color.parseColor("#A7C5BE")

    private lateinit var regreso: OnBackPressedCallback

    private var editorActual: Lienzo? = null
    private var proyectoActual: JSONObject? = null

    private val formatos = arrayOf(
        "YouTube (16:9)",
        "TikTok y Reels (9:16)",
        "Instagram (1:1)",
        "Publicación vertical (4:5)",
        "Cinematográfico (21:9)",
        "Personalizado"
    )

    private val fondos = arrayOf(
        "Blanco",
        "Negro",
        "Gris",
        "Crema",
        "Transparente"
    )

    private val coloresFondo = arrayOf(
        "#FFFFFF",
        "#000000",
        "#999999",
        "#F5E6CB",
        "#00000000"
    )

    // INICIO DE LA APLICACION

    override fun onCreate(savedInstanceState: Bundle?) {

        AppCompatDelegate.setDefaultNightMode(
            AppCompatDelegate.MODE_NIGHT_YES
        )

        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        regreso = object : OnBackPressedCallback(false) {

            override fun handleOnBackPressed() {

                if (editorActual != null) {
                    salirEditor()
                } else {
                    mostrarInicio()
                }
            }
        }

        onBackPressedDispatcher.addCallback(
            this, regreso
        )

        val id = savedInstanceState?.getString("proyecto")

        val lista = cargarProyectos()

        var encontrado: JSONObject? = null

        if (id != null) {

            for (i in 0 until lista.length()) {

                val p = lista.optJSONObject(i)

                if (p?.optString("id") == id) {

                    encontrado = p

                    break
                }
            }
        }

        mostrarInicio()

        encontrado?.let {
            abrirProyecto(it)
        }
    }

    override fun onPause() {

        guardarDibujo()

        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {

        guardarDibujo()

        proyectoActual?.let {

            outState.putString(
                "proyecto",
                it.optString("id")
            )
        }

        super.onSaveInstanceState(outState)
    }

    // PANTALLA PRINCIPAL

    private fun mostrarInicio() {

        regreso.isEnabled = false

        val c = nuevaPantalla()

        c.agregar(
            texto("BractAnimovia2D", 28, blanco, true)
        )

        c.agregar(
            texto("Crea. Dibuja. Anima.", 15, gris),
            4
        )

        val bienvenida = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            background = superficie(acero, 20)

            setPadding(
                dp(24), dp(28),
                dp(24), dp(28)
            )

            addView(
                texto(
                    "Dale vida a tus ideas",
                    25, blanco, true
                )
            )

            addView(
                texto(
                    "Tu espacio creativo de animación 2D.",
                    16, gris
                )
            )
        }

        c.agregar(bienvenida, 28)

        c.agregar(
            boton("+ Nuevo proyecto", principal) {
                crearProyecto()
            },
            24
        )

        c.agregar(
            texto("Mis proyectos", 22, blanco, true),
            30
        )

        val proyectos = cargarProyectos()

        if (proyectos.length() == 0) {

            c.agregar(

                texto(
                    "Todavía no tienes proyectos.\n\nCrea tu primera animación.",
                    15, gris
                ).apply {

                    gravity = Gravity.CENTER

                    background = superficie(panel, 16)

                    setPadding(
                        dp(16), dp(32),
                        dp(16), dp(32)
                    )
                },

                16
            )

        } else {

            for (i in proyectos.length() - 1 downTo 0) {

                val p = proyectos.optJSONObject(i)
                    ?: continue

                val tarjeta = LinearLayout(this).apply {

                    orientation = LinearLayout.VERTICAL

                    background = superficie(panel, 16)

                    setPadding(
                        dp(18), dp(18),
                        dp(18), dp(18)
                    )

                    addView(
                        texto(
                            p.optString("nombre"),
                            20, blanco, true
                        )
                    )

                    addView(
                        texto(
                            "${p.optInt("ancho")} × ${p.optInt("alto")} · ${p.optInt("fps")} FPS",
                            14, gris
                        )
                    )

                    addView(
                        texto(
                            p.optString("formato"),
                            13, gris
                        )
                    )

                    addView(
                        texto("Abrir editor ›", 14, acento)
                    )

                    setOnClickListener {
                        abrirProyecto(p)
                    }
                }

                c.agregar(tarjeta, 12)
            }
        }

        c.agregar(

            texto(
                "BractAnimovia2D · Versión 0.4.5",
                12, gris
            ).apply {

                gravity = Gravity.CENTER
            },

            35
        )
    }

    // CREAR PROYECTOS

    private fun crearProyecto() {

        regreso.isEnabled = true

        val c = nuevaPantalla()

        var formato = 0
        var calidadAlta = true
        var fps = 24
        var fondoElegido = 0

        c.agregar(
            boton("‹ Volver", panel) {
                mostrarInicio()
            }
        )

        c.agregar(
            texto("Nuevo proyecto", 27, blanco, true),
            20
        )

        c.agregar(
            texto("Nombre del proyecto", 15, gris),
            20
        )

        val nombre = campo("Mi primera animación")

        c.agregar(nombre, 8)

        val ancho = campo("1920", true)

        val alto = campo("1080", true)

        val bFormato = boton(formatos[0], panel) {}

        val bCalidad = boton("Full HD — 1080p", panel) {}

        fun actualizar() {

            val libre = formato == 5

            ancho.isEnabled = libre

            alto.isEnabled = libre

            bCalidad.isEnabled = !libre

            bCalidad.alpha =
                if (libre) 0.45f else 1f

            if (libre) return

            val m = when (formato) {

                0 -> if (calidadAlta)
                    intArrayOf(1920, 1080)
                else
                    intArrayOf(1280, 720)

                1 -> if (calidadAlta)
                    intArrayOf(1080, 1920)
                else
                    intArrayOf(720, 1280)

                2 -> if (calidadAlta)
                    intArrayOf(1080, 1080)
                else
                    intArrayOf(720, 720)

                3 -> if (calidadAlta)
                    intArrayOf(1080, 1350)
                else
                    intArrayOf(720, 900)

                else -> if (calidadAlta)
                    intArrayOf(1920, 824)
                else
                    intArrayOf(1280, 548)
            }

            ancho.setText(m[0].toString())

            alto.setText(m[1].toString())
        }

        bFormato.setOnClickListener {

            elegir("Formato del lienzo", formatos) {

                formato = it

                bFormato.text = formatos[it]

                actualizar()
            }
        }

        c.agregar(
            texto("Formato del lienzo", 15, gris),
            22
        )

        c.agregar(bFormato, 8)

        bCalidad.setOnClickListener {

            val opciones = arrayOf(
                "HD — 720p",
                "Full HD — 1080p"
            )

            elegir("Resolución", opciones) {

                calidadAlta = it == 1

                bCalidad.text = opciones[it]

                actualizar()
            }
        }

        c.agregar(
            texto("Calidad", 15, gris),
            20
        )

        c.agregar(bCalidad, 8)

        c.agregar(
            texto("Ancho en píxeles", 15, gris),
            20
        )

        c.agregar(ancho, 8)

        c.agregar(
            texto("Alto en píxeles", 15, gris),
            14
        )

        c.agregar(alto, 8)

        val bFps = boton("24 FPS", panel) {}

        bFps.setOnClickListener {

            val valores = intArrayOf(
                6, 8, 12, 15, 24, 30
            )

            elegir(
                "Velocidad de animación",
                valores.map {
                    "$it FPS"
                }.toTypedArray()
            ) {

                fps = valores[it]

                bFps.text = "$fps FPS"
            }
        }

        c.agregar(
            texto("Fotogramas por segundo", 15, gris),
            20
        )

        c.agregar(bFps, 8)

        val bFondo = boton("Blanco", panel) {}

        bFondo.setOnClickListener {

            elegir("Color de fondo", fondos) {

                fondoElegido = it

                bFondo.text = fondos[it]
            }
        }

        c.agregar(
            texto("Fondo del lienzo", 15, gris),
            20
        )

        c.agregar(bFondo, 8)

        actualizar()

        c.agregar(

            boton("Crear proyecto", principal) {

                val titulo =
                    nombre.text.toString().trim()

                val w =
                    ancho.text.toString().toIntOrNull()

                val h =
                    alto.text.toString().toIntOrNull()

                if (titulo.isBlank()) {

                    nombre.error = "Escribe un nombre"

                } else if (
                    w == null ||
                    h == null ||
                    w !in 64..1920 ||
                    h !in 64..1920
                ) {

                    aviso(
                        "Dimensiones entre 64 y 1920 píxeles."
                    )

                } else if (
                    w % 2 != 0 ||
                    h % 2 != 0
                ) {

                    aviso("Utiliza dimensiones pares.")

                } else {

                    val p = JSONObject().apply {

                        put(
                            "id",
                            UUID.randomUUID().toString()
                        )

                        put("nombre", titulo)

                        put("formato", formatos[formato])

                        put("ancho", w)

                        put("alto", h)

                        put("fps", fps)

                        put(
                            "fondo",
                            fondos[fondoElegido]
                        )

                        put(
                            "color",
                            coloresFondo[fondoElegido]
                        )
                    }

                    if (guardarProyecto(p)) {

                        abrirProyecto(p)
                    }
                }
            },

            30
        )
    }

    // EDITOR PRINCIPAL

    private fun abrirProyecto(p: JSONObject) {

        val lienzo: Lienzo

        try {

            lienzo = Lienzo(

                this,

                p.optInt("ancho", 1920),

                p.optInt("alto", 1080),

                Color.parseColor(
                    p.optString("color", "#FFFFFF")
                )
            )

            val archivo = archivoDibujo(p)

            if (
                archivo.baseFile.exists() ||
                File(
                    archivo.baseFile.path + ".bak"
                ).exists()
            ) {

                lienzo.cargar(

                    JSONArray(

                        String(
                            archivo.readFully(),
                            Charsets.UTF_8
                        )
                    )
                )
            }

        } catch (e: Exception) {

            aviso("No se pudo abrir el dibujo guardado.")

            return
        }

        proyectoActual = p

        editorActual = lienzo

        regreso.isEnabled = true

        val raiz = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setBackgroundColor(fondo)
        }

        setContentView(raiz)

        ajustarBarras(raiz)

        // ENCABEZADO

        val encabezado = fila().apply {

            setPadding(
                dp(8), dp(6),
                dp(8), dp(6)
            )
        }

        encabezado.addView(

            boton("‹", panel) {
                salirEditor()
            },

            LinearLayout.LayoutParams(
                dp(44), dp(48)
            )
        )

        val info = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setPadding(
                dp(10), 0,
                dp(6), 0
            )

            addView(

                texto(
                    p.optString("nombre"),
                    16, blanco, true
                ).apply {

                    maxLines = 1

                    ellipsize =
                        android.text.TextUtils.TruncateAt.END
                }
            )

            addView(

                texto(
                    "${p.optInt("ancho")} × ${p.optInt("alto")} · ${p.optInt("fps")} FPS",
                    12, gris
                )
            )
        }

        encabezado.addView(

            info,

            LinearLayout.LayoutParams(
                0, -2, 1f
            )
        )

        encabezado.addView(

            boton("Guardar", principal) {

                if (guardarDibujo()) {

                    aviso("Dibujo guardado")
                }
            }
        )


        encabezado.addView(
            boton("Capas", panel) {
                lienzo.abrirCapas()
            }
        )

        raiz.addView(encabezado)


        // BARRA DE HERRAMIENTAS

        val herramientas = fila().apply {

            setPadding(
                dp(8), 0,
                dp(8), dp(5)
            )
        }

        val estado = texto(
            "Pincel · Tinta digital",
            12, gris
        ).apply {

            setPadding(
                dp(10), 0,
                dp(10), dp(3)
            )

            maxLines = 1
        }

        val bPincel = botonIcono(
            "pincel",
            "Pincel",
            principal
        ) {}

        val bFiguras = botonIcono(
            "figuras",
            "Figuras",
            panel
        ) {}

        val bCubo = botonIcono(
            "cubo",
            "Cubo de pintura",
            panel
        ) {}

        val bSeleccionar = botonIcono("seleccion", "Seleccionar y mover", panel) {}

        val nombresFigura = arrayOf(
            "Línea recta",
            "Círculo",
            "Elipse",
            "Cuadrado",
            "Rectángulo",
            "Triángulo",
            "Pentágono",
            "Estrella"
        )

        val clavesFigura = arrayOf(
            "linea",
            "circulo",
            "elipse",
            "cuadrado",
            "rectangulo",
            "triangulo",
            "pentagono",
            "estrella"
        )

        // ACTUALIZAR HERRAMIENTA SELECCIONADA

        fun refrescar() {

            val elegido = if (lienzo.seleccionActiva()) bSeleccionar else when (lienzo.herramienta) {

                "pincel" -> bPincel

                "borrador" -> bPincel

                "mover" -> bSeleccionar

                "gota" -> null

                "cubo" -> bCubo

                else -> bFiguras
            }

            for (b in listOf(
                bPincel,
                bFiguras,
                bSeleccionar,
                bCubo
            )) {

                b.background = superficie(

                    if (b == elegido)
                        principal
                    else
                        panel,

                    12
                )
            }

            bPincel.setCompoundDrawables(null, iconoVisual(
                if (lienzo.herramienta == "borrador") "borrador" else "pincel"
            ), null, null)
            bPincel.contentDescription = "Pincel y borrador; mantener para opciones"
            bSeleccionar.setCompoundDrawables(null, iconoVisual(
                if (lienzo.herramienta == "mover") "mano" else "seleccion"
            ), null, null)

            estado.text = when (lienzo.herramienta) {

                "pincel" ->

                    "Pincel · " +
                            Pinceles.nombre(
                                lienzo.tipoPincel
                            )

                "borrador" ->

                    "Borrador"

                "mover" ->

                    "Mover lienzo"

                "gota" ->

                    "Mantén y arrastra para copiar color"

                "cubo" ->

                    "Cubo · toca una zona cerrada"

                else ->

                    nombresFigura[
                        clavesFigura.indexOf(
                            lienzo.herramienta
                        ).coerceAtLeast(0)
                    ] +

                            if (lienzo.relleno)

                                " · Relleno"

                            else

                                " · Contorno"
            }
        }

        // FIGURAS GEOMETRICAS

        bFiguras.setOnClickListener {
            val opciones = ArrayList<Triple<String, String, () -> Unit>>()
            for (i in clavesFigura.indices) {
                opciones.add(Triple(clavesFigura[i], nombresFigura[i], {
                    lienzo.herramienta = clavesFigura[i]
                    refrescar()
                }))
            }
            opciones.add(Triple(if (lienzo.relleno) "solido" else "contorno",
                if (lienzo.relleno) "Cambiar a contorno" else "Cambiar a relleno", {
                    lienzo.relleno = !lienzo.relleno
                    if (lienzo.herramienta !in clavesFigura || lienzo.herramienta == "linea")
                        lienzo.herramienta = "circulo"
                    refrescar()
                }))
            menuIconosCompacto(bFiguras, opciones)
        }

        // CUBO DE PINTURA

        bCubo.setOnClickListener {

            lienzo.herramienta = "cubo"

            refrescar()
        }

        // HERRAMIENTAS ADICIONALES

        val bMas = botonIcono("mas", "Más herramientas", panel) {

            elegir(

                "Más herramientas",

                arrayOf(
                    "Centrar y enderezar lienzo",
                    "Girar lienzo 90°",
                    "Limpiar dibujo",
                    "Ayuda de gestos"
                )

            ) {

                when (it) {

                    0 -> lienzo.restablecerVista()

                    1 -> lienzo.girarVista()

                    2 -> {

                        AlertDialog.Builder(this)

                            .setTitle("Limpiar dibujo")

                            .setMessage(
                                "Se eliminarán todos los trazos. Esta acción no se puede deshacer."
                            )

                            .setPositiveButton("Limpiar") {
                                    _, _ ->

                                lienzo.limpiar()
                            }

                            .setNegativeButton(
                                "Cancelar", null
                            )

                            .show()
                    }

                    3 -> {

                        AlertDialog.Builder(this)

                            .setTitle("Gestos del lienzo")

                            .setMessage(
                                "Dos dedos: ampliar, girar y desplazar.\n\n" +
                                        "Toque rápido con dos dedos: deshacer.\n\n" +
                                        "Tres dedos: rehacer.\n\n" +
                                        "Cuentagotas: mantén el dedo sobre el dibujo y suelta para copiar.\n\n" +
                                        "Cubo: toca una región cerrada."
                            )

                            .setPositiveButton(
                                "Entendido", null
                            )

                            .show()
                    }
                }
            }
        }

        val botones = listOf(

            botonIcono(
                "deshacer",
                "Deshacer",
                panel
            ) {

                lienzo.deshacer()
            },

            botonIcono(
                "rehacer",
                "Rehacer",
                panel
            ) {

                lienzo.rehacer()
            },

            bPincel,


            bFiguras,

            bCubo,


            bSeleccionar,


            bMas
        )

        bSeleccionar.setOnClickListener {
            val disponibles: List<Triple<String, String, () -> Unit>> = lienzo.opcionesSeleccion()
            if (disponibles.isNotEmpty()) {
                val opciones = ArrayList<Triple<String, String, () -> Unit>>()
                opciones.add(Triple("mano", "Mover lienzo", {
                    lienzo.herramienta = "mover"
                    refrescar()
                }))
                for (item in disponibles) {
                    opciones.add(Triple(item.first, item.second, {
                        item.third()
                        refrescar()
                    }))
                }
                menuIconosCompacto(bSeleccionar, opciones)
            }
        }

        for (b in botones) {

            herramientas.addView(

                b,

                LinearLayout.LayoutParams(
                    -2, dp(48)
                ).apply {

                    marginEnd = dp(6)
                }
            )
        }

        raiz.addView(
            scrollHorizontal(herramientas)
        )

        raiz.addView(estado)

        raiz.addView(

            lienzo,

            LinearLayout.LayoutParams(
                -1, 0, 1f
            )
        )

        // PALETA FLOTANTE: reutiliza la rueda cromática y los colores rápidos.
        val preferenciasPaleta = getSharedPreferences("paleta_rapida", MODE_PRIVATE)
        val recientes = preferenciasPaleta.getString("recientes", "").orEmpty()
            .split(",").mapNotNull { it.toIntOrNull() }.distinct().take(8).toMutableList()
        fun ponerColor(color: Int) {
            recientes.remove(color)
            recientes.add(0, color)
            if (recientes.size > 8) recientes.removeAt(recientes.lastIndex)
            preferenciasPaleta.edit().putString("recientes", recientes.joinToString(",")).apply()
            lienzo.colorPincel = color
            if (lienzo.herramienta in listOf("gota", "borrador", "mover"))
                lienzo.herramienta = "pincel"
            lienzo.invalidate()
            refrescar()
        }

        lienzo.alTomarColor = { color ->
            ponerColor(color)
            aviso(String.format("Color copiado: #%06X", color and 0xFFFFFF))
        }

        lienzo.alAbrirPaletaFlotante = {
            val opciones = ArrayList<Triple<String, String, () -> Unit>>()
            opciones.add(Triple("paleta", "Rueda de colores", {
                abrirPaleta(lienzo.colorPincel) { ponerColor(it) }
            }))
            opciones.add(Triple("gota", "Cuentagotas", {
                lienzo.herramienta = "gota"
                refrescar()
                lienzo.invalidate()
            }))
            val colores = intArrayOf(Color.BLACK, Color.WHITE, Color.GRAY,
                Color.parseColor("#795548"), Color.parseColor("#F1C29B"),
                Color.RED, Color.parseColor("#FF9800"), Color.YELLOW,
                Color.parseColor("#4CAF50"), Color.CYAN, Color.BLUE,
                Color.parseColor("#9C27B0"), Color.MAGENTA)
            for (color in (recientes + colores.toList()).distinct()) {
                opciones.add(Triple("color:" + color, String.format("Color #%06X", color and 0xFFFFFF), {
                    ponerColor(color)
                }))
            }
            menuIconosCompacto(lienzo, opciones, true)
        }

        // Ajustes flotantes: se crean únicamente al abrirlos.
        lienzo.alAbrirAjustesFlotantes = {
            val caja = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = superficie(panel, 12)
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            val muestra = object : View(this@MainActivity) {
                private val pintura = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    strokeCap = Paint.Cap.ROUND
                    style = Paint.Style.STROKE
                }
                private val camino = Path()
                override fun onDraw(canvas: Canvas) {
                    super.onDraw(canvas)
                    if (width <= 0 || height <= 0) return
                    canvas.drawColor(Color.WHITE)
                    camino.reset()
                    camino.moveTo(width*0.12f, height*0.60f)
                    camino.cubicTo(width*0.30f, height*0.05f, width*0.65f, height*0.95f, width*0.88f, height*0.40f)
                    pintura.color = lienzo.colorPincel
                    pintura.alpha = (lienzo.opacidad*255/100).coerceIn(0,255)
                    pintura.strokeWidth = (lienzo.grosor*resources.displayMetrics.density*0.65f)
                        .coerceIn(1f, height*0.65f)
                    canvas.drawPath(camino,pintura)
                }
            }
            val barraGrosor = control("Grosor", 1, 80, lienzo.grosor.roundToInt(), " px") {
                lienzo.grosor = it.toFloat()
                muestra.invalidate()
            }
            val barraOpacidad = control("Opacidad", 1, 100, lienzo.opacidad, "%") {
                lienzo.opacidad = it
                muestra.invalidate()
            }
            caja.addView(barraGrosor)
            caja.addView(barraOpacidad)
            caja.addView(muestra, LinearLayout.LayoutParams(-1, dp(72)))
            val cursor = Switch(this).apply {
                text = "Mostrar cursor"
                setTextColor(blanco)
                isChecked = lienzo.mostrarCursorPincel
                setOnCheckedChangeListener { _, activo ->
                    lienzo.mostrarCursorPincel = activo
                    lienzo.invalidate()
                }
            }
            caja.addView(cursor)
            caja.addView(boton("Restablecer", acero) {
                (barraGrosor.getChildAt(1) as SeekBar).progress = 7
                (barraOpacidad.getChildAt(1) as SeekBar).progress = 99
                cursor.isChecked = false
            })
            caja.addView(texto("Mantén el icono: ↑↓ grosor · ←→ opacidad", 11, gris))
            val contenido = ScrollView(this).apply { addView(caja) }
            val popup = PopupWindow(contenido, minOf(dp(260), lienzo.width.coerceAtLeast(1)),
                minOf(dp(320), raiz.height.coerceAtLeast(1)), true).apply {
                setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                isOutsideTouchable = true
                elevation = dp(8).toFloat()
            }
            popup.showAtLocation(lienzo, Gravity.CENTER, 0, 0)
        }

        fun abrirPinceles() {
            lienzo.herramienta = "pincel"
            refrescar()
            Pinceles.abrir(this@MainActivity, lienzo) { refrescar(); lienzo.invalidate() }
        }

        bPincel.setOnClickListener {
            lienzo.herramienta = if (lienzo.herramienta == "pincel") "borrador" else "pincel"
            refrescar()
        }
        bPincel.setOnLongClickListener {
            menuIconosCompacto(bPincel, listOf(
                Triple("pincel", "Pincel", { lienzo.herramienta = "pincel"; refrescar() }),
                Triple("borrador", "Borrador", { lienzo.herramienta = "borrador"; refrescar() }),
                Triple("ajustes_pincel", "Biblioteca de pinceles", { abrirPinceles() })
            ))
            true
        }

        refrescar()
    }

    // CONEXION CON LA NUEVA PALETA
    // RUEDA CROMATICA Y COLORES FAVORITOS

    private fun abrirPaleta(
        inicial: Int,
        accion: (Int) -> Unit
    ) {

        PaletaColor.abrir(

            this,

            inicial,

            accion
        )
    }

    // GUARDADO DE DIBUJOS

    private fun archivoDibujo(
        p: JSONObject
    ): AtomicFile {

        val carpeta = File(
            filesDir,
            "dibujos"
        )

        carpeta.mkdirs()

        return AtomicFile(

            File(
                carpeta,
                p.getString("id") + ".json"
            )
        )
    }

    private fun guardarDibujo(): Boolean {

        val l = editorActual ?: return true

        val p = proyectoActual ?: return true

        if (!l.modificado) return true

        return try {

            val datos = l.serializar()

                .toString()

                .toByteArray(Charsets.UTF_8)

            val archivo = archivoDibujo(p)

            val salida = archivo.startWrite()

            try {

                salida.write(datos)

                archivo.finishWrite(salida)

            } catch (e: Exception) {

                archivo.failWrite(salida)

                throw e
            }

            l.modificado = false

            true

        } catch (e: Exception) {

            aviso("No se pudo guardar el dibujo.")

            false
        }
    }

    private fun salirEditor() {

        if (!guardarDibujo()) return

        editorActual = null

        proyectoActual = null

        mostrarInicio()
    }

    private fun cargarProyectos(): JSONArray {

        return JSONArray(

            getSharedPreferences(
                "bract_proyectos",
                MODE_PRIVATE
            ).getString(
                "lista",
                "[]"
            ) ?: "[]"
        )
    }

    private fun guardarProyecto(
        p: JSONObject
    ): Boolean {

        val lista = cargarProyectos()

        lista.put(p)

        val ok = getSharedPreferences(

            "bract_proyectos",

            MODE_PRIVATE

        ).edit()

            .putString(
                "lista",
                lista.toString()
            )

            .commit()

        if (!ok) {

            aviso("No se pudo guardar el proyecto.")
        }

        return ok
    }

    // MENU DE OPCIONES

    private fun elegir(
        titulo: String,
        opciones: Array<String>,
        accion: (Int) -> Unit
    ) {

        AlertDialog.Builder(this)

            .setTitle(titulo)

            .setItems(opciones) {
                    _, i -> accion(i)
            }

            .setNegativeButton(
                "Cancelar", null
            )

            .show()
    }

    // ICONOS PERSONALIZADOS

    private fun iconoVisual(
        tipo: String
    ): android.graphics.drawable.BitmapDrawable {

        val imagen = Bitmap.createBitmap(

            dp(28),

            dp(28),

            Bitmap.Config.ARGB_8888
        )

        val c = Canvas(imagen)

        c.scale(
            imagen.width / 28f,
            imagen.height / 28f
        )

        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {

            color = blanco

            strokeWidth = 1.8f

            style = Paint.Style.STROKE

            strokeCap = Paint.Cap.ROUND

            strokeJoin = Paint.Join.ROUND
        }

        fun linea(vararg a: Float) {

            val r = Path()

            r.moveTo(a[0], a[1])

            for (i in 2 until a.size step 2) {

                r.lineTo(a[i], a[i + 1])
            }

            c.drawPath(r, p)
        }

        when (tipo) {
            "mas" -> {
                p.style = Paint.Style.FILL
                for (x in listOf(6f, 14f, 22f)) c.drawCircle(x, 14f, 1.8f, p)
            }
            "ajustes_pincel" -> {
                for (y in listOf(6f, 14f, 22f)) c.drawLine(3f, y, 25f, y, p)
                c.drawCircle(9f, 6f, 2.5f, p)
                c.drawCircle(19f, 14f, 2.5f, p)
                c.drawCircle(12f, 22f, 2.5f, p)
            }
            "seleccion" -> {
                p.pathEffect = DashPathEffect(floatArrayOf(3f, 2f), 0f)
                c.drawRect(4f, 4f, 24f, 24f, p)
                p.pathEffect = null
            }
            "lazo" -> {
                c.drawOval(4f, 3f, 24f, 20f, p)
                linea(12f, 20f, 8f, 25f, 15f, 25f)
            }
            "capa" -> {
                linea(3f, 10f, 14f, 4f, 25f, 10f, 14f, 16f, 3f, 10f)
                linea(3f, 16f, 14f, 22f, 25f, 16f)
            }
            "aplicar" -> linea(5f, 14f, 11f, 21f, 24f, 6f)
            "cancelar" -> { linea(6f, 6f, 22f, 22f); linea(22f, 6f, 6f, 22f) }
            "copiar" -> { c.drawRect(4f, 4f, 19f, 19f, p); linea(22f, 9f, 24f, 9f, 24f, 24f, 9f, 24f, 9f, 22f) }
            "cortar" -> {
                c.drawCircle(6f, 7f, 3f, p); c.drawCircle(6f, 21f, 3f, p)
                linea(9f, 8f, 24f, 23f); linea(9f, 20f, 24f, 5f)
            }
            "pegar" -> { c.drawRoundRect(5f, 5f, 23f, 26f, 2f, 2f, p); c.drawRect(10f, 2f, 18f, 8f, p); linea(9f, 14f, 19f, 14f); linea(9f, 19f, 19f, 19f) }
            "imagen", "referencia" -> {
                c.drawRect(3f, 4f, 25f, 24f, p)
                c.drawCircle(9f, 10f, 2f, p)
                linea(4f, 21f, 11f, 15f, 15f, 19f, 21f, 12f, 24f, 16f)
                if (tipo == "referencia") linea(18f, 4f, 25f, 11f)
            }
            "deshacer", "rehacer" -> {

                if (tipo == "rehacer") {

                    c.translate(28f, 0f)

                    c.scale(-1f, 1f)
                }

                linea(
                    10f, 4f,
                    3f, 11f,
                    10f, 18f
                )

                val r = Path().apply {

                    moveTo(3f, 11f)

                    lineTo(16f, 11f)

                    cubicTo(
                        27f, 11f,
                        27f, 24f,
                        15f, 24f
                    )
                }

                c.drawPath(r, p)
            }

            "pincel" -> {

                linea(
                    10f, 17f,
                    21f, 3f,
                    25f, 7f,
                    14f, 21f,
                    10f, 17f
                )

                val r = Path().apply {

                    moveTo(10f, 17f)

                    cubicTo(
                        4f, 15f,
                        7f, 23f,
                        2f, 25f
                    )

                    cubicTo(
                        11f, 28f,
                        17f, 23f,
                        10f, 17f
                    )
                }

                c.drawPath(r, p)
            }

            "borrador" -> {

                linea(
                    3f, 17f,
                    16f, 4f,
                    26f, 14f,
                    15f, 25f,
                    11f, 25f,
                    3f, 17f
                )

                linea(
                    9f, 11f,
                    20f, 22f
                )

                linea(
                    11f, 25f,
                    26f, 25f
                )
            }

            // ICONO DEL CUBO DE PINTURA

            "cubo" -> {

                val estado = c.save()

                c.rotate(
                    -38f,
                    12f, 13f
                )

                c.drawRoundRect(
                    5f, 9f,
                    19f, 23f,
                    2f, 2f,
                    p
                )

                c.drawArc(
                    7f, 1f,
                    17f, 14f,
                    180f, 180f,
                    false,
                    p
                )

                c.drawLine(
                    5f, 9f,
                    19f, 9f,
                    p
                )

                c.restoreToCount(estado)

                val gota = Path().apply {

                    moveTo(23f, 14f)

                    cubicTo(
                        20f, 18f,
                        19f, 20f,
                        19f, 22f
                    )

                    cubicTo(
                        19f, 27f,
                        27f, 27f,
                        27f, 22f
                    )

                    cubicTo(
                        27f, 20f,
                        25f, 17f,
                        23f, 14f
                    )

                    close()
                }

                p.style = Paint.Style.FILL

                p.color = acento

                c.drawPath(gota, p)
            }

            "contorno" -> {

                c.drawCircle(
                    14f, 14f,
                    10f, p
                )
            }

            "solido" -> {

                p.style = Paint.Style.FILL

                c.drawCircle(
                    14f, 14f,
                    10f, p
                )
            }

            // ICONO DE LA PALETA

            "paleta" -> {

                val r = Path().apply {

                    moveTo(14f, 2f)

                    cubicTo(
                        1f, 2f,
                        0f, 23f,
                        12f, 26f
                    )

                    cubicTo(
                        22f, 29f,
                        25f, 22f,
                        19f, 20f
                    )

                    cubicTo(
                        15f, 18f,
                        18f, 15f,
                        22f, 15f
                    )

                    cubicTo(
                        31f, 15f,
                        26f, 2f,
                        14f, 2f
                    )

                    close()
                }

                c.drawPath(r, p)

                p.style = Paint.Style.FILL

                c.drawCircle(
                    8f, 9f, 2f, p
                )

                c.drawCircle(
                    14f, 6f, 2f, p
                )

                c.drawCircle(
                    20f, 9f, 2f, p
                )

                c.drawCircle(
                    6f, 16f, 2f, p
                )
            }

            "figuras" -> {

                c.drawRect(
                    3f, 3f,
                    15f, 15f,
                    p
                )

                c.drawCircle(
                    19f, 19f,
                    7f, p
                )
            }

            "circulo" -> {

                c.drawCircle(
                    14f, 14f,
                    10f, p
                )
            }

            "elipse" -> {

                c.drawOval(
                    2f, 7f,
                    26f, 21f,
                    p
                )
            }

            "cuadrado" -> {

                c.drawRect(
                    4f, 4f,
                    24f, 24f,
                    p
                )
            }

            "rectangulo" -> {

                c.drawRect(
                    2f, 7f,
                    26f, 21f,
                    p
                )
            }

            "triangulo" -> {

                linea(
                    14f, 3f,
                    26f, 24f,
                    2f, 24f,
                    14f, 3f
                )
            }

            "linea" -> {

                c.drawLine(
                    4f, 24f,
                    24f, 4f,
                    p
                )
            }

            "pentagono", "estrella" -> {

                val r = Path()

                val n =

                    if (tipo == "estrella")
                        10
                    else
                        5

                for (i in 0 until n) {

                    val a =
                        -PI / 2 + 2 * PI * i / n

                    val radio =

                        if (
                            tipo == "estrella" &&
                            i % 2 == 1
                        ) 5f else 12f

                    val x =

                        14f +
                                cos(a).toFloat() * radio

                    val y =

                        14f +
                                sin(a).toFloat() * radio

                    if (i == 0) {

                        r.moveTo(x, y)

                    } else {

                        r.lineTo(x, y)
                    }
                }

                r.close()

                c.drawPath(r, p)
            }

            // CUENTAGOTAS

            "gota" -> {

                linea(
                    4f, 24f,
                    7f, 17f,
                    18f, 6f,
                    23f, 11f,
                    12f, 22f,
                    4f, 24f
                )

                c.drawCircle(
                    22f, 6f,
                    4f, p
                )
            }

            // MANO PARA MOVER

            "mano" -> {

                val r = Path().apply {

                    moveTo(8f, 24f)

                    lineTo(3f, 16f)

                    quadTo(3f, 12f, 7f, 15f)

                    lineTo(10f, 18f)

                    lineTo(10f, 5f)

                    quadTo(12f, 1f, 14f, 5f)

                    lineTo(14f, 13f)

                    lineTo(15f, 3f)

                    quadTo(18f, 1f, 18f, 5f)

                    lineTo(18f, 13f)

                    lineTo(20f, 7f)

                    quadTo(23f, 5f, 23f, 9f)

                    lineTo(23f, 15f)

                    lineTo(24f, 12f)

                    quadTo(27f, 11f, 26f, 17f)

                    lineTo(23f, 24f)

                    quadTo(15f, 29f, 8f, 24f)

                    close()
                }

                c.drawPath(r, p)
            }
        }

        return android.graphics.drawable.BitmapDrawable(

            resources,

            imagen

        ).apply {

            setBounds(
                0, 0,
                dp(28), dp(28)
            )
        }
    }

    private fun menuIconosCompacto(ancla: View, opciones: List<Triple<String, String, () -> Unit>>, flotante: Boolean = false) {
        if (opciones.isEmpty()) return
        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = superficie(panel, 12)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val contenido = if (flotante) ScrollView(this).apply { addView(caja) } else caja
        val columnas = (resources.displayMetrics.widthPixels / dp(54)).coerceIn(1, 5)
        val filas = if (flotante) opciones.count { !it.first.startsWith("color:") }.let { (it+columnas-1)/columnas } +
                opciones.count { it.first.startsWith("color:") }.let { (it+columnas-1)/columnas } else 0
        val alto = if (flotante) minOf(dp(8+52*filas), ancla.rootView.height.coerceAtLeast(1)) else -2
        val popup = PopupWindow(contenido, -2, alto, true).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = dp(8).toFloat()
        }
        val grupos = if (flotante) opciones.filterNot { it.first.startsWith("color:") }.chunked(columnas) +
                opciones.filter { it.first.startsWith("color:") }.chunked(columnas)
        else opciones.chunked(columnas)
        for (grupo in grupos) {
            val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((icono, nombre, accion) in grupo) {
                val b = if (icono.startsWith("color:")) {
                    boton("", acero) { popup.dismiss(); accion() }.apply {
                        contentDescription = nombre
                        tooltipText = nombre
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(icono.substringAfter(":").toInt())
                            setStroke(dp(2), gris)
                        }
                    }
                } else botonIcono(icono, nombre, acero) { popup.dismiss(); accion() }
                fila.addView(b, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                })
            }
            caja.addView(fila)
        }
        if (flotante) popup.showAtLocation(ancla, Gravity.CENTER, 0, 0)
        else popup.showAsDropDown(ancla)
    }

    // BOTONES CON ICONOS

    private fun botonIcono(
        tipo: String,
        nombre: String,
        color: Int,
        conTexto: Boolean = false,
        accion: () -> Unit
    ): Button {

        return boton(

            if (conTexto)
                nombre
            else
                "",

            color,

            accion

        ).apply {

            contentDescription = nombre

            tooltipText = nombre

            minimumWidth = dp(48)

            gravity = Gravity.CENTER

            setPadding(
                dp(10), dp(5),
                dp(10), dp(5)
            )

            if (conTexto) {

                compoundDrawablePadding = dp(5)

                setCompoundDrawables(

                    iconoVisual(tipo),

                    null,

                    null,

                    null
                )

            } else {

                setCompoundDrawables(

                    null,

                    iconoVisual(tipo),

                    null,

                    null
                )
            }
        }
    }

    // MENU VISUAL DE FIGURAS

    private fun menuVisual(
        titulo: String,
        nombres: Array<String>,
        claves: Array<String>,
        accion: (Int) -> Unit
    ) {

        val contenido = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setPadding(
                dp(12), dp(8),
                dp(12), dp(8)
            )
        }

        val scroll = ScrollView(this).apply {

            addView(contenido)
        }

        val dialogo = AlertDialog.Builder(this)

            .setTitle(titulo)

            .setView(scroll)

            .setNegativeButton(
                "Cancelar", null
            )

            .create()

        var renglon = fila()

        for (i in nombres.indices) {

            if (i % 2 == 0) {

                renglon = fila()

                contenido.addView(

                    renglon,

                    LinearLayout.LayoutParams(
                        -1, -2
                    )
                )
            }

            val tarjeta = LinearLayout(this).apply {

                orientation = LinearLayout.VERTICAL

                gravity = Gravity.CENTER

                background = superficie(acero, 12)

                setPadding(
                    dp(8), dp(8),
                    dp(8), dp(8)
                )

                isFocusable = true

                contentDescription = nombres[i]
            }

            val imagen = ImageView(this).apply {

                setImageDrawable(
                    iconoVisual(claves[i])
                )

                scaleType =
                    ImageView.ScaleType.FIT_CENTER
            }

            tarjeta.addView(

                imagen,

                LinearLayout.LayoutParams(
                    dp(42), dp(42)
                )
            )

            tarjeta.addView(

                texto(
                    nombres[i],
                    14, blanco, true
                ).apply {

                    gravity = Gravity.CENTER
                }
            )

            tarjeta.setOnClickListener {

                accion(i)

                dialogo.dismiss()
            }

            renglon.addView(

                tarjeta,

                LinearLayout.LayoutParams(
                    0, -2, 1f
                ).apply {

                    setMargins(
                        dp(4), dp(4),
                        dp(4), dp(4)
                    )
                }
            )
        }

        dialogo.show()
    }

    // CONTROLES DESLIZANTES

    private fun control(
        nombre: String,
        minimo: Int,
        maximo: Int,
        inicial: Int,
        unidad: String,
        cambiar: (Int) -> Unit
    ): LinearLayout {

        val c = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL
        }

        val etiqueta = texto(

            "$nombre: $inicial$unidad",

            12, blanco
        )

        val b = SeekBar(this).apply {

            max = maximo - minimo

            progress =

                (inicial - minimo)
                    .coerceIn(0, max)

            progressTintList =

                ColorStateList.valueOf(acento)

            thumbTintList =

                ColorStateList.valueOf(acento)

            setOnSeekBarChangeListener(

                object :
                    SeekBar.OnSeekBarChangeListener {

                    override fun onProgressChanged(
                        seekBar: SeekBar?,
                        progress: Int,
                        fromUser: Boolean
                    ) {

                        val v = progress + minimo

                        etiqueta.text =
                            "$nombre: $v$unidad"

                        cambiar(v)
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

        c.addView(etiqueta)

        c.addView(b)

        return c
    }

    // COMPONENTES GENERALES

    private fun nuevaPantalla(): LinearLayout {

        val pantalla = ScrollView(this).apply {

            setBackgroundColor(fondo)

            isFillViewport = true
        }

        val c = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setPadding(
                dp(24), dp(24),
                dp(24), dp(32)
            )
        }

        pantalla.addView(c)

        setContentView(pantalla)

        ajustarBarras(pantalla)

        return c
    }

    private fun ajustarBarras(vista: View) {

        ViewCompat.setOnApplyWindowInsetsListener(
            vista
        ) { v, insets ->

            val b = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )

            v.setPadding(

                b.left,

                b.top,

                b.right,

                b.bottom
            )

            insets
        }

        WindowCompat.getInsetsController(
            window, vista
        ).apply {

            isAppearanceLightStatusBars = false

            isAppearanceLightNavigationBars = false
        }

        ViewCompat.requestApplyInsets(vista)
    }

    private fun fila() = LinearLayout(this).apply {

        orientation = LinearLayout.HORIZONTAL

        gravity = Gravity.CENTER_VERTICAL
    }

    private fun scrollHorizontal(
        vista: View
    ) = HorizontalScrollView(this).apply {

        isHorizontalScrollBarEnabled = false

        addView(vista)
    }

    private fun texto(
        mensaje: String,
        tamano: Int,
        color: Int,
        negrita: Boolean = false
    ) = TextView(this).apply {

        text = mensaje

        textSize = tamano.toFloat()

        setTextColor(color)

        if (negrita) {

            setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
            )
        }
    }

    private fun campo(
        valor: String,
        numerico: Boolean = false
    ) = EditText(this).apply {

        setText(valor)

        textSize = 16f

        setTextColor(blanco)

        setHintTextColor(gris)

        setSingleLine(true)

        background = superficie(panel, 12)

        setPadding(
            dp(16), dp(14),
            dp(16), dp(14)
        )

        inputType =

            if (numerico)

                InputType.TYPE_CLASS_NUMBER

            else

                InputType.TYPE_CLASS_TEXT
    }

    private fun boton(
        nombre: String,
        color: Int,
        accion: () -> Unit
    ) = Button(this).apply {

        text = nombre

        textSize = 14f

        setTextColor(blanco)

        isAllCaps = false

        backgroundTintList = null

        background = superficie(color, 12)

        minimumHeight = dp(48)

        minimumWidth = 0

        setPadding(
            dp(12), dp(6),
            dp(12), dp(6)
        )

        setOnClickListener {

            accion()
        }
    }

    private fun superficie(
        color: Int,
        radio: Int
    ) = GradientDrawable().apply {

        setColor(color)

        cornerRadius = dp(radio).toFloat()
    }

    private fun LinearLayout.agregar(
        vista: View,
        margen: Int = 0
    ) {

        addView(

            vista,

            LinearLayout.LayoutParams(
                -1, -2
            ).apply {

                topMargin = dp(margen)
            }
        )
    }

    private fun aviso(mensaje: String) {

        Toast.makeText(

            this,

            mensaje,

            Toast.LENGTH_SHORT

        ).show()
    }

    private fun dp(valor: Int): Int {

        return (

                valor *
                        resources.displayMetrics.density

                ).roundToInt()
    }
}



