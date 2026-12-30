package dev.kalane.maganghub

import android.content.Context

/** First-launch permission guide: what is still missing, and a one-time flag kept apart from AppState. */
object PermissionOnboarding {
    const val NOTIFICATIONS = "Notifikasi: pengingat dan hasil kirim laporan."
    const val LOCATION = "Lokasi presisi: lokasi asli HP saat presensi."
    const val BACKGROUND = "Lokasi sepanjang waktu: kirim otomatis saat aplikasi tertutup."
    const val EXACT_ALARM = "Alarm tepat waktu: pengingat pada jam yang dipilih."
    const val PREFS = "maganghub_onboarding"
    const val KEY = "permissions_v1"

    fun missing(sdk: Int, granted: (String) -> Boolean, exactAlarm: Boolean): List<String> = buildList {
        if (sdk >= 33 && !granted("android.permission.POST_NOTIFICATIONS")) add(NOTIFICATIONS)
        if (!granted("android.permission.ACCESS_FINE_LOCATION")) add(LOCATION)
        if (sdk >= 29 && !granted("android.permission.ACCESS_BACKGROUND_LOCATION")) add(BACKGROUND)
        if (sdk >= 31 && !exactAlarm) add(EXACT_ALARM)
    }

    fun done(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    fun markDone(context: Context, done: Boolean = true) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, done).commit()
    }
}
