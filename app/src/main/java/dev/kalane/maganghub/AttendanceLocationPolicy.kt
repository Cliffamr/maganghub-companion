package dev.kalane.maganghub

/** Foreground GPS state only; no Android, network, cached coordinates or clock access. */
object AttendanceLocationPolicy {
    fun heading(
        preciseGranted: Boolean,
        coarseGranted: Boolean,
        permissionRequested: Boolean,
        providerEnabled: Boolean,
        requesting: Boolean,
        fixElapsedMs: Long?,
        nowElapsedMs: Long
    ): String = when {
        !preciseGranted && coarseGranted -> "Lokasi presisi diperlukan"
        !preciseGranted -> if (permissionRequested) "Akses lokasi belum diizinkan" else "Akses lokasi diperlukan"
        !providerEnabled -> "GPS perangkat belum aktif"
        requesting -> "Mencari lokasi GPS asli…"
        fixElapsedMs == null || fixElapsedMs <= 0L || fixElapsedMs > nowElapsedMs -> "Lokasi GPS belum tersedia"
        nowElapsedMs - fixElapsedMs > 60_000L -> "Lokasi GPS kedaluwarsa"
        else -> "Lokasi GPS siap"
    }

    fun precisePermissionGranted(permissions: Array<out String>, results: IntArray): Boolean {
        val index = permissions.indexOf("android.permission.ACCESS_FINE_LOCATION")
        return index >= 0 && results.getOrNull(index) == 0
    }

    fun validFix(
        latitude: Double,
        longitude: Double,
        hasAccuracy: Boolean,
        mock: Boolean,
        fixElapsedMs: Long,
        nowElapsedMs: Long
    ): Boolean = !mock && hasAccuracy && latitude.isFinite() && longitude.isFinite() &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0 && fixElapsedMs > 0L &&
        nowElapsedMs >= fixElapsedMs && nowElapsedMs - fixElapsedMs <= 60_000L
}
