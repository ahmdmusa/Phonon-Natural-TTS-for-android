package ai.gradium.phonon.tts

import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Fetches a checkpoint file once, for the build that does not carry the models in the APK.
 *
 * The size and the SHA-256 come from the manifest baked into the app, so a partial download, a
 * page instead of a file, or a corrupted transfer is refused here rather than loaded by the
 * engine. Nothing is left behind on a failure: the file only appears under its real name once it
 * has been verified.
 */
object Downloader {
    private const val TAG = "PhononDownload"

    class Failed(message: String) : Exception(message)

    /** Downloads [url] to [to], reporting bytes so far, and checks it against [bytes] and [sha256]. */
    fun fetch(url: String, to: File, bytes: Long, sha256: String, onProgress: (Long, Long) -> Unit) {
        val part = File(to.path + ".part")
        part.delete()
        to.parentFile?.mkdirs()
        var seen = 0L
        try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 30_000
                readTimeout = 60_000
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("User-Agent", "PhononTTS")
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) throw Failed("the server answered $code")
                val digest = MessageDigest.getInstance("SHA-256")
                connection.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(1 shl 16)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            digest.update(buffer, 0, n)
                            output.write(buffer, 0, n)
                            seen += n
                            onProgress(seen, bytes)
                        }
                    }
                }
                if (seen != bytes) throw Failed("got $seen bytes, expected $bytes")
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                if (!hex.equals(sha256, ignoreCase = true)) throw Failed("the file does not match its checksum")
                check(part.renameTo(to)) { "could not move the download into place" }
            } finally {
                connection.disconnect()
            }
        } catch (t: Throwable) {
            part.delete()
            Log.w(TAG, "downloading $url failed", t)
            throw if (t is Failed) t else Failed(t.message ?: t.toString())
        }
    }
}
