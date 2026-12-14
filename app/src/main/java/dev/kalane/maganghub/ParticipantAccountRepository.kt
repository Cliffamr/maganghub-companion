package dev.kalane.maganghub

import android.content.Context
import org.json.JSONObject

data class ParticipantAccount(val profile: JSONObject, val home: ParticipantHome?, val homeError: String, val sessionVersion: Long)

/** A failed optional Home read must not discard an already verified own profile. */
class ParticipantAccountRepository private constructor(private val context: Context?, private val transport: AttendanceTransport) {
    constructor(context: Context) : this(context.applicationContext, RenewingTransport.forContext(context))
    internal constructor(transport: AttendanceTransport) : this(null, transport)

    fun load(): ParticipantAccount {
        val api = ParticipantApi(context, transport)
        val profile = api.profile
        var error = ""
        val home = try {
            val loaded = if (context == null) ParticipantHomeRepository(transport).load() else ParticipantHomeRepository(context).load()
            if (loaded.accountId != api.participantId || loaded.sessionVersion != api.sessionVersion) api.invalid()
            loaded
        } catch (_: Exception) { error = "Data beranda belum dapat dimuat. Profil akun tetap tersedia."; null }
        api.guard()
        return ParticipantAccount(profile, home, error, api.sessionVersion)
    }
}
