package com.playmusic63.offline.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Build
import com.playmusic63.offline.R

/**
 * Discovers live audio output & casting routes (Phone Speaker, Bluetooth, Wired/USB,
 * HDMI/TV, Wireless Display / Miracast) without requiring Play Services or extra permissions.
 */
object AudioOutputManager {

    enum class OutputKind { SPEAKER, BLUETOOTH, WIRED, USB, TV_CAST }

    data class OutputRoute(
        val id: String,
        val name: String,
        val subtitle: String,
        val kind: OutputKind,
        val isActive: Boolean,
        val eqKey: String,
        val iconRes: Int,
        val audioDevice: AudioDeviceInfo? = null,
        val mediaRoute: MediaRouter.RouteInfo? = null
    )

    data class OutputSummary(
        val eqKey: String,
        val label: String,
        val isExternal: Boolean,
        val isTvCast: Boolean
    )

    fun activeOutputSummary(context: Context, preferredDeviceId: Int? = null): OutputSummary {
        val routes = listAvailableRoutes(context, preferredDeviceId)
        val active = routes.firstOrNull { it.isActive }
            ?: return OutputSummary("speaker", "Phone Speaker", isExternal = false, isTvCast = false)
        return OutputSummary(
            eqKey = active.eqKey,
            label = active.name,
            isExternal = active.kind != OutputKind.SPEAKER,
            isTvCast = active.kind == OutputKind.TV_CAST
        )
    }

    fun listAvailableRoutes(context: Context, preferredDeviceId: Int? = null): List<OutputRoute> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val mr = context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter

        val selectedMr: MediaRouter.RouteInfo? = runCatching {
            mr?.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
        }.getOrNull()

        val result = mutableListOf<OutputRoute>()
        val seenNames = HashSet<String>()

        // 1. Collect MediaRouter live audio & wireless display routes (supports real selectRoute)
        if (mr != null) {
            val count = runCatching { mr.routeCount }.getOrDefault(0)
            for (i in 0 until count) {
                val route = runCatching { mr.getRouteAt(i) }.getOrNull() ?: continue
                if (!route.isEnabled) continue
                val supported = route.supportedTypes
                val isAudioOrVideo = (supported and MediaRouter.ROUTE_TYPE_LIVE_AUDIO) != 0 ||
                    (supported and MediaRouter.ROUTE_TYPE_LIVE_VIDEO) != 0
                if (!isAudioOrVideo) continue

                val rawName = runCatching { route.name?.toString()?.trim() }.getOrNull().orEmpty()
                val rawDesc = runCatching { route.description?.toString()?.trim() }.getOrNull().orEmpty()
                val displayName = rawName.ifBlank { "Audio Output" }
                val isTvVideo = (supported and MediaRouter.ROUTE_TYPE_LIVE_VIDEO) != 0 ||
                    route.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_TV
                val isBt = route.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH ||
                    displayName.contains("bluetooth", ignoreCase = true) ||
                    rawDesc.contains("bluetooth", ignoreCase = true)

                val isDefaultRoute = runCatching { mr.defaultRoute == route }.getOrDefault(false)
                // Skip generic duplicate "Phone" entry if we will list connected physical devices cleanly below
                if (isDefaultRoute && displayName.equals("Phone", ignoreCase = true)) continue

                val kind = when {
                    isTvVideo -> OutputKind.TV_CAST
                    isBt -> OutputKind.BLUETOOTH
                    isDefaultRoute -> OutputKind.SPEAKER
                    else -> OutputKind.TV_CAST
                }
                val eqKey = when (kind) {
                    OutputKind.BLUETOOTH -> "bluetooth"
                    OutputKind.WIRED, OutputKind.USB -> "wired"
                    OutputKind.TV_CAST -> "cast"
                    OutputKind.SPEAKER -> "speaker"
                }
                val subtitle = when {
                    rawDesc.isNotBlank() -> rawDesc
                    kind == OutputKind.TV_CAST -> "Cast / Wireless Display"
                    kind == OutputKind.BLUETOOTH -> "Bluetooth Audio"
                    else -> "Audio Route"
                }
                val iconRes = when (kind) {
                    OutputKind.BLUETOOTH -> R.drawable.ic_bluetooth
                    OutputKind.TV_CAST -> R.drawable.ic_tv
                    OutputKind.WIRED, OutputKind.USB -> R.drawable.ic_headset
                    OutputKind.SPEAKER -> R.drawable.ic_speaker
                }
                val isSelected = selectedMr != null && route == selectedMr && preferredDeviceId == null
                val dedupeKey = "${kind.name}:${displayName.lowercase()}"
                if (seenNames.add(dedupeKey)) {
                    result.add(
                        OutputRoute(
                            id = "mr_${displayName}_${route.hashCode()}",
                            name = displayName,
                            subtitle = subtitle,
                            kind = kind,
                            isActive = isSelected,
                            eqKey = eqKey,
                            iconRes = iconRes,
                            mediaRoute = route
                        )
                    )
                }
            }
        }

        // 2. Collect connected physical AudioDeviceInfo outputs (supports ExoPlayer.setPreferredAudioDevice)
        val devices = runCatching { am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()
        val relevant = devices.filter { isUserSelectableOutput(it.type) }

        val activeDeviceId: Int? = preferredDeviceId ?: pickDefaultActiveDevice(relevant)?.id

        relevant.forEach { dev ->
            val kind = classifyDevice(dev.type)
            val product = runCatching { dev.productName?.toString()?.trim() }.getOrNull().orEmpty()
            val name = friendlyDeviceName(dev.type, product)
            val dedupeKey = "${kind.name}:${name.lowercase()}"

            // Avoid duplicating a Bluetooth/TV route already added from MediaRouter; enrich it instead
            val existingIdx = result.indexOfFirst { it.name.equals(name, ignoreCase = true) }
            if (existingIdx >= 0) {
                val existing = result[existingIdx]
                val nowActive = existing.isActive || (dev.id == activeDeviceId)
                result[existingIdx] = existing.copy(
                    audioDevice = dev,
                    isActive = nowActive
                )
                return@forEach
            }
            if (!seenNames.add(dedupeKey)) return@forEach

            val eqKey = when (kind) {
                OutputKind.BLUETOOTH -> "bluetooth"
                OutputKind.WIRED, OutputKind.USB -> "wired"
                OutputKind.TV_CAST -> "cast"
                OutputKind.SPEAKER -> "speaker"
            }
            val iconRes = when (kind) {
                OutputKind.BLUETOOTH -> R.drawable.ic_bluetooth
                OutputKind.TV_CAST -> R.drawable.ic_tv
                OutputKind.WIRED, OutputKind.USB -> R.drawable.ic_headset
                OutputKind.SPEAKER -> R.drawable.ic_speaker
            }
            val subtitle = when (kind) {
                OutputKind.BLUETOOTH -> "Bluetooth audio"
                OutputKind.WIRED -> "Wired headphones"
                OutputKind.USB -> "USB audio / DAC"
                OutputKind.TV_CAST -> "TV / HDMI / Cast output"
                OutputKind.SPEAKER -> "Built-in device speaker"
            }
            result.add(
                OutputRoute(
                    id = "dev_${dev.id}_${dev.type}",
                    name = name,
                    subtitle = subtitle,
                    kind = kind,
                    isActive = dev.id == activeDeviceId,
                    eqKey = eqKey,
                    iconRes = iconRes,
                    audioDevice = dev
                )
            )
        }

        // Guarantee at least Phone Speaker appears
        if (result.isEmpty()) {
            result.add(
                OutputRoute(
                    id = "fallback_speaker",
                    name = "Phone Speaker",
                    subtitle = "Built-in device speaker",
                    kind = OutputKind.SPEAKER,
                    isActive = true,
                    eqKey = "speaker",
                    iconRes = R.drawable.ic_speaker
                )
            )
        }

        // Ensure exactly one row is highlighted active (prefer external if none marked)
        val hasActive = result.any { it.isActive }
        val normalized = if (hasActive) {
            result
        } else {
            val pickIdx = result.indexOfFirst { it.kind != OutputKind.SPEAKER }.takeIf { it >= 0 } ?: 0
            result.mapIndexed { idx, r -> r.copy(isActive = idx == pickIdx) }
        }

        // Sort: Active first, then TV/Cast, Bluetooth, USB/Wired, Speaker
        return normalized.sortedWith(
            compareBy<OutputRoute> { if (it.isActive) 0 else 1 }
                .thenBy {
                    when (it.kind) {
                        OutputKind.TV_CAST -> 0
                        OutputKind.BLUETOOTH -> 1
                        OutputKind.USB -> 2
                        OutputKind.WIRED -> 3
                        OutputKind.SPEAKER -> 4
                    }
                }
                .thenBy { it.name.lowercase() }
        )
    }

    private fun isUserSelectableOutput(type: Int): Boolean = when {
        type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> true
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> true
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> true
        type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> true
        type == AudioDeviceInfo.TYPE_USB_HEADSET -> true
        type == AudioDeviceInfo.TYPE_USB_DEVICE -> true
        type == AudioDeviceInfo.TYPE_HDMI -> true
        type == AudioDeviceInfo.TYPE_HDMI_ARC -> true
        type == AudioDeviceInfo.TYPE_LINE_ANALOG -> true
        type == AudioDeviceInfo.TYPE_LINE_DIGITAL -> true
        type == AudioDeviceInfo.TYPE_DOCK -> true
        type == AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> true
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID -> true
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (
            type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                type == AudioDeviceInfo.TYPE_HDMI_EARC
            ) -> true
        else -> false
    }

    private fun classifyDevice(type: Int): OutputKind = when {
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)) -> OutputKind.BLUETOOTH
        type == AudioDeviceInfo.TYPE_HDMI ||
            type == AudioDeviceInfo.TYPE_HDMI_ARC ||
            type == AudioDeviceInfo.TYPE_REMOTE_SUBMIX ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_HDMI_EARC) -> OutputKind.TV_CAST
        type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_DEVICE -> OutputKind.USB
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
            type == AudioDeviceInfo.TYPE_LINE_DIGITAL ||
            type == AudioDeviceInfo.TYPE_DOCK -> OutputKind.WIRED
        else -> OutputKind.SPEAKER
    }

    private fun pickDefaultActiveDevice(devices: List<AudioDeviceInfo>): AudioDeviceInfo? =
        devices.firstOrNull { classifyDevice(it.type) == OutputKind.TV_CAST }
            ?: devices.firstOrNull { classifyDevice(it.type) == OutputKind.BLUETOOTH }
            ?: devices.firstOrNull { classifyDevice(it.type) == OutputKind.USB }
            ?: devices.firstOrNull { classifyDevice(it.type) == OutputKind.WIRED }
            ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?: devices.firstOrNull()

    private fun friendlyDeviceName(type: Int, productName: String): String {
        val cleaned = productName.takeIf {
            it.isNotBlank() && !it.equals(Build.MODEL, ignoreCase = true) && it.length > 1
        }
        return when (classifyDevice(type)) {
            OutputKind.BLUETOOTH -> cleaned ?: "Bluetooth Device"
            OutputKind.TV_CAST -> cleaned ?: when (type) {
                AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> "Cast / Wireless Display"
                else -> "TV / HDMI Audio"
            }
            OutputKind.USB -> cleaned ?: "USB Audio Device"
            OutputKind.WIRED -> cleaned ?: "Wired Headphones"
            OutputKind.SPEAKER -> "Phone Speaker"
        }
    }
}
