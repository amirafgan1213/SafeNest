package com.example.ui.overlay

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.data.local.PinSecurity
import com.example.data.local.PolicyPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Displays a full-screen SYSTEM_ALERT_WINDOW lock overlay requiring the 4-digit Parent PIN
 * whenever a blocked app, exceeded daily limit, restricted browser URL, or paused device state
 * is detected.
 */
object BlockOverlayManager {
    private const val TAG = "BlockOverlayManager"
    private const val TEMP_BYPASS_DURATION_MS = 15 * 60_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val temporaryBypassUntil = ConcurrentHashMap<String, Long>()

    @Volatile
    private var overlayView: View? = null

    @Volatile
    private var activeBlockKey: String? = null

    fun isTemporarilyBypassed(key: String): Boolean {
        val until = temporaryBypassUntil[key] ?: return false
        return System.currentTimeMillis() < until
    }

    fun showOverlay(
        context: Context,
        blockKey: String,
        title: String,
        reason: String,
        isDevicePaused: Boolean = false
    ) {
        val appContext = context.applicationContext
        if (!Settings.canDrawOverlays(appContext)) {
            Log.w(TAG, "Cannot draw overlay: SYSTEM_ALERT_WINDOW not granted.")
            return
        }
        if (!isDevicePaused && isTemporarilyBypassed(blockKey)) {
            return
        }

        mainHandler.post {
            if (overlayView != null && activeBlockKey == blockKey) return@post
            dismissOverlayInternal(appContext)
            try {
                val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_FULLSCREEN or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.TRANSLUCENT
                )

                val view = buildOverlayView(appContext, blockKey, title, reason, isDevicePaused)
                wm.addView(view, params)
                overlayView = view
                activeBlockKey = blockKey
            } catch (e: Exception) {
                Log.e(TAG, "Failed to display lock overlay: ${e.message}", e)
            }
        }
    }

    fun dismissOverlay(context: Context) {
        val appContext = context.applicationContext
        mainHandler.post { dismissOverlayInternal(appContext) }
    }

    private fun dismissOverlayInternal(appContext: Context) {
        val current = overlayView ?: return
        try {
            val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(current)
        } catch (_: Exception) {
        } finally {
            overlayView = null
            activeBlockKey = null
        }
    }

    private fun buildOverlayView(
        context: Context,
        blockKey: String,
        title: String,
        reason: String,
        isDevicePaused: Boolean
    ): View {
        val dm = context.resources.displayMetrics
        fun dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), dm).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F20A1E28"))
            setPadding(dp(24), dp(48), dp(24), dp(36))
        }

        val badge = TextView(context).apply {
            text = if (isDevicePaused) "DEVICE PAUSED" else "SAFENEST GUARD"
            setTextColor(Color.parseColor("#F59E0B"))
            textSize = 13f
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
        }

        val titleTv = TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(6))
        }

        val reasonTv = TextView(context).apply {
            text = reason
            setTextColor(Color.parseColor("#B6CFD9"))
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), dp(24))
        }

        var enteredPin = ""
        val pinDisplay = TextView(context).apply {
            text = "○  ○  ○  ○"
            setTextColor(Color.WHITE)
            textSize = 26f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }

        val errorTv = TextView(context).apply {
            text = "Enter 4-digit Parent PIN to unlock for 15 min"
            setTextColor(Color.parseColor("#88A8B6"))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(18))
        }

        fun updateDots() {
            val dots = (0 until 4).joinToString("  ") { idx ->
                if (idx < enteredPin.length) "●" else "○"
            }
            pinDisplay.text = dots
        }

        fun verifyCurrentPin() {
            val candidate = enteredPin
            scope.launch {
                val prefs = PolicyPreferences(context)
                val policy = prefs.getSnapshot()
                val valid = if (policy.hasPinConfigured) {
                    PinSecurity.verifyPin(candidate, policy.pinHash)
                } else {
                    candidate == "1234"
                }
                if (valid) {
                    if (isDevicePaused) {
                        prefs.setDevicePaused(false)
                    } else {
                        temporaryBypassUntil[blockKey] = System.currentTimeMillis() + TEMP_BYPASS_DURATION_MS
                    }
                    dismissOverlay(context)
                } else {
                    mainHandler.post {
                        enteredPin = ""
                        updateDots()
                        errorTv.text = "Incorrect Parent PIN. Try again."
                        errorTv.setTextColor(Color.parseColor("#F87171"))
                    }
                }
            }
        }

        val keypad = GridLayout(context).apply {
            columnCount = 3
            rowCount = 4
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "CLR", "0", "⌫")
        keys.forEach { label ->
            val btn = Button(context).apply {
                text = label
                textSize = if (label.length == 1) 20f else 13f
                setTextColor(Color.WHITE)
                isAllCaps = false
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.parseColor("#183340"))
                    setStroke(dp(1), Color.parseColor("#2A5061"))
                }
                val lp = GridLayout.LayoutParams().apply {
                    width = dp(76)
                    height = dp(56)
                    setMargins(dp(8), dp(8), dp(8), dp(8))
                }
                layoutParams = lp
                setOnClickListener {
                    when (label) {
                        "CLR" -> {
                            enteredPin = ""
                            updateDots()
                        }
                        "⌫" -> {
                            if (enteredPin.isNotEmpty()) {
                                enteredPin = enteredPin.dropLast(1)
                                updateDots()
                            }
                        }
                        else -> {
                            if (enteredPin.length < 4) {
                                enteredPin += label
                                updateDots()
                                if (enteredPin.length == 4) {
                                    verifyCurrentPin()
                                }
                            }
                        }
                    }
                }
            }
            keypad.addView(btn)
        }

        val goHomeBtn = Button(context).apply {
            text = "Return to Home Screen"
            setTextColor(Color.parseColor("#06374D"))
            textSize = 15f
            isAllCaps = false
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#67D4F5"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(52)
            ).apply {
                topMargin = dp(24)
                leftMargin = dp(16)
                rightMargin = dp(16)
            }
            setOnClickListener {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(homeIntent)
                if (!isDevicePaused) {
                    dismissOverlay(context)
                }
            }
        }

        root.addView(badge)
        root.addView(titleTv)
        root.addView(reasonTv)
        root.addView(pinDisplay)
        root.addView(errorTv)
        root.addView(keypad)
        root.addView(goHomeBtn)
        return root
    }
}
