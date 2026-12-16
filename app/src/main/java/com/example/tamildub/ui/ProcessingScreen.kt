package com.example.tamildub.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.tamildub.network.DubbingApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
fun ProcessingScreen(
    videoUri: Uri,
    onDone: (Uri) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    var message by remember { mutableStateOf("Uploading video...") }
    var progress by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(videoUri) {
        try {
            val jobId = DubbingApi.upload(context, videoUri)
            message = "Creating Tamil dub..."
            while (true) {
                val (state, percent) = DubbingApi.status(jobId)
                progress = percent
                if (state == "done") break
                if (state == "error") error("The server could not dub this video")
                delay(2000)
            }
            message = "Downloading Tamil audio..."
            val file = DubbingApi.download(context, jobId)
            onDone(Uri.fromFile(file))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Something went wrong"
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val err = error
        if (err != null) {
            Text(err)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onCancel) { Text("Back") }
        } else {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text(message)
            Text("$progress%")
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}
