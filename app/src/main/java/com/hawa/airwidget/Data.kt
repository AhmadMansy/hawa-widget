package com.hawa.airwidget

import android.content.Context
import android.location.Location
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Same order as the `cities` string array: saved by index, so only append. */
val CITIES = listOf(
    30.0444 to 31.2357, 30.0131 to 31.2089, 31.2001 to 29.9187, 30.0300 to 31.4700, 29.9381 to 30.9140,
    31.0409 to 31.3785, 30.7865 to 31.0004, 30.5877 to 31.5020, 31.2653 to 32.3019, 30.5965 to 32.2715,
    29.9668 to 32.5498, 31.4165 to 31.8133, 29.3084 to 30.8428, 28.1099 to 30.7503, 27.1809 to 31.1837,
    26.5591 to 31.6957, 25.6872 to 32.6396, 24.0889 to 32.8998, 27.2579 to 33.8116, 27.9158 to 34.3300,
    31.3543 to 27.2373,
)

enum class Sky { CLEAR, PARTLY, CLOUDY, FOG, RAIN, STORM, SNOW }

data class HourAqi(val time: Long, val aqi: Int)

data class Weather(
    val temp: Int, val feels: Int, val humidity: Int, val windKmh: Int, val sky: Sky,
    val high: Int?, val low: Int?, val sunrise: Long?, val sunset: Long?,
)

data class Snapshot(
    val aqi: Int?, val fromIqair: Boolean, val station: String?, val aqiTime: Long?,
    val weather: Weather?, val hours: List<HourAqi>,
)

/** US AQI band, 0 (good) to 5 (hazardous). */
fun levelOf(aqi: Int) = when {
    aqi <= 50 -> 0
    aqi <= 100 -> 1
    aqi <= 150 -> 2
    aqi <= 200 -> 3
    aqi <= 300 -> 4
    else -> 5
}

object Parse {
    class Iqair(val aqi: Int, val time: Long, val city: String, val lat: Double, val lon: Double, val weather: Weather?)

    fun iqair(body: String): Iqair {
        val data = JSONObject(body).getJSONObject("data")
        val at = data.getJSONObject("location").getJSONArray("coordinates") // [lon, lat]
        val current = data.getJSONObject("current")
        val air = current.getJSONObject("pollution")
        val w = current.optJSONObject("weather")
        return Iqair(
            air.getInt("aqius"), Instant.parse(air.getString("ts")).toEpochMilli(), data.getString("city"),
            at.getDouble(1), at.getDouble(0),
            if (w == null || !w.has("tp")) null else Weather(
                w.getDouble("tp").roundToInt(), w.optDouble("heatIndex", w.getDouble("tp")).roundToInt(),
                w.optInt("hu"), (w.optDouble("ws", 0.0) * 3.6).roundToInt(), skyOfIcon(w.optString("ic")),
                null, null, null, null,
            ),
        )
    }

    fun weather(body: String): Weather {
        val root = JSONObject(body)
        val c = root.getJSONObject("current")
        val d = root.getJSONObject("daily")
        return Weather(
            c.getDouble("temperature_2m").roundToInt(), c.getDouble("apparent_temperature").roundToInt(),
            c.getInt("relative_humidity_2m"), c.getDouble("wind_speed_10m").roundToInt(),
            skyOfWmo(c.getInt("weather_code")),
            d.getJSONArray("temperature_2m_max").getDouble(0).roundToInt(),
            d.getJSONArray("temperature_2m_min").getDouble(0).roundToInt(),
            d.getJSONArray("sunrise").getLong(0) * 1000, d.getJSONArray("sunset").getLong(0) * 1000,
        )
    }

    fun hours(body: String): List<HourAqi> {
        val h = JSONObject(body).getJSONObject("hourly")
        val times = h.getJSONArray("time")
        val values = h.getJSONArray("us_aqi")
        return (0 until times.length()).filter { !values.isNull(it) }
            .map { HourAqi(times.getLong(it) * 1000, values.getDouble(it).roundToInt()) }
    }

    private fun skyOfWmo(code: Int) = when (code) {
        0, 1 -> Sky.CLEAR
        2 -> Sky.PARTLY
        3 -> Sky.CLOUDY
        in 45..48 -> Sky.FOG
        in 71..77, 85, 86 -> Sky.SNOW
        in 95..99 -> Sky.STORM
        else -> Sky.RAIN
    }

    private fun skyOfIcon(icon: String) = when (icon.take(2)) {
        "02" -> Sky.PARTLY
        "03", "04" -> Sky.CLOUDY
        "09", "10" -> Sky.RAIN
        "11" -> Sky.STORM
        "13" -> Sky.SNOW
        "50" -> Sky.FOG
        else -> Sky.CLEAR
    }
}

/** Raw API replies are the cache; everything shown is derived from them. */
class Store(private val context: Context) {
    private val prefs = context.getSharedPreferences("hawa", Context.MODE_PRIVATE)

    val city get() = prefs.getInt("city", 0).coerceIn(CITIES.indices)
    val cityName: String get() = context.resources.getStringArray(R.array.cities)[city]
    val key: String get() = prefs.getString("key", "")!!
    val status: String get() = prefs.getString("status", "")!!
    private val weatherAt get() = prefs.getLong("weatherAt", 0)
    /** When both weather and air were last loaded: a half-failed refresh is retried soon. */
    val fetchedAt get() = minOf(weatherAt, prefs.getLong("airAt", 0))
    val iqairAt get() = prefs.getLong("iqairAt", 0)

    fun setCity(index: Int) = synchronized(LOCK) {
        prefs.edit().putInt("city", index).remove("iqair").remove("weather").remove("air")
            .remove("status").remove("weatherAt").remove("airAt").remove("iqairAt").apply()
    }

    fun setKey(value: String) = synchronized(LOCK) {
        prefs.edit().putString("key", value.trim()).remove("iqair").remove("iqairAt").remove("status").apply()
    }

    /** Drops a reply that belongs to a city or key the person has since changed. */
    fun save(forCity: Int, forKey: String, values: Map<String, String>, now: Long) = synchronized(LOCK) {
        if (forCity == city && forKey == key) {
            val edit = prefs.edit()
            values.forEach { (name, value) -> edit.putString(name, value) }
            for (name in listOf("weather", "air")) if (name in values) edit.putLong(name + "At", now)
            if (values["status"] == "ok" || values["status"] == "far") edit.putLong("iqairAt", now)
            edit.apply()
        }
    }

    fun stationFor(body: String): Parse.Iqair? {
        val r = Parse.iqair(body)
        val km = FloatArray(1).also { Location.distanceBetween(CITIES[city].first, CITIES[city].second, r.lat, r.lon, it) }[0] / 1000
        return r.takeIf { km <= 60 }
    }

    fun snapshot(now: Long = System.currentTimeMillis()): Snapshot {
        fun <T> read(name: String, parse: (String) -> T): T? =
            prefs.getString(name, null)?.let { runCatching { parse(it) }.getOrNull() }
        val iq = read("iqair") { stationFor(it) }?.takeIf { now - it.time < STALE }
        val all = read("air") { Parse.hours(it) }.orEmpty()
        val hours = all.filter { it.time > now - HOUR }.take(24)
        val estimate = hours.firstOrNull()?.takeIf { it.time <= now }
        return Snapshot(
            iq?.aqi ?: estimate?.aqi, iq != null, iq?.city, iq?.time ?: estimate?.time,
            read("weather") { Parse.weather(it) }?.takeIf { now - weatherAt < STALE } ?: iq?.weather, hours,
        )
    }

    companion object {
        const val HOUR = 3_600_000L
        /** Older readings are not shown as if they were current. */
        private const val STALE = 6 * HOUR
        private val LOCK = Any()
    }
}

object Fetcher {
    private const val LIMIT = 25_000L

    private class HttpError(val code: Int, val body: String) : IOException("HTTP $code")

    /**
     * Blocking, up to [LIMIT]: DNS alone can take 10 s behind a VPN. Each reply is saved as it arrives,
     * and [onPart] runs after it, so a slow service never holds back a fast one.
     */
    fun refresh(context: Context, onPart: () -> Unit = {}): Boolean {
        val store = Store(context)
        val city = store.city
        val key = store.key
        val (lat, lon) = CITIES[city]
        val now = System.currentTimeMillis()
        val fresh = java.util.concurrent.atomic.AtomicBoolean()
        fun got(vararg values: Pair<String, String>) {
            store.save(city, key, mapOf(*values), System.currentTimeMillis())
            if (values.any { it.first != "status" }) fresh.set(true)
            onPart()
        }

        val jobs = mutableListOf(
            thread {
                runCatching {
                    get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                        "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
                        "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset&forecast_days=1&timeformat=unixtime&timezone=Africa%2FCairo")
                        .also { Parse.weather(it) }
                }.onSuccess { got("weather" to it) }
            },
            thread {
                runCatching {
                    get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon" +
                        "&hourly=us_aqi&forecast_days=3&timeformat=unixtime&timezone=Africa%2FCairo")
                        .also { Parse.hours(it) }
                }.onSuccess { got("air" to it) }
            },
        )
        // Stations publish once an hour, and the free plan allows 5 calls a minute.
        if (key.isNotEmpty() && now - store.iqairAt > 3 * 60_000) jobs += thread {
            try {
                val body = get("https://api.airvisual.com/v2/nearest_city?lat=$lat&lon=$lon&key=" + URLEncoder.encode(key, "UTF-8"))
                got("iqair" to body, "status" to if (store.stationFor(body) != null) "ok" else "far")
            } catch (e: HttpError) {
                got("status" to statusOf(e.code, e.body))
            } catch (_: Exception) {
                got("status" to "net")
            }
        }
        jobs.forEach { it.join((now + LIMIT - System.currentTimeMillis()).coerceAtLeast(1)) }
        return fresh.get()
    }

    fun statusOf(code: Int, body: String) = when {
        code == 429 || "limit" in body || "too_many" in body -> "limit"
        code == 401 || code == 403 || "api_key" in body -> "key"
        "no_nearest" in body -> "far"
        else -> "net"
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 8_000
        try {
            if (c.responseCode != 200) throw HttpError(c.responseCode, c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty())
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
