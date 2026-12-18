package app.coda.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.util.LruCache
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ---------- palette / cover ----------
// Bounded cache (~16MB): the old unbounded map + full-size decode OOM-crashed
// the app mid-song after browsing covers.
private val coverCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

private fun thumbUrl(url: String): String =
    if (url.contains("music.126.net") && !url.contains("param="))
        url + (if (url.contains("?")) "&" else "?") + "param=512y512"
    else url

/** Decode with bounds + sampling so a huge cover never allocates full-size. */
private fun decodeSampled(bytes: ByteArray, maxDim: Int = 512): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxDim &&
        bounds.outHeight / (sample * 2) >= maxDim) sample *= 2
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

@Composable
fun rememberCover(url: String): Bitmap? {
    val state by produceState<Bitmap?>(initialValue = coverCache.get(url), url) {
        if (url.isEmpty()) { value = null; return@produceState }
        coverCache.get(url)?.let { value = it; return@produceState }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = Http.request(thumbUrl(url), timeoutMs = 10000).bytes
                if (bytes.size > 8 * 1024 * 1024) null
                else decodeSampled(bytes)?.also { coverCache.put(url, it) }
            }.getOrNull()
        }
    }
    return state
}

val DefaultPalette = listOf(Color(0xFF14424E), Color(0xFF0B0E16), Color(0xFF3A2140))

/** Cover-derived colours, smoothly animated when the track changes. */
@Composable
fun rememberPaletteColors(cover: Bitmap?): List<Color> {
    val raw by produceState(initialValue = DefaultPalette, cover) {
        value = withContext(Dispatchers.Default) {
            if (cover == null || cover.isRecycled) DefaultPalette
            else runCatching {
                val p = Palette.from(cover).maximumColorCount(12).generate()
                fun pick(c: Int, fallback: Color): Color =
                    if (c == 0) fallback else Color(c)
                listOf(
                    pick(p.getVibrantColor(0), DefaultPalette[0]),
                    pick(p.getDarkVibrantColor(0), DefaultPalette[1]),
                    pick(p.getMutedColor(0), DefaultPalette[2]),
                )
            }.getOrDefault(DefaultPalette)
        }
    }
    val c0 by animateColorAsState(raw[0], tween(900), label = "pal0")
    val c1 by animateColorAsState(raw[1], tween(900), label = "pal1")
    val c2 by animateColorAsState(raw[2], tween(900), label = "pal2")
    return listOf(c0, c1, c2)
}

// ---------- ambient background ----------

/**
 * Full-screen backdrop in the spirit of the original: the current cover,
 * heavily blurred and darkened, with palette colours slowly flowing over it.
 * With nothing playing, soft colour orbs drift on a deep gradient.
 */
@Composable
fun AmbientBackground(cover: Bitmap?, modifier: Modifier = Modifier) {
    val colors = rememberPaletteColors(cover)
    val transition = rememberInfiniteTransition(label = "ambient")
    val tState = transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse),
        label = "ambientT",
    )
    Box(modifier.fillMaxSize().background(Color(0xFF08090E))) {
        if (cover != null && !cover.isRecycled) {
            // 72px downscale stretched full-screen = soft blur, no RenderEffect
            // (full-screen blur(70.dp) + infinite animation crashed/OOMed on
            // some devices during playback).
            val tiny = remember(cover) {
                runCatching {
                    Bitmap.createScaledBitmap(cover, 72, 72, true)
                }.getOrNull()
            }
            if (tiny != null) {
                Image(
                    tiny.asImageBitmap(), null,
                    Modifier.fillMaxSize()
                        .graphicsLayer(scaleX = 1.25f, scaleY = 1.25f, alpha = 0.85f),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        // flowing palette wash
        Canvas(Modifier.fillMaxSize()) {
            val t = tState.value // draw-phase read: redraw only, no recompose
            val w = size.width
            val h = size.height
            drawRect(
                Brush.linearGradient(
                    colors = listOf(
                        colors[0].copy(alpha = 0.55f),
                        colors[1].copy(alpha = 0.72f),
                        colors[2].copy(alpha = 0.55f),
                    ),
                    start = Offset(t * w * 0.7f, 0f),
                    end = Offset(w - t * w * 0.7f, h),
                )
            )
            // drifting orbs
            val orbs = listOf(
                Triple(colors[0], 0.22f, 0.16f),
                Triple(colors[2], 0.85f, 0.42f),
                Triple(colors[0], 0.55f, 0.92f),
            )
            orbs.forEachIndexed { i, (color, fx, fy) ->
                val phase = t * 2f * PI.toFloat() + i * 2.1f
                val cx = (fx + 0.06f * cos(phase)) * w
                val cy = (fy + 0.05f * sin(phase)) * h
                val r = w * 0.62f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color.copy(alpha = 0.34f), Color.Transparent),
                        center = Offset(cx, cy), radius = r,
                    ),
                    radius = r, center = Offset(cx, cy),
                )
            }
            // vignette for legibility
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.18f),
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.42f),
                    )
                )
            )
        }
    }
}

// ---------- glass surfaces ----------

fun Modifier.glass(
    corner: Dp = 24.dp,
    alpha: Float = 0.10f,
    borderAlpha: Float = 0.22f,
    elevation: Dp = 12.dp,
): Modifier {
    val shape = RoundedCornerShape(corner)
    return this
        .shadow(elevation, shape, ambientColor = Color.Black.copy(alpha = 0.5f),
            spotColor = Color.Black.copy(alpha = 0.5f))
        .clip(shape)
        .background(
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = alpha + 0.05f),
                    Color.White.copy(alpha = alpha * 0.55f),
                    Color.White.copy(alpha = alpha),
                ),
                start = Offset(0f, 0f), end = Offset(600f, 900f),
            )
        )
        .border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = borderAlpha + 0.14f),
                    Color.White.copy(alpha = borderAlpha * 0.35f),
                    Color.White.copy(alpha = borderAlpha),
                ),
                start = Offset(0f, 0f), end = Offset(500f, 700f),
            ),
            shape = shape,
        )
}

@Composable
fun GlassBox(
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    alpha: Float = 0.10f,
    content: @Composable () -> Unit,
) {
    Box(modifier.glass(corner, alpha)) { content() }
}

@Composable
fun Cover(url: String, size: Dp, corner: Dp = 12.dp, modifier: Modifier = Modifier) {
    val bmp = rememberCover(url)
    Box(
        modifier.size(size)
            .shadow(8.dp, RoundedCornerShape(corner),
                ambientColor = Color.Black.copy(alpha = 0.45f),
                spotColor = Color.Black.copy(alpha = 0.45f))
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(listOf(Color(0xFF2C3548), Color(0xFF171B28)))
            )
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(corner)),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            GlassIcon(IconKind.Note, Modifier.size(size * 0.44f), Color.White.copy(alpha = 0.55f))
        }
    }
}

// ---------- icons (drawn, no emoji) ----------

enum class IconKind {
    Play, Pause, Next, Prev, Heart, HeartFilled, Plus, Search, Library,
    Note, ChevronDown, List, Lyrics, Shuffle, Repeat, RepeatOne, Check, Close,
}

@Composable
fun GlassIcon(kind: IconKind, modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        fun x(f: Float) = f * w
        fun y(f: Float) = f * h
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
        when (kind) {
            IconKind.Play -> drawPath(Path().apply {
                moveTo(x(0.30f), y(0.18f)); lineTo(x(0.30f), y(0.82f)); lineTo(x(0.84f), y(0.50f)); close()
            }, tint)
            IconKind.Pause -> {
                drawRoundRect(tint, Offset(x(0.24f), y(0.18f)), Size(x(0.17f), y(0.64f)), CornerRadius(x(0.05f)))
                drawRoundRect(tint, Offset(x(0.59f), y(0.18f)), Size(x(0.17f), y(0.64f)), CornerRadius(x(0.05f)))
            }
            IconKind.Next -> {
                drawPath(Path().apply {
                    moveTo(x(0.16f), y(0.20f)); lineTo(x(0.16f), y(0.80f)); lineTo(x(0.62f), y(0.50f)); close()
                }, tint)
                drawRoundRect(tint, Offset(x(0.70f), y(0.20f)), Size(x(0.13f), y(0.60f)), CornerRadius(x(0.04f)))
            }
            IconKind.Prev -> {
                drawPath(Path().apply {
                    moveTo(x(0.84f), y(0.20f)); lineTo(x(0.84f), y(0.80f)); lineTo(x(0.38f), y(0.50f)); close()
                }, tint)
                drawRoundRect(tint, Offset(x(0.17f), y(0.20f)), Size(x(0.13f), y(0.60f)), CornerRadius(x(0.04f)))
            }
            IconKind.Heart, IconKind.HeartFilled -> {
                val path = Path().apply {
                    moveTo(x(0.50f), y(0.86f))
                    cubicTo(x(0.10f), y(0.58f), x(0.06f), y(0.34f), x(0.20f), y(0.20f))
                    cubicTo(x(0.33f), y(0.08f), x(0.47f), y(0.14f), x(0.50f), y(0.28f))
                    cubicTo(x(0.53f), y(0.14f), x(0.67f), y(0.08f), x(0.80f), y(0.20f))
                    cubicTo(x(0.94f), y(0.34f), x(0.90f), y(0.58f), x(0.50f), y(0.86f))
                    close()
                }
                if (kind == IconKind.HeartFilled) drawPath(path, tint)
                else drawPath(path, tint, style = stroke)
            }
            IconKind.Plus -> {
                drawLine(tint, Offset(x(0.50f), y(0.18f)), Offset(x(0.50f), y(0.82f)), w * 0.10f, StrokeCap.Round)
                drawLine(tint, Offset(x(0.18f), y(0.50f)), Offset(x(0.82f), y(0.50f)), w * 0.10f, StrokeCap.Round)
            }
            IconKind.Search -> {
                drawCircle(tint, radius = x(0.30f), center = Offset(x(0.42f), y(0.42f)), style = stroke)
                drawLine(tint, Offset(x(0.65f), y(0.65f)), Offset(x(0.86f), y(0.86f)), w * 0.10f, StrokeCap.Round)
            }
            IconKind.Library -> {
                drawRoundRect(tint, Offset(x(0.14f), y(0.16f)), Size(x(0.30f), y(0.68f)), CornerRadius(x(0.05f)), style = stroke)
                drawLine(tint, Offset(x(0.58f), y(0.20f)), Offset(x(0.72f), y(0.80f)), w * 0.09f, StrokeCap.Round)
                drawLine(tint, Offset(x(0.76f), y(0.16f)), Offset(x(0.90f), y(0.76f)), w * 0.09f, StrokeCap.Round)
            }
            IconKind.Note -> {
                drawCircle(tint, radius = x(0.16f), center = Offset(x(0.34f), y(0.76f)))
                drawCircle(tint, radius = x(0.16f), center = Offset(x(0.76f), y(0.66f)))
                drawLine(tint, Offset(x(0.49f), y(0.76f)), Offset(x(0.49f), y(0.20f)), w * 0.09f, StrokeCap.Round)
                drawLine(tint, Offset(x(0.91f), y(0.66f)), Offset(x(0.91f), y(0.12f)), w * 0.09f, StrokeCap.Round)
                drawLine(tint, Offset(x(0.49f), y(0.20f)), Offset(x(0.91f), y(0.12f)), w * 0.13f, StrokeCap.Round)
            }
            IconKind.ChevronDown -> drawPath(Path().apply {
                moveTo(x(0.18f), y(0.34f)); lineTo(x(0.50f), y(0.68f)); lineTo(x(0.82f), y(0.34f))
            }, tint, style = stroke)
            IconKind.List -> {
                listOf(0.26f, 0.50f, 0.74f).forEach { fy ->
                    drawCircle(tint, radius = x(0.055f), center = Offset(x(0.16f), y(fy)))
                    drawLine(tint, Offset(x(0.34f), y(fy)), Offset(x(0.88f), y(fy)), w * 0.09f, StrokeCap.Round)
                }
            }
            IconKind.Lyrics -> {
                listOf(0.50f to 0.22f, 0.72f to 0.44f, 0.40f to 0.66f, 0.62f to 0.88f).forEach { (len, fy) ->
                    drawLine(tint, Offset(x(0.14f), y(fy)), Offset(x(0.14f + len), y(fy)), w * 0.09f, StrokeCap.Round)
                }
            }
            IconKind.Shuffle -> {
                drawPath(Path().apply {
                    moveTo(x(0.12f), y(0.28f))
                    cubicTo(x(0.45f), y(0.28f), x(0.55f), y(0.72f), x(0.80f), y(0.72f))
                }, tint, style = stroke)
                drawPath(Path().apply {
                    moveTo(x(0.12f), y(0.72f))
                    cubicTo(x(0.45f), y(0.72f), x(0.55f), y(0.28f), x(0.80f), y(0.28f))
                }, tint, style = stroke)
                drawPath(Path().apply {
                    moveTo(x(0.68f), y(0.14f)); lineTo(x(0.88f), y(0.28f)); lineTo(x(0.68f), y(0.42f)); close()
                }, tint)
                drawPath(Path().apply {
                    moveTo(x(0.68f), y(0.58f)); lineTo(x(0.88f), y(0.72f)); lineTo(x(0.68f), y(0.86f)); close()
                }, tint)
            }
            IconKind.Repeat, IconKind.RepeatOne -> {
                drawPath(Path().apply {
                    moveTo(x(0.20f), y(0.38f))
                    cubicTo(x(0.20f), y(0.22f), x(0.34f), y(0.16f), x(0.50f), y(0.16f))
                    lineTo(x(0.76f), y(0.16f))
                }, tint, style = stroke)
                drawPath(Path().apply {
                    moveTo(x(0.80f), y(0.62f))
                    cubicTo(x(0.80f), y(0.78f), x(0.66f), y(0.84f), x(0.50f), y(0.84f))
                    lineTo(x(0.24f), y(0.84f))
                }, tint, style = stroke)
                drawPath(Path().apply {
                    moveTo(x(0.64f), y(0.04f)); lineTo(x(0.86f), y(0.16f)); lineTo(x(0.64f), y(0.28f)); close()
                }, tint)
                drawPath(Path().apply {
                    moveTo(x(0.36f), y(0.72f)); lineTo(x(0.14f), y(0.84f)); lineTo(x(0.36f), y(0.96f)); close()
                }, tint)
                if (kind == IconKind.RepeatOne) {
                    drawLine(tint, Offset(x(0.50f), y(0.36f)), Offset(x(0.50f), y(0.64f)), w * 0.10f, StrokeCap.Round)
                }
            }
            IconKind.Check -> drawPath(Path().apply {
                moveTo(x(0.16f), y(0.54f)); lineTo(x(0.42f), y(0.78f)); lineTo(x(0.86f), y(0.24f))
            }, tint, style = stroke)
            IconKind.Close -> {
                drawLine(tint, Offset(x(0.22f), y(0.22f)), Offset(x(0.78f), y(0.78f)), w * 0.10f, StrokeCap.Round)
                drawLine(tint, Offset(x(0.78f), y(0.22f)), Offset(x(0.22f), y(0.78f)), w * 0.10f, StrokeCap.Round)
            }
        }
    }
}

@Composable
fun GlassIconButton(
    kind: IconKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    tint: Color = Color.White,
    filled: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.size(size)
            .then(
                if (filled) Modifier
                    .shadow(10.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.4f),
                        spotColor = Color.Black.copy(alpha = 0.4f))
                    .clip(CircleShape)
                    .background(Color.White)
                else Modifier.glass(corner = size / 2, alpha = 0.10f, elevation = 6.dp)
            )
            .clickable(interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        GlassIcon(kind, Modifier.size(iconSize), if (filled) Color(0xFF101014) else tint)
    }
}

// ---------- type ----------

object CodaType {
    val LargeTitle = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
    val Title = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
    val Section = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp)
    val SongName = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium)
    val Caption = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal)
    val Tiny = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp)
}

val TextPrimary = Color.White
val TextSecondary = Color.White.copy(alpha = 0.62f)
val TextTertiary = Color.White.copy(alpha = 0.42f)

@Composable
fun SectionHeader(title: String, trailing: @Composable (() -> Unit)? = null) {
    androidx.compose.foundation.layout.Row(
        Modifier.padding(start = 20.dp, end = 12.dp, top = 26.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Text(
            title, style = CodaType.Section, color = TextPrimary,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}
