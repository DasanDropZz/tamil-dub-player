package com.example.tamildub.network

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** Talks to the dubbing server: upload, check status, download the Tamil audio. */
object DubbingApi {

    // Set from the Home screen (the Colab address changes each time)
    @Volatile
    var baseUrl: String = ""

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(10, TimeUnit.MINUTES)
        .build()

    suspend fun upload(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val videoBody = object : RequestBody() {
            override fun contentType() = "video/*".toMediaType()
            override fun writeTo(sink: BufferedSink) {
                context.contentResolver.openInputStream(uri)!!.use { sink.writeAll(it.source()) }
            }
        }
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "video.mp4", videoBody)
            .build()
        val request = Request.Builder().url("$baseUrl/upload").post(body).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Upload failed (${response.code})")
            JSONObject(response.body!!.string()).getString("job_id")
        }
    }

    /** Returns (state, percent). State is "processing", "done" or "error". */
    suspend fun status(jobId: String): Pair<String, Int> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$baseUrl/status/$jobId").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Status check failed (${response.code})")
            val json = JSONObject(response.body!!.string())
            val state = json.getString("status")
            if (state == "error") {
                // show the real reason the server gave
                error("Server error: " + json.optString("error", "unknown"))
            }
            state to json.optInt("progress", 0)
        }
    }

    suspend fun download(context: Context, jobId: String): File = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$baseUrl/download/$jobId").build()
        val file = File(context.cacheDir, "dub_$jobId.m4a")
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Download failed (${response.code})")
            response.body!!.byteStream().use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
        }
        file
    }
}
