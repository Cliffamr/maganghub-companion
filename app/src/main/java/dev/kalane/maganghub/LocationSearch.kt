package dev.kalane.maganghub

import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.TimeUnit

/** A real position reported by the phone; [gps] false means it came from Wi-Fi or the mobile network. */
data class RealFix(val latitude: Double, val longitude: Double, val accuracyM: Float, val elapsedMs: Long, val gps: Boolean)

/**
 * Picks between real fixes, without Android or a clock of its own.
 * GPS wins at once. A Wi-Fi/mobile fix waits until GPS had its head start, and a rough one until the search ends.
 * After a mock fix only GPS counts: the network position is not trusted while something fakes the location.
 */
class LocationChoice(private val startedMs: Long, private val headStartMs: Long) {
    private var held: RealFix? = null
    var sawMock = false
        private set

    fun mock() { sawMock = true; held = null }

    fun offer(fix: RealFix, nowMs: Long): RealFix? {
        if (!usable(fix, nowMs)) return null
        if (fix.gps) return fix
        val old = held
        if (!sawMock && (old == null || fix.accuracyM <= old.accuracyM || fix.elapsedMs - old.elapsedMs > REPLACE_MS)) held = fix
        return due(nowMs, last = false)
    }

    /** The network fix to use now; [last] is the end of the search, when a rough fix beats none. */
    fun due(nowMs: Long, last: Boolean): RealFix? = held?.takeIf {
        usable(it, nowMs) && (last || nowMs - startedMs >= headStartMs && it.accuracyM <= GOOD_M)
    }

    /** Fixes expire at 60 s; this leaves time for the send itself. */
    private fun usable(fix: RealFix, nowMs: Long) = nowMs - fix.elapsedMs in 0L..MAX_PICK_AGE_MS

    companion object {
        const val GOOD_M = 200f
        const val MAX_PICK_AGE_MS = 45_000L
        private const val REPLACE_MS = 20_000L
    }
}

enum class LocationMiss { OFF, DENIED, MOCK, NO_FIX, ERROR }

/** One bounded search for the phone's real position, shared by the manual form and the scheduled send. [onDone] runs once, on the main thread. */
class LocationSearch(
    private val manager: LocationManager,
    private val headStartMs: Long,
    private val timeoutMs: Long,
    private val onDone: (RealFix?, LocationMiss?) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var done = false
    private lateinit var choice: LocationChoice
    private val headStartOver = Runnable { use(last = false) }
    private val timeUp = Runnable { if (!use(last = true)) finish(null, if (choice.sawMock) LocationMiss.MOCK else LocationMiss.NO_FIX) }
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = take(location)
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) { if (!done && providers(manager).isEmpty()) finish(null, LocationMiss.OFF) }
        @Deprecated("Legacy API callback") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    fun start() { if (Looper.myLooper() == Looper.getMainLooper()) begin() else main.post { begin() } }

    /** Stops without a result; late callbacks are ignored. */
    fun cancel() { if (Looper.myLooper() == Looper.getMainLooper()) stop() else main.post { stop() } }

    private fun begin() {
        if (done) return
        val on = providers(manager)
        val headStart = if (LocationManager.GPS_PROVIDER in on) headStartMs else 0L
        choice = LocationChoice(SystemClock.elapsedRealtime(), headStart)
        if (on.isEmpty()) return finish(null, LocationMiss.OFF)
        main.postDelayed(headStartOver, headStart + 50L) // past the boundary on both clocks
        main.postDelayed(timeUp, timeoutMs)
        try {
            for (provider in on) {
                manager.getLastKnownLocation(provider)?.let { take(it) }
                if (done) return
                manager.requestLocationUpdates(provider, 1_000L, 0f, listener, Looper.getMainLooper())
            }
        } catch (_: SecurityException) { finish(null, LocationMiss.DENIED) }
        catch (_: RuntimeException) { finish(null, LocationMiss.ERROR) }
    }

    internal fun take(location: Location) {
        if (done) return
        val now = SystemClock.elapsedRealtime()
        val elapsed = TimeUnit.NANOSECONDS.toMillis(location.elapsedRealtimeNanos)
        val mock = isMock(location)
        // An old mock fix left behind by another app says nothing about this search.
        if (mock && now - elapsed in 0L..60_000L) return choice.mock()
        if (!AttendanceLocationPolicy.validFix(location.latitude, location.longitude, location.hasAccuracy(), mock, elapsed, now)) return
        choice.offer(RealFix(location.latitude, location.longitude, location.accuracy, elapsed,
            location.provider == LocationManager.GPS_PROVIDER), now)?.let { finish(it, null) }
    }

    private fun use(last: Boolean): Boolean {
        val fix = choice.due(SystemClock.elapsedRealtime(), last) ?: return false
        finish(fix, null)
        return true
    }

    private fun finish(fix: RealFix?, miss: LocationMiss?) {
        if (done) return
        stop()
        onDone(fix, miss)
    }

    private fun stop() {
        done = true
        main.removeCallbacks(headStartOver)
        main.removeCallbacks(timeUp)
        try { manager.removeUpdates(listener) } catch (_: RuntimeException) { }
    }

    companion object {
        /** The switched-on sources, GPS first. */
        fun providers(manager: LocationManager): List<String> =
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter {
                try { manager.isProviderEnabled(it) } catch (_: RuntimeException) { false }
            }

        private fun isMock(location: Location): Boolean =
            if (Build.VERSION.SDK_INT >= 31) location.isMock else @Suppress("DEPRECATION") location.isFromMockProvider
    }
}
