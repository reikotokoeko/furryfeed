package com.example.furryfeed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.example.furryfeed.ui.FeedScreen
import com.example.furryfeed.ui.FeedViewModel

object FurColors {
    val Orange = Color(0xFFFF8A3D)
    val Pink = Color(0xFFFF5C93)
    val Violet = Color(0xFF7C5CFF)
    val Bg = Color(0xFF14101F)
    val Surface = Color(0xFF1E1830)
    val Cream = Color(0xFFFFF3E6)
}

class MainActivity : ComponentActivity() {

    private val viewModel: FeedViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FurryFeedTheme {
                Box(Modifier.fillMaxSize().background(FurColors.Bg)) {
                    FeedScreen(viewModel)
                }
            }
        }
    }
}

@Composable
fun FurryFeedTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = FurColors.Orange,
            onPrimary = FurColors.Bg,
            secondary = FurColors.Violet,
            tertiary = FurColors.Pink,
            background = FurColors.Bg,
            surface = FurColors.Surface,
            onSurface = FurColors.Cream,
        ),
        content = content,
    )
}
