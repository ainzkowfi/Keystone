package com.example.feature.vault

import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.random.Random

private const val SCRAMBLE_GLYPHS =
    "0123456789ABCDEFabcdef!@#\$%^&*?~+=<>[]"

@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
}

object TerminalHaptics {
    fun confirm(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        view.performHapticFeedback(code)
    }

    fun reject(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(code)
    }

    fun tick(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(code)
    }

    fun toggle(view: View, checked: Boolean) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (checked) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        view.performHapticFeedback(code)
    }
}

/**
 * Animates masked cipher characters into [plaintext] left-to-right over 180ms
 * so reveal feels instantaneous and copy actions are never delayed.
 */
@Composable
fun CipherRevealText(
    plaintext: String,
    seedKey: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    val reduceMotion = rememberReduceMotion()
    var rendered by remember(plaintext, reduceMotion) {
        mutableStateOf(if (reduceMotion) plaintext else "")
    }

    LaunchedEffect(plaintext, seedKey, reduceMotion) {
        if (reduceMotion || plaintext.isEmpty()) {
            rendered = plaintext
            return@LaunchedEffect
        }
        val rng = Random(seedKey.hashCode() xor plaintext.length)
        val steps = 6
        val stepDelayMs = 30L // 6 * 30ms = 180ms total
        val chars = plaintext.toCharArray()

        for (step in 1 until steps) {
            val settledCount = (chars.size * step) / steps
            val frame = CharArray(chars.size) { idx ->
                val ch = chars[idx]
                when {
                    idx < settledCount -> ch
                    ch.isWhitespace() -> ch
                    else -> SCRAMBLE_GLYPHS[rng.nextInt(SCRAMBLE_GLYPHS.length)]
                }
            }
            rendered = String(frame)
            delay(stepDelayMs)
        }
        rendered = plaintext
    }

    Text(
        text = rendered,
        style = style,
        color = color,
        modifier = modifier
    )
}

@Composable
fun TotpProgressRing(
    remainingSeconds: Int,
    periodSeconds: Int,
    modifier: Modifier = Modifier
) {
    val reduceMotion = rememberReduceMotion()
    val safePeriod = periodSeconds.coerceAtLeast(1).toFloat()
    val targetProgress = (remainingSeconds.toFloat() / safePeriod).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 250),
        label = "totp_ring_progress"
    )
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    val activeColor by animateColorAsState(
        targetValue = if (remainingSeconds <= 5) {
            MaterialTheme.colorScheme.tertiary
        } else {
            MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 200),
        label = "totp_ring_color"
    )

    Canvas(modifier = modifier.size(30.dp)) {
        val strokeWidth = 2.dp.toPx()
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(width = strokeWidth)
        )
        drawArc(
            color = activeColor,
            startAngle = -90f,
            sweepAngle = 360f * animatedProgress,
            useCenter = false,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
    }
}
