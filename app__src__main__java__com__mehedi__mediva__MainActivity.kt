package com.mehedi.mediva

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(
                colorScheme = if (dark) darkColorScheme(
                    primary = Color(0xFFA29BFE), secondary = Color(0xFF55EFC4),
                    background = Color(0xFF12121A), surface = Color(0xFF1C1C28)
                ) else lightColorScheme(
                    primary = Color(0xFF6C5CE7), secondary = Color(0xFF00B894),
                    background = Color(0xFFF7F7FB), surface = Color.White
                )
            ) {
                var open by remember { mutableStateOf<Tool?>(null) }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val t = open
                    if (t == null) Home(onOpen = { open = it }, modifier = Modifier.safeDrawingPadding())
                    else ToolScreen(t, onBack = { open = null }, modifier = Modifier.safeDrawingPadding())
                }
            }
        }
    }
}
