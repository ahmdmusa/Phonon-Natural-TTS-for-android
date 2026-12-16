package ai.gradium.phonon.tts

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The engine's one screen: whether it is the system engine, which voice is chosen, the voices
 * themselves with a sample to hear before choosing, the one-time download, the reading speed and
 * the licence.
 *
 * Built for a screen reader throughout: a fixed top-to-bottom order, headings, every state said in
 * words as well as shown, touch targets well over 48 dp, and the whole situation read out as soon
 * as the screen opens so nobody has to explore to find out where they are.
 *
 * Arabic whatever the phone's language is set to, because the people this is for read Arabic. The
 * English strings stay in the resources for anyone who wants them.
 */
class SettingsActivity : ArabicActivity() {
    private lateinit var status: TextView
    private lateinit var engineNote: TextView
    private lateinit var engineButton: Button
    private lateinit var speedValue: TextView
    private lateinit var speedDown: Button
    private lateinit var speedUp: Button
    private lateinit var metricsNote: TextView
    private lateinit var modeButton: Button
    private lateinit var downloadAll: Button
    private lateinit var downloadNote: TextView
    private lateinit var test: Button

    private class Row(val spec: Spec, val voice: VoiceSpec, val radio: RadioButton, val action: Button)

    private val rows = ArrayList<Row>()
    private var rate = 1f
    private var playing = false
    private var downloading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        rate = Models.prefs(this).getFloat(RATE, 1f)
        val pad = dp(16)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(pad, pad, pad, pad)
        }

        column.addView(heading(getString(R.string.screen_title), 26f, 0))
        status = TextView(this).apply {
            textSize = 17f
            gravity = Gravity.START or Gravity.FILL_HORIZONTAL
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setPadding(0, dp(4), 0, pad)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        column.addView(status, MATCH_PARENT, WRAP_CONTENT)

        // 1. Is this the engine? One action if not, a confirmation and a test if it is.
        engineNote = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.START or Gravity.FILL_HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        column.addView(engineNote, MATCH_PARENT, WRAP_CONTENT)
        engineButton = button(getString(R.string.make_engine)) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        column.addView(engineButton, MATCH_PARENT, WRAP_CONTENT)
        test = button(getString(R.string.hear_any_sample)) { playCurrent() }
        column.addView(test, MATCH_PARENT, WRAP_CONTENT)

        // 2. The voices, one row each, grouped by language.
        column.addView(heading(getString(R.string.choose_voice), 22f, pad))
        for (spec in Models.specs(this)) {
            column.addView(heading(spec.labelAr, 20f, dp(8)))
            for (voice in spec.voices) {
                val radio = RadioButton(this).apply {
                    id = View.generateViewId()
                    textSize = 18f
                    minHeight = dp(56)
                    setPadding(pad, dp(8), pad, dp(8))
                    setOnClickListener { choose(spec, voice) }
                }
                column.addView(radio, MATCH_PARENT, WRAP_CONTENT)
                // One button per voice, whichever of the two things is useful now: fetch this
                // voice, or hear it. Two fixed buttons would double the stops for a screen reader
                // without adding a choice.
                val action = button(getString(R.string.download_voice_one, voice.labelAr)) { act(spec, voice) }
                column.addView(action, MATCH_PARENT, WRAP_CONTENT)
                rows += Row(spec, voice, radio, action)
            }
        }

        // 3. The download, what it is and what is left to fetch.
        column.addView(heading(getString(R.string.download_all), 20f, pad))
        downloadNote = TextView(this).apply {
            text = getString(R.string.download_all_note)
            textSize = 16f
            gravity = Gravity.START or Gravity.FILL_HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        column.addView(downloadNote, MATCH_PARENT, WRAP_CONTENT)
        downloadAll = button(getString(R.string.download_all)) { installMissing() }
        column.addView(downloadAll, MATCH_PARENT, WRAP_CONTENT)

        // 4. Speed, on top of the reader's own.
        column.addView(heading(getString(R.string.speed), 20f, pad))
        speedValue = TextView(this).apply {
            textSize = 18f
            setPadding(0, 0, 0, dp(8))
        }
        column.addView(speedValue, MATCH_PARENT, WRAP_CONTENT)
        val speedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, pad)
        }
        speedDown = button(getString(R.string.slower)) { changeRate(-STEP) }
        speedUp = button(getString(R.string.faster)) { changeRate(STEP) }
        speedRow.addView(speedDown, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        speedRow.addView(speedUp, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        column.addView(speedRow, MATCH_PARENT, WRAP_CONTENT)

        // 5. Threads, for a phone that is slower on two.
        column.addView(heading(getString(R.string.threads), 20f, dp(8)))
        val threadRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, pad)
        }
        val threads = Models.threads(this)
        for (count in intArrayOf(1, 2)) {
            val option = RadioButton(this).apply {
                text = if (count == 1) getString(R.string.threads_one) else getString(R.string.threads_two)
                textSize = 18f
                minHeight = dp(56)
                isChecked = count == threads
                setPadding(pad, dp(8), pad, dp(8))
                setOnClickListener { view ->
                    for (i in 0 until threadRow.childCount) {
                        (threadRow.getChildAt(i) as? RadioButton)?.isChecked = threadRow.getChildAt(i) === view
                    }
                    Models.prefs(this@SettingsActivity).edit().putInt("threads", count).apply()
                    // The library reads the count once per load, so what is loaded now is freed.
                    Models.releaseAll()
                    announce(getString(R.string.threads_set, count))
                }
            }
            threadRow.addView(option, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        column.addView(threadRow, MATCH_PARENT, WRAP_CONTENT)

        // 6. How fast it answers on this phone, and a way to send the numbers on.
        column.addView(heading(getString(R.string.metrics), 20f, pad))
        metricsNote = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.START or Gravity.FILL_HORIZONTAL
        }
        column.addView(metricsNote, MATCH_PARENT, WRAP_CONTENT)
        column.addView(button(getString(R.string.metrics_copy)) { copyMetrics() }, MATCH_PARENT, WRAP_CONTENT)

        // Speed or quality, chosen by what the request looks like. One button that cycles the
        // three values and says the new one out loud: a spinner is harder with a screen reader.
        modeButton = button(modeLabel()) { cycleMode() }
        column.addView(modeButton, MATCH_PARENT, WRAP_CONTENT)
        column.addView(button(getString(R.string.share_log)) { shareLog() }, MATCH_PARENT, WRAP_CONTENT)

        // 7. Licence, at the bottom, as the licence requires.
        column.addView(button(getString(R.string.all_settings)) {
            startActivity(Intent(this, AdvancedSettingsActivity::class.java))
        }, MATCH_PARENT, WRAP_CONTENT)

        column.addView(button(getString(R.string.licence_button)) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(LICENCE_URL)))
        }, MATCH_PARENT, WRAP_CONTENT)
        column.addView(TextView(this).apply {
            text = getString(R.string.credit_line)
            textSize = 15f
            gravity = Gravity.START or Gravity.FILL_HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }, MATCH_PARENT, WRAP_CONTENT)
        column.addView(TextView(this).apply {
            text = getString(R.string.info) + "\n\n" + getString(R.string.licence_line)
            textSize = 14f
            gravity = Gravity.START or Gravity.FILL_HORIZONTAL
            setPadding(0, pad, 0, 0)
        }, MATCH_PARENT, WRAP_CONTENT)

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column, MATCH_PARENT, WRAP_CONTENT)
        })
        refresh()
        status.post { announce(describe()) }
        warm()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onStop() {
        super.onStop()
        playing = false
    }

    /**
     * Loads the checkpoint that is already on the phone while the user is on this screen, so the
     * first thing a screen reader asks for does not wait for the weights.
     */
    private fun warm() {
        val spec = Models.specs(this).firstOrNull { Models.installed(this, it) } ?: return
        thread(name = "phonon-warm") { Models.acquire(this, spec.code) }
    }

    /** Whether Android is currently using this app to speak. */
    private fun isEngine(): Boolean = try {
        Settings.Secure.getString(contentResolver, "tts_default_synth") == packageName
    } catch (e: Exception) {
        false
    }

    private fun refresh() {
        val engine = isEngine()
        engineNote.text = getString(if (engine) R.string.engine_is_self else R.string.engine_not_self)
        engineButton.visibility = if (engine) View.GONE else View.VISIBLE
        test.isEnabled = !playing && !downloading

        for (row in rows) {
            val model = Models.installed(this, row.spec)
            val here = model && Models.voiceInstalled(this, row.spec, row.voice)
            val state = when {
                here -> getString(R.string.state_downloaded)
                !model -> getString(R.string.state_need_model)
                else -> getString(R.string.state_missing)
            }
            row.radio.text = getString(R.string.voice_row, row.voice.labelAr, row.spec.labelAr, state)
            row.radio.isChecked = Models.voice(this, row.spec) == row.voice.name
            row.action.text = if (here) getString(R.string.hear_sample)
            else getString(R.string.download_voice_one, row.voice.labelAr)
            row.action.isEnabled = !downloading && !playing
            row.action.alpha = if (downloading || playing) 0.6f else 1f
        }

        val missing = Models.specs(this).filter { !Models.installed(this, it) }
        downloadAll.visibility = if (missing.isEmpty()) View.GONE else View.VISIBLE
        downloadAll.isEnabled = !downloading
        downloadNote.text = if (missing.isEmpty()) getString(R.string.all_downloaded) else
            getString(R.string.download_all_note)

        speedValue.text = getString(R.string.speed_value, speedText())
        speedDown.isEnabled = rate > MIN_RATE
        speedUp.isEnabled = rate < MAX_RATE
        status.text = describe()
        metricsNote.text = if (Metrics.count() == 0) getString(R.string.metrics_none) else Metrics.summary()
    }

    /**
     * Everything a user needs on opening the screen, in the order they need it.
     *
     * One line per language. A single sentence carrying two languages is unreadable in a screen
     * reader. The engine sentence lives in [engineNote] and is not repeated here.
     */
    private fun describe(): String = Models.specs(this).mapNotNull { spec ->
        val voice = spec.voices.firstOrNull { it.name == Models.voice(this, spec) }
            ?: return@mapNotNull null
        getString(R.string.voice_current_one, spec.labelAr, voice.labelAr)
    }.joinToString("\n")

    private fun choose(spec: Spec, voice: VoiceSpec) {
        for (row in rows) if (row.spec.code == spec.code) row.radio.isChecked = row.voice.name == voice.name
        Models.prefs(this).edit().putString("voice_${spec.code}", voice.name).apply()
        // The engine reads the choice per request, so the next utterance is already in this voice.
        announce(getString(R.string.voice_set, voice.labelAr))
    }

    /** Downloads every language that is not here yet, one after another, reporting as it goes. */
    private fun installMissing() {
        val missing = Models.specs(this).filter { !Models.installed(this, it) }
        if (missing.isEmpty() || downloading) return
        downloading = true
        refresh()
        val total = missing.sumOf { spec -> spec.files.sumOf { it.bytes } }.coerceAtLeast(1L)
        var done = 0L
        var announced = -1
        thread(name = "phonon-install") {
            var failure: String? = null
            for (spec in missing) {
                try {
                    Models.dir(this, spec) { _, sofar, _ ->
                        val percent = (((done + sofar) * 100) / total).toInt()
                        if (percent / 10 != announced / 10) {
                            announced = percent
                            val text = getString(R.string.downloading, percent)
                            runOnUiThread { status.text = text }
                        }
                    }
                } catch (t: Throwable) {
                    failure = t.message ?: t.toString()
                    break
                }
                done += spec.files.sumOf { it.bytes }
            }
            val message = failure
            runOnUiThread {
                downloading = false
                refresh()
                if (message != null) {
                    status.text = getString(R.string.download_failed, message)
                    announce(getString(R.string.download_failed, message))
                } else {
                    announce(getString(R.string.all_downloaded))
                }
            }
        }
    }

    /** What the row's one button does now: fetch the voice, or speak a sample in it. */
    private fun act(spec: Spec, voice: VoiceSpec) {
        if (Models.installed(this, spec) && Models.voiceInstalled(this, spec, voice)) play(spec, voice)
        else download(spec, voice)
    }

    /** One voice, on its own: the checkpoint first if it is missing, then the voice file. */
    private fun download(spec: Spec, voice: VoiceSpec) {
        if (downloading) return
        downloading = true
        refresh()
        thread(name = "phonon-voice") {
            var failure: String? = null
            try {
                if (!Models.installed(this, spec)) {
                    val total = spec.files.sumOf { it.bytes }.coerceAtLeast(1L)
                    Models.dir(this, spec) { _, sofar, _ ->
                        val percent = ((sofar * 100) / total).toInt()
                        val text = getString(R.string.downloading, percent)
                        runOnUiThread { status.text = text }
                    }
                }
                Models.installVoice(this, spec, voice) { sofar, total ->
                    val percent = ((sofar * 100) / total.coerceAtLeast(1L)).toInt()
                    val text = getString(R.string.voice_progress, voice.labelAr, percent)
                    runOnUiThread { status.text = text }
                }
            } catch (t: Throwable) {
                failure = t.message ?: t.toString()
            }
            val message = failure
            runOnUiThread {
                downloading = false
                refresh()
                if (message == null) announce(getString(R.string.voice_ready, voice.labelAr)) else {
                    status.text = getString(R.string.download_failed, message)
                    announce(getString(R.string.download_failed, message))
                }
            }
        }
    }

    private fun play(spec: Spec, voice: VoiceSpec) = playText(sampleFor(spec.code), spec.code to voice.name)

    private fun playCurrent() {
        val spec = Models.specs(this).firstOrNull { Models.installed(this, it) } ?: return
        play(spec, spec.voices.firstOrNull { it.name == Models.voice(this, spec) } ?: spec.voices.first())
    }

    private fun playText(text: String, voice: Pair<String, String>) {
        if (playing || downloading) return
        playing = true
        refresh()
        status.text = getString(R.string.playing)
        thread(name = "phonon-sample") {
            val pieces = Speaker.speak(this, text, rate, voice)
            runOnUiThread {
                playing = false
                refresh()
                status.text = if (pieces == 0) getString(R.string.not_ready) else getString(R.string.played)
            }
        }
    }

    private fun sampleFor(code: String) =
        if (code == Splitter.ARABIC) getString(R.string.sample_ar) else getString(R.string.sample_en)

    private fun changeRate(delta: Float) {
        rate = ((rate + delta) * 100).toInt() / 100f
        rate = rate.coerceIn(MIN_RATE, MAX_RATE)
        Models.prefs(this).edit().putFloat(RATE, rate).apply()
        speedValue.text = getString(R.string.speed_value, speedText())
        speedDown.isEnabled = rate > MIN_RATE
        speedUp.isEnabled = rate < MAX_RATE
        announce(getString(R.string.speed_set, speedText()))
    }

    private fun mode(): String = Models.prefs(this).getString("mode", "auto") ?: "auto"

    private fun modeLabel(): String = when (mode()) {
        "fast" -> getString(R.string.mode_fast)
        "quality" -> getString(R.string.mode_quality)
        else -> getString(R.string.mode_auto)
    }

    private fun cycleMode() {
        val next = when (mode()) {
            "auto" -> "fast"
            "fast" -> "quality"
            else -> "auto"
        }
        Models.prefs(this).edit().putString("mode", next).apply()
        if (next != "fast") ClipCache.clear()
        modeButton.text = modeLabel()
        announce(getString(R.string.mode_set, modeLabel()))
    }

    /** Sends the log off the phone: the only way to see why it died there. */
    private fun shareLog() {
        val text = runCatching { CrashLog.file(this).readText() }.getOrElse { "" }
        if (text.isBlank()) {
            announce(getString(R.string.share_log_empty))
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.share_log_subject))
            putExtra(Intent.EXTRA_TEXT, text.takeLast(20000))
        }
        startActivity(Intent.createChooser(send, getString(R.string.share_log)))
    }

    /** Puts the measurements on the clipboard, so they can be pasted into a message. */
    private fun copyMetrics() {
        val text = if (Metrics.count() == 0) getString(R.string.metrics_none) else Metrics.summary()
        val clip = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clip.setPrimaryClip(ClipData.newPlainText(getString(R.string.metrics), text))
        announce(getString(R.string.metrics_copied))
    }

    private fun speedText(): String = String.format(Locale.US, "%.2f", rate)

    private fun announce(text: String) {
        status.announceForAccessibility(text)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 18f
        minHeight = dp(56)
        isAllCaps = false
        setPadding(dp(20), dp(12), dp(20), dp(12))
        setOnClickListener { onClick() }
    }

    private fun heading(label: String, size: Float, pad: Int) = TextView(this).apply {
        text = label
        textSize = size
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, pad, 0, dp(4))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val RATE = "rate"
        const val STEP = 0.25f
        const val MIN_RATE = 0.5f
        const val MAX_RATE = 3f

        /** Where the licence the voices are used under is stated. */
        const val LICENCE_URL = "https://creativecommons.org/licenses/by-nc/4.0/"
    }
}
