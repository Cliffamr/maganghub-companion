package dev.kalane.maganghub

import android.content.Context
import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner

/** Marks the first-launch permission guide as seen, so its dialog never covers screens under test. */
class AppTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        // Inlined constants only: the upgrade seed runs against an older app build that has no PermissionOnboarding class.
        targetContext.getSharedPreferences(PermissionOnboarding.PREFS, Context.MODE_PRIVATE).edit().putBoolean(PermissionOnboarding.KEY, true).commit()
    }
}
