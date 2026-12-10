package app.localassistant

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** Downloads the offline speech model once and keeps it in the app's private storage. */
object ModelManager {
    fun dir(ctx: Context) = File(ctx.filesDir, "model/${Config.MODEL_NAME}")

    fun isReady(ctx: Context) = File(dir(ctx), ".complete").exists() && File(dir(ctx), "am").isDirectory

    fun download(ctx: Context, onProgress: (Int) -> Unit) {
        val zip = File(ctx.cacheDir, "model.zip")
        val client = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
        client.newCall(Request.Builder().url(Config.MODEL_URL).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Download failed (HTTP ${resp.code})")
            val body = resp.body ?: throw IOException("Empty download")
            val total = body.contentLength()
            var done = 0L
            body.byteStream().use { input ->
                zip.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
        }

        val tmp = File(ctx.filesDir, "model_tmp")
        tmp.deleteRecursively(); tmp.mkdirs()
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            var e = zin.nextEntry
            while (e != null) {
                val f = File(tmp, e.name)
                if (!f.canonicalPath.startsWith(tmp.canonicalPath)) throw SecurityException("Bad zip entry")
                if (e.isDirectory) f.mkdirs() else {
                    f.parentFile?.mkdirs()
                    f.outputStream().use { zin.copyTo(it) }
                }
                e = zin.nextEntry
            }
        }
        zip.delete()

        val dest = dir(ctx)
        dest.deleteRecursively()
        dest.parentFile?.mkdirs()
        if (!File(tmp, Config.MODEL_NAME).renameTo(dest)) throw IOException("Could not install model")
        File(dest, ".complete").writeText("ok")
        tmp.deleteRecursively()
    }
}
