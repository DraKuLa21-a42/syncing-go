package io.github.drakula21a42.syncthing

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.drakula21a42.syncthing.ui.App
import io.github.drakula21a42.syncthing.ui.AppTheme
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    override fun onStart() {
        super.onStart()
        Updater.uiVisible = true
    }

    override fun onStop() {
        Updater.uiVisible = false
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { App(model) } }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                if (Settings.of(this@MainActivity).enabled.flow.value) CoreService.launch(this@MainActivity)
                launch { Updater.checkIfStale(this@MainActivity) }
                // Нове опитування одразу після зміни стану ядра, а не через дві секунди.
                Core.state.collectLatest { model.poll() }
            }
        }
    }
}
