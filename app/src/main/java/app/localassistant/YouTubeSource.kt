package app.localassistant

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.concurrent.TimeUnit

data class Track(val title: String, val artist: String, val url: String)

/** Network layer used by NewPipeExtractor. Plain HTTP, no cookies, no account. */
class NpDownloader(private val client: OkHttpClient) : Downloader() {
    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val data = request.dataToSend()
        val body = when {
            data != null -> data.toRequestBody()
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody()
            else -> null
        }
        val b = okhttp3.Request.Builder().method(method, body).url(request.url())
            .header("User-Agent", Config.USER_AGENT)
        for ((k, vs) in request.headers()) {
            b.removeHeader(k)
            for (v in vs) b.addHeader(k, v)
        }
        client.newCall(b.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("reCaptcha Challenge requested", request.url())
            return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
        }
    }
}

object YouTubeSource {
    private var inited = false

    @Synchronized
    private fun init() {
        if (inited) return
        val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
        NewPipe.init(NpDownloader(client), Localization("en", "IN"))
        inited = true
    }

    /** Searches YouTube (songs first, then any video). Returns up to 6 playable-length items. */
    fun search(query: String): List<StreamInfoItem> {
        init()
        val yt = ServiceList.YouTube
        for (filter in listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS, YoutubeSearchQueryHandlerFactory.VIDEOS)) {
            try {
                val handler = yt.searchQHFactory.fromQuery(query, listOf(filter), "")
                val ex = yt.getSearchExtractor(handler)
                ex.fetchPage()
                val items = ex.initialPage.items.filterIsInstance<StreamInfoItem>()
                    .filter { it.duration in 30..1500 }
                if (items.isNotEmpty()) return items.take(6)
            } catch (e: Exception) {
                // try the next filter
            }
        }
        return emptyList()
    }

    /** Finds a direct audio-only stream for one search result. */
    fun resolve(item: StreamInfoItem): Track? {
        return try {
            init()
            val info = StreamInfo.getInfo(ServiceList.YouTube, item.url)
            val audio = info.audioStreams
                .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
                .maxByOrNull { it.averageBitrate }
            if (audio == null) null else Track(info.name, info.uploaderName ?: "", audio.content)
        } catch (e: Exception) {
            null
        }
    }
}
