package com.example.p2p

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat

@Immutable
data class EnvironmentGateState(
    val wifiEnabled: Boolean = false,
    val locationEnabled: Boolean = false,
    val nearbyWifiPermissionGranted: Boolean = false,
    val locationPermissionGranted: Boolean = false,
    val wifiDirectHardwareSupported: Boolean = false,
    val sdkInt: Int = Build.VERSION.SDK_INT,
) {
    /** On API 33+, NEARBY_WIFI_DEVICES is the primary P2P permission; on API 24-32, ACCESS_FINE_LOCATION is required. */
    val requiredPermissionsGranted: Boolean
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            nearbyWifiPermissionGranted
        } else {
            locationPermissionGranted
        }

    val isLocationRequiredForApi: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || locationEnabled

    /**
     * Find & Connect remain disabled until Wi-Fi is ON, Location services are ON
     * (required by many OEM Wi-Fi Direct stacks and Android < 13), and runtime permissions are granted.
     */
    val isReadyForDiscovery: Boolean
        get() = wifiEnabled && locationEnabled && requiredPermissionsGranted

    val missingItems: List<String>
        get() = buildList {
            if (!wifiEnabled) add("Wi-Fi")
            if (!locationEnabled) add("Location")
            if (!requiredPermissionsGranted) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add("Nearby Wi-Fi permission")
                } else {
                    add("Location permission")
                }
            }
        }
}

object EnvironmentMonitor {

    fun requiredDiscoveryPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun check(context: Context): EnvironmentGateState {
        val appCtx = context.applicationContext
        val wifiManager = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiEnabled = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)

        val locationManager = appCtx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val locationEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { locationManager?.isLocationEnabled == true }.getOrDefault(false)
        } else {
            runCatching {
                val gps = locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
                val net = locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
                val mode = Settings.Secure.getInt(appCtx.contentResolver, Settings.Secure.LOCATION_MODE, Settings.Secure.LOCATION_MODE_OFF)
                gps || net || mode != Settings.Secure.LOCATION_MODE_OFF
            }.getOrDefault(false)
        }

        val nearbyGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.NEARBY_WIFI_DEVICES,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val fineLocationGranted = ContextCompat.checkSelfPermission(
            appCtx,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

        val p2pSupported = appCtx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)

        return EnvironmentGateState(
            wifiEnabled = wifiEnabled,
            locationEnabled = locationEnabled,
            nearbyWifiPermissionGranted = nearbyGranted,
            locationPermissionGranted = fineLocationGranted,
            wifiDirectHardwareSupported = p2pSupported,
            sdkInt = Build.VERSION.SDK_INT,
        )
    }

    fun hasAudioPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun hasCameraPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
}
