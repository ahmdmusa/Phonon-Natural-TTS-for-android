package ai.gradium.phonon.tts

import ai.gradium.phonon.PhononTTS
import android.content.Context
import android.system.Os
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** One voice of a checkpoint: the name the library knows it by, and what to call it. */
class VoiceSpec(
    val name: String,
    val label: String,
    val labelAr: String,
    /** The voice file itself: 256 KB, fetched on its own so each voice can be added or removed. */
    val file: FileSpec,
)

/** A checkpoint the app carries, as the manifest in the APK describes it. */
class Spec(
    val code: String,
    val label: String,
    /** The language's name in Arabic, which is what the settings screen shows. */
    val labelAr: String,
    val voices: List<VoiceSpec>,
    val defaultVoice: String,
    /** The asset folder the checkpoint is packed in, empty when this build downloads it. */
    val folder: String,
    /** What the checkpoint is made of: one asset in the APK, or one download. */
    val files: List<FileSpec>,
)

/** One file of a checkpoint, with what it must be if it has to be downloaded. */
class FileSpec(
    val name: String,
    val url: String?,
    val bytes: Long,
    val sha256: String,
)

/** One loaded checkpoint. Calls into [tts] hold [lock]: the library takes one call at a time. */
class Loaded(val spec: Spec, val tts: PhononTTS) : AutoCloseable {
    val lock = Any()
    override fun close() = tts.close()
}

/**
 * The checkpoints the app ships, copied out of the APK the first time one is used and loaded on
 * demand. A checkpoint is freed once it has been idle, so nothing sits in memory between requests.
 *
 * Loading is the slow part of the first utterance; after that a checkpoint stays until it is
 * released. The copy out of the APK happens once in the life of the install.
 */
object Models {
    private const val TAG = "PhononModels"
    private const val MANIFEST = "models/manifest.json"

    /** What a checkpoint folder holds, as ptts reads it. */
    private const val CONFIG = "config.json"
    private const val WEIGHTS = "model.q4k.gguf"
    private val FILES = listOf(CONFIG, "tokenizer.json", WEIGHTS, "default-voice.safetensors")

    @Volatile private var specs: List<Spec> = emptyList()
    private val loaded = HashMap<String, Loaded>()

    /** The checkpoints this build carries. */
    fun specs(context: Context): List<Spec> {
        if (specs.isNotEmpty()) return specs
        synchronized(this) {
            if (specs.isNotEmpty()) return specs
            val parsed = ArrayList<Spec>()
            try {
                val text = context.assets.open(MANIFEST).bufferedReader().use { it.readText() }
                val models = JSONObject(text).getJSONArray("models")
                for (i in 0 until models.length()) {
                    val m = models.getJSONObject(i)
                    val voices = ArrayList<VoiceSpec>()
                    val list = m.optJSONArray("voices")
                    for (j in 0 until (list?.length() ?: 0)) {
                        val v = list!!.getJSONObject(j)
                        val file = v.getJSONObject("file")
                        voices += VoiceSpec(
                            name = v.getString("name"),
                            label = v.optString("label").ifEmpty { v.getString("name") },
                            labelAr = v.optString("labelAr").ifEmpty { v.optString("label") },
                            file = FileSpec(
                                name = file.getString("name"),
                                url = file.optString("url").ifEmpty { null },
                                bytes = file.optLong("bytes"),
                                sha256 = file.optString("sha256"),
                            ),
                        )
                    }
                    if (voices.isEmpty()) continue
                    val code = m.getString("code")
                    val files = ArrayList<FileSpec>()
                    val list2 = m.optJSONArray("files")
                    for (j in 0 until (list2?.length() ?: 0)) {
                        val f = list2!!.getJSONObject(j)
                        files += FileSpec(
                            name = f.getString("name"),
                            url = f.optString("url").ifEmpty { null },
                            bytes = f.optLong("bytes"),
                            sha256 = f.optString("sha256"),
                        )
                    }
                    parsed += Spec(
                        code = code,
                        label = m.optString("label").ifEmpty { code },
                        labelAr = m.optString("labelAr").ifEmpty { m.optString("label").ifEmpty { code } },
                        voices = voices,
                        defaultVoice = m.optString("defaultVoice").ifEmpty { voices.first().name },
                        folder = m.optString("folder").ifEmpty { code },
                        files = files,
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "reading $MANIFEST failed", e)
            }
            specs = parsed
            return parsed
        }
    }

    fun spec(context: Context, code: String): Spec? = specs(context).firstOrNull { it.code == code }

    fun codes(context: Context): List<String> = specs(context).map { it.code }

    /** A language as Android names it (two or three letters) to one of ours, or null. */
    fun code(language: String?): String? {
        if (language.isNullOrEmpty()) return null
        val tag = language.lowercase(Locale.ROOT)
        return when {
            tag.length == 2 -> tag
            tag == "ara" -> Splitter.ARABIC
            tag == "eng" -> Splitter.ENGLISH
            else -> null
        }
    }

    /**
     * The checkpoint's folder in the app's storage, copied out of the APK or downloaded the first
     * time it is used. [onProgress] hears about a download as it goes, for the settings screen.
     */
    fun dir(context: Context, spec: Spec, onProgress: ((String, Long, Long) -> Unit)? = null): File {
        val dir = File(context.filesDir, "models/${spec.code}")
        if (complete(dir, spec)) return dir
        synchronized(this) {
            if (complete(dir, spec)) return dir
            val staging = File(context.filesDir, "models/${spec.code}.staging")
            staging.deleteRecursively()
            staging.mkdirs()
            try {
                for (file in spec.files) {
                    val to = File(staging, file.name)
                    val asset = "models/${spec.folder}/${file.name}"
                    if (has(context, asset)) {
                        copy(context, asset, to)
                        continue
                    }
                    val url = file.url ?: throw IllegalStateException("no source for ${file.name}")
                    Downloader.fetch(url, to, file.bytes, file.sha256) { sofar, total ->
                        onProgress?.invoke(file.name, sofar, total)
                    }
                }
                // The voice files are not part of a checkpoint: each one is fetched on its own,
                // so a voice can be added or removed without touching the model.
                File(staging, "voices").mkdirs()
                dir.deleteRecursively()
                dir.parentFile?.mkdirs()
                check(staging.renameTo(dir)) { "could not move the checkpoint into place" }
            } finally {
                staging.deleteRecursively()
            }
            return dir
        }
    }

    private fun complete(dir: File, spec: Spec) = spec.files.isNotEmpty() && spec.files.all { File(dir, it.name).isFile }

    private fun has(context: Context, path: String): Boolean = try {
        context.assets.open(path).close()
        true
    } catch (e: Exception) {
        false
    }

    private fun copy(context: Context, asset: String, to: File) {
        context.assets.open(asset).use { input ->
            to.outputStream().use { output -> input.copyTo(output, 1 shl 16) }
        }
    }

    /** Whether this build carries the checkpoint inside the APK rather than downloading it. */
    fun packed(context: Context, spec: Spec): Boolean =
        spec.files.isNotEmpty() && spec.files.all { has(context, "models/${spec.folder}/${it.name}") }

    /** Whether the checkpoint is in the app's storage already. */
    fun installed(context: Context, spec: Spec): Boolean =
        complete(File(context.filesDir, "models/${spec.code}"), spec)

    /** The checkpoint for [code], loaded if it is not in memory. Null when it cannot load. */
    fun acquire(context: Context, code: String): Loaded? {
        synchronized(this) {
            loaded[code]?.let { return it }
            val spec = spec(context, code) ?: return null
            return try {
                val dir = dir(context, spec)
                // Read once by the library's thread pool before the first load. One thread per core
                // is too many on a phone that mixes fast and slow cores; two is what the Android
                // guide suggests.
                Os.setenv("RAYON_NUM_THREADS", threads(context).toString(), false)
                val tts = PhononTTS(dir.path, code)
                val entry = Loaded(spec, tts)
                loaded[code] = entry
                Log.i(TAG, "loaded $code from $dir, voices ${tts.voices}")
                entry
            } catch (t: Throwable) {
                Log.e(TAG, "loading $code failed", t)
                null
            }
        }
    }

    /** Free every loaded checkpoint. Only safe while nothing is speaking. */
    fun releaseAll() {
        synchronized(this) {
            for (entry in loaded.values) {
                try {
                    synchronized(entry.lock) { entry.close() }
                } catch (t: Throwable) {
                    Log.w(TAG, "closing ${entry.spec.code} failed", t)
                }
            }
            loaded.clear()
        }
    }

    /**
     * Threads the library runs on, read once per load: two, as the Android guide suggests, unless
     * the settings say one. A phone that mixes fast and slow cores can be slower on two, because
     * the second thread lands on a little core.
     */
    fun threads(context: Context): Int = prefs(context).getInt("threads", 2).coerceIn(1, 4)

    /** Where one voice's file lives. */
    fun voiceFile(context: Context, spec: Spec, voice: VoiceSpec) =
        File(context.filesDir, "models/${spec.code}/voices/${voice.file.name}")

    /**
     * Whether that voice is on the phone already. Checked against the file's size as well as its
     * presence, so a half-written file from an interrupted download is not mistaken for a voice.
     * The check is on disk, so a voice downloaded by an earlier build still counts after an update.
     */
    fun voiceInstalled(context: Context, spec: Spec, voice: VoiceSpec): Boolean {
        val file = voiceFile(context, spec, voice)
        return file.isFile && file.length() == voice.file.bytes
    }

    /** Fetches one voice unless it is already there. Returns true when it downloaded something. */
    fun installVoice(context: Context, spec: Spec, voice: VoiceSpec, onProgress: ((Long, Long) -> Unit)? = null): Boolean {
        if (voiceInstalled(context, spec, voice)) return false
        val url = voice.file.url ?: throw IllegalStateException("no source for ${voice.name}")
        val to = voiceFile(context, spec, voice)
        to.parentFile?.mkdirs()
        Downloader.fetch(url, to, voice.file.bytes, voice.file.sha256) { sofar, total ->
            onProgress?.invoke(sofar, total)
        }
        // The library reads a checkpoint's voices when it loads, so what is in memory is stale.
        releaseAll()
        return true
    }

    /** Removes one voice's file. The checkpoint's own default voice is left alone. */
    fun deleteVoice(context: Context, spec: Spec, voice: VoiceSpec) {
        releaseAll()
        voiceFile(context, spec, voice).delete()
    }

    /** What a checkpoint's files take up on the phone, in bytes. */
    fun sizeOnDisk(context: Context, spec: Spec): Long {
        val dir = File(context.filesDir, "models/${spec.code}")
        if (!dir.isDirectory) return 0
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** Deletes a checkpoint's files, freeing whatever is loaded first. */
    fun delete(context: Context, spec: Spec) {
        releaseAll()
        File(context.filesDir, "models/${spec.code}").deleteRecursively()
    }

    /** Back to the defaults: the checkpoint's own default voice, normal speed, two threads. */
    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /** The settings the engine and its screen share. */
    fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** The voice chosen for [spec]: the saved one, or the checkpoint's default. */
    fun voice(context: Context, spec: Spec): String {
        val saved = prefs(context).getString("voice_${spec.code}", null)
        val chosen = spec.voices.firstOrNull { it.name == saved }
        // A voice that is not on disk falls back to the checkpoint's own, so a deleted voice never
        // leaves the engine silent.
        if (chosen != null && voiceInstalled(context, spec, chosen)) return chosen.name
        return spec.defaultVoice
    }
}
