package dev.kalane.maganghub

/** Foreground location state only; no Android, network, cached coordinates or clock access. */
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
        !providerEnabled -> "Lokasi HP belum aktif"
        requesting -> "Mencari lokasi asli…"
        fixElapsedMs == null || fixElapsedMs <= 0L || fixElapsedMs > nowElapsedMs -> "Lokasi belum tersedia"
        nowElapsedMs - fixElapsedMs > 60_000L -> "Lokasi kedaluwarsa"
        else -> "Lokasi siap"
    }

    /** Where the position came from and how precise it is, so it can be judged before sending. */
    fun source(fix: RealFix): String {
        val metres = Math.round(fix.accuracyM).coerceAtLeast(1)
        val accuracy = if (metres < 1000) "$metres m" else String.format(java.util.Locale.ROOT, "%.1f km", fix.accuracyM / 1000f).replace('.', ',')
        return "${if (fix.gps) "GPS" else "Wi-Fi atau jaringan seluler"}, akurasi sekitar $accuracy"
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
