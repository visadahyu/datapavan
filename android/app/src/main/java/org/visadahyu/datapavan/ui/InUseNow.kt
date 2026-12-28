package org.visadahyu.datapavan.ui

import android.content.Context
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import org.visadahyu.datapavan.BuildConfig
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.safety.SayWrongLine

/** Whether the microphone gives some recording sound now, and which cameras are in use, by Android's word to every app; never by which app. */
internal data class InUse(val microphone: Boolean = false, val cameras: Set<String> = emptySet()) {
    fun camera(id: String, inUse: Boolean) = copy(cameras = if (inUse) cameras + id else cameras - id)

    /** What the card says; none where nothing is in use, which is never said: a wake word's listening, among others, is not told. */
    val words: List<Int>
        get() = listOfNotNull(
            R.string.now_microphone.takeIf { microphone }, R.string.now_camera.takeIf { cameras.isNotEmpty() },
            R.string.now_not_by_whom.takeIf { microphone || cameras.isNotEmpty() },
        )
}

/**
 * [InUse] while Datapavan Basic is on the screen (ADR 0060, decision 4): Basic runs no service, so it knows nothing of the time before and after.
 * Datapavan Advanced has its own log for this, so there it stays empty.
 */
@Composable
internal fun inUseNow(): InUse {
    if (BuildConfig.ADVANCED) return InUse()
    val context = LocalContext.current
    var now by remember { mutableStateOf(InUse()) }
    LifecycleStartEffect(Unit) {
        val stop = follow(context.applicationContext) { now = it(now) }
        onStopOrDispose {
            stop()
            now = InUse()
        }
    }
    return now
}

/** Has Android tell [change] of each start and end from now on, on the main thread, what runs already first; and gives what ends that. */
private fun follow(context: Context, change: ((InUse) -> InUse) -> Unit): () -> Unit {
    val handler = Handler(Looper.getMainLooper())
    val audio = context.getSystemService(AudioManager::class.java)
    val cameras = context.getSystemService(CameraManager::class.java)
    fun heard(all: List<AudioRecordingConfiguration>?) = change { it.copy(microphone = all.orEmpty().any { one -> !one.isClientSilenced }) }
    val recordings = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>?) = heard(configs)
    }
    val availability = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(cameraId: String) = change { it.camera(cameraId, inUse = false) }
        override fun onCameraUnavailable(cameraId: String) = change { it.camera(cameraId, inUse = true) }
    }
    audio.registerAudioRecordingCallback(recordings, handler)
    heard(audio.activeRecordingConfigurations)
    cameras.registerAvailabilityCallback(availability, handler)
    return {
        audio.unregisterAudioRecordingCallback(recordings)
        cameras.unregisterAvailabilityCallback(availability)
    }
}

@Composable
internal fun InUseCard(now: InUse, onWrong: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().testTag("in-use-now")) {
        Column(Modifier.padding(12.dp)) {
            for (words in now.words) Text(stringResource(words), style = MaterialTheme.typography.bodyMedium)
            // Inside the card, so that it stands only while something is said.
            SayWrongLine(onWrong)
        }
    }
}
