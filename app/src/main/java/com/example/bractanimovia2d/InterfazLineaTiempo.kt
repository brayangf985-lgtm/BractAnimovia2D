package com.example.bractanimovia2d

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Desplazamiento nativo: Android distingue el toque del arrastre y gestiona la inercia. */
internal class TiraDeslizableTiempoBract(contexto: android.content.Context) : HorizontalScrollView(contexto) {
    var alTocar: ((Boolean) -> Unit)? = null
    var alDesplazar: (() -> Unit)? = null
    private var gestoActivo = false
    // Solo la tira de fotogramas admite el gesto vertical del panel de capas.
    var alGestoVertical: ((Boolean) -> Unit)? = null
    private val umbralGesto = android.view.ViewConfiguration.get(contexto).scaledTouchSlop
    private var inicioX = 0f
    private var inicioY = 0f
    private var ejeGesto = 0 // 0: pendiente, 1: horizontal, 2: vertical

    override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
        if (evento.actionMasked == MotionEvent.ACTION_DOWN) {
            gestoActivo = true
            inicioX = evento.rawX; inicioY = evento.rawY; ejeGesto = 0
            // Impedir que un contenedor exterior robe el gesto. No desactivar
            // la interceptación de este HorizontalScrollView sobre sus hijos.
            parent?.requestDisallowInterceptTouchEvent(true)
            alTocar?.invoke(true)
        }
        if (gestoActivo && alGestoVertical != null) {
            val dx = evento.rawX - inicioX
            val dy = evento.rawY - inicioY
            if (evento.actionMasked == MotionEvent.ACTION_POINTER_DOWN && ejeGesto == 0) ejeGesto = 1
            if (evento.actionMasked == MotionEvent.ACTION_MOVE && ejeGesto == 0) {
                val ax = kotlin.math.abs(dx); val ay = kotlin.math.abs(dy)
                if (ay > umbralGesto && ay > ax * 1.25f) {
                    ejeGesto = 2
                    // Cancelar el toque del hijo, incluido su menú de tres puntos.
                    val cancelacion = MotionEvent.obtain(evento)
                    try {
                        cancelacion.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancelacion)
                    } finally { cancelacion.recycle() }
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else if (ax > umbralGesto && ax >= ay) ejeGesto = 1
            }
            if (ejeGesto == 2) {
                when (evento.actionMasked) {
                    MotionEvent.ACTION_UP -> {
                        terminarGesto()
                        if (kotlin.math.abs(dy) >= umbralGesto * 2f) alGestoVertical?.invoke(dy < 0f)
                        ejeGesto = 0
                    }
                    MotionEvent.ACTION_CANCEL -> { terminarGesto(); ejeGesto = 0 }
                }
                return true
            }
        }
        return try {
            super.dispatchTouchEvent(evento)
        } finally {
            if (evento.actionMasked == MotionEvent.ACTION_UP ||
                evento.actionMasked == MotionEvent.ACTION_CANCEL) {
                terminarGesto()
            }
        }
    }

    private fun terminarGesto() {
        if (!gestoActivo) return
        gestoActivo = false
        parent?.requestDisallowInterceptTouchEvent(false)
        alTocar?.invoke(false)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (l != oldl) alDesplazar?.invoke()
    }

    override fun onDetachedFromWindow() {
        terminarGesto()
        super.onDetachedFromWindow()
    }
}

/** Reduce controles existentes sin sustituir sus acciones, iconos ni padres.
 * Solo filas reconocibles del editor, nunca el lienzo, ni ventanas o paletas. */
internal fun compactarControlesTiempoBract(raiz: LinearLayout, posicion: Int,
                                           contexto: android.content.Context, restaurarUICompacta: MutableList<() -> Unit>, dp: (Int) -> Int) {
    restaurarUICompacta.clear()
    fun compactarFila(f: LinearLayout) {
        if (f.orientation != LinearLayout.HORIZONTAL) return
        if ((0 until f.childCount).none { f.getChildAt(it) is Button }) return
        val izq=f.paddingLeft; val sup=f.paddingTop; val der=f.paddingRight; val inf=f.paddingBottom
        restaurarUICompacta.add { f.setPadding(izq,sup,der,inf) }
        f.setPadding(minOf(izq,dp(4)),minOf(sup,dp(2)),minOf(der,dp(4)),minOf(inf,dp(2)))
        for (i in 0 until f.childCount) {
            val b=f.getChildAt(i) as? Button ?: continue
            val lp=b.layoutParams as? LinearLayout.LayoutParams ?: continue
            // Si una fila usa pesos o parámetros especiales, conservarlos.
            if (lp.weight > 0f || lp.width == -1 || lp.height == 0) continue
            val minW=b.minimumWidth; val minH=b.minimumHeight
            val minTextoW=b.minWidth; val minTextoH=b.minHeight
            val pl=b.paddingLeft; val pt=b.paddingTop; val pr=b.paddingRight; val pb=b.paddingBottom
            val px=b.textSize
            val iconos=b.compoundDrawables
            val limites=iconos.map { it?.let { d -> android.graphics.Rect(d.bounds) } }
            restaurarUICompacta.add {
                b.layoutParams=lp; b.minimumWidth=minW; b.minimumHeight=minH
                b.minWidth=minTextoW; b.minHeight=minTextoH
                b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px)
                b.setPadding(pl,pt,pr,pb)
                for (j in iconos.indices) limites[j]?.let { iconos[j]?.setBounds(it) }
                b.setCompoundDrawables(iconos[0],iconos[1],iconos[2],iconos[3])
            }
            val compacto=LinearLayout.LayoutParams(lp)
            compacto.height=dp(if (b.text.isNotEmpty() && (iconos[1]!=null || iconos[3]!=null)) 46 else 40)
            if (compacto.width>0 && b.text.length<=2) compacto.width=maxOf(dp(40),minOf(compacto.width,dp(56)))
            compacto.marginEnd=minOf(lp.marginEnd,dp(3))
            b.layoutParams=compacto
            b.minimumHeight=0; b.minHeight=0
            b.minimumWidth=dp(40); b.minWidth=dp(40)
            b.setPadding(minOf(pl,dp(5)),0,minOf(pr,dp(5)),0)
            b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,minOf(px,12f*contexto.resources.displayMetrics.scaledDensity))
            for (d in iconos) if(d!=null) {
                val w=d.bounds.width(); val h=d.bounds.height()
                if(w>0 && h>0) {
                    val factor=minOf(1f,dp(22).toFloat()/maxOf(w,h))
                    d.setBounds(0,0,(w*factor).roundToInt().coerceAtLeast(1),(h*factor).roundToInt().coerceAtLeast(1))
                }
            }
            b.setCompoundDrawables(iconos[0],iconos[1],iconos[2],iconos[3])
        }
    }
    var filasSuperiores = 0
    for (i in 0 until posicion) {
        // getChildAt puede devolver null: conservar una referencia no nula.
        val v: View = raiz.getChildAt(i) ?: continue
        val f = when (v) {
            is LinearLayout -> v
            is HorizontalScrollView -> v.getChildAt(0) as? LinearLayout
            else -> null
        } ?: continue
        if (f.orientation != LinearLayout.HORIZONTAL ||
            (0 until f.childCount).none { f.getChildAt(it) is Button }) continue
        compactarFila(f)
        filasSuperiores++
        if (filasSuperiores == 2) {
            // Separar herramientas del encabezado, no del borde de la pantalla.
            val original = v.layoutParams as? LinearLayout.LayoutParams
            if (original != null) {
                val ajustado = LinearLayout.LayoutParams(original)
                ajustado.setMargins(original.leftMargin, original.topMargin + dp(8),
                    original.rightMargin, original.bottomMargin)
                ajustado.marginStart = original.marginStart
                ajustado.marginEnd = original.marginEnd
                restaurarUICompacta.add { v.layoutParams = original }
                v.layoutParams = ajustado
            }
        }
    }
}


/** Solo dimensiones visuales; no modifica datos, FPS, miniaturas ni audio. */
internal class MedidasTiempoBract {
    val anchoFotograma = 52
    val altoFotograma = 42
    val altoCapa = 36
    val filasCapas = 3
}

/** Asa horizontal situada en el borde superior de la línea de tiempo. */
internal fun crearBarraAjusteTiempoBract(contexto: android.content.Context): FrameLayout {
    fun dp(n: Int) = (n * contexto.resources.displayMetrics.density).roundToInt()
    return FrameLayout(contexto).apply {
        isClickable = true
        isFocusable = true
        contentDescription = "Arrastra arriba o abajo para desplegar la línea de tiempo"
        val barra = View(contexto).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#A5ADB5"))
                cornerRadius = dp(3).toFloat()
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(barra, FrameLayout.LayoutParams(dp(56), dp(5), Gravity.CENTER))
    }
}

/** Ventana de altura variable: no cambia el tamaño de ninguna miniatura. */
internal class VentanaTiempoBract(
    contexto: android.content.Context,
    private val espacioDisponible: () -> Int
) : android.widget.ScrollView(contexto) {
    private val densidad = contexto.resources.displayMetrics.density
    private var limite = (140 * densidad).roundToInt()
    private var pendiente = -1
    private val aplicarAltura = Runnable {
        if (pendiente >= 0) {
            val valor = pendiente
            pendiente = -1
            if (limite != valor) {
                limite = valor
                requestLayout()
            }
        }
    }
    init {
        isFillViewport = false
        isVerticalScrollBarEnabled = true
        isScrollbarFadingEnabled = true
        clipToPadding = true
    }
    fun maximo(): Int {
        val natural = getChildAt(0)?.measuredHeight ?: 0
        return minOf(if (natural > 0) natural else Int.MAX_VALUE, espacioDisponible()).coerceAtLeast(0)
    }
    fun ajustarAltura(px: Int) {
        pendiente = px.coerceIn(0, maximo())
        removeCallbacks(aplicarAltura)
        postOnAnimation(aplicarAltura)
    }
    fun expandirCompleta() = ajustarAltura(maximo())
    fun finalizarAltura() {
        removeCallbacks(aplicarAltura)
        aplicarAltura.run()
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val modo = View.MeasureSpec.getMode(heightMeasureSpec)
        val padre = if (modo == View.MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else View.MeasureSpec.getSize(heightMeasureSpec)
        val alto = minOf(limite, padre).coerceAtLeast(0)
        super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(alto, View.MeasureSpec.AT_MOST))
    }
    override fun onDetachedFromWindow() {
        removeCallbacks(aplicarAltura)
        pendiente = -1
        super.onDetachedFromWindow()
    }
}

/** Un solo arrastre continuo sobre el borde del panel. */
internal fun instalarArrastreTiempoBract(b: View, ventana: VentanaTiempoBract, permitir: () -> Boolean) {
    val umbral = android.view.ViewConfiguration.get(b.context).scaledTouchSlop
    var x = 0f
    var y = 0f
    var altura = 0
    var maximo = 0
    var arrastre = false
    var cancelado = false
    b.setOnClickListener {
        if (permitir()) {
            if (ventana.height > 0) ventana.ajustarAltura(0)
            else ventana.expandirCompleta()
        }
    }
    b.setOnTouchListener { v, e ->
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x = e.rawX; y = e.rawY
                altura = ventana.height; maximo = ventana.maximo()
                arrastre = false; cancelado = !permitir()
                v.parent?.requestDisallowInterceptTouchEvent(true)
                v.alpha = 0.65f
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - y
                val dx = e.rawX - x
                if (!arrastre && !cancelado) {
                    if (kotlin.math.abs(dy) > umbral && kotlin.math.abs(dy) >= kotlin.math.abs(dx)) arrastre = true
                    else if (kotlin.math.abs(dx) > umbral && kotlin.math.abs(dx) > kotlin.math.abs(dy)) cancelado = true
                }
                if (arrastre && !cancelado && permitir()) {
                    ventana.ajustarAltura((altura - dy.roundToInt()).coerceIn(0, maximo))
                }
                true
            }
            MotionEvent.ACTION_POINTER_DOWN -> { cancelado = true; true }
            MotionEvent.ACTION_UP -> {
                v.parent?.requestDisallowInterceptTouchEvent(false)
                v.alpha = 1f
                if (!cancelado && permitir() && arrastre) {
                    ventana.ajustarAltura((altura - (e.rawY - y).roundToInt()).coerceIn(0, maximo))
                    ventana.finalizarAltura()
                }
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelado = true
                v.parent?.requestDisallowInterceptTouchEvent(false)
                v.alpha = 1f
                ventana.finalizarAltura()
                true
            }
            else -> true
        }
    }
}



