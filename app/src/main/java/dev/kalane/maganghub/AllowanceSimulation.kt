package dev.kalane.maganghub

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/** Unpaid working days with the reason shown to the participant. */
data class AllowanceCut(val reason: String, val days: Int)

/**
 * Working days of one official period. [paid] is settled, [waiting] still needs the mentor and [remaining] has not
 * happened yet; the rest is unpaid. [submitted] marks counts taken from the mentor's claim.
 */
data class AllowanceBasis(
    val total: Int, val paid: Int, val waiting: Int, val remaining: Int, val cuts: List<AllowanceCut>, val submitted: Boolean = false
) {
    val payable: Int get() = paid + waiting + remaining
    val unpaid: Int get() = cuts.sumOf { it.days }
}

/** Rupiah amounts for one [AllowanceBasis]; [cuts] and [estimate] always add up to [monthly]. */
data class AllowanceEstimate(val monthly: Long, val perDay: Long, val estimate: Long, val settled: Long, val cuts: List<Pair<AllowanceCut, Long>>)

/**
 * Allowance estimate following the programme's published rule: paid days / working days in the period x the amount set
 * for the placement city (Keputusan Dirjen 2/4071/HK.05/X/2025). Approved leave stays paid up to [PAID_LEAVE_DAYS] days.
 */
object AllowanceSimulationPolicy {
    const val PAID_LEAVE_DAYS = 3
    val MONTHLY = 500_000L..20_000_000L
    const val LEAVE_CUT = "Izin lebih dari $PAID_LEAVE_DAYS hari"

    /** Null when the snapshot cannot tell working days from days off, so no number is shown. */
    fun basis(snapshot: AttendanceHistorySnapshot): AllowanceBasis? {
        val period = snapshot.periods.getOrNull(snapshot.periodIndex) ?: return null
        val start = day(period.start) ?: return null
        val end = day(period.end) ?: return null
        val today = day(snapshot.today) ?: return null
        val off = snapshot.profile.optJSONArray("off_days") ?: return null
        val names = (0 until off.length()).map { (off.opt(it) as? String ?: return null).trim().uppercase(Locale.ROOT) }.toSet()
        return basis(start, end, today, snapshot.days, snapshot.holidays, names)
    }

    fun basis(start: LocalDate, end: LocalDate, today: LocalDate, days: List<AttendanceDay>, holidays: Set<String>, offDayNames: Set<String>): AllowanceBasis? {
        if (end < start || start.plusMonths(2) < end) return null
        val byDate = days.associateBy { it.date }
        var total = 0; var present = 0; var leave = 0; var waiting = 0; var waitingLeave = 0; var remaining = 0
        var absent = 0; var rejected = 0; var missing = 0
        var date = start
        while (date <= end) {
            val record = byDate[date.toString()]
            val status = AttendancePresentation.status(record?.status.orEmpty(), record?.approvalStatus.orEmpty(), record?.logState.orEmpty())
            if (date.dayOfWeek.name !in offDayNames && date.toString() !in holidays && status.key != "holiday") {
                total++
                when (status.key) {
                    "approved" -> present++
                    "approvedLeave" -> leave++
                    "pending", "revision", "revisionSubmitted" -> if (record?.status == "ON_LEAVE") waitingLeave++ else waiting++
                    "absent" -> absent++
                    "rejected" -> rejected++
                    // Today can still be filled in.
                    else -> if (date >= today) remaining++ else missing++
                }
            }
            date = date.plusDays(1)
        }
        if (total == 0) return null
        val paidLeave = minOf(leave, PAID_LEAVE_DAYS)
        val payableLeave = minOf(waitingLeave, PAID_LEAVE_DAYS - paidLeave)
        return AllowanceBasis(total, present + paidLeave, waiting + payableLeave, remaining, cuts(
            "Tidak hadir" to absent, "Kehadiran ditolak" to rejected, "Tidak diisi" to missing,
            LEAVE_CUT to leave - paidLeave + waitingLeave - payableLeave))
    }

    /** Counts of a submitted claim are official and replace the attendance history. */
    fun basis(claim: AllowanceClaim): AllowanceBasis? {
        val total = claim.total?.takeIf { it in 1..62 }?.toInt() ?: return null
        val paid = claim.payable?.takeIf { it in 0..total }?.toInt() ?: return null
        val parts = claim.unpaidParts.map { (label, days) -> label to days.coerceAtMost(62).toInt() }
        // The categories are only informative on the official page; use them when they explain every unpaid day.
        val explained = parts.sumOf { it.second } == total - paid
        return AllowanceBasis(total, paid, 0, 0, cuts(*(if (explained) parts else listOf("Hari tidak dibayar" to total - paid)).toTypedArray()), true)
    }

    fun estimate(basis: AllowanceBasis, monthly: Long): AllowanceEstimate {
        require(basis.total > 0 && basis.payable + basis.unpaid == basis.total && monthly in MONTHLY)
        fun share(days: Int) = monthly * days / basis.total
        var counted = basis.payable
        // Differences of a running share: the parts add up to the full amount without rounding leftovers.
        val cuts = basis.cuts.map { cut -> (cut to share(counted + cut.days) - share(counted)).also { counted += cut.days } }
        return AllowanceEstimate(monthly, share(1), share(basis.payable), share(basis.paid), cuts)
    }

    /** "3.701.709", "Rp 3701709" -> 3701709; anything outside the plausible range is refused. */
    fun parse(input: String): Long? = input.replace("Rp", "", ignoreCase = true).filterNot { it == '.' || it.isWhitespace() }
        .takeIf { it.length in 6..8 && it.all { c -> c in '0'..'9' } }?.toLong()?.takeIf { it in MONTHLY }

    fun rupiah(amount: Long): String = "Rp" + String.format(Locale.US, "%,d", amount).replace(',', '.')

    /** The government pays this tax for income received up to December 2026 (PMK 6/2026); nothing is assumed after that. */
    fun taxCovered(periodEnd: String): Boolean = day(periodEnd)?.let { it.year < 2027 } ?: false

    private fun day(value: String): LocalDate? = runCatching { LocalDate.parse(value) }.getOrNull()
    private fun cuts(vararg parts: Pair<String, Int>) = parts.filter { it.second > 0 }.map { AllowanceCut(it.first, it.second) }
}

/** Monthly amount of a placement city in Kepmenaker 252/2026. */
data class AllowanceCity(val name: String, val amount: Long)

/** Only cities whose 2026 amount was confirmed by published reports; every other place is typed in by the participant. */
object AllowanceCities {
    private val known = mapOf(
        "3374" to AllowanceCity("Kota Semarang", 3_701_709), "3273" to AllowanceCity("Kota Bandung", 4_737_678),
        "3275" to AllowanceCity("Kota Bekasi", 5_999_443), "3578" to AllowanceCity("Kota Surabaya", 5_288_796),
        "1271" to AllowanceCity("Kota Medan", 4_335_198), "7371" to AllowanceCity("Kota Makassar", 4_148_719)
    ) + (3171..3175).associate { it.toString() to AllowanceCity("DKI Jakarta", 5_729_876) }

    fun of(profile: JSONObject): AllowanceCity? = of(
        profile.opt("internship_location_regency_code") as? String, profile.opt("internship_location_regency_name") as? String)

    /** Code and name must agree, because two code lists for regions are in use. */
    fun of(code: String?, name: String?): AllowanceCity? = known[code.orEmpty().replace(".", "").trim()]
        ?.takeIf { name.orEmpty().contains(it.name.substringAfter(' '), ignoreCase = true) }
}

/** The amount typed by the participant, kept on the device for that account only. */
class AllowanceAmountStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("maganghub_allowance_amount", Context.MODE_PRIVATE)
    fun amount(owner: String): Long? = if (owner.isEmpty() || prefs.all["owner"] != owner) null
        else (prefs.all["monthly"] as? Long)?.takeIf { it in AllowanceSimulationPolicy.MONTHLY }
    fun save(owner: String, amount: Long): Boolean {
        require(owner.isNotEmpty() && amount in AllowanceSimulationPolicy.MONTHLY)
        return prefs.edit().putString("owner", owner).putLong("monthly", amount).commit()
    }
    fun clear(): Boolean = prefs.edit().clear().commit()
}
