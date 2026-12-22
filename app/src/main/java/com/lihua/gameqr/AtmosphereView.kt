package com.lihua.gameqr

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/** 氛围层：暖纸底上的极淡朱红透光，不干扰前景可读性。 */
class AtmosphereView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        glowPaint.shader = RadialGradient(
            w * 0.9f, h * 0.22f, w * 0.9f,
            Color.argb(18, 178, 60, 30), Color.TRANSPARENT, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, glowPaint)
    }
}
