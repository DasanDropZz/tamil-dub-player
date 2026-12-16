package com.example.tamildub.player

import android.content.Context
import android.net.Uri
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout

/** Thin wrapper around libvlc so the screens stay simple. */
class VlcPlayerController(context: Context) {

    private val libVlc = LibVLC(context, arrayListOf("--no-drop-late-frames", "--no-skip-frames"))
    private val player = MediaPlayer(libVlc)

    fun attach(layout: VLCVideoLayout) {
        player.attachViews(layout, null, false, false)
    }

    fun play(video: Uri, dub: Uri?) {
        val media = Media(libVlc, video)
        player.media = media
        media.release()
        player.play()
        // Add the Tamil audio file as an extra audio track and select it
        if (dub != null) {
            player.addSlave(IMedia.Slave.Type.Audio, dub, true)
        }
    }

    /** Returns true if the video is playing after the toggle. */
    fun togglePlay(): Boolean {
        val wasPlaying = player.isPlaying
        if (wasPlaying) player.pause() else player.play()
        return !wasPlaying
    }

    fun seekBy(ms: Long) {
        player.time = (player.time + ms).coerceAtLeast(0)
    }

    fun position(): Float = player.position

    fun seekTo(fraction: Float) {
        player.position = fraction
    }

    fun setSpeed(rate: Float) {
        player.rate = rate
    }

    /** Switch between the original audio (first track) and the Tamil dub (last track). */
    fun setTamilAudio(on: Boolean) {
        val tracks = player.audioTracks ?: return
        if (tracks.size < 2) return
        val target = if (on) tracks.last() else tracks.first()
        player.audioTrack = target.id
    }

    fun release() {
        player.stop()
        player.detachViews()
        player.release()
        libVlc.release()
    }
}
