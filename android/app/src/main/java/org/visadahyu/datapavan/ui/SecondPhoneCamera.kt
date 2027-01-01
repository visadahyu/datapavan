package org.visadahyu.datapavan.ui

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.visadahyu.datapavan.verifier.CameraRight
import org.visadahyu.datapavan.verifier.CheckingFlow
import org.visadahyu.datapavan.verifier.Frame
import org.visadahyu.datapavan.verifier.LiveCamera
import org.visadahyu.datapavan.verifier.ScanCamera
import org.visadahyu.datapavan.verifier.Sides

/** Whether this app may use the camera now ([CameraRight.isHeld]), looked at anew each time its screen comes to the front: Android's settings may have changed it. */
@Composable
internal fun cameraIsHeld(): Boolean {
    val context = LocalContext.current.applicationContext
    var held by remember { mutableStateOf(CameraRight.isHeld(context)) }
    LifecycleResumeEffect(Unit) {
        held = CameraRight.isHeld(context)
        onPauseOrDispose { }
    }
    return held
}

/** Android's question for the camera, which what this returns asks: then [onYes] or [onNo]. Where it was answered with yes before, [onYes] at once. */
@Composable
internal fun rememberCameraQuestion(onYes: () -> Unit, onNo: () -> Unit): () -> Unit {
    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { given -> if (given) onYes() else onNo() }
    return { question.launch(CameraRight.NAME) }
}

/**
 * Gives the camera's permission back as the app is left, by whichever way, where the check on its page ([second]) is over or there is none: the home screen over
 * a result is the ordinary way out (ADR 0071, decision 11; the review of 2027-01-01, 2). Not sooner, since Android ends the app's processes once it takes it, a
 * minute after the app is out of sight: behind Android's picker that would end the next check. What is on the page then is a result that comes back from what was kept for it. One of which
 * nothing is kept would be gone with the process, so there the permission stays ([CheckingFlow.isOver]): it goes as the app is left after "Done", or after its next start, with no check open.
 */
@Composable
internal fun GivesCameraBack(second: SecondRole?) {
    val context = LocalContext.current.applicationContext
    val activity = LocalActivity.current as ComponentActivity
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        // A rotation is no leaving.
        if (!activity.isChangingConfigurations && (activity.isFinishing || ViewModelProvider(activity)[SecondPhoneModel::class.java].isOver(second))) CameraRight.giveBack(context)
    }
}

/**
 * What [camera] sees, and its frames to [onFrame]. The camera is on only while this is on the screen and the screen is in front ([isFront]): as Android pauses
 * the screen, when another one covers it or it goes dark, the camera is closed there and then, and not at the next drawing, which may never come. No
 * picture of it is in a screenshot, and a screen reader is told of it in words alone.
 */
@Composable
internal fun CameraPicture(camera: ScanCamera, isFront: Boolean, onFrame: (Frame, () -> Unit) -> Unit, onEnd: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val window = LocalWindowInfo.current.containerDpSize
    val aspect = camera.aspect(LocalView.current.display?.rotation?.times(90) ?: 0)
    var screen by remember { mutableStateOf<Screen?>(null) }
    LifecycleResumeEffect(camera, screen, isFront) {
        val live = screen?.takeIf { isFront }?.let { LiveCamera(context, camera, it.surface, onFrame, onEnd) }
        onPauseOrDispose { live?.close() }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = {
                SurfaceView(it).apply {
                    setSecure(true)
                    holder.setFixedSize(camera.screen.width, camera.screen.height)
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = Unit
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            // Of another size, as its place on the screen has, it is none that the camera gives pictures for.
                            screen = if (Sides(width, height) == camera.screen) Screen(holder.surface) else null
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            screen = null
                        }
                    })
                }
            },
            modifier = Modifier.widthIn(max = window.height * SHARE_OF_HEIGHT * aspect).fillMaxWidth().aspectRatio(aspect).keepScreenOn().clearAndSetSemantics {},
        )
    }
}

/** A [surface] from when Android made it until it takes it back: the next one is the same object, and another one for the camera. */
private class Screen(val surface: Surface)

/** Of the window's height, so that the words above the picture and the way back beneath it stay on the screen with it. */
private const val SHARE_OF_HEIGHT = 0.5f
