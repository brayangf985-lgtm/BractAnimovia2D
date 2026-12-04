
package com.example.bractanimovia2d

import android.graphics.*
import android.view.MotionEvent
import org.json.JSONObject
import kotlin.math.*

internal class TransformacionCapa(
    private val ancho: Int,
    private val alto: Int
) {

    var x = 0f
    var y = 0f

    var escalaX = 1f
    var escalaY = 1f

    var giro = 0f

    var espejoX = false
    var espejoY = false

    fun matriz(): Matrix {

        return Matrix().apply {

            setTranslate(
                -ancho / 2f,
                -alto / 2f
            )

            postScale(
                escalaX * (if (espejoX) -1f else 1f),
                escalaY * (if (espejoY) -1f else 1f)
            )

            postRotate(giro)

            postTranslate(
                ancho / 2f + x,
                alto / 2f + y
            )
        }
    }

    fun aLocal(punto: FloatArray) {

        val inversa = Matrix()

        if (matriz().invert(inversa)) {
            inversa.mapPoints(punto)
        }
    }

    fun restablecer() {

        x = 0f
        y = 0f

        escalaX = 1f
        escalaY = 1f

        giro = 0f

        espejoX = false
        espejoY = false
    }

    fun serializar(): JSONObject {

        return JSONObject().apply {

            put("x", x.toDouble())
            put("y", y.toDouble())

            put("escalaX", escalaX.toDouble())
            put("escalaY", escalaY.toDouble())

            put("giro", giro.toDouble())

            put("espejoX", espejoX)
            put("espejoY", espejoY)
        }
    }

    fun cargar(o: JSONObject?) {

        restablecer()

        if (o == null) return

        x = o.optDouble("x", 0.0).toFloat()
        y = o.optDouble("y", 0.0).toFloat()

        val anterior = o.optDouble(
            "escala", 1.0
        )

        escalaX = o.optDouble(
            "escalaX", anterior
        ).toFloat().coerceIn(0.05f, 10f)

        escalaY = o.optDouble(
            "escalaY", anterior
        ).toFloat().coerceIn(0.05f, 10f)

        giro = o.optDouble(
            "giro", 0.0
        ).toFloat()

        espejoX = o.optBoolean(
            "espejoX", false
        )

        espejoY = o.optBoolean(
            "espejoY", false
        )
    }
}

// CONTROL DIRECTO SOBRE EL LIENZO

internal class ControlTransformacion private constructor(

    private val limites: RectF,

    private val estado: TransformacionCapa,

    private val densidad: Float,

    private val cambio: () -> Unit

) {

    private val azul =
        Color.parseColor("#229BD7")

    private val pintura = Paint(
        Paint.ANTI_ALIAS_FLAG
    )

    private val marco = Path()

    private val combinado = Matrix()

    private val inicioInverso = Matrix()

    private val centro = FloatArray(2)

    private val ancla = FloatArray(2)

    private val anclaDocumento =
        FloatArray(2)

    private var inicio =
        JSONObject()

    private var inicioX = 0f
    private var inicioY = 0f

    private var escalaInicialX = 1f
    private var escalaInicialY = 1f

    private var giroInicial = 0f

    private var anguloInicial = 0f

    private var localInicialX = 0f
    private var localInicialY = 0f

    private var modo = -1

    private var dedo = -1

    private val manejadores = floatArrayOf(

        limites.left,
        limites.top,

        limites.centerX(),
        limites.top,

        limites.right,
        limites.top,

        limites.right,
        limites.centerY(),

        limites.right,
        limites.bottom,

        limites.centerX(),
        limites.bottom,

        limites.left,
        limites.bottom,

        limites.left,
        limites.centerY()
    )

    private val pantalla =
        FloatArray(16)

    private val rotacion =
        FloatArray(2)

    private fun actualizarMarco(
        vista: Matrix
    ) {

        combinado.setConcat(
            vista,
            estado.matriz()
        )

        manejadores.copyInto(pantalla)

        combinado.mapPoints(pantalla)

        val cx = pantalla[2]
        val cy = pantalla[3]

        val dx =
            pantalla[2] - pantalla[10]

        val dy =
            pantalla[3] - pantalla[11]

        val d = hypot(
            dx, dy
        ).coerceAtLeast(0.001f)

        rotacion[0] =
            cx + dx / d * 30f * densidad

        rotacion[1] =
            cy + dy / d * 30f * densidad
    }

    fun dibujar(
        canvas: Canvas,
        vista: Matrix
    ) {

        actualizarMarco(vista)

        marco.reset()

        marco.moveTo(
            pantalla[0],
            pantalla[1]
        )

        for (i in intArrayOf(4, 8, 12)) {

            marco.lineTo(
                pantalla[i],
                pantalla[i + 1]
            )
        }

        marco.close()

        pintura.style =
            Paint.Style.STROKE

        pintura.strokeWidth =
            1.5f * densidad

        pintura.color = azul

        pintura.pathEffect =
            DashPathEffect(

                floatArrayOf(
                    5f * densidad,
                    3f * densidad
                ),

                0f
            )

        canvas.drawPath(
            marco, pintura
        )

        pintura.pathEffect = null

        canvas.drawLine(

            pantalla[2],
            pantalla[3],

            rotacion[0],
            rotacion[1],

            pintura
        )

        val r = 4.5f * densidad

        // OCHO CONTROLES DE TAMANO

        for (
        i in pantalla.indices step 2
        ) {

            val px = pantalla[i]
            val py = pantalla[i + 1]

            pintura.style =
                Paint.Style.FILL

            pintura.color = Color.WHITE

            canvas.drawRect(
                px - r,
                py - r,
                px + r,
                py + r,
                pintura
            )

            pintura.style =
                Paint.Style.STROKE

            pintura.color = azul

            canvas.drawRect(
                px - r,
                py - r,
                px + r,
                py + r,
                pintura
            )
        }

        // CONTROL DE ROTACION

        pintura.style = Paint.Style.FILL
        pintura.color = azul

        canvas.drawCircle(

            rotacion[0],
            rotacion[1],

            10f * densidad,

            pintura
        )

        pintura.color = Color.WHITE
        pintura.style = Paint.Style.STROKE

        pintura.strokeWidth =
            1.5f * densidad

        val radio = 4.5f * densidad

        canvas.drawArc(

            rotacion[0] - radio,
            rotacion[1] - radio,

            rotacion[0] + radio,
            rotacion[1] + radio,

            -90f,
            285f,

            false,
            pintura
        )
    }

    private fun documento(

        x: Float,
        y: Float,
        vista: Matrix

    ): FloatArray {

        val p = floatArrayOf(x, y)

        val inversa = Matrix()

        if (vista.invert(inversa)) {
            inversa.mapPoints(p)
        }

        return p
    }

    private fun comenzar(

        x: Float,
        y: Float,
        vista: Matrix

    ): Boolean {

        actualizarMarco(vista)

        val alcance = 22f * densidad

        modo = -1

        if (

            hypot(
                x - rotacion[0],
                y - rotacion[1]
            ) <= alcance

        ) {

            modo = 8

        } else {

            var mejor = alcance

            for (i in 0..7) {

                val d = hypot(

                    x - pantalla[i * 2],

                    y - pantalla[i * 2 + 1]
                )

                if (d <= mejor) {

                    mejor = d
                    modo = i
                }
            }
        }

        val p = documento(
            x, y, vista
        )

        estado.matriz().invert(
            inicioInverso
        )

        val local = p.copyOf()

        inicioInverso.mapPoints(local)

        if (modo == -1) {

            if (
                limites.contains(
                    local[0], local[1]
                )
            ) {

                modo = 9

            } else {

                return false
            }
        }

        inicio = estado.serializar()

        inicioX = p[0]
        inicioY = p[1]

        escalaInicialX = estado.escalaX
        escalaInicialY = estado.escalaY

        giroInicial = estado.giro

        localInicialX = local[0]
        localInicialY = local[1]

        centro[0] = limites.centerX()
        centro[1] = limites.centerY()

        estado.matriz().mapPoints(
            centro
        )

        anguloInicial = atan2(

            p[1] - centro[1],

            p[0] - centro[0]
        )

        if (modo in 0..7) {

            // ANCLA OPUESTA AL CONTROL

            val opuesto =
                (modo + 4) % 8

            ancla[0] =
                manejadores[opuesto * 2]

            ancla[1] =
                manejadores[opuesto * 2 + 1]

        } else {

            ancla[0] =
                limites.centerX()

            ancla[1] =
                limites.centerY()
        }

        ancla.copyInto(
            anclaDocumento
        )

        estado.matriz().mapPoints(
            anclaDocumento
        )

        return true
    }

    private fun conservarAncla() {

        val p = ancla.copyOf()

        estado.matriz().mapPoints(p)

        estado.x +=
            anclaDocumento[0] - p[0]

        estado.y +=
            anclaDocumento[1] - p[1]
    }

    private fun transformar(

        x: Float,
        y: Float,
        vista: Matrix

    ) {

        if (modo == -1) return

        val p = documento(
            x, y, vista
        )

        estado.cargar(inicio)

        when (modo) {

            // MOVER

            9 -> {

                estado.x +=
                    p[0] - inicioX

                estado.y +=
                    p[1] - inicioY
            }

            // ROTAR LIBREMENTE

            8 -> {

                val a = atan2(

                    p[1] - centro[1],

                    p[0] - centro[0]
                )

                val diferencia =
                    a - anguloInicial

                estado.giro = (

                        giroInicial +

                                Math.toDegrees(
                                    diferencia.toDouble()
                                ).toFloat()

                        ) % 360f

                conservarAncla()
            }

            // ESTIRAR HORIZONTALMENTE

            3, 7 -> {

                inicioInverso.mapPoints(p)

                val base =
                    localInicialX - ancla[0]

                if (abs(base) > 0.001f) {

                    val factor =
                        (p[0] - ancla[0]) /
                                base

                    estado.escalaX = (

                            escalaInicialX *
                                    factor

                            ).coerceIn(0.05f, 10f)
                }

                conservarAncla()
            }

            // ESTIRAR VERTICALMENTE

            1, 5 -> {

                inicioInverso.mapPoints(p)

                val base =
                    localInicialY - ancla[1]

                if (abs(base) > 0.001f) {

                    val factor =
                        (p[1] - ancla[1]) /
                                base

                    estado.escalaY = (

                            escalaInicialY *
                                    factor

                            ).coerceIn(0.05f, 10f)
                }

                conservarAncla()
            }

            // ESCALA PROPORCIONAL

            0, 2, 4, 6 -> {

                inicioInverso.mapPoints(p)

                val bx =
                    localInicialX - ancla[0]

                val by =
                    localInicialY - ancla[1]

                val dx =
                    p[0] - ancla[0]

                val dy =
                    p[1] - ancla[1]

                val base =
                    bx * bx + by * by

                if (base > 0.001f) {

                    val minimo = max(

                        0.05f / escalaInicialX,

                        0.05f / escalaInicialY
                    )

                    val maximo = min(

                        10f / escalaInicialX,

                        10f / escalaInicialY
                    )

                    val factor = (

                            (dx * bx + dy * by) /
                                    base

                            ).coerceIn(minimo, maximo)

                    estado.escalaX =
                        escalaInicialX * factor

                    estado.escalaY =
                        escalaInicialY * factor
                }

                conservarAncla()
            }
        }

        cambio()
    }

    fun tocar(

        evento: MotionEvent,

        vista: Matrix

    ): Boolean {

        when (evento.actionMasked) {

            MotionEvent.ACTION_DOWN -> {

                dedo = evento.getPointerId(0)

                return comenzar(

                    evento.x,

                    evento.y,

                    vista
                )
            }

            MotionEvent.ACTION_MOVE -> {

                val i =
                    evento.findPointerIndex(dedo)

                if (i >= 0) {

                    transformar(

                        evento.getX(i),

                        evento.getY(i),

                        vista
                    )
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {

                val i = evento.actionIndex

                if (
                    evento.getPointerId(i) ==
                    dedo
                ) {

                    modo = -1
                    dedo = -1
                }
            }

            MotionEvent.ACTION_UP -> {

                modo = -1
                dedo = -1
            }

            MotionEvent.ACTION_CANCEL -> {

                if (modo != -1) {

                    estado.cargar(inicio)

                    cambio()
                }

                modo = -1
                dedo = -1
            }
        }

        return true
    }

    companion object {

        fun crear(

            bitmap: Bitmap,

            estado: TransformacionCapa,

            densidad: Float,

            cambio: () -> Unit

        ): ControlTransformacion? {

            // DETECTAR LOS LIMITES DEL DIBUJO

            val w = bitmap.width
            val h = bitmap.height

            val fila = IntArray(w)

            var izquierda = w
            var derecha = -1

            var arriba = h
            var abajo = -1

            for (y in 0 until h) {

                bitmap.getPixels(

                    fila,

                    0, w,

                    0, y,

                    w, 1
                )

                for (x in 0 until w) {

                    if (
                        Color.alpha(fila[x]) > 5
                    ) {

                        izquierda =
                            min(izquierda, x)

                        derecha =
                            max(derecha, x)

                        arriba =
                            min(arriba, y)

                        abajo =
                            max(abajo, y)
                    }
                }
            }

            if (
                derecha < izquierda ||
                abajo < arriba
            ) {

                return null
            }

            val area = RectF(

                izquierda.toFloat(),

                arriba.toFloat(),

                derecha + 1f,

                abajo + 1f
            )

            area.inset(-6f, -6f)

            return ControlTransformacion(

                area,

                estado,

                densidad,

                cambio
            )
        }
    }
}
