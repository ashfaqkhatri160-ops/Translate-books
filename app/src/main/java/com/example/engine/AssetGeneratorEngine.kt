package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.io.ByteArrayOutputStream

enum class IconShapeMask(val label: String) {
    ROUNDED("Rounded"),
    SQUIRCLE("Squircle"),
    CIRCLE("Circle"),
    SQUARE("Square"),
}

data class CustomIconSpec(
    val monogram: String = "AF",
    val startColorHex: String = "#0E2A2F",
    val endColorHex: String = "#00C896",
    val fgColorHex: String = "#FFFFFF",
    val shape: IconShapeMask = IconShapeMask.ROUNDED,
    val showGlossBorder: Boolean = true,
    val splashSubtitle: String = "Built with ApkForge",
)

/**
 * Generates crisp 512x512 PNG adaptive launcher icons and splash preview HTML using native Android Canvas.
 */
object AssetGeneratorEngine {

    val PRESET_PALETTES: List<Pair<String, String>> = listOf(
        "#0E2A2F" to "#00C896",
        "#1E1B4B" to "#6366F1",
        "#3B0764" to "#EC4899",
        "#172554" to "#0EA5E9",
        "#451A03" to "#F59E0B",
        "#052E16" to "#22C55E",
        "#450A0A" to "#EF4444",
        "#18181B" to "#52525B",
    )

    fun renderIconPng(spec: CustomIconSpec, sizePx: Int = 512): ByteArray {
        val safeSize = sizePx.coerceIn(96, 1024)
        val bmp = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val s = safeSize.toFloat()

        val clipPath = Path()
        val rect = RectF(0f, 0f, s, s)
        when (spec.shape) {
            IconShapeMask.CIRCLE -> clipPath.addOval(rect, Path.Direction.CW)
            IconShapeMask.ROUNDED -> clipPath.addRoundRect(rect, s * 0.22f, s * 0.22f, Path.Direction.CW)
            IconShapeMask.SQUIRCLE -> clipPath.addRoundRect(rect, s * 0.34f, s * 0.34f, Path.Direction.CW)
            IconShapeMask.SQUARE -> clipPath.addRect(rect, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        val start = runCatching { Color.parseColor(spec.startColorHex) }.getOrDefault(0xFF0E2A2F.toInt())
        val end = runCatching { Color.parseColor(spec.endColorHex) }.getOrDefault(0xFF00C896.toInt())
        val fg = runCatching { Color.parseColor(spec.fgColorHex) }.getOrDefault(Color.WHITE)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, s, s, start, end, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(rect, bgPaint)

        // Subtle radial ambient glow ring
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = s * 0.03f
            color = Color.argb(46, 255, 255, 255)
        }
        canvas.drawCircle(s / 2f, s / 2f, s * 0.34f, ringPaint)

        // Crisp monogram / emoji foreground
        val label = spec.monogram.trim().take(3).ifBlank { "A" }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fg
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = when (label.length) {
                1 -> s * 0.48f
                2 -> s * 0.38f
                else -> s * 0.28f
            }
            setShadowLayer(s * 0.03f, 0f, s * 0.015f, Color.argb(90, 0, 0, 0))
        }
        val fm = textPaint.fontMetrics
        val baseline = s / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(label, s / 2f, baseline, textPaint)

        if (spec.showGlossBorder) {
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = s * 0.025f
                color = Color.argb(72, 255, 255, 255)
            }
            canvas.drawPath(clipPath, borderPaint)
        }
        canvas.restore()

        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    fun generateSplashConfigJson(appName: String, spec: CustomIconSpec): String = buildString {
        appendLine("{")
        appendLine("  \"appName\": \"${appName.replace("\"", "\\\"")}\",")
        appendLine("  \"subtitle\": \"${spec.splashSubtitle.replace("\"", "\\\"")}\",")
        appendLine("  \"monogram\": \"${spec.monogram.take(3).replace("\"", "\\\"")}\",")
        appendLine("  \"gradientStart\": \"${spec.startColorHex}\",")
        appendLine("  \"gradientEnd\": \"${spec.endColorHex}\",")
        appendLine("  \"foreground\": \"${spec.fgColorHex}\",")
        appendLine("  \"shape\": \"${spec.shape.name}\"")
        append("}")
    }
}
