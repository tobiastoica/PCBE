package com.example.micromobility.ui.components.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable

object OsmMarkerFactory {

    fun createPillMarkerDrawable(
        context: Context,
        text: String,
        backgroundColor: Int,
        borderColor: Int,
        textColor: Int
    ): BitmapDrawable {
        val density = context.resources.displayMetrics.density
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 11.5f * density
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val horizontalPad = 9f * density
        val verticalPad = 5f * density
        val textWidth = textPaint.measureText(text)
        val fontMetrics = textPaint.fontMetrics
        val textHeight = fontMetrics.descent - fontMetrics.ascent

        val width = (textWidth + horizontalPad * 2).toInt().coerceAtLeast(1)
        val height = (textHeight + verticalPad * 2).toInt().coerceAtLeast(1)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val strokeWidth = 2f * density
        val rect = RectF(
            strokeWidth / 2f,
            strokeWidth / 2f,
            width - strokeWidth / 2f,
            height - strokeWidth / 2f
        )
        val cornerRadius = height / 2f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = backgroundColor
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
        }

        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bgPaint)
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)

        val textY = verticalPad - fontMetrics.ascent
        canvas.drawText(text, horizontalPad, textY, textPaint)

        return BitmapDrawable(context.resources, bitmap)
    }

    fun createDotDrawable(
        context: Context,
        fillColor: Int,
        borderColor: Int
    ): BitmapDrawable {
        val density = context.resources.displayMetrics.density
        val size = (22f * density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val center = size / 2f

        val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.FILL
        }
        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }

        canvas.drawCircle(center, center, 9f * density, outerPaint)
        canvas.drawCircle(center, center, 6.5f * density, innerPaint)

        return BitmapDrawable(context.resources, bitmap)
    }
}