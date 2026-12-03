package br.com.luismedia.legendas.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LuisTheme {
                val screen by vm.screen.collectAsStateWithLifecycle()
                BackHandler(enabled = screen != Screen.Home) { vm.back() }
                Surface(Modifier.fillMaxSize(), color = Bg, contentColor = MaterialTheme.colorScheme.onSurface) {
                  Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    when (screen) {
                        Screen.Home -> HomeScreen(vm)
                        Screen.Setup -> SetupScreen(vm)
                        Screen.Processing -> ProcessingScreen(vm)
                        Screen.Editor -> EditorScreen(vm)
                    }
                  }
                }
            }
        }
    }
}
