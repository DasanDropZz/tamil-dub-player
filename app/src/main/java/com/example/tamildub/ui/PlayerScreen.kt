package com.example.tamildub.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.tamildub.player.VlcPlayerController
import kotlinx.coroutines.delay
import org.videolan.libvlc.util.VLCVideoLayout

@Composable
fun PlayerScreen(
    videoUri: Uri,
    dubUri: Uri?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val controller = remember { VlcPlayerController(context) }
    val speeds = listOf(0.5f, 1f, 1.5f, 2f)

    var playing by remember { mutableStateOf(true) }
    var tamil by remember { mutableStateOf(dubUri != null) }
    var speedIndex by remember { mutableStateOf(1) }
    var position by remember { mutableStateOf(0f) }

    DisposableEffect(Unit) { onDispose { controller.release() } }

    LaunchedEffect(Unit) {
        while (true) {
            position = controller.position()
            delay(500)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                VLCVideoLayout(ctx).also { layout ->
                    controller.attach(layout)
                    // start after the view is on screen
                    layout.post { controller.play(videoUri, dubUri) }
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth()
        )

        Slider(
            value = position,
            onValueChange = { position = it; controller.seekTo(it) },
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            OutlinedButton(onClick = { controller.seekBy(-10_000) }) { Text("-10s") }
            Button(onClick = { playing = controller.togglePlay() }) {
                Text(if (playing) "Pause" else "Play")
            }
            OutlinedButton(onClick = { controller.seekBy(10_000) }) { Text("+10s") }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            OutlinedButton(onClick = {
                speedIndex = (speedIndex + 1) % speeds.size
                controller.setSpeed(speeds[speedIndex])
            }) { Text("${speeds[speedIndex]}x") }

            if (dubUri != null) {
                OutlinedButton(onClick = {
                    tamil = !tamil
                    controller.setTamilAudio(tamil)
                }) { Text(if (tamil) "Tamil" else "Original") }
            }

            OutlinedButton(onClick = onBack) { Text("Back") }
        }
    }
}
