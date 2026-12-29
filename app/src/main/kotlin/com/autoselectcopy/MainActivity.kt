package com.autoselectcopy

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Simple, clean launcher screen.
 *
 * - A Switch to turn the automatic mode (Auto Pilih Semua & Salin) ON / OFF.
 * - Shows whether the Accessibility Service is currently enabled.
 * - A shortcut button that opens the system Accessibility Settings.
 */
class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var switchAuto: Switch
    private lateinit var tvStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = getSharedPreferences(AutoSelectService.PREF_NAME, Context.MODE_PRIVATE)
        switchAuto = findViewById(R.id.switchAuto)
        tvStatus = findViewById(R.id.tvStatus)
        val btnSettings = findViewById<Button>(R.id.btnSettings)

        // Restore the previous state of the automatic mode toggle.
        switchAuto.isChecked = prefs.getBoolean(AutoSelectService.KEY_AUTO_MODE, false)

        switchAuto.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(AutoSelectService.KEY_AUTO_MODE, isChecked).apply()
            val message = if (isChecked) {
                getString(R.string.toast_auto_on)
            } else {
                getString(R.string.toast_auto_off)
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }

        btnSettings.setOnClickListener {
            // Deep link straight into the system Accessibility Settings screen.
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    override fun onResume() {
        super.onResume()
        // Refresh the service status every time the screen is shown, because the
        // user may have enabled / disabled the service from the settings screen.
        updateServiceStatus()
    }

    private fun updateServiceStatus() {
        val enabled = isAccessibilityServiceEnabled(this, AutoSelectService::class.java)
        tvStatus.text = if (enabled) {
            getString(R.string.status_service_enabled)
        } else {
            getString(R.string.status_service_disabled)
        }
        tvStatus.setTextColor(
            if (enabled) getColor(R.color.status_ok) else getColor(R.color.status_warn)
        )
    }

    /**
     * Returns true when our AccessibilityService is present in the system's list
     * of enabled accessibility services.
     */
    private fun isAccessibilityServiceEnabled(
        context: Context,
        service: Class<out AccessibilityService>
    ): Boolean {
        val expected = ComponentName(context, service).flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            if (splitter.next().equals(expected, ignoreCase = true)) {
                return true
            }
        }
        return false
    }
}
