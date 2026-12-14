package ai.gradium.phonon.tts

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * An activity that always runs in Arabic, whatever the phone's language is set to: the people this
 * engine is for read Arabic, and a phone set to English must not hand them an English screen.
 *
 * The English strings stay in the resources, so nothing is lost for anyone who wants them later.
 */
open class ArabicActivity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        val locale = Locale("ar")
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }
}
