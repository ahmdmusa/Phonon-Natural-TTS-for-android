package ai.gradium.phonon.tts

import android.app.AlertDialog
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
import android.widget.TextView
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The full set of settings, in one column: the voice for each language, the reading speed, the
 * processor threads, what is downloaded and how much space it takes, deleting it, and putting
 * everything back to how it started.
 *
 * Every control reads its own state and its current value, and every destructive action asks first
 * in a plain dialog. Nothing here is icon-only or depends on seeing where something is.
 */
class AdvancedSettingsActivity : ArabicActivity() {
    private lateinit var status: TextView
    private lateinit var speedValue: TextView
    private lateinit var speedDown: Button
    private lateinit var speedUp: Button
    private lateinit var storage: TextView
    private lateinit var volumeValue: TextView
    private var volume = 1f
    private val files = HashMap<String, TextView>()
    private val deletes = HashMap<String, Button>()
    private class Row(val spec: Spec, val voice: VoiceSpec, val radio: RadioButton, val download: Button, val delete: Button)

    private val rows = ArrayList<Row>()
    private var rate = 1f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rate = Models.prefs(this).getFloat(RATE, 1f)
        volume = Models.prefs(this).getFloat("volume", 1f)
        val pad = dp(16)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(pad, pad, pad, pad)
        }
        column.addView(heading(getString(R.string.advanced_title), 26f, 0))
        status = TextView(this).apply {
            textSize = 16f
            setPadding(0, dp(4), 0, pad)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        column.addView(status, MATCH_PARENT, WRAP_CONTENT)

        column.addView(heading(getString(R.string.choose_voice_section), 22f, dp(8)))
        for (spec in Models.specs(this)) {
            column.addView(heading(spec.labelAr, 19f, dp(4)))
            for (voice in spec.voices) {
                val radio = RadioButton(this).apply {
                    textSize = 18f
                    minHeight = dp(56)
                    setPadding(pad, dp(8), pad, dp(8))
                    setOnClickListener { choose(spec, voice) }
                }
                column.addView(radio, MATCH_PARENT, WRAP_CONTENT)
                val download = button(getString(R.string.download_voice_one, voice.labelAr)) { download(spec, voice) }
                column.addView(download, MATCH_PARENT, WRAP_CONTENT)
                val delete = button(getString(R.string.delete_voice_one, voice.labelAr)) { confirmDeleteVoice(spec, voice) }
                column.addView(delete, MATCH_PARENT, WRAP_CONTENT)
                rows += Row(spec, voice, radio, download, delete)
            }
        }

        column.addView(heading(getString(R.string.speed), 22f, pad))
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

        column.addView(heading(getString(R.string.threads), 22f, dp(8)))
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
                    Models.prefs(this@AdvancedSettingsActivity).edit().putInt("threads", count).apply()
                    Models.releaseAll()
                    announce(getString(R.string.threads_set, count))
                }
            }
            threadRow.addView(option, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        column.addView(threadRow, MATCH_PARENT, WRAP_CONTENT)

        column.addView(heading(getString(R.string.files_heading), 22f, pad))
        for (spec in Models.specs(this)) {
            val line = TextView(this).apply {
                textSize = 17f
                setPadding(0, 0, 0, dp(4))
            }
            files[spec.code] = line
            column.addView(line, MATCH_PARENT, WRAP_CONTENT)
            val delete = button(getString(R.string.delete_files, spec.labelAr)) { confirmDelete(spec) }
            deletes[spec.code] = delete
            column.addView(delete, MATCH_PARENT, WRAP_CONTENT)
        }
        storage = TextView(this).apply {
            textSize = 17f
            setPadding(0, dp(4), 0, dp(8))
        }
        column.addView(storage, MATCH_PARENT, WRAP_CONTENT)

        column.addView(heading(getString(R.string.reset_heading), 22f, pad))
        column.addView(button(getString(R.string.reset_button)) { confirmReset() }, MATCH_PARENT, WRAP_CONTENT)

        column.addView(heading(getString(R.string.about_heading), 22f, dp(8)))
        column.addView(TextView(this).apply {
            text = getString(R.string.version_line, versionName()) + "\n" +
                getString(if (isEngine()) R.string.engine_is_self else R.string.engine_not_self)
            textSize = 16f
            setPadding(0, 0, 0, dp(8))
        }, MATCH_PARENT, WRAP_CONTENT)
        column.addView(button(getString(R.string.system_settings)) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, MATCH_PARENT, WRAP_CONTENT)
        column.addView(TextView(this).apply {
            text = getString(R.string.credit_line)
            textSize = 16f
            setPadding(0, dp(8), 0, 0)
        }, MATCH_PARENT, WRAP_CONTENT)
        column.addView(button(getString(R.string.licence_button)) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(LICENCE_URL)))
        }, MATCH_PARENT, WRAP_CONTENT)
        column.addView(TextView(this).apply {
            text = getString(R.string.licence_line)
            textSize = 14f
            setPadding(0, dp(8), 0, 0)
        }, MATCH_PARENT, WRAP_CONTENT)

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column, MATCH_PARENT, WRAP_CONTENT)
        })
        refresh()
        status.post { announce(summary()) }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun isEngine(): Boolean = try {
        Settings.Secure.getString(contentResolver, "tts_default_synth") == packageName
    } catch (e: Exception) {
        false
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    private fun refresh() {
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
            row.download.visibility = if (here) View.GONE else View.VISIBLE
            row.delete.visibility = if (here) View.VISIBLE else View.GONE
        }
        var total = 0L
        for (spec in Models.specs(this)) {
            val size = Models.sizeOnDisk(this, spec)
            total += size
            files[spec.code]?.text = if (size > 0) getString(R.string.files_present, spec.labelAr, megabytes(size))
            else getString(R.string.files_missing, spec.labelAr)
            deletes[spec.code]?.isEnabled = size > 0
            deletes[spec.code]?.alpha = if (size > 0) 1f else 0.5f
        }
        storage.text = getString(R.string.files_total, megabytes(total))
        volumeValue.text = getString(R.string.volume_value, (volume * 100).toInt())
        speedValue.text = getString(R.string.speed_value, speedText())
        speedDown.isEnabled = rate > MIN_RATE
        speedUp.isEnabled = rate < MAX_RATE
        status.text = summary()
    }

    private fun summary(): String {
        val voices = Models.specs(this).mapNotNull { spec ->
            val voice = spec.voices.firstOrNull { it.name == Models.voice(this, spec) } ?: return@mapNotNull null
            voice.labelAr + " " + spec.labelAr
        }
        return getString(R.string.voice_current, voices.joinToString("، "))
    }

    private fun choose(spec: Spec, voice: VoiceSpec) {
        for (row in rows) if (row.spec.code == spec.code) row.radio.isChecked = row.voice.name == voice.name
        Models.prefs(this).edit().putString("voice_${spec.code}", voice.name).apply()
        announce(getString(R.string.voice_set, voice.labelAr))
    }

    /** One voice on its own: the checkpoint first if it is missing, then the voice file. */
    private fun download(spec: Spec, voice: VoiceSpec) {
        thread(name = "phonon-voice") {
            var failure: String? = null
            try {
                if (!Models.installed(this, spec)) Models.dir(this, spec) { _, _, _ -> }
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
                refresh()
                if (message == null) announce(getString(R.string.voice_ready, voice.labelAr)) else {
                    status.text = getString(R.string.download_failed, message)
                    announce(getString(R.string.download_failed, message))
                }
            }
        }
    }

    private fun confirmDeleteVoice(spec: Spec, voice: VoiceSpec) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete_voice_one, voice.labelAr))
            .setMessage(getString(R.string.delete_voice_body))
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.delete_yes)) { _, _ ->
                Models.deleteVoice(this, spec, voice)
                refresh()
                announce(getString(R.string.voice_deleted, voice.labelAr))
            }
            .show()
    }

    private fun confirmDelete(spec: Spec) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete_confirm_title, spec.labelAr))
            .setMessage(getString(R.string.delete_confirm_body))
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.delete_yes)) { _, _ ->
                Models.delete(this, spec)
                refresh()
                announce(getString(R.string.deleted, spec.labelAr))
            }
            .show()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.reset_confirm_title))
            .setMessage(getString(R.string.reset_confirm_body))
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.reset_yes)) { _, _ ->
                Models.reset(this)
                rate = 1f
                Models.releaseAll()
                refresh()
                announce(getString(R.string.reset_done))
            }
            .show()
    }

    private fun changeVolume(delta: Float) {
        volume = (Math.round((volume + delta) * 10f) / 10f).coerceIn(0.1f, 1f)
        Models.prefs(this).edit().putFloat("volume", volume).apply()
        volumeValue.text = getString(R.string.volume_value, (volume * 100).toInt())
        announce(volumeValue.text.toString())
    }

    private fun changeRate(delta: Float) {
        rate = ((rate + delta) * 100).toInt() / 100f
        rate = rate.coerceIn(MIN_RATE, MAX_RATE)
        Models.prefs(this).edit().putFloat(RATE, rate).apply()
        speedValue.text = getString(R.string.speed_value, speedText())
        speedDown.isEnabled = rate > MIN_RATE
        speedUp.isEnabled = rate < MAX_RATE
        announce(getString(R.string.speed_set, speedText()))
    }

    private fun speedText(): String = String.format(Locale.US, "%.2f", rate)

    private fun megabytes(bytes: Long): String = String.format(Locale.US, "%.0f", bytes / (1024.0 * 1024.0))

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
        const val LICENCE_URL = "https://creativecommons.org/licenses/by-nc/4.0/"
    }
}
