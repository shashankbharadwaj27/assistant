package app.localassistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.util.concurrent.Executors

/** Streams audio only. Nothing is cached or written to disk. */
@OptIn(UnstableApi::class)
class MusicPlayer(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private val loader = Executors.newSingleThreadExecutor()
    @Volatile private var generation = 0

    init { main.post { createPlayer() } }

    private fun createPlayer() {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(Config.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
        val p = ExoPlayer.Builder(ctx.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        p.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(), true
        )
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (p.hasNextMediaItem()) { p.seekToNextMediaItem(); p.prepare(); p.play() }
            }
        })
        player = p
    }

    private fun Track.toItem(): MediaItem = MediaItem.Builder()
        .setUri(url)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).build())
        .build()

    /** Blocking. Returns the sentence to speak. */
    fun play(query: String): String {
        val gen = ++generation
        val items = YouTubeSource.search(query)
        if (items.isEmpty()) return "I couldn't find $query on YouTube."
        var idx = 0
        var first: Track? = null
        while (idx < items.size && first == null) { first = YouTubeSource.resolve(items[idx]); idx++ }
        val f = first ?: return "I couldn't load that song."
        main.post { player?.apply { setMediaItem(f.toItem()); prepare(); play() } }

        val rest = items.drop(idx)
        loader.execute {
            for (item in rest) {
                if (gen != generation) return@execute
                val t = YouTubeSource.resolve(item) ?: continue
                main.post { if (gen == generation) player?.addMediaItem(t.toItem()) }
            }
        }
        return "Playing ${f.title.take(80)}."
    }

    fun pause() { main.post { player?.pause() } }
    fun resume() { main.post { player?.play() } }
    fun next() { main.post { player?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() } } }
    fun previous() { main.post { player?.seekToPreviousMediaItem() } }
    fun stop() { generation++; main.post { player?.apply { stop(); clearMediaItems() } } }
    fun duck(on: Boolean) { main.post { player?.volume = if (on) 0.15f else 1f } }

    fun release() {
        generation++
        loader.shutdownNow()
        main.post { player?.release(); player = null }
    }
}
