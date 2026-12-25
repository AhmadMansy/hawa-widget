package com.hawa.airwidget

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Date
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var picture: ImageView
    private lateinit var cityButton: TextView
    private lateinit var keyBody: TextView
    private lateinit var status: TextView
    private lateinit var refresh: TextView
    private var busy = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        store = Store(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(24)) }
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(column)
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                    v.setPadding(i.left, i.top, i.right, i.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
        })

        picture = ImageView(this).apply { adjustViewBounds = true }
        column.addView(picture, LinearLayout.LayoutParams(MATCH_PARENT, dp(292)))

        cityButton = button("", false) { pickCity() }
        refresh = button(getString(R.string.refresh), false) { update() }
        column.addView(LinearLayout(this).apply {
            addView(cityButton, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(refresh, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(10) })
        }, spaced(12))
        column.addView(button(getString(R.string.add_widget), true) { addWidget() }, spaced(10, dp(50)))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(0x1FFFFFFF, 20)
            setPadding(dp(18), dp(16), dp(18), dp(18))
        }
        card.addView(label(getString(R.string.key_title), 18f, 700))
        keyBody = label("", 14f, 400, SOFT)
        card.addView(keyBody, spaced(6))
        val field = EditText(this).apply {
            hint = getString(R.string.key_hint)
            setText(store.key)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            textDirection = View.TEXT_DIRECTION_LTR
            isSaveEnabled = false
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(0xB3FFFFFF.toInt())
            background = shape(0x40000000, 14)
            setPadding(dp(14), 0, dp(14), 0)
        }
        card.addView(field, spaced(12, dp(50)))
        card.addView(LinearLayout(this).apply {
            addView(button(getString(R.string.key_get), false) {
                open("https://dashboard.iqair.com/personal/api-keys")
            }, LinearLayout.LayoutParams(0, dp(48), 1.3f))
            addView(button(getString(R.string.key_save), true) {
                store.setKey(field.text.toString())
                getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
                show()
                update()
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(10) })
        }, spaced(10))
        status = label("", 13f, 500, 0xFFFFD27A.toInt()).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        card.addView(status, spaced(10))
        column.addView(card, spaced(18))
        column.addView(label(getString(R.string.credits), 12f, 400, SOFT), spaced(16))
        // The hero is drawn at the real width, once that is known.
        picture.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) picture.post { show() } }
    }

    override fun onResume() {
        super.onResume()
        show()
        if (System.currentTimeMillis() - store.fetchedAt !in 0..10 * 60_000) update()
    }

    private fun show() {
        val d = resources.displayMetrics.density
        val snapshot = store.snapshot()
        if (picture.width > 0) {
            val renderer = Renderer(this)
            picture.setImageBitmap(renderer.bitmap(snapshot, picture.width / d, 292f, busy = busy))
            picture.contentDescription = renderer.describe(snapshot)
        }
        cityButton.text = store.cityName
        cityButton.contentDescription = "${getString(R.string.city)}: ${store.cityName}"
        keyBody.setText(if (store.key.isEmpty()) R.string.key_body else R.string.key_connected)
        status.text = when {
            store.key.isEmpty() -> ""
            busy && store.status.isEmpty() -> getString(R.string.st_checking)
            store.status == "ok" && snapshot.station != null ->
                getString(R.string.st_ok, snapshot.station, DateFormat.getTimeFormat(this).format(Date(snapshot.aqiTime ?: 0)))
            store.status == "key" -> getString(R.string.st_bad_key)
            store.status == "limit" -> getString(R.string.st_limit)
            store.status == "far" -> getString(R.string.st_far, store.cityName)
            store.status == "net" -> getString(R.string.st_net)
            else -> ""
        }
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
        refresh.alpha = if (busy) .5f else 1f
    }

    private var runs = 0

    private fun update() {
        val run = ++runs
        busy = true
        show()
        val app = applicationContext
        thread {
            Fetcher.refresh(app) { runOnUiThread { if (run == runs && !isDestroyed) show() } }
            AirWidget.drawAll(app)
            runOnUiThread { if (run == runs && !isDestroyed) { busy = false; show() } }
        }
    }

    private fun pickCity() {
        AlertDialog.Builder(this).setTitle(R.string.city)
            .setSingleChoiceItems(resources.getStringArray(R.array.cities), store.city) { dialog, i ->
                dialog.dismiss()
                if (i != store.city) { store.setCity(i); update() }
            }.show()
    }

    private fun addWidget() {
        val manager = getSystemService(AppWidgetManager::class.java)
        if (!manager.isRequestPinAppWidgetSupported || !manager.requestPinAppWidget(ComponentName(this, AirWidget::class.java), null, null))
            Toast.makeText(this, R.string.add_manual, Toast.LENGTH_LONG).show()
    }

    private fun open(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(this, url, Toast.LENGTH_LONG).show() }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun spaced(top: Int, height: Int = WRAP_CONTENT) =
        LinearLayout.LayoutParams(MATCH_PARENT, height).apply { topMargin = dp(top) }

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun label(t: String, size: Float, weight: Int, color: Int = Color.WHITE) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        typeface = Renderer.font(resources)
        fontVariationSettings = "'wght' $weight"
        setLineSpacing(0f, 1.15f)
    }

    private fun button(t: String, main: Boolean, onTap: () -> Unit) =
        label(t, 14f, 600, if (main) 0xFF1B1B26.toInt() else Color.WHITE).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(if (main) 0xFFFFD27A.toInt() else 0x2EFFFFFF, 16), null)
            isFocusable = true
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Button"
                }
            }
            setOnClickListener { onTap() }
        }

    private companion object {
        val SOFT = 0xD9FFFFFF.toInt()
    }
}
