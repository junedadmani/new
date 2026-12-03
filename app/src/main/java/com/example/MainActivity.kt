package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.IncomingShareHelper
import com.example.data.SettingsRepository
import com.example.data.SkyFilesRepository
import com.example.model.AppSettings
import com.example.navigation.SkyFilesNavHost
import com.example.ui.theme.SkyFilesTheme

class MainActivity : ComponentActivity() {

    private val settingsRepository by lazy { SettingsRepository(applicationContext) }
    private val repository by lazy { SkyFilesRepository(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            handleIncomingShareIntent(intent)
        }

        setContent {
            val settings by settingsRepository.settingsFlow.collectAsStateWithLifecycle(
                initialValue = AppSettings()
            )

            SkyFilesTheme(settings = settings) {
                SkyFilesNavHost(
                    settings = settings,
                    repository = repository,
                    settingsRepository = settingsRepository
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(incoming: Intent?) {
        val batch = IncomingShareHelper.extractSharedBatch(this, incoming) ?: return
        repository.setPendingShare(batch)
        // Consume share action so configuration changes don't re-trigger the share sheet
        incoming?.action = Intent.ACTION_MAIN
    }
}
