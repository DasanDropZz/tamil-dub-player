package com.example.tamildub.dub

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.min

/**
 * Dubs an English video into Tamil fully on the phone:
 * Vosk (speech to text) -> ML Kit (English to Tamil) -> Android TTS (Tamil voice).
 * Result is a Tamil audio file (wav) timed to the original speech.
 */
class LocalDubber(private val context: Context) {

    private data class Segment(val start: Double, val end: Double, val text: String)

    private val sampleRate = 16000

    suspend fun dub(videoUri: Uri, onStatus: (String, Int) -> Unit): File =
        withContext(Dispatchers.Default) {
            // 1. speech model (downloaded once)
            onStatus("Getting the speech model...", 0)
            val modelDir = ensureModel { pct -> onStatus("Downloading speech model ($pct%)", pct / 10) }

            // 2. audio from the video
            onStatus("Reading the audio...", 10)
            val pcm = decodeTo16kMono(videoUri) { pct -> onStatus("Reading the audio...", 10 + pct / 10) }
            if (pcm.isEmpty()) error("No audio found in this video")
            val totalSec = pcm.size.toDouble() / sampleRate

            // 3. speech to text
            onStatus("Recognizing speech...", 20)
            val segments = recognize(modelDir, pcm) { pct ->
                onStatus("Recognizing speech...", 20 + pct * 30 / 100)
            }
            if (segments.isEmpty()) error("No English speech was found in this video")

            // 4. translate to Tamil
            onStatus("Getting the Tamil translator (first time needs internet)...", 50)
            val translator = Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                    .setTargetLanguage(TranslateLanguage.TAMIL)
                    .build()
            )
            val tamil = ArrayList<String>()
            try {
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                segments.forEachIndexed { i, seg ->
                    onStatus("Translating to Tamil...", 52 + 13 * (i + 1) / segments.size)
                    tamil.add(Colloquial.convert(translator.translate(seg.text).await()))
                }
            } finally {
                translator.close()
            }

            // 5. speak Tamil and place each line at its time
            onStatus("Starting the Tamil voice...", 65)
            val engine = TtsEngine(context)
            val canvas = FloatArray((totalSec * sampleRate).toInt() + sampleRate)
            val tmp = File(context.cacheDir, "tts_seg.wav")
            try {
                val problem = withContext(Dispatchers.Main) { engine.init() }
                if (problem != null) error(problem)

                // How loud each line was in the original: louder line -> livelier Tamil
                val rmsList = segments.map { segmentRms(pcm, it) }
                val meanRms = rmsList.average().coerceAtLeast(1.0)

                segments.forEachIndexed { i, seg ->
                    onStatus("Making Tamil voice...", 65 + 30 * (i + 1) / segments.size)
                    val text = tamil[i].trim()
                    if (text.isNotEmpty()) {
                        val ratio = (rmsList[i] / meanRms).toFloat().coerceIn(0.5f, 2f)
                        val baseRate = (1f + 0.1f * (ratio - 1f)).coerceIn(0.9f, 1.15f)
                        val pitch = (1f + 0.15f * (ratio - 1f)).coerceIn(0.9f, 1.2f)
                        val gain = ratio.coerceIn(0.7f, 1.5f)

                        var wave = synthToPcm(engine, text, tmp, baseRate, pitch)
                        val slot = seg.end - seg.start
                        if (wave != null && slot > 0.5) {
                            val dur = wave.size.toDouble() / sampleRate
                            if (dur > slot * 1.1) {
                                // too long: say it again faster
                                val rate = min(baseRate * (dur / slot).toFloat(), 2.0f)
                                wave = synthToPcm(engine, text, tmp, rate, pitch) ?: wave
                            }
                        }
                        if (wave != null) {
                            val start = (seg.start * sampleRate).toInt()
                            for (j in wave.indices) {
                                val idx = start + j
                                if (idx < canvas.size) canvas[idx] += wave[j] / 32768f * gain
                            }
                        }
                    }
                }
            } finally {
                engine.shutdown()
                tmp.delete()
            }

            // 6. save the Tamil track
            onStatus("Saving the Tamil audio...", 97)
            var peak = 0f
            for (v in canvas) peak = maxOf(peak, abs(v))
            val scale = if (peak > 1f) 1f / peak else 1f
            val out = ShortArray(canvas.size) { (canvas[it] * scale * 32767f).toInt().toShort() }
            val file = File(context.cacheDir, "dub_${System.currentTimeMillis()}.wav")
            writeWav(file, out, sampleRate)
            onStatus("Done", 100)
            file
        }

    // ---------------------------------------------------------------- speech model

    private fun ensureModel(onProgress: (Int) -> Unit): File {
        val name = "vosk-model-small-en-us-0.15"
        val dir = File(context.filesDir, name)
        val marker = File(dir, ".done")
        if (marker.exists()) return dir

        val zip = File(context.cacheDir, "$name.zip")
        val conn = URL("https://alphacephei.com/vosk/models/$name.zip")
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 30_000
        conn.readTimeout = 60_000
        val total = conn.contentLength.toLong()
        conn.inputStream.use { input ->
            zip.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    done += n
                    if (total > 0) onProgress((done * 100 / total).toInt())
                }
            }
        }

        val root = context.filesDir.canonicalPath
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            var entry = zin.nextEntry
            while (entry != null) {
                val target = File(context.filesDir, entry.name)
                if (!target.canonicalPath.startsWith(root)) error("Bad model file")
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zin.copyTo(it) }
                }
                entry = zin.nextEntry
            }
        }
        zip.delete()
        marker.writeText("ok")
        return dir
    }

    // ---------------------------------------------------------------- audio decoding

    private class ShortList {
        var data = ShortArray(1 shl 20)
        var size = 0
        fun add(v: Short) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = v
        }
        fun toArray(): ShortArray = data.copyOf(size)
    }

    /** Decodes the video's audio track to 16 kHz mono 16-bit samples. */
    private fun decodeTo16kMono(uri: Uri, onProgress: (Int) -> Unit): ShortArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)

        var trackIndex = -1
        var trackFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                trackIndex = i
                trackFormat = f
                break
            }
        }
        val format = trackFormat ?: run {
            extractor.release()
            error("No audio track found in this video")
        }
        extractor.selectTrack(trackIndex)

        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val durationUs =
            if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        var srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val mono = ShortList()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false

        while (!outputDone) {
            if (!inputDone) {
                val inIdx = codec.dequeueInputBuffer(10_000)
                if (inIdx >= 0) {
                    val buf = codec.getInputBuffer(inIdx)!!
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                        if (durationUs > 0) {
                            onProgress((extractor.sampleTime * 100 / durationUs).toInt().coerceIn(0, 100))
                        }
                        extractor.advance()
                    }
                }
            }

            val outIdx = codec.dequeueOutputBuffer(info, 10_000)
            if (outIdx >= 0) {
                val out = codec.getOutputBuffer(outIdx)!!
                out.position(info.offset)
                out.limit(info.offset + info.size)
                val shorts = out.order(ByteOrder.nativeOrder()).asShortBuffer()
                val n = shorts.remaining()
                val tmp = ShortArray(n)
                shorts.get(tmp)
                var i = 0
                while (i + channels <= n) {
                    var sum = 0
                    for (c in 0 until channels) sum += tmp[i + c]
                    mono.add((sum / channels).toShort())
                    i += channels
                }
                codec.releaseOutputBuffer(outIdx, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val f = codec.outputFormat
                srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            }
        }

        codec.stop()
        codec.release()
        extractor.release()
        return resampleLinear(mono.toArray(), srcRate, sampleRate)
    }

    private fun resampleLinear(src: ShortArray, from: Int, to: Int): ShortArray {
        if (from == to || src.isEmpty()) return src
        val n = (src.size.toLong() * to / from).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            val pos = i.toDouble() * from / to
            val i0 = pos.toInt()
            val frac = pos - i0
            val s0 = src[min(i0, src.size - 1)].toInt()
            val s1 = src[min(i0 + 1, src.size - 1)].toInt()
            out[i] = (s0 + (s1 - s0) * frac).toInt().toShort()
        }
        return out
    }

    // ---------------------------------------------------------------- speech to text

    private fun recognize(modelDir: File, pcm: ShortArray, onProgress: (Int) -> Unit): List<Segment> {
        val model = Model(modelDir.absolutePath)
        val rec = Recognizer(model, sampleRate.toFloat())
        rec.setWords(true)
        val result = ArrayList<Segment>()

        val chunk = 8000
        val bytes = ByteArray(chunk * 2)
        var pos = 0
        while (pos < pcm.size) {
            val n = min(chunk, pcm.size - pos)
            for (i in 0 until n) {
                val v = pcm[pos + i].toInt()
                bytes[2 * i] = (v and 0xff).toByte()
                bytes[2 * i + 1] = ((v shr 8) and 0xff).toByte()
            }
            if (rec.acceptWaveForm(bytes, n * 2)) parseResult(rec.result, result)
            pos += n
            onProgress((pos.toLong() * 100 / pcm.size).toInt())
        }
        parseResult(rec.finalResult, result)
        rec.close()
        model.close()
        return result
    }

    private fun parseResult(json: String, into: MutableList<Segment>) {
        val obj = JSONObject(json)
        val text = obj.optString("text").trim()
        val words = obj.optJSONArray("result")
        if (text.isEmpty() || words == null || words.length() == 0) return
        val start = words.getJSONObject(0).getDouble("start")
        val end = words.getJSONObject(words.length() - 1).getDouble("end")
        into.add(Segment(start, end, text))
    }

    private fun segmentRms(pcm: ShortArray, seg: Segment): Double {
        val from = (seg.start * sampleRate).toInt().coerceIn(0, pcm.size)
        val to = (seg.end * sampleRate).toInt().coerceIn(from, pcm.size)
        if (to <= from) return 1.0
        var sum = 0.0
        for (i in from until to) {
            val v = pcm[i].toDouble()
            sum += v * v
        }
        return Math.sqrt(sum / (to - from))
    }

    // ---------------------------------------------------------------- Tamil voice

    private class TtsEngine(private val context: Context) {
        private var tts: TextToSpeech? = null
        private val waiting = ConcurrentHashMap<String, (Boolean) -> Unit>()

        /** Returns null when ready, or a message describing the problem. */
        suspend fun init(): String? = suspendCancellableCoroutine { cont ->
            tts = TextToSpeech(context) { status ->
                val engine = tts
                if (status != TextToSpeech.SUCCESS || engine == null) {
                    cont.resume("The phone's text-to-speech could not start")
                } else {
                    val r = engine.setLanguage(Locale("ta", "IN"))
                    if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                        cont.resume(
                            "Tamil voice is not installed. Open phone Settings, search " +
                                "\"Text-to-speech output\", choose Google, and install the Tamil voice data."
                        )
                    } else {
                        // use the best quality Tamil voice the phone has
                        engine.voices
                            ?.filter { it.locale.language == "ta" }
                            ?.maxByOrNull { it.quality }
                            ?.let { engine.voice = it }
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) {
                                utteranceId?.let { waiting.remove(it)?.invoke(true) }
                            }
                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                utteranceId?.let { waiting.remove(it)?.invoke(false) }
                            }
                        })
                        cont.resume(null)
                    }
                }
            }
        }

        suspend fun synth(text: String, file: File, rate: Float, pitch: Float): Boolean =
            suspendCancellableCoroutine { cont ->
                val engine = tts
                if (engine == null) {
                    cont.resume(false)
                    return@suspendCancellableCoroutine
                }
                val id = UUID.randomUUID().toString()
                waiting[id] = { ok -> if (cont.isActive) cont.resume(ok) }
                engine.setSpeechRate(rate)
                engine.setPitch(pitch)
                val res = engine.synthesizeToFile(text, Bundle(), file, id)
                if (res != TextToSpeech.SUCCESS) {
                    waiting.remove(id)
                    if (cont.isActive) cont.resume(false)
                }
            }

        fun shutdown() {
            tts?.stop()
            tts?.shutdown()
        }
    }

    /** Makes Tamil speech for one line and returns it as 16 kHz mono samples. */
    private suspend fun synthToPcm(
        engine: TtsEngine, text: String, file: File, rate: Float, pitch: Float
    ): ShortArray? {
        file.delete()
        if (!engine.synth(text, file, rate, pitch)) return null
        val (samples, rate0) = readWav(file) ?: return null
        return resampleLinear(samples, rate0, sampleRate)
    }

    // ---------------------------------------------------------------- wav files

    private fun readWav(file: File): Pair<ShortArray, Int>? {
        if (!file.exists()) return null
        val bytes = file.readBytes()
        if (bytes.size < 44) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var rate = 22050
        var channels = 1
        var dataStart = -1
        var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = bb.getInt(pos + 4)
            if (id == "fmt ") {
                channels = bb.getShort(pos + 10).toInt()
                rate = bb.getInt(pos + 12)
            } else if (id == "data") {
                dataStart = pos + 8
                dataLen = if (len <= 0 || dataStart + len > bytes.size) bytes.size - dataStart else len
                break
            }
            pos += 8 + len + (len and 1)
        }
        if (dataStart < 0 || dataLen <= 0) return null
        val frames = dataLen / 2 / channels
        val out = ShortArray(frames)
        for (f in 0 until frames) {
            var sum = 0
            for (c in 0 until channels) sum += bb.getShort(dataStart + (f * channels + c) * 2)
            out[f] = (sum / channels).toShort()
        }
        return out to rate
    }

    private fun writeWav(file: File, pcm: ShortArray, rate: Int) {
        val dataLen = pcm.size * 2
        val bb = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray())
        bb.putInt(36 + dataLen)
        bb.put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray())
        bb.putInt(16)
        bb.putShort(1)          // PCM
        bb.putShort(1)          // mono
        bb.putInt(rate)
        bb.putInt(rate * 2)
        bb.putShort(2)
        bb.putShort(16)
        bb.put("data".toByteArray())
        bb.putInt(dataLen)
        for (s in pcm) bb.putShort(s)
        file.writeBytes(bb.array())
    }
}
