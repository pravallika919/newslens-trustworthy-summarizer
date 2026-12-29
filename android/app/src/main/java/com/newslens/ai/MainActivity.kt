package com.newslens.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NewsLensTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Palette.Paper)
                        .windowInsetsPadding(WindowInsets.systemBars)
                ) {
                    NewsLensApp()
                }
            }
        }
    }
}
