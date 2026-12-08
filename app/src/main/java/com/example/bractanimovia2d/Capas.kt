package com.example.bractanimovia2d

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.*

// MODELO DE CAPA

internal class CapaDibujo(
    val id: String,
    var nombre: String,
    private val ancho: Int,
    private val alto: Int,
    bitmapInicial: Bitmap? = null
) {
    constructor(id: String, nombre: String, bitmap: Bitmap) :
            this(id, nombre, bitmap.width, bitmap.height, bitmap)

    var visible = true
    var bloqueada = false
    var opacidad = 100
    val transformacion = TransformacionCapa(ancho, alto)
    private var raster: Bitmap? = bitmapInicial
    private var superficieRaster: Canvas? = bitmapInicial?.let { Canvas(it) }
    // Las capas vacías no asignan 8 MiB de píxeles ni un Canvas.
    val bitmapSiExiste: Bitmap? get() = raster
    val bytesRaster: Long get() = raster?.allocationByteCount?.toLong() ?: 0L
    val bitmap: Bitmap
        get() {
            raster?.let { return it }
            val b = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            raster = b
            superficieRaster = c
            return b
        }
    val canvas: Canvas
        get() = superficieRaster ?: Canvas(bitmap).also { superficieRaster = it }
    val trazos = ArrayList<Trazo>()
    val repetidos = ArrayList<Trazo>()

    // Soltar referencias sin reciclar imágenes que el RenderThread podría seguir usando.
    fun soltarRaster() { superficieRaster = null; raster = null }
    // Solo para documentos privados que nunca se presentaron en pantalla.
    fun reciclarRasterPrivado() {
        val b = raster
        soltarRaster()
        if (b != null && !b.isRecycled) b.recycle()
    }
}

// ADMINISTRADOR DE CAPAS

internal class CapasDibujo(
    val ancho: Int,
    val alto: Int,
    val colorFondo: Int = Color.WHITE
) {

    private val lista = ArrayList<CapaDibujo>()

    val capas: List<CapaDibujo>
        get() = lista

    companion object { const val LIMITE_CAPAS = 32 }
    val maximo: Int get() = LIMITE_CAPAS

    private var indice = 0

    val activa: CapaDibujo
        get() = lista[indice]

    init {

        lista.add(
            crear("Capa 1")
        )
    }

    private fun crear(
        nombre: String,
        id: String = UUID.randomUUID().toString(),
        bitmap: Bitmap? = null
    ): CapaDibujo {

        return CapaDibujo(id, nombre, ancho, alto, bitmap)
    }

    // SELECCIONAR CAPA

    fun seleccionar(capa: CapaDibujo) {

        val i = lista.indexOf(capa)

        if (i >= 0) {

            indice = i
        }
    }

    // CREAR NUEVA CAPA

    fun nueva(): Boolean {

        if (lista.size >= maximo) return false

        var numero = 1

        while (
            lista.any {
                it.nombre == "Capa $numero"
            }
        ) {

            numero++
        }

        val capa = try {

            crear("Capa $numero")

        } catch (_: OutOfMemoryError) {

            return false
        }

        lista.add(indice + 1, capa)

        indice++

        return true
    }

    // DUPLICAR CAPA Y TRANSFORMACION

    fun duplicar(): Boolean {

        if (lista.size >= maximo) return false

        val original = activa

        val copia = try {

            crear(original.nombre + " copia")

        } catch (_: OutOfMemoryError) {

            return false
        }

        copia.visible = true

        copia.bloqueada = false

        copia.opacidad = original.opacidad

        copia.transformacion.cargar(
            original.transformacion.serializar()
        )

        try {
            original.bitmapSiExiste?.let { copia.canvas.drawBitmap(it, 0f, 0f, null) }
        } catch (_: OutOfMemoryError) { return false }

        for (t in original.trazos) {

            val nuevo = Trazo(
                t.color,
                t.grosor,
                t.opacidad,
                t.borrar,
                t.tipo,
                t.pincel,
                t.relleno
            )

            for (p in t.puntos) {

                nuevo.agregar(
                    p.x,
                    p.y
                )
            }

            copia.trazos.add(nuevo)
        }

        lista.add(indice + 1, copia)

        indice++

        return true
    }

    // CAMBIAR ORDEN DE CAPAS

    fun mover(direccion: Int): Boolean {

        val destino = indice + direccion

        if (destino !in lista.indices) {

            return false
        }

        val capa = lista.removeAt(indice)

        lista.add(destino, capa)

        indice = destino

        return true
    }

    /** Actualiza la pila y la selección sin reemplazar los documentos raster. */
    fun aplicarOrden(estado: EstadoOrdenCapas): Boolean {
        val ordenadas = ordenarCapasPorId(lista, estado.ids, CapaDibujo::id) ?: return false
        val activaNueva = estado.ids.indexOf(estado.activa)
        if (activaNueva < 0) return false
        lista.clear()
        lista.addAll(ordenadas)
        indice = activaNueva
        return true
    }

    // ELIMINAR CAPA

    fun eliminar(): Boolean {

        if (lista.size <= 1) return false

        if (activa.bloqueada) return false

        lista.removeAt(indice)

        indice = indice.coerceIn(
            0,
            lista.lastIndex
        )

        return true
    }

    // GUARDADO COMPLETO DE CAPAS

    fun serializar(): JSONArray {

        val datos = JSONArray()

        for (capa in lista) {

            val trazos = JSONArray()

            for (t in capa.trazos) {

                trazos.put(
                    t.serializar()
                )
            }

            datos.put(

                JSONObject().apply {

                    put("id", capa.id)

                    put("nombre", capa.nombre)

                    put("visible", capa.visible)

                    put(
                        "bloqueada",
                        capa.bloqueada
                    )

                    put(
                        "opacidad",
                        capa.opacidad
                    )

                    put(
                        "transformacion",
                        capa.transformacion.serializar()
                    )

                    put("trazos", trazos)
                }
            )
        }

        return JSONArray().put(

            JSONObject().apply {

                put("bract_capas", 1)

                put("activa", activa.id)

                put("capas", datos)
            }
        )
    }

    // RECUPERAR TRAZOS

    private fun cargarTrazos(
        capa: CapaDibujo,
        datos: JSONArray
    ) {

        for (i in 0 until datos.length()) {

            val o = datos.getJSONObject(i)

            val t = Trazo(
                o.getInt("color"),

                o.getDouble("grosor")
                    .toFloat(),

                o.getInt("opacidad"),

                o.getBoolean("borrar"),

                o.optString(
                    "tipo",
                    "pincel"
                ),

                o.optString(
                    "pincel",
                    "tinta"
                ),

                o.optBoolean(
                    "relleno",
                    false
                )
            )

            val pts = o.getJSONArray("puntos")

            var j = 0

            while (j + 1 < pts.length()) {

                t.agregar(

                    pts.getDouble(j)
                        .toFloat(),

                    pts.getDouble(j + 1)
                        .toFloat()
                )

                j += 2
            }

            capa.trazos.add(t)
        }
    }

    // RECUPERAR PROYECTO

    fun cargar(datos: JSONArray) {

        val primero =
            datos.optJSONObject(0)

        val nuevas = ArrayList<CapaDibujo>()
        if (primero == null || !primero.has("bract_capas")) {
            val capa = crear("Capa 1")
            cargarTrazos(capa, datos)
            nuevas.add(capa)
        } else {
            require(primero.getInt("bract_capas") == 1)
            val datosCapas = primero.getJSONArray("capas")
            require(datosCapas.length() in 1..maximo)
            for (i in 0 until datosCapas.length()) {
                val o = datosCapas.getJSONObject(i)
                val capa = crear(o.optString("nombre", "Capa ${i + 1}"),
                    o.optString("id", UUID.randomUUID().toString()))
                capa.visible = o.optBoolean("visible", true)
                capa.bloqueada = o.optBoolean("bloqueada", false)
                capa.opacidad = o.optInt("opacidad", 100).coerceIn(0, 100)
                capa.transformacion.cargar(o.optJSONObject("transformacion"))
                cargarTrazos(capa, o.getJSONArray("trazos"))
                nuevas.add(capa)
            }
        }
        val nuevaActiva = nuevas.indexOfFirst { it.id == primero?.optString("activa") }.coerceAtLeast(0)
        lista.clear()
        lista.addAll(nuevas)
        indice = nuevaActiva
    }
}

// PANEL VISUAL DE CAPAS

internal object PanelCapas {

    private val fondo =
        Color.parseColor("#181C20")

    private val panel =
        Color.parseColor("#303840")

    private val principal =
        Color.parseColor("#426E69")

    private val blanco =
        Color.parseColor("#E8EAED")

    private val gris =
        Color.parseColor("#A5ADB5")

    private val acento =
        Color.parseColor("#A7C5BE")

    private val dorado =
        Color.parseColor("#E8C376")

    private fun dp(
        c: Context,
        n: Int
    ): Int {

        return (
                n * c.resources
                    .displayMetrics.density
                ).roundToInt()
    }

    private fun superficie(
        c: Context,
        color: Int
    ) = GradientDrawable().apply {

        setColor(color)

        cornerRadius =
            dp(c, 9).toFloat()
    }

    private fun fila(
        c: Context
    ) = LinearLayout(c).apply {

        orientation =
            LinearLayout.HORIZONTAL

        gravity =
            Gravity.CENTER_VERTICAL
    }

    private fun boton(
        c: Context,
        nombre: String
    ) = Button(c).apply {

        text = nombre

        textSize = 12f

        isAllCaps = false

        setTextColor(blanco)

        backgroundTintList = null

        background =
            superficie(c, panel)

        minimumWidth = 0

        minimumHeight = 0

        setPadding(
            dp(c, 5),
            0,
            dp(c, 5),
            0
        )
    }

    private fun texto(
        c: Context,
        nombre: String,
        tamano: Float
    ) = TextView(c).apply {

        text = nombre

        textSize = tamano

        setTextColor(blanco)
    }

    // ICONOS DE VISIBILIDAD Y BLOQUEO

    fun iconoCapa(
        context: Context,
        esOjo: Boolean,
        activo: Boolean
    ): ImageButton {

        val imagen = Bitmap.createBitmap(

            dp(context, 28),

            dp(context, 28),

            Bitmap.Config.ARGB_8888
        )

        val canvas = Canvas(imagen)

        canvas.scale(

            imagen.width / 28f,

            imagen.height / 28f
        )

        val p = Paint(
            Paint.ANTI_ALIAS_FLAG
        ).apply {

            color = when {

                esOjo && !activo ->
                    gris

                !esOjo && activo ->
                    dorado

                else ->
                    blanco
            }

            style =
                Paint.Style.STROKE

            strokeWidth = 2f

            strokeCap =
                Paint.Cap.ROUND

            strokeJoin =
                Paint.Join.ROUND
        }

        if (esOjo) {

            val camino = Path()

            if (activo) {

                // OJO ABIERTO

                camino.moveTo(
                    2f, 14f
                )

                camino.quadTo(
                    14f, 0f,
                    26f, 14f
                )

                camino.quadTo(
                    14f, 28f,
                    2f, 14f
                )

                camino.close()

                canvas.drawPath(
                    camino, p
                )

                canvas.drawCircle(
                    14f, 14f, 4.5f, p
                )

            } else {

                // OJO CERRADO

                camino.moveTo(
                    3f, 11f
                )

                camino.quadTo(
                    14f, 23f,
                    25f, 11f
                )

                canvas.drawPath(
                    camino, p
                )

                canvas.drawLine(
                    7f, 15f,
                    4f, 19f, p
                )

                canvas.drawLine(
                    14f, 17f,
                    14f, 22f, p
                )

                canvas.drawLine(
                    21f, 15f,
                    24f, 19f, p
                )
            }

        } else {

            // CUERPO DEL CANDADO

            canvas.drawRoundRect(
                5f, 12f,
                23f, 25f,
                3f, 3f, p
            )

            val arco = Path()

            arco.moveTo(
                9f, 12f
            )

            arco.lineTo(
                9f, 7f
            )

            arco.cubicTo(
                9f, 0f,
                19f, 0f,
                19f, 7f
            )

            if (activo) {

                // CERRADO

                arco.lineTo(
                    19f, 12f
                )

            } else {

                // ABIERTO

                arco.lineTo(
                    19f, 8f
                )
            }

            canvas.drawPath(
                arco, p
            )

            p.style =
                Paint.Style.FILL

            canvas.drawCircle(
                14f, 17f,
                1.7f, p
            )

            p.style =
                Paint.Style.STROKE

            canvas.drawLine(
                14f, 18f,
                14f, 21f, p
            )
        }

        return ImageButton(context).apply {

            setImageBitmap(imagen)

            scaleType =
                ImageView.ScaleType.CENTER

            backgroundTintList = null

            background =
                superficie(
                    context,
                    panel
                )

            setPadding(
                0, 0, 0, 0
            )

            contentDescription = when {

                esOjo && activo ->
                    "Ocultar capa"

                esOjo && !activo ->
                    "Mostrar capa"

                activo ->
                    "Desbloquear capa"

                else ->
                    "Bloquear capa"
            }

            tooltipText =
                contentDescription
        }
    }

    // ABRIR PANEL

    fun abrir(
        context: Context,
        modelo: CapasDibujo,
        cambio: () -> Unit
    ) {

        val contenido =
            LinearLayout(context).apply {

                orientation =
                    LinearLayout.VERTICAL

                setBackgroundColor(fondo)

                setPadding(

                    dp(context, 12),

                    dp(context, 10),

                    dp(context, 12),

                    dp(context, 12)
                )
            }

        fun aviso(mensaje: String) {

            Toast.makeText(
                context,
                mensaje,
                Toast.LENGTH_SHORT
            ).show()
        }

        val cantidad =
            texto(context, "", 13f)

        contenido.addView(cantidad)

        val bNueva = boton(

            context,

            "+ Nueva capa"

        ).apply {

            background =
                superficie(
                    context,
                    principal
                )
        }

        contenido.addView(

            bNueva,

            LinearLayout.LayoutParams(

                -1,

                dp(context, 46)
            )
        )

        val listaVisual =
            LinearLayout(context).apply {

                orientation =
                    LinearLayout.VERTICAL
            }

        contenido.addView(listaVisual)

        // BOTONES DE ADMINISTRACION

        val bSubir =
            boton(context, "↑ Subir")

        val bBajar =
            boton(context, "↓ Bajar")

        val bNombre =
            boton(context, "Renombrar")

        val bCopia =
            boton(context, "Duplicar")

        val bEliminar =
            boton(context, "Eliminar")

        val fila1 = fila(context)

        val fila2 = fila(context)

        fun agregarBoton(
            fila: LinearLayout,
            b: Button
        ) {

            fila.addView(

                b,

                LinearLayout.LayoutParams(

                    0,

                    dp(context, 44),

                    1f

                ).apply {

                    setMargins(

                        dp(context, 2),

                        dp(context, 3),

                        dp(context, 2),

                        dp(context, 3)
                    )
                }
            )
        }

        agregarBoton(fila1, bSubir)

        agregarBoton(fila1, bBajar)

        agregarBoton(fila1, bNombre)

        agregarBoton(fila2, bCopia)

        agregarBoton(fila2, bEliminar)

        contenido.addView(fila1)

        contenido.addView(fila2)

        contenido.addView(

            texto(

                context,

                "Selecciona la capa que deseas editar. " +
                        "El borrador y el historial afectan " +
                        "solamente a la capa activa.",

                12f

            ).apply {

                setTextColor(gris)

                setPadding(
                    0,
                    dp(context, 8),
                    0,
                    0
                )
            }
        )

        fun estadoCapa(
            capa: CapaDibujo
        ): String {

            return "${capa.opacidad}%" +

                    if (capa == modelo.activa)
                        " · Activa"
                    else
                        ""
        }

        // ACTUALIZAR LISTA DE CAPAS

        fun actualizarPanel() {

            listaVisual.removeAllViews()

            cantidad.text =
                "${modelo.capas.size} / " +
                        "${modelo.maximo} capas"

            for (
            capa in modelo.capas.asReversed()
            ) {

                val tarjeta =
                    fila(context).apply {

                        background =
                            superficie(

                                context,

                                if (
                                    capa == modelo.activa
                                )
                                    principal
                                else
                                    panel
                            )

                        setPadding(

                            dp(context, 6),

                            dp(context, 6),

                            dp(context, 6),

                            dp(context, 6)
                        )
                    }

                // MINIATURA

                val miniatura =
                    ImageView(context).apply {

                        setImageBitmap(
                            capa.bitmapSiExiste
                        )

                        scaleType =
                            ImageView.ScaleType.FIT_CENTER

                        setBackgroundColor(
                            Color.LTGRAY
                        )
                    }

                tarjeta.addView(

                    miniatura,

                    LinearLayout.LayoutParams(

                        dp(context, 55),

                        dp(context, 55)
                    )
                )

                val info =
                    LinearLayout(context).apply {

                        orientation =
                            LinearLayout.VERTICAL

                        setPadding(

                            dp(context, 8),

                            0,

                            dp(context, 4),

                            0
                        )
                    }

                info.addView(

                    texto(

                        context,

                        capa.nombre,

                        14f

                    ).apply {

                        maxLines = 2
                    }
                )

                val detalle = texto(

                    context,

                    estadoCapa(capa),

                    11f
                )

                info.addView(detalle)
                val opacidadFila = SeekBar(context).apply {
                    max = 100; progress = capa.opacidad
                    minimumHeight = dp(context, 40)
                    progressTintList = ColorStateList.valueOf(acento)
                    thumbTintList = ColorStateList.valueOf(acento)
                    contentDescription = "Opacidad de ${capa.nombre}"
                    setOnTouchListener { v, e ->
                        when (e.actionMasked) {
                            android.view.MotionEvent.ACTION_DOWN -> v.parent?.requestDisallowInterceptTouchEvent(true)
                            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> v.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        false
                    }
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar: SeekBar?, valor: Int, usuario: Boolean) {
                            if (usuario) { capa.opacidad = valor; detalle.text = estadoCapa(capa); cambio() }
                        }
                        override fun onStartTrackingTouch(bar: SeekBar?) {}
                        override fun onStopTrackingTouch(bar: SeekBar?) { actualizarPanel() }
                    })
                }
                info.addView(opacidadFila)

                tarjeta.addView(

                    info,

                    LinearLayout.LayoutParams(
                        0, -2, 1f
                    )
                )

                // OJO ABIERTO O CERRADO

                val bVisible =
                    iconoCapa(

                        context,

                        true,

                        capa.visible
                    )

                // CANDADO ABIERTO O CERRADO

                val bBloqueo =
                    iconoCapa(

                        context,

                        false,

                        capa.bloqueada
                    )

                tarjeta.addView(

                    bVisible,

                    LinearLayout.LayoutParams(

                        dp(context, 48),

                        dp(context, 44)
                    )
                )

                tarjeta.addView(

                    bBloqueo,

                    LinearLayout.LayoutParams(

                        dp(context, 48),

                        dp(context, 44)

                    ).apply {

                        marginStart =
                            dp(context, 4)
                    }
                )

                // SELECCIONAR CAPA

                tarjeta.setOnClickListener {

                    modelo.seleccionar(capa)

                    cambio()

                    actualizarPanel()
                }

                // MOSTRAR U OCULTAR

                bVisible.setOnClickListener {

                    capa.visible =
                        !capa.visible

                    cambio()

                    actualizarPanel()
                }

                // BLOQUEAR O DESBLOQUEAR

                bBloqueo.setOnClickListener {

                    capa.bloqueada =
                        !capa.bloqueada

                    cambio()

                    actualizarPanel()
                }

                listaVisual.addView(

                    tarjeta,

                    LinearLayout.LayoutParams(

                        -1,

                        -2

                    ).apply {

                        topMargin =
                            dp(context, 6)
                    }
                )
            }

            val activa = modelo.activa

            val i =
                modelo.capas.indexOf(activa)

            bSubir.isEnabled =
                i < modelo.capas.lastIndex

            bBajar.isEnabled =
                i > 0

            bEliminar.isEnabled =
                modelo.capas.size > 1 &&
                        !activa.bloqueada

            bNueva.isEnabled =
                modelo.capas.size <
                        modelo.maximo

            bCopia.isEnabled =
                bNueva.isEnabled

        }

        fun notificar() {

            cambio()

            actualizarPanel()
        }

        // AGREGAR CAPA

        bNueva.setOnClickListener {

            if (modelo.nueva()) {

                notificar()

            } else {

                aviso(
                    "No se pudo crear otra capa"
                )
            }
        }

        // DUPLICAR CAPA

        bCopia.setOnClickListener {

            if (modelo.duplicar()) {

                notificar()

            } else {

                aviso(
                    "No se pudo duplicar la capa"
                )
            }
        }

        // SUBIR CAPA

        bSubir.setOnClickListener {

            if (modelo.mover(1)) {

                notificar()
            }
        }

        // BAJAR CAPA

        bBajar.setOnClickListener {

            if (modelo.mover(-1)) {

                notificar()
            }
        }

        // RENOMBRAR CAPA

        bNombre.setOnClickListener {

            val capa = modelo.activa

            val entrada =
                EditText(context).apply {

                    setText(capa.nombre)

                    setSingleLine(true)

                    selectAll()
                }

            AlertDialog.Builder(context)

                .setTitle("Renombrar capa")

                .setView(entrada)

                .setPositiveButton("Guardar") {
                        _, _ ->

                    val nombre =
                        entrada.text
                            .toString()
                            .trim()

                    if (nombre.isNotBlank()) {

                        capa.nombre =
                            nombre.take(60)

                        notificar()
                    }
                }

                .setNegativeButton(
                    "Cancelar",
                    null
                )

                .show()
        }

        // ELIMINAR CAPA

        bEliminar.setOnClickListener {

            AlertDialog.Builder(context)

                .setTitle("Eliminar capa")

                .setMessage(

                    "¿Eliminar ${modelo.activa.nombre}? " +
                            "Esta acción no se puede deshacer."
                )

                .setPositiveButton("Eliminar") {
                        _, _ ->

                    if (modelo.eliminar()) {

                        notificar()
                    }
                }

                .setNegativeButton(
                    "Cancelar",
                    null
                )

                .show()
        }

        actualizarPanel()

        val scroll =
            ScrollView(context).apply {

                addView(contenido)
            }

        AlertDialog.Builder(context)

            .setTitle("Capas")

            .setView(scroll)

            .setPositiveButton(
                "Cerrar",
                null
            )

            .show()
    }
}