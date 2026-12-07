package com.example.furryfeed

import android.os.Bundle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.io.File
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
        // Если приложение вылетит, причина сохранится в файл и покажется при следующем запуске
        val crashFile = File(filesDir, "crash.txt")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { crashFile.writeText(android.util.Log.getStackTraceString(error).take(3000)) }
            previous?.uncaughtException(thread, error)
        }
        val lastCrash = runCatching { crashFile.takeIf { it.exists() }?.readText() }.getOrNull()
        enableEdgeToEdge()
        setContent {
            FurryFeedTheme {
                Box(Modifier.fillMaxSize().background(FurColors.Bg)) {
                    FeedScreen(viewModel)
                }
                var crash by remember { mutableStateOf(lastCrash) }
                crash?.let { text ->
                    AlertDialog(
                        onDismissRequest = { crash = null; crashFile.delete() },
                        containerColor = FurColors.Surface,
                        titleContentColor = FurColors.Cream,
                        textContentColor = FurColors.Cream,
                        title = { Text("Прошлый запуск вылетел") },
                        text = { Text(text.take(900), fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp)) },
                        confirmButton = {
                            TextButton(onClick = { crash = null; crashFile.delete() }) {
                                Text("Понятно", color = FurColors.Orange)
                            }
                        },
                    )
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
