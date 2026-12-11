package com.example.locationlogger

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.locationlogger.databinding.ActivityMainBinding
import java.util.concurrent.Executor

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: Prefs
    private lateinit var executor: Executor
    private lateinit var biometricPrompt: BiometricPrompt

    private val permissionLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fineGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (fineGranted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                    REQUEST_BACKGROUND_LOCATION
                )
            } else {
                startLoggingService()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = Prefs(this)

        executor = ContextCompat.getMainExecutor(this)
        setUpBiometricPrompt()

        binding.buttonUnlock.setOnClickListener { requestUnlock() }

        binding.buttonSaveToken.setOnClickListener {
            val token = binding.editBotToken.text.toString().trim()
            prefs.botToken = token
            refreshStatus()
            Toast.makeText(this, "Token saved.", Toast.LENGTH_SHORT).show()
        }

        binding.buttonRegenerateCode.setOnClickListener {
            prefs.regenerateLinkCode()
            refreshStatus()
        }

        binding.buttonStart.setOnClickListener { requestPermissionsThenStart() }

        binding.buttonStop.setOnClickListener {
            prefs.trackingEnabled = false
            stopService(Intent(this, LocationLoggerService::class.java))
            refreshStatus()
        }

        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        // Settings panel re-locks every time the app is reopened or resumed.
        binding.panelSettings.visibility = View.GONE
        refreshStatus()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_BACKGROUND_LOCATION) {
            startLoggingService()
        }
    }

    // ---------------------------------------------------------------------
    // Biometric gate
    // ---------------------------------------------------------------------

    private fun setUpBiometricPrompt() {
        biometricPrompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    binding.panelSettings.visibility = View.VISIBLE
                    binding.editBotToken.setText(prefs.botToken.orEmpty())
                    refreshStatus()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    // Panel stays hidden; nothing to do.
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    Toast.makeText(this@MainActivity, "Not recognized.", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun requestUnlock() {
        val biometricManager = BiometricManager.from(this)
        val canAuth = biometricManager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(
                this,
                "Set up a fingerprint, face unlock, or screen lock on this device to use settings.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Location Logger settings")
            .setSubtitle("Only the device owner can view or change settings")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()

        biometricPrompt.authenticate(promptInfo)
    }

    // ---------------------------------------------------------------------
    // Location permission + service control (all behind the unlocked panel)
    // ---------------------------------------------------------------------

    private fun requestPermissionsThenStart() {
        if (prefs.botToken.isNullOrBlank()) {
            Toast.makeText(this, "Save your bot token first.", Toast.LENGTH_SHORT).show()
            return
        }

        val needsFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

        val toRequest = mutableListOf<String>()
        if (needsFine) toRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (needsNotif) toRequest.add(Manifest.permission.POST_NOTIFICATIONS)

        if (toRequest.isNotEmpty()) {
            permissionLauncher.launch(toRequest.toTypedArray())
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                REQUEST_BACKGROUND_LOCATION
            )
        } else {
            startLoggingService()
        }
    }

    private fun startLoggingService() {
        prefs.trackingEnabled = true
        val intent = Intent(this, LocationLoggerService::class.java)
        ContextCompat.startForegroundService(this, intent)
        refreshStatus()
    }

    private fun refreshStatus() {
        binding.textLinkCommand.text = "/link ${prefs.linkCode}"
        val count = prefs.authorizedChatIds.size
        val running = prefs.trackingEnabled
        binding.textStatus.text = buildString {
            append(if (running) "Tracking ACTIVE. " else "Tracking stopped. ")
            append("$count recipient${if (count == 1) "" else "s"} linked.")
            if (prefs.botToken.isNullOrBlank()) append("\nNot set up yet — unlock settings to begin.")
        }
    }

    companion object {
        private const val REQUEST_BACKGROUND_LOCATION = 42
    }
}
