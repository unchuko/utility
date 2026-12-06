package app.unchuko.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * What the download constraints look at: an unmetered network (Wi-Fi only) and charging (while charging).
 * null = unknown (the system refused the network callback): no "Waiting for …" claim is made from it.
 */
data class DeviceConditions(val unmetered: Boolean?, val charging: Boolean?) {
    companion object {
        /** Nothing holds a download back; the default where no monitor is wired (tests, previews). */
        val Satisfied = DeviceConditions(unmetered = true, charging = true)
    }
}

/**
 * Live [DeviceConditions], mirroring how WorkManager decides UNMETERED and requiresCharging. Cold: the
 * network callback and battery receiver are registered only while collected (the Downloads screen).
 */
class DeviceConditionsMonitor(private val context: Context) {
    val conditions: Flow<DeviceConditions> =
        combine(unmetered(), charging(), ::DeviceConditions).distinctUntilChanged()

    private fun unmetered(): Flow<Boolean?> = callbackFlow {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(isUnmetered(caps))
            }

            override fun onLost(network: Network) {
                trySend(false)
            }
        }
        // Both calls can throw on some builds (SecurityException on some Android 11 builds,
        // TooManyRequestsException past the per-app callback limit): fall back to unknown, never crash the screen.
        val registered = try {
            trySend(cm.getNetworkCapabilities(cm.activeNetwork)?.let(::isUnmetered) ?: false)
            cm.registerDefaultNetworkCallback(callback)
            true
        } catch (e: RuntimeException) {
            trySend(null)
            false
        }
        awaitClose { if (registered) cm.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    private fun charging(): Flow<Boolean?> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(isCharging(intent))
            }
        }
        // ACTION_BATTERY_CHANGED is sticky: registering returns (and delivers) the current state.
        val sticky = ContextCompat.registerReceiver(
            context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        trySend(sticky?.let(::isCharging) ?: false)
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    private companion object {
        fun isUnmetered(caps: NetworkCapabilities) =
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

        fun isCharging(intent: Intent) = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1).let {
            it == BatteryManager.BATTERY_STATUS_CHARGING || it == BatteryManager.BATTERY_STATUS_FULL
        }
    }
}
