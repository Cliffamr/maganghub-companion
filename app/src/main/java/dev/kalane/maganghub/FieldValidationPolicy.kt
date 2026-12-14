package dev.kalane.maganghub

/** Decides when a required text field may show its red error, so reloads never paint untouched fields. */
internal object FieldValidationPolicy {
    /** Leaving a field counts only after the person touched it, and only while it is still enabled and on screen. */
    fun countsAsInteraction(touched: Boolean, enabled: Boolean, shown: Boolean): Boolean = touched && enabled && shown

    fun isInvalid(length: Int, minimum: Int, editable: Boolean, attempted: Boolean, interacted: Boolean): Boolean =
        editable && length < minimum && (attempted || interacted)
}
