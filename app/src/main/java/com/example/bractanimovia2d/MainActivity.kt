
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

        val bBorrar = botonIcono(
            "borrador",
            "Borrador",
            panel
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

        val bGota = botonIcono(
            "gota",
            "Cuentagotas",
            panel
        ) {}

        val bMover = botonIcono(
            "mano",
            "Mover",
            panel,
            true
        ) {}

        val bRelleno = botonIcono(
            "contorno",
            "Contorno",
            panel,
            true
        ) {}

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

            val elegido = when (lienzo.herramienta) {

                "pincel" -> bPincel

                "borrador" -> bBorrar

                "mover" -> bMover

                "gota" -> bGota

                "cubo" -> bCubo

                else -> bFiguras
            }

            for (b in listOf(
                bPincel,
                bBorrar,
                bFiguras,
                bMover,
                bGota,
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

            bRelleno.text =

                if (lienzo.relleno)

                    "Relleno"

                else

                    "Contorno"

            bRelleno.setCompoundDrawables(

                iconoVisual(

                    if (lienzo.relleno)

                        "solido"

                    else

                        "contorno"
                ),

                null,
                null,
                null
            )

            bRelleno.background = superficie(

                if (lienzo.relleno)

                    principal

                else

                    panel,

                12
            )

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

        // BORRADOR

        bBorrar.setOnClickListener {

            lienzo.herramienta = "borrador"

            refrescar()
        }

        // FIGURAS GEOMETRICAS

        bFiguras.setOnClickListener {

            menuVisual(
                "Figuras geométricas",
                nombresFigura,
                clavesFigura
            ) {

                lienzo.herramienta =
                    clavesFigura[it]

                refrescar()
            }
        }

        // CUBO DE PINTURA

        bCubo.setOnClickListener {

            lienzo.herramienta = "cubo"

            refrescar()
        }

        // CUENTAGOTAS CON LUPA

        bGota.setOnClickListener {

            lienzo.herramienta = "gota"

            refrescar()
        }

        // MOVER LIENZO

        bMover.setOnClickListener {

            lienzo.herramienta = "mover"

            refrescar()
        }

        // CONTORNO Y RELLENO

        bRelleno.setOnClickListener {

            lienzo.relleno = !lienzo.relleno

            if (
                lienzo.herramienta !in clavesFigura ||
                lienzo.herramienta == "linea"
            ) {

                lienzo.herramienta = "circulo"
            }

            refrescar()
        }

        // HERRAMIENTAS ADICIONALES

        val bMas = boton("Más ⋯", panel) {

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

            bBorrar,

            bFiguras,

            bCubo,

            bGota,

            bMover,

            bRelleno,

            bMas
        )

        val bSeleccionar = boton("Seleccionar", panel) {
            lienzo.seleccionarCapa()
        }

        for (b in listOf(bSeleccionar) + botones) {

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

        // CONTROLES INFERIORES

        val controles = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setBackgroundColor(panel)

            setPadding(
                dp(10), dp(4),
                dp(10), dp(6)
            )
        }

        val filaColor = fila()

        // MUESTRA DEL COLOR ACTUAL

        val muestra = View(this).apply {

            background = superficie(
                lienzo.colorPincel,
                8
            )

            contentDescription =
                "Abrir paleta circular"
        }

        filaColor.addView(

            muestra,

            LinearLayout.LayoutParams(
                dp(36), dp(36)
            ).apply {

                marginEnd = dp(8)
            }
        )

        // APLICAR COLOR

        fun ponerColor(color: Int) {

            lienzo.colorPincel = color

            if (
                lienzo.herramienta in listOf(
                    "gota",
                    "borrador",
                    "mover"
                )
            ) {

                lienzo.herramienta = "pincel"
            }

            muestra.background =
                superficie(color, 8)

            refrescar()
        }

        // NUEVA PALETA CIRCULAR

        muestra.setOnClickListener {

            abrirPaleta(
                lienzo.colorPincel
            ) {

                ponerColor(it)
            }
        }

        // COPIAR COLOR CON CUENTAGOTAS

        lienzo.alTomarColor = {

            ponerColor(it)

            aviso(

                String.format(
                    "Color copiado: #%06X",
                    it and 0xFFFFFF
                )
            )
        }

        // COLORES RAPIDOS

        val paleta = fila()

        val colores = intArrayOf(

            Color.BLACK,

            Color.WHITE,

            Color.GRAY,

            Color.parseColor("#795548"),

            Color.parseColor("#F1C29B"),

            Color.RED,

            Color.parseColor("#FF9800"),

            Color.YELLOW,

            Color.parseColor("#4CAF50"),

            Color.CYAN,

            Color.BLUE,

            Color.parseColor("#9C27B0"),

            Color.MAGENTA
        )

        for (color in colores) {

            val v = View(this).apply {

                background = GradientDrawable().apply {

                    shape = GradientDrawable.OVAL

                    setColor(color)

                    setStroke(dp(1), gris)
                }

                contentDescription =

                    String.format(
                        "Color #%06X",
                        color and 0xFFFFFF
                    )

                setOnClickListener {

                    ponerColor(color)
                }
            }

            paleta.addView(

                v,

                LinearLayout.LayoutParams(
                    dp(36), dp(36)
                ).apply {

                    marginEnd = dp(6)
                }
            )
        }

        filaColor.addView(

            scrollHorizontal(paleta),

            LinearLayout.LayoutParams(
                0, dp(46), 1f
            )
        )

        // BOTON PARA ABRIR LA PALETA CIRCULAR

        filaColor.addView(

            botonIcono(
                "paleta",
                "Paleta",
                principal,
                true
            ) {

                abrirPaleta(
                    lienzo.colorPincel
                ) {

                    ponerColor(it)
                }
            }
        )

        controles.addView(filaColor)

        // AJUSTES DE PINCELES

        val ajustes = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL
        }

        val barraGrosor = control(

            "Grosor",

            1, 80,

            lienzo.grosor.roundToInt(),

            " px"

        ) {

            lienzo.grosor = it.toFloat()
        }

        val barraOpacidad = control(

            "Opacidad",

            1, 100,

            lienzo.opacidad,

            "%"

        ) {

            lienzo.opacidad = it
        }

        ajustes.addView(barraGrosor)

        ajustes.addView(barraOpacidad)

        // BIBLIOTECA VISUAL DE 20 PINCELES

        bPincel.setOnClickListener {

            lienzo.herramienta = "pincel"

            refrescar()

            Pinceles.abrir(

                this@MainActivity,

                lienzo

            ) {

                val controlGrosor =

                    barraGrosor.getChildAt(1)
                            as SeekBar

                val controlOpacidad =

                    barraOpacidad.getChildAt(1)
                            as SeekBar

                controlGrosor.progress =

                    (lienzo.grosor.roundToInt() - 1)
                        .coerceIn(0, 79)

                controlOpacidad.progress =

                    (lienzo.opacidad - 1)
                        .coerceIn(0, 99)

                refrescar()
            }
        }

        controles.addView(ajustes)

        // OCULTAR Y MOSTRAR AJUSTES

        val bAjustes = boton(
            "Ocultar ajustes ▴",
            acero
        ) {}

        bAjustes.setOnClickListener {

            val visible =

                ajustes.visibility == View.VISIBLE

            ajustes.visibility =

                if (visible)

                    View.GONE

                else

                    View.VISIBLE

            bAjustes.text =

                if (visible)

                    "Ajustes de pincel ▾"

                else

                    "Ocultar ajustes ▴"
        }

        controles.addView(

            bAjustes,

            LinearLayout.LayoutParams(
                -1, dp(48)
            )
        )

        if (
            resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        ) {

            ajustes.visibility = View.GONE

            bAjustes.text = "Ajustes de pincel ▾"
        }

        raiz.addView(controles)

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
