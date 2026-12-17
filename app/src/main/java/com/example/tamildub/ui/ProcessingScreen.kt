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
import com.example.tamildub.dub.LocalDubber
import kotlinx.coroutines.CancellationException

@Composable
fun ProcessingScreen(
    videoUri: Uri,
    onDone: (Uri) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    var message by remember { mutableStateOf("Starting...") }
    var progress by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(videoUri) {
        try {
            val file = LocalDubber(context).dub(videoUri) { text, percent ->
                message = text
                progress = percent
            }
            onDone(Uri.fromFile(file))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = e.message ?: e.toString()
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
