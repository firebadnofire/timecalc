// SPDX-License-Identifier: GPL-3.0-or-later
package org.archuser.timecalc

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model by viewModels<CalculatorViewModel> {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CalculatorViewModel(applicationContext) as T
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state = model.state.collectAsStateWithLifecycle()
            TimeCalcTheme { CalculatorScreen(state.value, model) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    model.refresh()
                    delay(1_000 - Math.floorMod(System.currentTimeMillis(), 1_000L))
                }
            }
        }
    }
}

@Composable
private fun TimeCalcTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> darkColorScheme(
            primary = Color(0xFF83D8C1), onPrimary = Color(0xFF00382F),
            primaryContainer = Color(0xFF005144), onPrimaryContainer = Color(0xFFA0F4DD),
            secondary = Color(0xFFB3CCC3), secondaryContainer = Color(0xFF344B43),
            onSecondaryContainer = Color(0xFFCFE9DF), surface = Color(0xFF111512),
            onSurface = Color(0xFFE0E4DF), onSurfaceVariant = Color(0xFFBFC9C3),
            surfaceContainer = Color(0xFF1D221F)
        )
        else -> lightColorScheme(
            primary = Color(0xFF006B59), onPrimary = Color.White,
            primaryContainer = Color(0xFFA0F4DD), onPrimaryContainer = Color(0xFF00201A),
            secondary = Color(0xFF4B635A), secondaryContainer = Color(0xFFCFE9DF),
            onSecondaryContainer = Color(0xFF072019), surface = Color(0xFFF8FAF9),
            onSurface = Color(0xFF181D1A), onSurfaceVariant = Color(0xFF414B45),
            surfaceContainer = Color(0xFFECEFEB)
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
