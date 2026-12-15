package com.deepy.pet

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.deepy.pet.overlay.PetOverlayService
import com.deepy.pet.ui.PetSettingsView

/** Single-screen host for the pet settings page, plus the system permission flows. */
class MainActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_SCROLL_TO = "scroll_to"
    }

    private lateinit var settingsView: PetSettingsView

    private val overlayPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ ->
            if (::settingsView.isInitialized) settingsView.onOverlayPermissionResult()
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            if (::settingsView.isInitialized) settingsView.onNotificationPermissionResult()
        }

    private val zipPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null && ::settingsView.isInitialized) {
                settingsView.importFromUri(uri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        settingsView = PetSettingsView(this)
        setContentView(settingsView)
        if (savedInstanceState == null) handleScrollExtra(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleScrollExtra(intent)
    }

    private fun handleScrollExtra(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_SCROLL_TO)) {
            "picker" -> settingsView.scrollToPicker()
            "top" -> settingsView.scrollToTop()
        }
    }

    override fun onStart() {
        super.onStart()
        PetOverlayService.setAppForeground(this, true)
    }

    override fun onResume() {
        super.onResume()
        settingsView.onResume()
    }

    override fun onStop() {
        super.onStop()
        // A configuration change recreates this page; keep the overlay hidden across it.
        if (!isChangingConfigurations) PetOverlayService.setAppForeground(this, false)
    }

    // Called from PetSettingsView when the user turns on "显示桌宠".
    fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        try {
            overlayPermissionLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                overlayPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.overlay_settings_missing, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun openPetZip() {
        zipPickerLauncher.launch(
            arrayOf(
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream",
            ),
        )
    }
}
