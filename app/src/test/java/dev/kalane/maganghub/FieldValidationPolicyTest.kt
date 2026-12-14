package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test

class FieldValidationPolicyTest {
    @Test fun focusLossCountsOnlyAfterTouchWhileEnabledAndShown() {
        assertTrue(FieldValidationPolicy.countsAsInteraction(true, true, true))
        assertFalse("Reload disabled the field", FieldValidationPolicy.countsAsInteraction(true, false, true))
        assertFalse("Field hidden by reload", FieldValidationPolicy.countsAsInteraction(true, true, false))
        assertFalse("Never touched", FieldValidationPolicy.countsAsInteraction(false, true, true))
    }

    @Test fun untouchedEmptyFieldIsNotInvalidUntilSubmitAttempt() {
        assertFalse(FieldValidationPolicy.isInvalid(0, 100, true, false, false))
        assertTrue(FieldValidationPolicy.isInvalid(0, 100, true, true, false))
        assertTrue(FieldValidationPolicy.isInvalid(40, 100, true, false, true))
        assertFalse(FieldValidationPolicy.isInvalid(100, 100, true, true, true))
        assertFalse("Read-only form shows no error", FieldValidationPolicy.isInvalid(0, 100, false, true, true))
    }
}
