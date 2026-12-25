package com.hawa.airwidget

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val noon = 1_798_192_800_000L // 2026-12-25 12:00 Cairo
    private val out = File("build/shots").apply { mkdirs() }

    /** The reply format published in IQAir's docs, with Cairo values. */
    private fun iqair(lat: Double, lon: Double, aqi: Int = 158) = """{"status":"success","data":{"city":"Cairo","state":"Cairo","country":"Egypt",
        "location":{"type":"Point","coordinates":[$lon,$lat]},"current":{
        "pollution":{"ts":"2026-12-25T09:00:00.000Z","aqius":$aqi,"mainus":"p2","aqicn":90,"maincn":"p2"},
        "weather":{"ts":"2026-12-25T09:00:00.000Z","ic":"04d","hu":60,"pr":1010,"tp":21,"wd":278,"ws":3.5,"heatIndex":22}}}}"""

    private fun snap(aqi: Int?, sky: Sky = Sky.PARTLY, at: Long = noon, iq: Boolean = true) = Snapshot(
        aqi, iq, "Cairo", at - 1_800_000,
        Weather(23, 22, 48, 12, sky, 27, 13, noon - 5 * Store.HOUR - 600_000, noon + 5 * Store.HOUR),
        List(24) { HourAqi(at + it * Store.HOUR, 95 + ((it - 9) * (it - 9)) % 110) },
    )

    private fun save(b: Bitmap, name: String) = File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun shots(tag: String) {
        val r = Renderer(context)
        save(r.bitmap(snap(158), 344f, 164f, noon), "$tag-wide-day")
        save(r.bitmap(snap(42, Sky.CLEAR, noon + 10 * Store.HOUR), 344f, 164f, noon + 10 * Store.HOUR), "$tag-wide-night-good")
        save(r.bitmap(snap(120, Sky.CLEAR), 276f, 118f, noon), "$tag-wide-low")
        save(r.bitmap(snap(330, Sky.FOG), 344f, 180f, noon), "$tag-wide-hazard")
        save(r.bitmap(snap(88, Sky.CLEAR, noon + 5 * Store.HOUR), 344f, 292f, noon + 5 * Store.HOUR), "$tag-tall-dusk")
        save(r.bitmap(snap(120, Sky.RAIN), 160f, 164f, noon), "$tag-small")
        save(r.bitmap(snap(230, Sky.STORM), 130f, 120f, noon), "$tag-small-min")
        save(r.bitmap(snap(72), 160f, 292f, noon), "$tag-small-tall")
        save(r.bitmap(snap(158), 344f, 70f, noon), "$tag-strip")
        save(r.bitmap(snap(158), 160f, 70f, noon), "$tag-strip-small")
        save(r.bitmap(Snapshot(null, false, null, null, null, emptyList()), 344f, 164f, noon), "$tag-empty")
        Store(context).save(0, "", mapOf("weather" to WEATHER, "air" to AIR), System.currentTimeMillis())
        val a: Activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        val v = a.window.decorView
        save(Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }, "$tag-app")
    }

    @Test fun picturesEnglish() = shots("en")

    @Test @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h891dp-xxhdpi") fun picturesArabic() = shots("ar")

    @Test fun iqairReadingWinsAndUsesDocumentedFields() {
        val store = Store(context)
        store.save(0, "", mapOf("iqair" to iqair(30.05, 31.24), "status" to "ok"), noon)
        val s = store.snapshot(noon)
        assertEquals(158, s.aqi)
        assertTrue(s.fromIqair)
        assertEquals(21, s.weather!!.temp)
        assertEquals(13, s.weather!!.windKmh)
        assertEquals(noon - Store.HOUR, s.aqiTime)
    }

    @Test fun farStationIsNotShownAsThisCity() {
        val store = Store(context)
        store.setCity(17) // Aswan
        store.save(17, "", mapOf("iqair" to iqair(30.05, 31.24), "air" to hoursFrom(noon)), noon)
        val s = store.snapshot(noon)
        assertFalse(s.fromIqair)
        assertEquals(70, s.aqi)
    }

    @Test fun replyForAnOldCityOrKeyIsDropped() {
        val store = Store(context)
        store.setCity(2)
        store.save(0, "", mapOf("iqair" to iqair(30.05, 31.24)), noon)
        assertNull(store.snapshot(noon).aqi)
        store.setKey("new")
        store.save(2, "old", mapOf("status" to "key"), noon)
        assertEquals("", store.status)
    }

    @Test fun oldIqairReadingExpires() {
        val store = Store(context)
        store.save(0, "", mapOf("iqair" to iqair(30.05, 31.24)), noon)
        assertNull(store.snapshot(noon + 8 * Store.HOUR).aqi)
    }

    /** Real network. Run with HAWA_LIVE=1. */
    @Test fun liveServices() {
        org.junit.Assume.assumeTrue(System.getenv("HAWA_LIVE") == "1")
        val store = Store(context)
        store.setKey("not-a-real-key")
        assertTrue(Fetcher.refresh(context))
        println("LIVE status=${store.status} ${store.snapshot()}")
        assertEquals("key", store.status)
        assertNotNull(store.snapshot().aqi)
        assertNotNull(store.snapshot().weather!!.high)
        save(Renderer(context).bitmap(store.snapshot(), 344f, 292f), "live")
    }

    @Test fun halfFailedRefreshStaysDue() {
        val store = Store(context)
        store.save(0, "", mapOf("weather" to WEATHER), noon)
        assertEquals(0, store.fetchedAt)
        store.save(0, "", mapOf("air" to AIR), noon)
        assertEquals(noon, store.fetchedAt)
    }

    @Test fun bandsAndErrors() {
        assertEquals(listOf(0, 0, 1, 2, 3, 4, 5, 5), listOf(0, 50, 51, 101, 151, 201, 301, 700).map(::levelOf))
        assertEquals("key", Fetcher.statusOf(403, """{"status":"fail","data":{"message":"Forbidden"}}"""))
        assertEquals("limit", Fetcher.statusOf(429, """{"data":{"message":"call_limit_reached"}}"""))
        assertEquals("key", Fetcher.statusOf(403, """{"data":{"message":"incorrect_api_key"}}"""))
    }

    @Test fun everyCityHasANameInBothLanguages() {
        assertEquals(CITIES.size, context.resources.getStringArray(R.array.cities).size)
        val ar = context.createConfigurationContext(android.content.res.Configuration().apply { setLocale(java.util.Locale("ar")) })
        assertEquals(CITIES.size, ar.resources.getStringArray(R.array.cities).size)
    }

    private fun hoursFrom(t: Long) = """{"hourly":{"time":[${t / 1000},${t / 1000 + 3600}],"us_aqi":[70,null]}}"""

    private val WEATHER get() = System.currentTimeMillis().let { n ->
        """{"current":{"temperature_2m":17.8,"apparent_temperature":16.3,"relative_humidity_2m":50,"weather_code":2,"wind_speed_10m":5.4},
        "daily":{"temperature_2m_max":[27.4],"temperature_2m_min":[13.4],"sunrise":[${n / 1000 - 18000}],"sunset":[${n / 1000 + 18000}]}}"""
    }
    private val AIR get() = (System.currentTimeMillis() / Store.HOUR * 3600).let { n ->
        """{"hourly":{"time":[${(0 until 30).joinToString { "${n + it * 3600}" }}],"us_aqi":[${(0 until 30).joinToString { "${60 + it * 7 % 120}" }}]}}"""
    }
}
