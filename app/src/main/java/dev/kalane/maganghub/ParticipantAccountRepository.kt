package dev.kalane.maganghub

import android.content.Context
import org.json.JSONObject

/** [recorded]: the server clock and today's record were saved from these answers, so nobody has to ask for them again. */
data class ParticipantAccount(val profile: JSONObject, val home: ParticipantHome?, val homeError: String, val sessionVersion: Long,
    val recorded: Boolean = false)

/** A failed optional Home read must not discard an already verified own profile. */
class ParticipantAccountRepository private constructor(private val context: Context?, private val transport: AttendanceTransport) {
    constructor(context: Context) : this(context.applicationContext, RenewingTransport.forContext(context))
    internal constructor(transport: AttendanceTransport) : this(null, transport)

    fun load(): ParticipantAccount = load {}

    /** [onToday] receives today's status as soon as it is verified; warnings and counts follow in the returned account. */
    internal fun load(onToday: (ParticipantAccount) -> Unit): ParticipantAccount {
        val api = ParticipantApi(context, transport)
        val reads = HomeReads(api, context != null)
        val profile = api.profile
        val homes = ParticipantHomeRepository(transport)
        var error = ""
        var recorded = false
        val home = try {
            val today = homes.today(api, reads)
            recorded = record(api, reads, profile)
            onToday(ParticipantAccount(profile, today, "", api.sessionVersion, recorded))
            homes.details(api, today)
        } catch (_: Exception) { error = "Data beranda belum dapat dimuat. Profil akun tetap tersedia."; null }
        api.guard()
        return ParticipantAccount(profile, home, error, api.sessionVersion, recorded)
    }

    /** False when an answer is missing; the caller then runs the separate check, which fails closed on its own. */
    private fun record(api: ParticipantApi, reads: HomeReads, profile: JSONObject): Boolean {
        val app = context ?: return false
        return try {
            val clock = reads.clock() ?: return false
            OfficialApi(app).record(api.sessionVersion, reads.home(), profile, clock)
            true
        } catch (_: Exception) { false }
    }
}
