package com.example.tamildub

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.tamildub.ui.HomeScreen
import com.example.tamildub.ui.PlayerScreen
import com.example.tamildub.ui.ProcessingScreen

// The three screens of the app
sealed class Screen {
    object Home : Screen()
    data class Processing(val videoUri: Uri) : Screen()
    data class Player(val videoUri: Uri, val dubUri: Uri?) : Screen()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface {
                    AppRoot()
                }
            }
        }
    }
}

@Composable
fun AppRoot() {
    var screen: Screen by remember { mutableStateOf(Screen.Home) }

    when (val current = screen) {
        is Screen.Home -> HomeScreen(
            // User picked a video: go to processing (upload + Tamil dubbing)
            onVideoPicked = { uri -> screen = Screen.Processing(uri) },
            // User wants to just play a video without dubbing
            onPlayOriginal = { uri -> screen = Screen.Player(uri, null) }
        )

        is Screen.Processing -> ProcessingScreen(
            videoUri = current.videoUri,
            // Dubbing finished: open the player with the Tamil audio file
            onDone = { dubUri -> screen = Screen.Player(current.videoUri, dubUri) },
            onCancel = { screen = Screen.Home }
        )

        is Screen.Player -> PlayerScreen(
            videoUri = current.videoUri,
            dubUri = current.dubUri,
            onBack = { screen = Screen.Home }
        )
    }
}
