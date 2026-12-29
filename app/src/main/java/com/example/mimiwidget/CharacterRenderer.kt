package com.example.mimiwidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.sin

enum class CharacterTheme(val preferenceValue: String) {
    DARK("dark"),
    LIGHT("light"),
    AUTO("auto");

    fun resolve(context: Context): CharacterTheme {
        if (this != AUTO) return this
        val nightMode = context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return if (nightMode == android.content.res.Configuration.UI_MODE_NIGHT_YES) DARK else LIGHT
    }

    fun lightProgress(context: Context) =
        if (resolve(context) == LIGHT) 1f else 0f

    companion object {
        const val KEY = "character_theme"

        fun fromPreference(context: Context): CharacterTheme {
            val savedValue = context.getSharedPreferences(
                OverlayMascotService.SETTINGS_PREFS,
                Context.MODE_PRIVATE
            ).getString(KEY, DARK.preferenceValue)
            return entries.firstOrNull { it.preferenceValue == savedValue } ?: DARK
        }

        fun fromPreferenceValue(value: String?): CharacterTheme =
            entries.firstOrNull { it.preferenceValue == value } ?: DARK
    }
}

enum class Mood(val label: String) {
    CALM("спокойный"),
    HAPPY("рад тебя видеть"),
    SLEEPY("сонный"),
    CURIOUS("любопытный"),
    SURPRISED("удивлённый"),
    SAD("задумчивый");

    companion object {
        fun fromIndex(index: Int) = entries[index.mod(entries.size)]
        fun next(index: Int) = entries[(index + 1).mod(entries.size)]
    }
}

object CharacterRenderer {
    const val SIZE = 512f

    private val housingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            70f,
            40f,
            450f,
            470f,
            intArrayOf(0xFF505355.toInt(), 0xFF3B3D3F.toInt(), 0xFF292B2D.toInt()),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    private val insetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF242628.toInt() }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111315.toInt() }
    private val darkGlassShader = LinearGradient(
            110f,
            80f,
            420f,
            430f,
            intArrayOf(0xFF15191B.toInt(), 0xFF070809.toInt(), 0xFF030405.toInt()),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = darkGlassShader
    }
    private val glassPath = Path().apply {
        addRoundRect(RectF(82f, 80f, 430f, 432f), 65f, 65f, Path.Direction.CW)
    }
    private val reflectionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lightScreenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }
    private val edgeHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x38FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val edgeHighlightPath = Path().apply {
        moveTo(115f, 122f)
        cubicTo(123f, 101f, 141f, 91f, 165f, 89f)
        cubicTo(193f, 87f, 218f, 87f, 239f, 88f)
    }
    fun render(
        context: Context,
        mood: Mood,
        theme: CharacterTheme = CharacterTheme.fromPreference(context)
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE.toInt(), SIZE.toInt(), Bitmap.Config.ARGB_8888)
        bitmap.density = context.resources.displayMetrics.densityDpi
        draw(Canvas(bitmap), mood, themeProgress = theme.lightProgress(context))
        return bitmap
    }

    fun draw(
        canvas: Canvas,
        mood: Mood,
        blink: Float = 0f,
        gazeX: Float = 0f,
        gazeY: Float = 0f,
        reflectionPhase: Float = 0f,
        surpriseLevel: Float = 0f,
        winkLeft: Float = 0f,
        winkRight: Float = 0f,
        themeProgress: Float = 0f
    ) {
        val lightAmount = themeProgress.coerceIn(0f, 1f)
        // Front-facing, symmetric housing: no visible side plane or stand.
        canvas.drawRoundRect(
            RectF(43f, 39f, 469f, 473f),
            102f,
            102f,
            housingPaint
        )
        canvas.drawRoundRect(
            RectF(54f, 50f, 458f, 462f),
            92f,
            92f,
            insetPaint
        )
        canvas.drawRoundRect(
            RectF(74f, 72f, 438f, 440f),
            72f,
            72f,
            bezelPaint
        )
        canvas.drawPath(glassPath, glassPaint)
        if (lightAmount > 0f) {
            lightScreenPaint.alpha = (255f * lightAmount).toInt()
            canvas.drawPath(glassPath, lightScreenPaint)
        }

        drawGlassReflections(canvas, reflectionPhase, lightAmount)

        drawEyes(canvas, mood, blink, gazeX, gazeY, surpriseLevel, winkLeft, winkRight, lightAmount)
    }

    private fun drawGlassReflections(canvas: Canvas, phase: Float, lightAmount: Float) {
        val movement = (sin(phase * 0.7f) * 0.5f + 0.5f)
        val shimmer = (sin(phase * 1.8f) * 0.5f + 0.5f)
        val x = 128f + movement * 188f
        val y = 124f + sin(phase * 0.9f) * 5f
        val alpha = (18f + shimmer * 24f).toInt()

        val saveCount = canvas.save()
        canvas.clipPath(glassPath)
        edgeHighlightPaint.color = blendColor(0x38FFFFFF, 0x22000000, lightAmount)
        canvas.drawPath(edgeHighlightPath, edgeHighlightPaint)

        reflectionPaint.color = blendColor(
            Color.argb(alpha, 255, 255, 255),
            Color.argb(alpha / 3, 0, 0, 0),
            lightAmount
        )
        canvas.save()
        canvas.rotate(-24f, x, y)
        canvas.drawRoundRect(RectF(x - 34f, y - 2.5f, x + 34f, y + 2.5f), 3f, 3f, reflectionPaint)
        canvas.restore()

        reflectionPaint.color = blendColor(
            Color.argb(alpha / 3, 210, 230, 240),
            Color.argb(alpha / 5, 0, 0, 0),
            lightAmount
        )
        canvas.drawOval(RectF(x - 18f, y - 7f, x + 18f, y + 7f), reflectionPaint)
        canvas.restoreToCount(saveCount)
    }

    private fun drawEyes(
        canvas: Canvas,
        mood: Mood,
        blink: Float,
        gazeX: Float,
        gazeY: Float,
        surpriseLevel: Float,
        winkLeft: Float,
        winkRight: Float,
        lightAmount: Float
    ) {
        val eyePaint = paint(blendColor(0xFFF4F4F2.toInt(), Color.BLACK, lightAmount))
        val surprise = surpriseLevel.coerceIn(0f, 1f)
        val baseHeight = when (mood) {
            Mood.HAPPY -> 0.96f
            Mood.SLEEPY -> 0.88f
            Mood.SAD -> 0.96f
            Mood.SURPRISED -> 1.08f
            else -> 1f
        }
        val eyeBlink = (1f - blink).coerceIn(0.035f, 1f) * baseHeight * (1f + 0.65f * surprise)
        val eyeWidth = (if (mood == Mood.CURIOUS) 68f else 70f) * (1f + 0.1f * surprise)
        val spread = 158f + 10f * surprise
        val leftCenterX = 256f - spread / 2f
        val rightCenterX = 256f + spread / 2f
        val centerY = (if (mood == Mood.SLEEPY) 254f else 244f) + gazeY.coerceIn(-6f, 6f)
        val halfHeight = 80f * eyeBlink
        val offsetX = gazeX.coerceIn(-20f, 20f)

        listOf(leftCenterX to winkLeft, rightCenterX to winkRight).forEach { (baseCenterX, wink) ->
            val centerX = baseCenterX + offsetX
            val winkAmount = wink.coerceIn(0f, 1f)
            val eyeHalfHeight = halfHeight * (1f - winkAmount * 0.96f)
            val radius = minOf(eyeWidth / 2f, eyeHalfHeight)
            val top = centerY - eyeHalfHeight
            val bottom = centerY + eyeHalfHeight
            val left = centerX - eyeWidth / 2f
            val right = centerX + eyeWidth / 2f

            // Rounded ends retain the capsule shape normally and form a narrow slit during a wink.
            canvas.drawRoundRect(RectF(left, top, right, bottom), radius, radius, eyePaint)
        }
    }

    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun blendColor(from: Int, to: Int, fraction: Float): Int {
        val amount = fraction.coerceIn(0f, 1f)
        fun blendChannel(start: Int, end: Int) = (start + (end - start) * amount).toInt()
        return Color.argb(
            blendChannel(Color.alpha(from), Color.alpha(to)),
            blendChannel(Color.red(from), Color.red(to)),
            blendChannel(Color.green(from), Color.green(to)),
            blendChannel(Color.blue(from), Color.blue(to))
        )
    }
}
