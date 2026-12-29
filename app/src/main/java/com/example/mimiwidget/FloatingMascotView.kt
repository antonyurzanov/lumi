package com.example.mimiwidget

import android.content.Context
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.os.SystemClock
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class FloatingMascotView(
    context: Context,
    private val moveWindow: (Int, Int) -> Unit,
    private val persistWindowPosition: (Int, Int) -> Unit,
    private val closeMascot: () -> Unit,
    initialTheme: CharacterTheme = CharacterTheme.DARK
) : View(context) {
    private val random = Random(SystemClock.uptimeMillis())
    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var mood = Mood.CALM
    private var moodUntil = 0L
    private var nextMoodAt = 0L
    private var blinkStartedAt = 0L
    private var nextBlinkAt = 0L
    private var winkStartedAt = 0L
    private var nextWinkAt = 0L
    private var winkEyeLeft = true
    private var surpriseLevel = 0f
    private var targetSurpriseLevel = 0f
    private var tapReactionLevel = 0f
    private var tapReactionUntil = 0L
    private var gazeX = 0f
    private var gazeY = 0f
    private var gazeFromX = 0f
    private var gazeFromY = 0f
    private var gazeToX = 0f
    private var gazeToY = 0f
    private var gazeStartedAt = 0L
    private var nextGazeAt = 0L
    private var startedAt = 0L
    private var themeProgress = initialTheme.lightProgress(context)
    private var themeAnimator: ValueAnimator? = null

    private var downRawX = 0f
    private var downRawY = 0f
    private var startWindowX = 0
    private var startWindowY = 0
    private var dragged = false
    private var downAt = 0L
    private var windowLayoutParams: WindowManager.LayoutParams? = null

    init {
        isClickable = true
        contentDescription = context.getString(R.string.character_description)
    }

    fun setWindowLayoutParams(params: WindowManager.LayoutParams) {
        windowLayoutParams = params
    }

    fun setSurpriseLevel(level: Float) {
        targetSurpriseLevel = level.coerceIn(0f, 1f)
        invalidate()
    }

    fun setTheme(theme: CharacterTheme) {
        val target = theme.lightProgress(context)
        if (target == themeProgress) return
        themeAnimator?.cancel()
        themeAnimator = ValueAnimator.ofFloat(themeProgress, target).apply {
            duration = THEME_TRANSITION_MILLIS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                themeProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val now = SystemClock.uptimeMillis()
        startedAt = now
        nextBlinkAt = now + random.nextLong(900L, 1_800L)
        nextWinkAt = now + random.nextLong(5_000L, 10_000L)
        nextMoodAt = now + random.nextLong(9_000L, 16_000L)
        nextGazeAt = now + random.nextLong(900L, 1_800L)
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        updateAnimation(now)

        val size = min(width, height).toFloat()
        val bob = sin((now - startedAt) / 1_900f).toFloat() * 2.5f * density
        canvas.save()
        canvas.translate((width - size) / 2f, (height - size) / 2f + bob)
        canvas.scale(size / CharacterRenderer.SIZE, size / CharacterRenderer.SIZE)
        CharacterRenderer.draw(
            canvas,
            mood,
            currentBlink(now),
            gazeX,
            gazeY,
            reflectionPhase = (now - startedAt) / 1_000f,
            surpriseLevel = maxOf(surpriseLevel, tapReactionLevel),
            winkLeft = if (winkEyeLeft) currentWink(now) else 0f,
            winkRight = if (winkEyeLeft) 0f else currentWink(now),
            themeProgress = themeProgress
        )
        canvas.restore()

        postInvalidateOnAnimation()
    }

    private fun updateAnimation(now: Long) {
        surpriseLevel += (targetSurpriseLevel - surpriseLevel) * 0.12f
        if (abs(targetSurpriseLevel - surpriseLevel) < 0.001f) {
            surpriseLevel = targetSurpriseLevel
        }
        val tapReactionTarget = if (now < tapReactionUntil) 1f else 0f
        tapReactionLevel += (tapReactionTarget - tapReactionLevel) * 0.2f
        if (abs(tapReactionTarget - tapReactionLevel) < 0.001f) {
            tapReactionLevel = tapReactionTarget
        }

        if (now >= nextBlinkAt && blinkStartedAt == 0L) {
            blinkStartedAt = now
            nextBlinkAt = now + random.nextLong(2_700L, 5_000L)
        }
        if (blinkStartedAt != 0L && now - blinkStartedAt > 190L) {
            blinkStartedAt = 0L
        }

        if (winkStartedAt == 0L && now >= nextWinkAt && blinkStartedAt == 0L) {
            winkStartedAt = now
            winkEyeLeft = random.nextBoolean()
        }
        if (winkStartedAt != 0L && now - winkStartedAt >= WINK_DURATION_MILLIS) {
            winkStartedAt = 0L
            nextWinkAt = now + random.nextLong(7_000L, 15_000L)
        }

        if (now >= nextGazeAt) {
            gazeFromX = gazeX
            gazeFromY = gazeY
            gazeToX = random.nextFloat() * 36f - 18f
            gazeToY = random.nextFloat() * 8f - 4f
            gazeStartedAt = now
            nextGazeAt = now + random.nextLong(1_400L, 2_800L)
        }
        val progress = ((now - gazeStartedAt) / GAZE_TRANSITION_MILLIS.toFloat()).coerceIn(0f, 1f)
        val eased = progress * progress * (3f - 2f * progress)
        gazeX = gazeFromX + (gazeToX - gazeFromX) * eased
        gazeY = gazeFromY + (gazeToY - gazeFromY) * eased

        if (now >= nextMoodAt && now >= moodUntil) {
            val choices = Mood.entries.filter { it != mood }
            mood = choices[random.nextInt(choices.size)]
            nextMoodAt = now + random.nextLong(12_000L, 24_000L)
        }
    }

    private fun currentBlink(now: Long): Float {
        if (blinkStartedAt == 0L) return 0f
        val progress = ((now - blinkStartedAt) / 190f).coerceIn(0f, 1f)
        return if (progress < 0.48f) progress / 0.48f else (1f - progress) / 0.52f
    }

    private fun currentWink(now: Long): Float {
        if (winkStartedAt == 0L) return 0f
        val progress = ((now - winkStartedAt) / WINK_DURATION_MILLIS.toFloat()).coerceIn(0f, 1f)
        val triangle = if (progress < 0.45f) {
            progress / 0.45f
        } else {
            (1f - progress) / 0.55f
        }.coerceIn(0f, 1f)
        return triangle * triangle * (3f - 2f * triangle)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                downAt = SystemClock.uptimeMillis()
                dragged = false
                windowLayoutParams?.let {
                    startWindowX = it.x
                    startWindowY = it.y
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - downRawX).toInt()
                val dy = (event.rawY - downRawY).toInt()
                if (!dragged && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    dragged = true
                }
                if (dragged) {
                    val metrics = resources.displayMetrics
                    val maxX = (metrics.widthPixels - width).coerceAtLeast(0)
                    val maxY = (metrics.heightPixels - height).coerceAtLeast(0)
                    val x = (startWindowX + dx).coerceIn(0, maxX)
                    val y = (startWindowY + dy).coerceIn(0, maxY)
                    windowLayoutParams?.apply {
                        this.x = x
                        this.y = y
                    }
                    moveWindow(x, y)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!dragged) {
                    if (SystemClock.uptimeMillis() - downAt >= 750L) {
                        closeMascot()
                    } else {
                        performClick()
                    }
                } else {
                    windowLayoutParams?.let {
                        persistWindowPosition(it.x, it.y)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (dragged) {
                    windowLayoutParams?.let { persistWindowPosition(it.x, it.y) }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        mood = Mood.HAPPY
        val now = SystemClock.uptimeMillis()
        tapReactionUntil = now + 750L
        moodUntil = now + 2_500L
        nextMoodAt = moodUntil + random.nextLong(8_000L, 16_000L)
        invalidate()
        return true
    }

    override fun onDetachedFromWindow() {
        themeAnimator?.cancel()
        themeAnimator = null
        super.onDetachedFromWindow()
    }

    private companion object {
        const val GAZE_TRANSITION_MILLIS = 550L
        const val WINK_DURATION_MILLIS = 420L
        const val THEME_TRANSITION_MILLIS = 600L
    }
}
