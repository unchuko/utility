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
 * What the download rules look at: an unmetered network (Wi-Fi only) and being plugged in (While charging).
 * "While charging" means on a charger at all, including plugged in but "not charging" (battery protection
 * holding at 80 %, full); the app enforces it itself, WorkManager has no charging constraint.
 * null = unknown (the system refused the network callback / no battery state): never holds a download back.
 */
data class DeviceConditions(val unmetered: Boolean?, val pluggedIn: Boolean?) {
    /** For log lines: no titles, just the state. */
    fun describe() = "pluggedIn=${pluggedIn ?: "unknown"} network=${
        when (unmetered) { true -> "unmetered"; false -> "metered-or-none"; null -> "unknown" }
    }"

    companion object {
        /** Nothing holds a download back; the default where no monitor is wired (tests, previews). */
        val Satisfied = DeviceConditions(unmetered = true, pluggedIn = true)
    }
}

/**
 * Live [DeviceConditions]. Cold: the network callback and battery receiver are registered only while
 * collected (the Downloads screen, and [ConstraintWatcher] while downloads exist). [current] is a one-shot
 * read for the download worker's start gate.
 */
class DeviceConditionsMonitor(private val context: Context) {
    val conditions: Flow<DeviceConditions> =
        combine(unmetered(), pluggedIn(), ::DeviceConditions).distinctUntilChanged()

    /** The state right now, without registering anything long-lived. */
    fun current(): DeviceConditions = DeviceConditions(unmetered = currentUnmetered(), pluggedIn = currentPluggedIn())

    private fun currentUnmetered(): Boolean? = try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.let(::isUnmetered) ?: false
    } catch (e: RuntimeException) {
        null
    }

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

    /**
     * On a charger. Every battery/power broadcast is only a "something changed" signal: the state is re-read
     * from the current sticky ACTION_BATTERY_CHANGED, so a late or out-of-order event (POWER_DISCONNECTED vs a
     * queued BATTERY_CHANGED) can't make a stale value win. Context-registered while collected; manifest
     * receivers for these aren't delivered on API 26+.
     */
    internal fun pluggedIn(): Flow<Boolean?> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(currentPluggedIn())
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(currentPluggedIn())
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    /** The sticky battery intent, read without registering a receiver; null if the system has none. */
    internal fun currentPluggedIn(): Boolean? = pluggedFrom(
        ContextCompat.registerReceiver(
            context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    )

    internal companion object {
        /** Plugged = any power source (AC, USB, wireless, dock), whatever the charging status says. */
        fun pluggedFrom(battery: Intent?): Boolean? =
            battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)?.takeIf { it >= 0 }?.let { it != 0 }

        fun isUnmetered(caps: NetworkCapabilities) =
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
