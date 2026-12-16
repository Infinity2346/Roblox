// Animation and artwork adapted from RawlineMobile, MobileOrbArtwork.kt (GPL-3.0).
// https://github.com/ttrroyy/RawlineMobile/blob/efb110730ee70b9f408472360ef7d576892ef53b/app/src/main/java/io/nekohasekai/sagernet/ui/MobileOrbArtwork.kt
package com.mrtt.client

import android.animation.ValueAnimator
import android.graphics.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
import kotlin.math.*

@Composable
internal fun ConnectionOrb(connected: Boolean, busy: Boolean, label: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) .93f else 1f,
        androidx.compose.animation.core.spring(dampingRatio = .65f, stiffness = 1500f), label = "orb press")
    var focused by remember { mutableStateOf(false) }
    var frame by remember { mutableLongStateOf(0L) }
    val motion = remember { OrbMotion() }
    LaunchedEffect(lifecycle, connected, busy) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            motion.lastFrame = 0L
            // Не перерисовываем сложный Canvas на каждом кадре, когда туннель отключён.
            // После подключения/начала запуска эффект перезапускается и анимация оживает.
            if (!connected && !busy) {
                frame = 0L
                return@repeatOnLifecycle
            }
            while (isActive && ValueAnimator.areAnimatorsEnabled()) frame = withFrameMillis { it }
        }
    }
    Box(modifier.semantics { contentDescription = label }.onFocusChanged { focused = it.isFocused }
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .drawWithCache {
            val artwork = OrbArtwork(size.width / 2f, size.height / 2f, (size.minDimension * .27f).coerceAtLeast(1f),
                1.dp.toPx(), colors.background.luminance() > .5f, colors.onSurface.toArgb(), colors.onSurfaceVariant.toArgb())
            onDrawBehind {
                artwork.draw(drawContext.canvas.nativeCanvas, motion, frame, connected, busy, focused)
            }
        })
}

private class OrbMotion {
    var lastFrame = 0L
    var wave = 0f
    var spin = 0f
    var lit = 0f
    var angle = 0f
    var phase = 0f

    fun advance(now: Long, connected: Boolean, busy: Boolean, animated: Boolean) {
        val targetWave = if (connected) 1f else if (busy) .6f else .3f
        val targetSpin = if (busy) 1f else 0f
        val targetLight = if (connected || busy) 1f else 0f
        if (!animated) {
            wave = targetWave; spin = targetSpin; lit = targetLight
            return
        }
        val dt = if (lastFrame == 0L) 8f else (now - lastFrame).coerceIn(0, 100).toFloat()
        lastFrame = now
        fun ease(value: Float, target: Float, ms: Float): Float {
            val next = value + (target - value) * (1f - exp(-dt / ms))
            return if (abs(next - target) < .004f) target else next
        }
        wave = ease(wave, targetWave, 320f)
        spin = ease(spin, targetSpin, 240f)
        lit = ease(lit, targetLight, 260f)
        angle = (angle + dt * (.14f + .24f * spin)) % 360f
        phase = (phase + dt * (.00035f + .001f * spin)) % (2f * PI.toFloat())
    }
}

private class OrbArtwork(private val x: Float, private val y: Float, private val radius: Float,
    private val dp: Float, private val day: Boolean, private val ink: Int, private val muted: Int) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Path()
    private val box = RectF()
    private val tile = Shader.TileMode.CLAMP
    private val rimColor = if (day) Color.BLACK else Color.WHITE
    private val angle = Math.toRadians(241.0).toFloat()
    private val glow = RadialGradient(x, y, radius * 1.55f, alpha(ink, 34), Color.TRANSPARENT, tile)
    private val body = ComposeShader(ComposeShader(
        RadialGradient(x, y + radius * .62f, radius * 1.5f,
            alpha(Color.WHITE, if (day) 235 else 60), alpha(if (day) Color.rgb(232, 232, 240) else Color.WHITE, if (day) 120 else 16), tile),
        RadialGradient(x + radius * .7f * cos(angle), y + radius * .7f * sin(angle), radius * .8f,
            alpha(Color.WHITE, if (day) 200 else 60), Color.TRANSPARENT, tile), PorterDuff.Mode.SRC_OVER),
        RadialGradient(x, y + radius * 1.05f, radius * .85f, alpha(rimColor, if (day) 22 else 80), Color.TRANSPARENT, tile),
        PorterDuff.Mode.SRC_OVER)
    private val rim = LinearGradient(0f, y - radius, 0f, y + radius,
        alpha(rimColor, if (day) 34 else 190), alpha(rimColor, if (day) 16 else 46), tile)
    private val runner = SweepGradient(x, y, intArrayOf(Color.TRANSPARENT, ink, Color.TRANSPARENT), floatArrayOf(0f, .62f, .63f))
    private val theta = FloatArray(144) { it * (2 * PI / 144).toFloat() }
    private val xs = FloatArray(theta.size) { cos(theta[it]) }
    private val ys = FloatArray(theta.size) { sin(theta[it]) }
    private val waveSin = FloatArray(theta.size) { sin(8 * theta[it]) }
    private val waveCos = FloatArray(theta.size) { cos(8 * theta[it]) }
    private val curveSin = FloatArray(theta.size) { sin(3 * theta[it]) }
    private val curveCos = FloatArray(theta.size) { cos(3 * theta[it]) }

    fun draw(canvas: Canvas, state: OrbMotion, now: Long, connected: Boolean, busy: Boolean, focused: Boolean) {
        val animated = now != 0L && ValueAnimator.areAnimatorsEnabled()
        state.advance(now, connected, busy, animated)
        val wave = state.wave
        val spin = state.spin
        val lit = state.lit
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp
        if (lit > .01f && animated) repeat(3) { index ->
            val travel = ((now % 3400) / 3400f + index / 3f) % 1f
            paint.color = alpha(ink, ((1f - travel).pow(2) * 70f * wave).toInt())
            canvas.drawCircle(x, y, radius * (1.08f + .5f * travel), paint)
        }
        paint.style = Paint.Style.FILL
        if (lit > .01f) {
            paint.shader = glow
            paint.alpha = (255f * lit).toInt()
            canvas.drawCircle(x, y, radius * 1.55f, paint)
        }
        edge.rewind()
        val s8 = sin(state.phase * 8); val c8 = cos(state.phase * 8)
        val s3 = sin(state.phase * 3); val c3 = cos(state.phase * 3)
        for (i in theta.indices) {
            val swell = 1f + wave * (.06f * (waveSin[i] * c8 + waveCos[i] * s8) + .02f * (curveSin[i] * c3 - curveCos[i] * s3))
            val px = x + radius * swell * xs[i]
            val py = y + radius * swell * ys[i]
            if (i == 0) edge.moveTo(px, py) else edge.lineTo(px, py)
        }
        edge.close()
        paint.shader = body; paint.alpha = if (day) 255 else (127f + 128f * lit).toInt()
        canvas.drawPath(edge, paint)
        paint.style = Paint.Style.STROKE
        paint.shader = rim; paint.alpha = 255; paint.strokeWidth = 1.2f * dp
        canvas.drawPath(edge, paint)
        if (focused) {
            paint.shader = null; paint.color = ink; paint.strokeWidth = 2f * dp
            canvas.drawCircle(x, y, radius * 1.2f, paint)
        }
        if (spin > .01f) {
            canvas.save()
            canvas.rotate(state.angle * 2f, x, y)
            paint.shader = runner; paint.alpha = (255f * spin).toInt()
            paint.strokeWidth = 3f * dp; paint.strokeCap = Paint.Cap.ROUND
            val ring = radius * 1.14f
            box.set(x - ring, y - ring, x + ring, y + ring)
            canvas.drawArc(box, 0f, 225f, false, paint)
            canvas.restore()
        }
        paint.shader = null
        paint.color = ColorUtils.blendARGB(muted, ink, lit)
        paint.strokeWidth = radius * .055f; paint.strokeCap = Paint.Cap.ROUND
        val glyph = radius * .34f
        box.set(x - glyph, y - glyph, x + glyph, y + glyph)
        canvas.drawArc(box, -55f, 290f, false, paint)
        canvas.drawLine(x, y - glyph * 1.3f, x, y - glyph * .15f, paint)
    }

    private fun alpha(color: Int, value: Int) = ColorUtils.setAlphaComponent(color, value)
}
