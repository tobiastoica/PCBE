package com.example.micromobility.core.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

class ParkingPhotoProcessor {

    suspend fun processCapturedFile(photoFile: File, maxDimension: Int = 1280): ByteArray? {
        val rawBytes = withContext(Dispatchers.IO) {
            try {
                if (photoFile.exists()) photoFile.readBytes() else null
            } finally {
                runCatching { photoFile.delete() }
            }
        } ?: return null

        if (rawBytes.isEmpty()) return null

        return withContext(Dispatchers.Default) {
            compressJpeg(rawBytes, maxDimension)
        }
    }

    suspend fun generateSampleJpeg(scooterId: String): ByteArray = withContext(Dispatchers.Default) {
        val bmp = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(22, 36, 46))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 28f
        }
        canvas.drawText("Parking Verification Sample ($scooterId)", 48f, 240f, paint)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
        bmp.recycle()
        out.toByteArray()
    }

    private fun compressJpeg(rawBytes: ByteArray, maxDimension: Int): ByteArray {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOptions)

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(
                boundsOptions.outWidth,
                boundsOptions.outHeight,
                maxDimension
            )
        }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
            ?: return rawBytes

        val maxSide = max(decoded.width, decoded.height)
        val scaled = if (maxSide > maxDimension && maxSide > 0) {
            val ratio = maxDimension.toFloat() / maxSide.toFloat()
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            decoded
        }

        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (scaled !== decoded) {
            scaled.recycle()
        }
        decoded.recycle()
        return out.toByteArray()
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val maxSide = max(width, height)
        if (maxSide > maxDim) {
            val half = maxSide / 2
            while (half / inSampleSize >= maxDim) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}