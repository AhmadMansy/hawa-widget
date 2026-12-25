package com.hawa.airwidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.View
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Draws the whole widget. Units are dp; the canvas is scaled by the screen density. */
class Renderer(private val context: Context) {
    private val res = context.resources
    private val locale = res.configuration.locales[0]
    private val rtl = res.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    private val numbers = NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = false }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val levels = res.getStringArray(R.array.levels)
    private val advice = res.getStringArray(R.array.advice)
    private lateinit var c: Canvas
    private var w = 0f
    private var h = 0f
    private var now = 0L
    private var hint = ""

    private enum class Side { START, CENTER, END }

    fun bitmap(s: Snapshot, width: Float, height: Float, now: Long = System.currentTimeMillis(), busy: Boolean = false): Bitmap {
        hint = str(if (busy) R.string.loading_short else R.string.tap_to_load)
        // 2.6x is as sharp as the eye needs and keeps large widgets under the launcher's memory limit.
        val scale = min(res.displayMetrics.density, 2.6f).coerceAtLeast(1f)
        val bitmap = Bitmap.createBitmap((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        c = Canvas(bitmap).apply { scale(scale, scale) }
        w = width
        h = height
        this.now = now
        c.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, w, h), corner(), corner(), Path.Direction.CW) })
        landscape(s, now)
        when {
            isStrip(h) -> strip(s)
            h >= 250 && s.hours.size > 3 -> {
                val split = h - 104
                if (w < 250) small(s, split) else wide(s, split)
                forecast(s, split, h - 14)
            }
            w < 250 -> small(s, h)
            else -> wide(s, h)
        }
        return bitmap
    }

    fun describe(s: Snapshot): String = listOfNotNull(
        Store(context).cityName,
        s.aqi?.let { "${str(R.string.us_aqi)} ${num(it)}, ${levels[levelOf(it)]}" } ?: str(R.string.tap_to_load),
        s.weather?.let { deg(it.temp) },
        s.aqi?.let { sourceLine(s) },
    ).joinToString(", ")

    // ---- layouts

    private fun strip(s: Snapshot) {
        val level = s.aqi?.let(::levelOf)
        val tile = min(h - 16, 64f)
        val top = (h - tile) / 2
        val box = box(8f, top, 8 + tile * 1.15f, top + tile)
        fill.color = level?.let { COLORS[it] } ?: GHOST
        c.drawRoundRect(box, 16f, 16f, fill)
        textAt(s.aqi?.let(::num) ?: "·", box.centerX(), box.centerY() + tile * .15f, tile * .42f, 800, level?.let(::ink) ?: Color.WHITE, Paint.Align.CENTER, box.width() - 8)
        val textStart = 8 + tile * 1.15f + 12
        val temp = s.weather?.let { deg(it.temp) }
        val tempWidth = if (temp == null) 0f else paint(26f, 700).measureText(temp)
        val iconRoom = if (w >= 230) 36f else 0f
        if (temp != null) {
            text(temp, w - 14, h / 2 + 9, 26f, 700, Side.END, 90f)
            if (iconRoom > 0) weatherIcon(s, x(w - 14 - tempWidth - 20), h / 2, 26f)
        }
        val room = w - textStart - tempWidth - iconRoom - 24
        if (room > 50) {
            text(level?.let { levels[it] } ?: hint, textStart, h / 2 - 2, 14f, 700, Side.START, room)
            text(listOfNotNull(Store(context).cityName, s.aqi?.let { source(s) }).joinToString(" · "), textStart, h / 2 + 15, 11.5f, 400, Side.START, room, SOFT)
        }
    }

    private fun small(s: Snapshot, bottom: Float) {
        val p = 15f
        val tight = bottom < 140
        val level = s.aqi?.let(::levelOf)
        text(Store(context).cityName, p, if (tight) 21f else 28f, if (tight) 12f else 13.5f, 600, Side.START, w - p - 44)
        val base = bottom - p
        val size = ((base - 60) * .44f).coerceIn(26f, 58f).let { if (tight) 26f else it }
        // Number and pill sit in the middle of the room between the header and the weather row.
        val pillTop = min(34 + (base - 60) / 2 + size * .2f + 8, base - 45)
        val line = pillTop - 8
        val value = s.aqi?.let(::num) ?: "··"
        val valueWidth = paint(size, 800).measureText(value)
        text(value, p, line, size, 800, Side.START, w - 2 * p)
        if (s.aqi != null) text(source(s), p + valueWidth + 7, line, 10.5f, 500, Side.START, w - valueWidth - 2 * p - 7, SOFT)
        if (level != null) {
            pill(levels[level], level, p, pillTop, 11.5f, w - 2 * p)
        } else text(hint, p, pillTop + 13, 11f, 500, Side.START, w - 2 * p, SOFT)
        s.weather?.let {
            weatherIcon(s, x(p + 10), base - 7, 21f)
            text(deg(it.temp), p + 27, base, 19f, 700, Side.START, 60f)
            if (it.high != null && it.low != null && w >= 145)
                text(str(R.string.hilo, deg(it.high), deg(it.low)), w - p, base - 1, 10.5f, 500, Side.END, w - 2 * p - 78, SOFT)
        }
    }

    private fun wide(s: Snapshot, bottom: Float) {
        val p = 16f
        val level = s.aqi?.let(::levelOf)
        val d = min(bottom - 2 * p + 8, w * .4f)
        val cy = bottom / 2 + d * .05f
        gauge(s.aqi, x(p + d / 2), cy, d)

        val start = p + d + 18
        val room = w - start - p
        // Lines are dropped, never squeezed, when the cell is low.
        val showAdvice = bottom >= 128
        val showFooter = bottom >= 150
        val block = 18f + 44 + 26 + (if (showAdvice) 18 else 0) + (if (showFooter) 17 else 0)
        val gap = ((bottom - 2 * 13 - block) / 4).coerceIn(0f, 9f)
        var y = (bottom - block - gap * 4) / 2 + 14
        text(Store(context).cityName, start, y, 14f, 600, Side.START, room - 30)
        y += 42 + gap
        s.weather?.let {
            val t = deg(it.temp)
            val tw = paint(38f, 700).measureText(t)
            text(t, start, y, 38f, 700, Side.START, room)
            weatherIcon(s, x(start + tw + 24), y - 13, 30f)
            val rest = room - tw - 48
            if (rest > 44) {
                text(str(R.string.feels, deg(it.feels)), start + tw + 48, y - 16, 11f, 500, Side.START, rest)
                if (it.high != null && it.low != null)
                    text(str(R.string.hilo, deg(it.high), deg(it.low)), start + tw + 48, y - 1, 11f, 500, Side.START, rest, SOFT)
            }
        }
        y += 11 + gap
        if (level != null) pill(levels[level], level, start, y, 12.5f, room)
        else text(hint, start, y + 14, 12.5f, 500, Side.START, room)
        y += 21
        if (showAdvice && level != null) {
            y += 14 + gap
            text(advice[level], start, y, 12f, 500, Side.START, room)
        }
        if (showFooter) {
            y += 16 + gap
            val footer = if (s.aqi == null) "" else sourceLine(s)
            val full = listOfNotNull(s.weather?.let { str(R.string.humidity, percent(it.humidity)) }, footer.ifEmpty { null })
                .joinToString("\u00A0 · \u00A0")
            val fits = paint(10.5f, 400).measureText(full) <= room
            text(if (fits) full else footer, start, y, 10.5f, 400, Side.START, room, SOFT)
        }
    }

    private fun forecast(s: Snapshot, top: Float, bottom: Float) {
        val p = 16f
        fill.color = Color.argb(70, 0, 0, 0)
        c.drawRoundRect(RectF(8f, top, w - 8, h - 8), 18f, 18f, fill)
        val hours = if (w < 250) s.hours.take(12) else s.hours
        val best = hours.minBy { it.aqi }
        val clean = str(R.string.cleanest, hour(best.time))
        val cleanWidth = paint(11f, 600).measureText(clean)
        text(clean, w - p - 2, top + 20, 11f, 600, Side.END, w - 2 * p)
        val left = w - 2 * p - cleanWidth - 14
        if (w >= 250) text(str(R.string.next24), p + 2, top + 20, 11f, 500, Side.START, left, SOFT)

        val base = bottom - 14
        val room = base - top - 30
        val step = (w - 2 * p) / hours.size
        val peak = hours.maxOf { it.aqi }.coerceAtLeast(100).toFloat()
        hours.forEachIndexed { i, item ->
            val from = p + i * step
            val height = (item.aqi / peak * room).coerceAtLeast(5f)
            fill.color = COLORS[levelOf(item.aqi)]
            val r = min(step * .33f, 4f)
            c.drawRoundRect(box(from + step * .16f, base - height, from + step * .84f, base), r, r, fill)
            if (i % 6 == 0) text(hour(item.time), from + step * .16f, bottom, 9.5f, 500, Side.START, step * 6 - 4, SOFT)
        }
    }

    // ---- parts

    private fun gauge(aqi: Int?, cx: Float, cy: Float, d: Float) {
        val stroke = d * .085f
        val r = (d - stroke) / 2
        val arc = RectF(cx - r, cy - r, cx + r, cy + r)
        val sweep = 250f
        val from = 270 - sweep / 2
        val each = sweep / 6
        val at = aqi?.let(::position)
        line.strokeWidth = stroke
        for (i in 0..5) {
            line.color = COLORS[i]
            line.alpha = if (at != null && at >= i) 255 else 95
            c.drawArc(arc, from + i * each + 4.5f, each - 9, false, line)
        }
        if (at != null) {
            val a = Math.toRadians((from + at * each).toDouble())
            val mx = cx + r * cos(a).toFloat()
            val my = cy + r * sin(a).toFloat()
            fill.color = Color.WHITE
            c.drawCircle(mx, my, stroke * .92f, fill)
            fill.color = COLORS[levelOf(aqi)]
            c.drawCircle(mx, my, stroke * .55f, fill)
        }
        textAt(aqi?.let(::num) ?: "··", cx, cy + d * .12f, d * .34f, 800, Color.WHITE, Paint.Align.CENTER, d * .68f)
        textAt(str(R.string.us_aqi), cx, cy + d * .27f, d * .09f, 500, SOFT, Paint.Align.CENTER, d * .6f)
    }

    /** 0..6 along the gauge: every band is equally wide, as on the official scale. */
    private fun position(aqi: Int): Float {
        val edges = intArrayOf(0, 50, 100, 150, 200, 300, 500)
        val i = levelOf(aqi)
        return i + ((aqi - edges[i]).toFloat() / (edges[i + 1] - edges[i])).coerceIn(0f, 1f)
    }

    private fun pill(label: String, level: Int, start: Float, top: Float, size: Float, room: Float) {
        val width = min(paint(size, 700).measureText(label) + 20, room) // tight cells keep 7 at each side
        val height = size + 9
        val box = box(start, top, start + width, top + height)
        fill.color = COLORS[level]
        c.drawRoundRect(box, height / 2, height / 2, fill)
        textAt(label, box.centerX(), box.centerY() + size * .35f, size, 700, ink(level), Paint.Align.CENTER, width - 14)
    }

    private fun landscape(s: Snapshot, now: Long) {
        val haze = s.aqi?.let { position(it) / 6 } ?: .15f
        val sun = s.weather
        val twilight = sun?.sunrise != null && sun.sunset != null &&
            (abs(now - sun.sunrise) < 40 * 60_000 || abs(now - sun.sunset) < 40 * 60_000)
        val night = isNight(s, now)
        val grey = sun != null && sun.sky !in listOf(Sky.CLEAR, Sky.PARTLY)
        val (high, low) = when {
            twilight -> 0xFF2E2A5E.toInt() to 0xFFA8543F.toInt()
            night -> 0xFF0A1330.toInt() to 0xFF2A3B6B.toInt()
            grey -> 0xFF33475C.toInt() to 0xFF5C7389.toInt()
            else -> 0xFF0E4F94.toInt() to 0xFF3C82B4.toInt()
        }
        val dust = if (night) 0xFF4A3F4A.toInt() else 0xFF8A6A48.toInt()
        val bottom = mix(low, dust, haze * .85f)
        fill.shader = LinearGradient(0f, 0f, 0f, h, mix(high, dust, haze * .3f), bottom, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null

        if (night && !grey) for (i in 0 until 26) {
            // A fixed scatter, hidden by haze like the real thing.
            fill.color = Color.argb(((1 - haze) * (60 + i * 37 % 120)).toInt(), 255, 255, 255)
            c.drawCircle((i * 73 % 101) / 101f * w, (i * 41 % 67) / 67f * h * .55f, if (i % 5 == 0) 1.1f else .7f, fill)
        } else if (!night) {
            val gx = x(w * .9f)
            fill.shader = RadialGradient(gx, h * .62f, w * .4f, Color.argb(80, 255, 205, 130), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, fill)
            fill.shader = null
        }

        // Giza on the horizon: the dirtier the air, the more it fades into the sky.
        val ground = if (night) 0xFF0A1026.toInt() else 0xFF2A2F45.toInt()
        val u = min(h, 190f)
        pyramid(.62f, u * .26f, mix(ground, bottom, .62f + haze * .33f))
        pyramid(.94f, u * .30f, mix(ground, bottom, .5f + haze * .4f))
        pyramid(.79f, u * .42f, mix(ground, bottom, .36f + haze * .45f))
        fill.color = mix(ground, bottom, .22f + haze * .3f)
        c.drawPath(Path().apply {
            moveTo(0f, h - u * .1f)
            cubicTo(w * .3f, h - u * .2f, w * .55f, h - u * .02f, w, h - u * .13f)
            lineTo(w, h); lineTo(0f, h); close()
        }, fill)
    }

    private fun pyramid(at: Float, height: Float, color: Int) {
        val cx = x(w * at)
        val base = h - min(h, 190f) * .05f
        val half = height * .8f
        fill.color = color
        c.drawPath(Path().apply { moveTo(cx - half, base); lineTo(cx, base - height); lineTo(cx + half, base); close() }, fill)
        fill.color = Color.argb(26, 255, 255, 255) // the lit face
        c.drawPath(Path().apply { moveTo(cx - half, base); lineTo(cx, base - height); lineTo(cx + half * .3f, base); close() }, fill)
    }

    private fun isNight(s: Snapshot, now: Long): Boolean {
        val rise = s.weather?.sunrise
        val set = s.weather?.sunset
        if (rise != null && set != null) {
            // The cached day may be yesterday's: compare by time of day.
            val day = 24 * Store.HOUR
            return Math.floorMod(now - rise, day) > set - rise
        }
        return java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) !in 6..18
    }

    private fun weatherIcon(s: Snapshot, cx: Float, cy: Float, size: Float) {
        val sky = s.weather?.sky ?: return
        val u = size / 24
        val night = isNight(s, now)
        fun orb(ox: Float, oy: Float, r: Float) {
            fill.color = if (night) 0xFFF1E6C8.toInt() else 0xFFFFCB57.toInt()
            if (night) {
                val moon = Path().apply { addCircle(ox, oy, r, Path.Direction.CW) }
                moon.op(Path().apply { addCircle(ox + r * .5f, oy - r * .35f, r * .85f, Path.Direction.CW) }, Path.Op.DIFFERENCE)
                c.drawPath(moon, fill)
            } else {
                c.drawCircle(ox, oy, r * .68f, fill)
                line.color = fill.color
                line.strokeWidth = 1.9f * u
                for (i in 0 until 8) {
                    val a = i * Math.PI / 4
                    val dx = cos(a).toFloat()
                    val dy = sin(a).toFloat()
                    c.drawLine(ox + dx * r * .98f, oy + dy * r * .98f, ox + dx * r * 1.2f, oy + dy * r * 1.2f, line)
                }
            }
        }
        fun cloud(oy: Float) {
            fill.color = 0xFFE9EFF6.toInt()
            c.drawCircle(cx - 5 * u, cy + oy + 2 * u, 4.6f * u, fill)
            c.drawCircle(cx + 1 * u, cy + oy - 1.5f * u, 6.2f * u, fill)
            c.drawCircle(cx + 6.5f * u, cy + oy + 2.4f * u, 4.2f * u, fill)
            c.drawRoundRect(RectF(cx - 9 * u, cy + oy + 1 * u, cx + 10 * u, cy + oy + 6.6f * u), 3 * u, 3 * u, fill)
        }
        fun drops(color: Int, length: Float) {
            line.color = color
            line.strokeWidth = 2 * u
            for (i in -1..1) c.drawLine(cx + i * 5 * u, cy + 7 * u, cx + i * 5 * u - length * .4f * u, cy + (7 + length) * u, line)
        }
        when (sky) {
            Sky.CLEAR -> orb(cx, cy, 9 * u)
            Sky.PARTLY -> { orb(cx + 5 * u, cy - 5 * u, 6.5f * u); cloud(2 * u) }
            Sky.CLOUDY -> cloud(0f)
            Sky.RAIN -> { cloud(-3 * u); drops(0xFF7FC8FF.toInt(), 4f) }
            Sky.SNOW -> { cloud(-3 * u); drops(Color.WHITE, .2f) }
            Sky.STORM -> {
                cloud(-3 * u)
                fill.color = 0xFFFFCB57.toInt()
                c.drawPath(Path().apply {
                    moveTo(cx + 2 * u, cy + 3 * u); lineTo(cx - 4 * u, cy + 9 * u); lineTo(cx, cy + 9 * u)
                    lineTo(cx - 2 * u, cy + 14 * u); lineTo(cx + 5 * u, cy + 7 * u); lineTo(cx + 1 * u, cy + 7 * u); close()
                }, fill)
            }
            Sky.FOG -> {
                line.color = 0xFFE9EFF6.toInt()
                line.strokeWidth = 2.2f * u
                for (i in 0..3) {
                    val inset = if (i % 2 == 0) 0f else 3 * u
                    c.drawLine(cx - 9 * u + inset, cy + (i * 5 - 7.5f) * u, cx + 9 * u - (3 * u - inset), cy + (i * 5 - 7.5f) * u, line)
                }
            }
        }
    }

    // ---- text and geometry

    private fun x(start: Float) = if (rtl) w - start else start

    private fun box(start: Float, top: Float, end: Float, bottom: Float) =
        if (rtl) RectF(w - end, top, w - start, bottom) else RectF(start, top, end, bottom)

    private fun text(t: String, at: Float, y: Float, size: Float, weight: Int, side: Side, room: Float, color: Int = Color.WHITE) =
        textAt(t, x(at), y, size, weight, color, when {
            side == Side.CENTER -> Paint.Align.CENTER
            (side == Side.START) == rtl -> Paint.Align.RIGHT
            else -> Paint.Align.LEFT
        }, room)

    /** Shrinks to 78% to fit, then ends in an ellipsis. */
    private fun textAt(t: String, x: Float, y: Float, size: Float, weight: Int, color: Int, align: Paint.Align, room: Float) {
        if (t.isEmpty() || room <= 0) return
        val p = paint(size, weight)
        val width = p.measureText(t)
        if (width > room) p.textSize = size * (room / width).coerceAtLeast(.78f)
        p.color = color
        p.textAlign = align
        val shown = direction + if (p.measureText(t) > room + .5f) TextUtils.ellipsize(t, p, room, TextUtils.TruncateAt.END).toString() else t
        c.drawText(shown, x, y, p)
    }

    private val paints = HashMap<Int, TextPaint>()

    private fun paint(size: Float, weight: Int) = paints.getOrPut(weight) {
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = font(res)
            fontVariationSettings = "'wght' $weight"
        }
    }.apply { textSize = size }

    private fun corner() =
        if (Build.VERSION.SDK_INT >= 31) res.getDimension(android.R.dimen.system_app_widget_background_radius) / res.displayMetrics.density
        else 24f

    private fun str(id: Int, vararg args: Any) = if (args.isEmpty()) res.getString(id) else res.getString(id, *args)
    private fun num(n: Int): String = numbers.format(n)
    private fun deg(n: Int) = isolate("\u200E${num(n)}°")
    private fun percent(n: Int) = isolate("\u200E${num(n)}%")
    private fun hour(time: Long): String =
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(context)) "Hm" else "ha"), locale).format(Date(time))

    /** Numbers and Latin names in Arabic lines need the line direction set and each part isolated. */
    private val direction = if (rtl) "\u200F" else ""
    private fun isolate(t: String) = if (rtl) "\u2068$t\u2069" else t
    private fun source(s: Snapshot) = isolate(str(if (s.fromIqair) R.string.source_iqair else R.string.source_est))

    private fun sourceLine(s: Snapshot): String {
        val name = source(s)
        return s.aqiTime?.let { "$name ${DateFormat.getTimeFormat(context).format(Date(it))}" } ?: name
    }

    companion object {
        /** US AQI band colours, tuned to sit together on a dark sky. */
        val COLORS = intArrayOf(0xFF6BD48A.toInt(), 0xFFFFD35C.toInt(), 0xFFFF9F4A.toInt(), 0xFFF0524F.toInt(), 0xFF9C62D6.toInt(), 0xFF9A2B45.toInt())
        private val SOFT = 0xDDFFFFFF.toInt()
        private val GHOST = 0x33FFFFFF
        private var cached: Typeface? = null

        fun isStrip(height: Float) = height < 105
        fun ink(level: Int) = if (level < 4 ) 0xFF1B1B26.toInt() else Color.WHITE
        fun font(res: android.content.res.Resources) = cached ?: res.getFont(R.font.alexandria).also { cached = it }

        fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int) = ((a shr shift and 255) + ((b shr shift and 255) - (a shr shift and 255)) * t.coerceIn(0f, 1f)).toInt()
            return Color.rgb(ch(16), ch(8), ch(0))
        }
    }
}
