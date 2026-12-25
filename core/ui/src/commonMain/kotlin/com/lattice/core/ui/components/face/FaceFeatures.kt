package com.lattice.core.ui.components.face

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.lattice.core.data.mood.Face
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin

// Every face is drawn in a 100 x 100 square and scaled to its size. Shapes and Round share the
// eyes, mouths and blush below; Line draws the same features in its own colour.

/** A feature never draws thinner than this, so an 18 dp face still shows its eyes and mouth. */
private const val MIN_FEATURE_DP = 1.8f
private const val MIN_EYE_RADIUS_DP = 1.4f
private const val MIN_EDGE_DP = 1f

/** Below this size the blush is left out. */
private const val BLUSH_MIN_DP = 24f

/** Draws [block] in 100-unit space. */
internal inline fun DrawScope.inUnits(crossinline block: DrawScope.() -> Unit) {
    val s = size.minDimension / 100f
    withTransform({ scale(s, s, pivot = Offset.Zero) }) { block() }
}

/** [dp] as units of the 100-unit square, for minimum widths. */
internal fun DrawScope.units(dp: Float): Float = dp.dp.toPx() * 100f / size.minDimension

internal fun DrawScope.edgeWidth(w: Float): Float = max(w, units(MIN_EDGE_DP))

internal fun strokeOf(w: Float) = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun parse(d: String): Path = PathParser().parsePathString(d).toPath()

private val awfulEyes by lazy { parse("M27 36L39 43L27 49M73 36L61 43L73 49") }
private val greatEyes by lazy { parse("M27 44Q34 32 41 44M59 44Q66 32 73 44") }
private val badBrows by lazy { parse("M25 36Q33 34 40 29M75 36Q67 34 60 29") }

internal fun DrawScope.drawEyes(face: Face, ink: Color, w: Float) {
    val sw = max(w, units(MIN_FEATURE_DP))
    when (face) {
        Face.AWFUL -> drawPath(awfulEyes, ink, style = strokeOf(sw))

        Face.GREAT -> drawPath(greatEyes, ink, style = strokeOf(sw))

        else -> {
            val y = if (face == Face.BAD) 47f else 43f
            val k = max(1f, units(MIN_EYE_RADIUS_DP) / 5.2f)
            for (x in floatArrayOf(35f, 65f)) {
                drawOval(ink, Offset(x - 5.2f * k, y - 7f * k), Size(10.4f * k, 14f * k))
            }
            if (face == Face.BAD) drawPath(badBrows, ink, style = strokeOf(max(w * 0.85f, units(MIN_FEATURE_DP * 0.85f))))
        }
    }
}

/** A mouth as the same path commands flat and finished, so [progress] can open it. */
private val mouths = listOf(
    "M30 70Q36 70 41 70Q46 70 51 70Q56 70 60 70Q65 70 70 70" to "M30 74Q35 63 41 70Q46 77 51 70Q56 63 60 70Q65 77 70 68",
    "M34 68Q50 68 66 68" to "M33 74Q50 58 67 74",
    "M35 68Q50 68 65 68" to "M35 68Q50 67 65 66",
    "M32 64Q50 64 68 64" to "M30 60Q50 80 70 60",
    "M30 60Q50 60 70 60Q66 62 50 62Q34 62 30 60Z" to "M26 55Q50 61 74 55Q73 84 50 84Q27 84 26 55Z",
)

private val number = Regex("-?\\d+(\\.\\d+)?")

/** [flat] moved [t] of the way to [finished]: every number, the commands staying the same. */
internal fun lerpPath(flat: String, finished: String, t: Float): String {
    val to = number.findAll(finished).map { it.value.toFloat() }.toList()
    var i = 0
    return number.replace(flat) { m ->
        val a = m.value.toFloat()
        val v = a + (to[i++] - a) * t
        (round(v * 100f) / 100f).toString()
    }
}

private val finishedMouths by lazy { mouths.map { parse(it.second) } }

internal fun mouthPath(face: Face, progress: Float): Path =
    if (progress >= 1f) finishedMouths[face.ordinal] else mouths[face.ordinal].let { parse(lerpPath(it.first, it.second, progress)) }

internal fun DrawScope.drawMouth(face: Face, ink: Color, tongue: Color, w: Float, progress: Float) {
    val path = mouthPath(face, progress)
    if (face == Face.GREAT) {
        drawPath(path, ink, style = Fill)
        drawPath(path, ink, style = strokeOf(3f))
        if (progress > 0f) {
            drawOval(tongue, Offset(39f, 77f - 5f * progress), Size(22f, 10f * progress))
        }
    } else {
        drawPath(path, ink, style = strokeOf(max(w, units(MIN_FEATURE_DP))))
    }
}

internal fun DrawScope.drawBlush(face: Face, colour: Color, alpha: Float) {
    if (face.ordinal < Face.GOOD.ordinal || size.minDimension < BLUSH_MIN_DP.dp.toPx()) return
    val c = colour.copy(alpha = alpha)
    drawOval(c, Offset(14f, 57f - 4.6f), Size(14f, 9.2f))
    drawOval(c, Offset(72f, 57f - 4.6f), Size(14f, 9.2f))
}

/** A scalloped circle: [n] soft bumps of height [a] around radius [r]. */
internal fun scallop(n: Int, r: Float, a: Float): Path {
    val p = Path()
    val steps = 120
    for (k in 0..steps) {
        val t = k.toFloat() / steps * 2f * PI.toFloat()
        val q = r + a * cos(n * t)
        val x = 50f + q * sin(t)
        val y = 50f - q * cos(t)
        if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    return p
}

/** A frazzled burst of [n] points between radii [r0] and [r1], each point softened. */
internal fun burst(n: Int, r0: Float, r1: Float): Path {
    val count = 2 * n
    val pts = List(count) { k ->
        val t = k.toFloat() / count * 2f * PI.toFloat() + 0.17f
        val q = if (k % 2 == 1) r0 else r1
        Offset(50f + q * sin(t), 50f - q * cos(t))
    }
    fun mid(a: Offset, b: Offset, u: Float) = Offset(a.x + (b.x - a.x) * u, a.y + (b.y - a.y) * u)
    val path = Path()
    pts.forEachIndexed { k, p ->
        val before = pts[(k + count - 1) % count]
        val after = pts[(k + 1) % count]
        val i = mid(p, before, 0.3f)
        val o = mid(p, after, 0.3f)
        if (k == 0) path.moveTo(i.x, i.y) else path.lineTo(i.x, i.y)
        path.quadraticTo(p.x, p.y, o.x, o.y)
    }
    path.close()
    return path
}

internal val circleBody by lazy { Path().apply { addOval(Rect(4f, 4f, 96f, 96f)) } }

/** Shapes' bodies, awful to great. */
internal val shapeBodies: List<Path> by lazy {
    listOf(
        burst(9, 41f, 48.5f),
        parse("M50 7C72 7 88 25 92 49C96 74 84 95 50 95C16 95 4 74 8 49C12 25 28 7 50 7Z"),
        parse("M50 5C82 5 95 18 95 50C95 82 82 95 50 95C18 95 5 82 5 50C5 18 18 5 50 5Z"),
        Path().apply { addOval(Rect(4f, 4f, 96f, 96f)) },
        scallop(10, 46.5f, 2.8f),
    )
}
