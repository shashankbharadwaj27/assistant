package app.localassistant

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Looks up short answers. Only the text of the question leaves the phone.
 * No account, no cookies, nothing stored. Throws IOException when offline.
 */
object WebAnswers {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun answer(question: String): String? = duckDuckGo(question) ?: wikipedia(question)

    private fun get(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", "LocalAssistant/1.0").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            return r.body?.string()
        }
    }

    private fun duckDuckGo(q: String): String? {
        val u = "https://api.duckduckgo.com/".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("format", "json")
            .addQueryParameter("no_html", "1")
            .addQueryParameter("skip_disambig", "1")
            .build()
        val json = JSONObject(get(u.toString()) ?: return null)
        val text = json.optString("AbstractText")
        return if (text.isBlank()) null else shorten(text)
    }

    private fun wikipedia(q: String): String? {
        val s = "https://en.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("list", "search")
            .addQueryParameter("srsearch", q)
            .addQueryParameter("srlimit", "1")
            .addQueryParameter("format", "json")
            .build()
        val arr = JSONObject(get(s.toString()) ?: return null).getJSONObject("query").getJSONArray("search")
        if (arr.length() == 0) return null
        val title = arr.getJSONObject(0).getString("title")
        val u = "https://en.wikipedia.org/api/rest_v1/page/summary/".toHttpUrl().newBuilder()
            .addPathSegment(title).build()
        val extract = JSONObject(get(u.toString()) ?: return null).optString("extract")
        return if (extract.isBlank()) null else shorten(extract)
    }

    private fun shorten(s: String): String {
        val clean = s.replace(Regex("\\s*\\([^)]*\\)"), "").replace(Regex("\\[[^\\]]*\\]"), "").trim()
        val sentences = clean.split(Regex("(?<=[.!?])\\s+(?=[A-Z0-9])"))
        var out = ""
        for (x in sentences) {
            if (out.isNotEmpty() && out.length + x.length > 380) break
            out += (if (out.isEmpty()) "" else " ") + x
            if (out.length >= 200) break
        }
        return out.take(500)
    }
}
