package dev.kalane.maganghub

object AlarmDispatchPolicy {
    fun allows(today: String, triggerDate: String, minute: Int, dismissedDate: String,
               lastAlarmDate: String, snoozed: Boolean, snoozeFire: Boolean): Boolean =
        today == triggerDate && minute in 1409..1438 && dismissedDate != today &&
            !snoozed && (snoozeFire || lastAlarmDate != today)
}
