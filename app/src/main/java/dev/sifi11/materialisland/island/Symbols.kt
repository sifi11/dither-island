package dev.sifi11.materialisland.island

import android.graphics.Bitmap
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.*
import design.dither.theme.Dither
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * What the island draws beside the camera. Each symbol is LocalSymbolSize square and pops in, then (some of them) keeps moving.
 */

private val PopSpring = spring<Float>(dampingRatio = 0.55f, stiffness = 420f)

/** 0 → 1 with a little overshoot, starting [delayMs] after it enters: how every symbol arrives. */
@Composable
internal fun rememberPop(delayMs: Long = 0, spec: AnimationSpec<Float> = PopSpring): State<Float> {
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(delayMs); pop.animateTo(1f, spec) }
    return pop.asState()
}

/** Grows from 40% to full size as [pop] goes from 0 to 1. */
internal fun Modifier.popScale(pop: () -> Float) = graphicsLayer {
    val scale = 0.4f + 0.6f * pop()
    scaleX = scale; scaleY = scale
    alpha = pop().coerceIn(0f, 1f)
}

internal enum class Motion { None, Swing, Buzz, Pulse }

/** A repeating 0 → 1 phase for symbols that keep moving, or null for ones that don't. */
@Composable
private fun rememberPhase(periodMs: Int?): State<Float>? = periodMs?.let {
    rememberInfiniteTransition(label = "phase").animateFloat(0f, 1f, infiniteRepeatable(tween(it, easing = LinearEasing)), "phase")
}

/** An icon that pops in, then swings like a ringing bell, buzzes side to side or gently pulses. */
@Composable
internal fun SymbolIcon(icon: ImageVector, tint: Color, delayMs: Long = 0, motion: Motion = Motion.None) {
    val pop by rememberPop(delayMs)
    val phase = rememberPhase(
        when (motion) {
            Motion.None -> null
            Motion.Swing -> 700
            Motion.Buzz -> 120
            Motion.Pulse -> 1_100
        },
    )
    Icon(
        icon, contentDescription = null, tint = tint,
        modifier = Modifier.size(LocalSymbolSize.current).popScale { pop }.graphicsLayer {
            val wave = sin((phase?.value ?: 0f) * 2 * PI.toFloat())
            when (motion) {
                Motion.Swing -> { transformOrigin = TransformOrigin(0.5f, 0.1f); rotationZ = wave * 16f }
                Motion.Buzz -> translationX = wave * 1.dp.toPx()
                Motion.Pulse -> { scaleX *= 1f + 0.1f * wave; scaleY *= 1f + 0.1f * wave }
                Motion.None -> Unit
            }
        },
    )
}

/** A picture (app icon, sender, album cover) cropped to a circle that pops in. */
@Composable
internal fun BitmapSymbol(bitmap: Bitmap, delayMs: Long = 0) {
    val pop by rememberPop(delayMs)
    BitmapImage(bitmap, Modifier.size(LocalSymbolSize.current).popScale { pop }.clip(CircleShape))
}

/**
 * A padlock that unlocks the way a real one does, in three beats: it pops in closed, the body gives
 * a little click, then the shackle springs up and swings open on its left leg, its right leg
 * lifting clear of the body.
 *
 * It's drawn shorter than the symbol box (about 0.74 of its height, against 0.68 wide), centered,
 * so it sits at the same visual weight as the other symbols instead of towering over them.
 */
@Composable
internal fun UnlockSymbol(tint: Color) {
    val pop by rememberPop(spec = spring(dampingRatio = 0.62f, stiffness = 520f))
    val click = remember { Animatable(0f) }
    val lift = remember { Animatable(0f) }
    val swing = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(170)
        launch { click.animateTo(1f, tween(80)); click.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 900f)) }
        delay(110)
        launch { lift.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 700f)) }
        delay(70)
        swing.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 300f))
    }
    Canvas(Modifier.size(LocalSymbolSize.current).popScale { pop }) {
        val u = size.width
        val stroke = u * 0.115f
        val bodyWidth = u * 0.68f
        val bodyHeight = u * 0.42f
        val radius = u * 0.17f
        val legAbove = u * 0.07f
        val total = bodyHeight + legAbove + radius + stroke / 2
        val top = (size.height - total) / 2
        val bodyTop = top + total - bodyHeight
        val bodyLeft = (u - bodyWidth) / 2
        val leftLeg = u / 2 - radius
        val rightLeg = u / 2 + radius

        // The shackle: both legs run down into the body, so they stay "in" it until lifted out.
        val legBottom = bodyTop + bodyHeight * 0.3f
        val arcCenterY = bodyTop - legAbove
        val shackle = Path().apply {
            moveTo(leftLeg, legBottom)
            lineTo(leftLeg, arcCenterY)
            arcTo(Rect(leftLeg, arcCenterY - radius, rightLeg, arcCenterY + radius), 180f, 180f, false)
            lineTo(rightLeg, legBottom)
        }
        val raised = lift.value * u * 0.1f
        withTransform({
            translate(top = -raised)
            // Swings open around where the left leg meets the body.
            rotate(-26f * swing.value, Offset(leftLeg, bodyTop))
        }) {
            drawPath(shackle, tint, style = Stroke(stroke, cap = StrokeCap.Round))
        }

        // The body gives a small click (squashes down) as it unlocks.
        val squash = click.value
        withTransform({
            scale(1f + 0.05f * squash, 1f - 0.08f * squash, Offset(u / 2, bodyTop + bodyHeight))
        }) {
            drawRoundRect(tint, Offset(bodyLeft, bodyTop), Size(bodyWidth, bodyHeight), CornerRadius(u * 0.13f))
            val hole = Offset(u / 2, bodyTop + bodyHeight * 0.42f)
            drawCircle(Color.Black, radius = u * 0.065f, center = hole)
            drawRoundRect(Color.Black, Offset(hole.x - u * 0.03f, hole.y), Size(u * 0.06f, bodyHeight * 0.32f), CornerRadius(u * 0.03f))
        }
    }
}

/** A soft disc that pops in, then a check mark (or, with [cross], an X) drawn stroke by stroke. */
@Composable
internal fun CheckSymbol(tint: Color, delayMs: Long = 0, cross: Boolean = false) {
    val disc by rememberPop(delayMs)
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(delayMs + 120); drawn.animateTo(1f, tween(320, easing = FastOutSlowInEasing)) }
    Canvas(Modifier.size(LocalSymbolSize.current)) {
        val w = size.width
        drawCircle(tint.copy(alpha = 0.22f), radius = w / 2 * disc)
        val progress = drawn.value
        if (progress <= 0f) return@Canvas
        val stroke = w * 0.12f
        val marks = if (cross) {
            listOf(
                listOf(Offset(w * 0.33f, w * 0.33f), Offset(w * 0.67f, w * 0.67f)),
                listOf(Offset(w * 0.67f, w * 0.33f), Offset(w * 0.33f, w * 0.67f)),
            )
        } else {
            listOf(listOf(Offset(w * 0.27f, w * 0.52f), Offset(w * 0.43f, w * 0.68f), Offset(w * 0.74f, w * 0.35f)))
        }
        val total = marks.sumOf { it.zipWithNext { a, b -> (b - a).getDistance().toDouble() }.sum() }.toFloat()
        var left = progress * total
        for (mark in marks) {
            if (left <= 0f) break
            val path = Path().apply { moveTo(mark[0].x, mark[0].y) }
            for ((a, b) in mark.zipWithNext()) {
                val length = (b - a).getDistance()
                val end = if (left >= length) b else lerp(a, b, left / length)
                path.lineTo(end.x, end.y)
                left -= length
                if (left <= 0f) break
            }
            drawPath(path, tint, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A ring that fills to [fraction], or a short arc chasing around it when there's no fraction. */
@Composable
internal fun ProgressRing(fraction: Float?, tint: Color) {
    val pop by rememberPop(delayMs = 140)
    val shown by animateFloatAsState(fraction ?: 0f, spring(dampingRatio = 0.9f, stiffness = 200f), label = "ring")
    val spin = if (fraction == null) rememberPhase(900) else null
    Canvas(Modifier.size(LocalSymbolSize.current).popScale { pop }) {
        val stroke = size.width * 0.14f
        val inset = stroke / 2 + size.width * 0.06f
        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
        val topLeft = Offset(inset, inset)
        drawArc(tint.copy(alpha = 0.25f), 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
        if (spin != null) {
            drawArc(tint, spin.value * 360f - 90f, 90f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        } else {
            drawArc(tint, -90f, 360f * shown.coerceIn(0f, 1f), false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

/** A battery that fills up to [level] percent; with [blink], the charge left flashes. */
@Composable
internal fun BatterySymbol(level: Int, tint: Color, blink: Boolean = false) {
    val pop by rememberPop()
    val fill = remember { Animatable(0f) }
    LaunchedEffect(level) { delay(120); fill.animateTo(level.coerceIn(0, 100) / 100f, tween(700, easing = FastOutSlowInEasing)) }
    val flash = if (!blink) null else rememberInfiniteTransition(label = "blink")
        .animateFloat(1f, 0.25f, infiniteRepeatable(tween(450), RepeatMode.Reverse), "blink")
    Canvas(Modifier.size(LocalSymbolSize.current).popScale { pop }) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.09f
        val bodyLeft = w * 0.04f
        val bodyWidth = w * 0.82f
        val bodyHeight = h * 0.52f
        val bodyTop = (h - bodyHeight) / 2
        drawRoundRect(
            tint, Offset(bodyLeft, bodyTop), Size(bodyWidth, bodyHeight), CornerRadius(w * 0.12f), style = Stroke(stroke),
        )
        drawRoundRect(tint, Offset(bodyLeft + bodyWidth + stroke * 0.4f, h * 0.4f), Size(w * 0.08f, h * 0.2f), CornerRadius(w * 0.04f))
        val inset = stroke * 1.6f
        val inner = (bodyWidth - inset * 2) * fill.value
        // Even an empty battery shows a sliver, so there is something to flash.
        drawRoundRect(
            tint.copy(alpha = tint.alpha * (flash?.value ?: 1f)),
            Offset(bodyLeft + inset, bodyTop + inset),
            Size(inner.coerceAtLeast(w * 0.06f), bodyHeight - inset * 2),
            CornerRadius(w * 0.05f),
        )
    }
}

/** Sound waves rippling out, one arc after another: the ringer is on. */
@Composable
internal fun SoundWaves(tint: Color) {
    val pop by rememberPop(delayMs = 140)
    val phase = rememberPhase(1_100)
    Canvas(Modifier.size(LocalSymbolSize.current).popScale { pop }) {
        val w = size.width
        val center = Offset(w * 0.18f, size.height / 2)
        drawCircle(tint, radius = w * 0.09f, center = center)
        repeat(3) { i ->
            val lit = (1f - abs((phase?.value ?: 0f) * 4f - (i + 1))).coerceIn(0f, 1f)
            val radius = w * (0.3f + 0.24f * i)
            drawArc(
                tint.copy(alpha = 0.3f + 0.7f * lit), startAngle = -45f, sweepAngle = 90f, useCenter = false,
                topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2),
                style = Stroke(w * 0.1f, cap = StrokeCap.Round),
            )
        }
    }
}

/** Two zigzags shaking in opposite directions: the phone is set to vibrate. */
@Composable
internal fun BuzzLines(tint: Color) {
    val pop by rememberPop(delayMs = 140)
    val phase = rememberPhase(140)
    Canvas(Modifier.size(LocalSymbolSize.current).popScale { pop }) {
        val w = size.width
        val h = size.height
        val shake = sin((phase?.value ?: 0f) * 2 * PI.toFloat()) * w * 0.06f
        listOf(w * 0.3f to shake, w * 0.7f to -shake).forEach { (x, dx) ->
            val path = Path().apply {
                moveTo(x + dx, h * 0.12f)
                for (step in 1..4) lineTo(x + dx + (if (step % 2 == 1) w * 0.09f else -w * 0.09f), h * (0.12f + 0.19f * step))
            }
            drawPath(path, tint, style = Stroke(w * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun AlbumArt(art: Bitmap?, size: Dp, corner: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(corner)).background(Dither.colors.accentWash),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) BitmapImage(art, Modifier.fillMaxSize())
        else Icon(Icons.Rounded.MusicNote, null, Modifier.size(size * 0.6f), Dither.colors.accent)
    }
}

@Composable
internal fun BitmapImage(bitmap: Bitmap, modifier: Modifier = Modifier) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}
