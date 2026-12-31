package com.playmusic63.offline.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.R
import com.playmusic63.offline.audio.AudioOutputManager
import com.playmusic63.offline.audio.PlaybackService

/**
 * Rounded dark "Cast & Audio Output" bottom sheet (Spotify Connect / GPM Cast inspired).
 * Lists live Speaker, Wired/USB, Bluetooth, and TV/Cast routes with instant in-app switching,
 * plus one-tap launchers for Android Cast to TV (Wireless Display / Smart View),
 * System Media Output Switcher (API 30+), and Bluetooth Pairing Settings.
 */
object CastOutputDialog {

    fun show(activity: Activity, service: PlaybackService?, onOutputChanged: (() -> Unit)? = null) {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val db = PlayMusicApp.instance.db
        val accent = db.getAccentColorInt()
        val sheetBg = if (db.amoledBlack) Color.BLACK else Color.parseColor("#16161C")

        val dialog = BottomSheetDialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ResponsiveUi.roundedBg(sheetBg, dp(24).toFloat())
            setPadding(dp(18), dp(10), dp(18), dp(24))
        }

        // Handle bar
        root.addView(View(activity).apply {
            background = ResponsiveUi.roundedBg(Color.parseColor("#3DFFFFFF"), dp(3).toFloat())
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(16)
            }
        })

        // Header row
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), dp(14))
        }
        val headerIcon = ImageView(activity).apply {
            setImageResource(R.drawable.ic_cast)
            imageTintList = ColorStateList.valueOf(ResponsiveUi.LIVE_GREEN)
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) }
        }
        val headerTexts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerTexts.addView(TextView(activity).apply {
            text = "Cast & Audio Output"
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        val currentTrackTitle = service?.currentTrack()?.title
        val tvHeaderSub = TextView(activity).apply {
            text = if (!currentTrackTitle.isNullOrBlank()) "Playing: $currentTrackTitle" else "Choose TV, Cast, or Bluetooth device"
            textSize = 12.5f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#B4B4BE"))
        }
        headerTexts.addView(tvHeaderSub)
        header.addView(headerIcon)
        header.addView(headerTexts)
        root.addView(header)

        // Scrollable body
        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        // Section: Available outputs
        body.addView(TextView(activity).apply {
            text = "AVAILABLE DEVICES"
            textSize = 11f
            letterSpacing = 0.08f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#90909E"))
            setPadding(dp(4), dp(2), dp(4), dp(8))
        })

        val routesContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        body.addView(routesContainer)

        // Section: Connect TV or pair Bluetooth
        body.addView(TextView(activity).apply {
            text = "CAST & CONNECT"
            textSize = 11f
            letterSpacing = 0.08f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#90909E"))
            setPadding(dp(4), dp(18), dp(4), dp(8))
        })

        fun addActionCard(iconRes: Int, title: String, subtitle: String, badge: String? = null, onClick: () -> Unit) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(56)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = ResponsiveUi.roundedBg(
                    Color.parseColor("#1E1E26"),
                    dp(14).toFloat(),
                    Color.parseColor("#1CFFFFFF"),
                    1
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            row.addView(ImageView(activity).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(accent)
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(14) }
            })
            val col = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(activity).apply {
                text = title
                textSize = 14.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
            })
            col.addView(TextView(activity).apply {
                text = subtitle
                textSize = 12f
                setTextColor(Color.parseColor("#B4B4BE"))
            })
            row.addView(col)
            if (!badge.isNullOrBlank()) {
                row.addView(TextView(activity).apply {
                    text = badge
                    textSize = 10.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ResponsiveUi.onAccentColor(accent))
                    background = ResponsiveUi.roundedBg(accent, dp(10).toFloat())
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                })
            }
            body.addView(row)
        }

        addActionCard(
            iconRes = R.drawable.ic_tv,
            title = "Cast to TV / Smart Display",
            subtitle = "Chromecast, Android TV, Fire TV, Samsung & LG TV",
            badge = "TV"
        ) {
            openCastToTv(activity)
            dialog.dismiss()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            addActionCard(
                iconRes = R.drawable.ic_cast_connected,
                title = "System Media Output Switcher",
                subtitle = "Switch between Cast speakers, TVs & paired devices"
            ) {
                openSystemMediaOutput(activity)
                dialog.dismiss()
            }
        }

        addActionCard(
            iconRes = R.drawable.ic_bluetooth,
            title = "Bluetooth Devices",
            subtitle = "Pair or connect speakers, TWS earbuds & car audio"
        ) {
            openBluetoothSettings(activity)
            dialog.dismiss()
        }

        body.addView(TextView(activity).apply {
            text = "Works with both 100% offline songs and Live Radio. Per-output EQ profiles apply automatically when switching devices."
            textSize = 11.5f
            setTextColor(Color.parseColor("#90909E"))
            setPadding(dp(4), dp(8), dp(4), dp(4))
        })

        scroll.addView(body)
        root.addView(scroll)
        dialog.setContentView(root)

        // Populate live routes + watch for hot-plug / Bluetooth / TV changes
        fun populateRoutes() {
            routesContainer.removeAllViews()
            val routes = AudioOutputManager.listAvailableRoutes(
                activity,
                service?.preferredAudioDeviceId
            )
            val summary = AudioOutputManager.activeOutputSummary(activity, service?.preferredAudioDeviceId)
            headerIcon.setImageResource(if (summary.isExternal) R.drawable.ic_cast_connected else R.drawable.ic_cast)
            headerIcon.imageTintList = ColorStateList.valueOf(
                if (summary.isExternal) ResponsiveUi.LIVE_GREEN else Color.WHITE
            )

            routes.forEach { route ->
                val active = route.isActive
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(56)
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    background = if (active) {
                        ResponsiveUi.roundedBg(
                            ResponsiveUi.LIVE_GREEN_SURFACE,
                            dp(14).toFloat(),
                            ResponsiveUi.LIVE_GREEN,
                            dp(1).coerceAtLeast(2)
                        )
                    } else {
                        ResponsiveUi.roundedBg(
                            Color.parseColor("#1B1B22"),
                            dp(14).toFloat(),
                            Color.parseColor("#18FFFFFF"),
                            1
                        )
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        service?.selectOutputRoute(route)
                        val msg = if (route.kind == AudioOutputManager.OutputKind.SPEAKER) {
                            "Playing on ${route.name}"
                        } else {
                            "Routing audio to ${route.name}"
                        }
                        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                        onOutputChanged?.invoke()
                        populateRoutes()
                    }
                }
                row.addView(ImageView(activity).apply {
                    setImageResource(route.iconRes)
                    imageTintList = ColorStateList.valueOf(if (active) ResponsiveUi.LIVE_GREEN else Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(14) }
                })
                val col = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(activity).apply {
                    text = if (active) ResponsiveUi.liveDotText(route.name) else route.name
                    textSize = 14.5f
                    setTypeface(typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(Color.WHITE)
                })
                col.addView(TextView(activity).apply {
                    text = if (active) "${route.subtitle} · Active" else route.subtitle
                    textSize = 12f
                    setTextColor(if (active) Color.parseColor("#C8F7DC") else Color.parseColor("#B4B4BE"))
                })
                row.addView(col)
                if (active) {
                    row.addView(TextView(activity).apply {
                        text = "ACTIVE"
                        textSize = 10f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(Color.BLACK)
                        background = ResponsiveUi.roundedBg(ResponsiveUi.LIVE_GREEN, dp(10).toFloat())
                        setPadding(dp(8), dp(3), dp(8), dp(3))
                    })
                }
                routesContainer.addView(row)
            }
        }

        populateRoutes()

        val mainHandler = Handler(Looper.getMainLooper())
        val am = activity.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val mr = activity.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter

        val deviceCb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                mainHandler.post { populateRoutes(); onOutputChanged?.invoke() }
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                mainHandler.post { populateRoutes(); onOutputChanged?.invoke() }
            }
        }

        val mrCb = object : MediaRouter.SimpleCallback() {
            override fun onRouteAdded(router: MediaRouter?, info: MediaRouter.RouteInfo?) {
                mainHandler.post { populateRoutes() }
            }
            override fun onRouteRemoved(router: MediaRouter?, info: MediaRouter.RouteInfo?) {
                mainHandler.post { populateRoutes() }
            }
            override fun onRouteSelected(router: MediaRouter?, type: Int, info: MediaRouter.RouteInfo?) {
                mainHandler.post { populateRoutes(); onOutputChanged?.invoke() }
            }
            override fun onRouteChanged(router: MediaRouter?, info: MediaRouter.RouteInfo?) {
                mainHandler.post { populateRoutes() }
            }
        }

        runCatching { am?.registerAudioDeviceCallback(deviceCb, mainHandler) }
        runCatching { mr?.addCallback(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, mrCb) }

        dialog.setOnDismissListener {
            runCatching { am?.unregisterAudioDeviceCallback(deviceCb) }
            runCatching { mr?.removeCallback(mrCb) }
        }

        dialog.show()
    }

    private fun openCastToTv(activity: Activity) {
        val candidates = listOf(
            Intent(Settings.ACTION_CAST_SETTINGS),
            Intent("com.samsung.wfd.LAUNCH_WFD_PICKER_DLG"),
            Intent(Settings.ACTION_DISPLAY_SETTINGS)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { activity.startActivity(intent) }.isSuccess) return
        }
        Toast.makeText(activity, "Open Cast / Smart View from Quick Settings to cast to TV", Toast.LENGTH_LONG).show()
    }

    private fun openSystemMediaOutput(activity: Activity) {
        val tried = runCatching {
            val intent = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").apply {
                setPackage("com.android.systemui")
                putExtra("com.android.settings.panel.extra.PACKAGE_NAME", activity.packageName)
            }
            activity.startActivity(intent)
        }.isSuccess
        if (tried) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val panelOk = runCatching {
                activity.startActivity(Intent(Settings.Panel.ACTION_VOLUME))
            }.isSuccess
            if (panelOk) return
        }
        openCastToTv(activity)
    }

    private fun openBluetoothSettings(activity: Activity) {
        val ok = runCatching {
            activity.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }.isSuccess
        if (!ok) {
            Toast.makeText(activity, "Could not open Bluetooth settings", Toast.LENGTH_SHORT).show()
        }
    }
}
