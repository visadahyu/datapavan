package org.visadahyu.datapavan.network

import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.datapack.DataPackStore
import org.visadahyu.datapavan.network.lock.Guarded
import org.visadahyu.datapavan.network.lock.LockGate
import org.visadahyu.datapavan.network.ui.NetworkTheme
import org.visadahyu.datapavan.safety.Edition
import org.visadahyu.datapavan.safety.ProtectedContent
import org.visadahyu.datapavan.safety.SayWrongPage
import org.visadahyu.datapavan.safety.ScreenProtection

/**
 * The page "If Datapavan is wrong" in the network process (0.3.0; ADR 0039, gate 7), opened from "Now", an app's history, the two pages of the
 * sensor log and the names' section, behind Advanced's own lock as they are. An activity of its own, so that "Now" beneath it stops as it does for any
 * other screen: as a state inside "Now", its loop would go on reading the log and count its marks as seen.
 *
 * It reads nothing of its intent, which holds nothing: neither the page it was opened from nor an app. Not exported.
 *
 * While it is on the screen ([shown]), "Now" beneath it keeps what it showed, for the reader to come back and quote.
 */
class SayWrongActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        shownFlow.value = true
    }

    /** Turned, the page is there again at once. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) shownFlow.value = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetworkProcess.ensure(this)
        // A screen reader says the window's title as it opens.
        setTitle(org.visadahyu.datapavan.shared.R.string.say_wrong_title)
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        ScreenProtection.attach(this, screenshotsForTests = false)
        LockGate.guard(this) {
            setContent {
                NetworkTheme {
                    ProtectedContent {
                        Guarded {
                            Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = MaterialTheme.colorScheme.background) {
                                SayWrongPage(
                                    Edition.ADVANCED,
                                    list = { DataPackStore.read(applicationContext, NetworkPacks).active.sequence },
                                    onBack = ::finish, modifier = Modifier.safeDrawingPadding(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        private val shownFlow = MutableStateFlow(false)

        /** Whether the page is on the screen: there is one at most, over the page it was opened from. */
        internal val shown: StateFlow<Boolean> = shownFlow.asStateFlow()
    }
}
