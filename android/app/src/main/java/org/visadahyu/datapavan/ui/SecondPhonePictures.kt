package org.visadahyu.datapavan.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.min
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.qr.PhotoFiles
import org.visadahyu.datapavan.qr.QrModules
import org.visadahyu.datapavan.text.inAppLanguage
import org.visadahyu.datapavan.verifier.Picture
import org.visadahyu.datapavan.verifier.Pictures

/**
 * A square code to be photographed: dark on light whatever the theme, never mirrored, whole on the screen in both directions, each of its modules the same
 * number of whole pixels wide, and the screen stays on while it shows (ADR 0071, decision 3). A screen reader says [name] of it, and says it again by itself
 * where another takes its place by a tap ([told]).
 */
@Composable
internal fun CodePicture(code: QrModules, name: String, tag: String, told: Boolean = false) {
    val picture = remember(code) {
        val (pixels, side) = code.pixels(1)
        Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val language = stringResource(R.string.text_language)
    val window = LocalWindowInfo.current.containerDpSize
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.widthIn(max = min(window.width, window.height * SHARE_OF_HEIGHT)).fillMaxWidth().aspectRatio(1f).keepScreenOn().testTag(tag).semantics {
                text = inAppLanguage(name, language)
                role = Role.Image
                if (told) liveRegion = LiveRegionMode.Polite
            },
        ) {
            val scale = (size.minDimension / picture.width).toInt().coerceAtLeast(1)
            val side = picture.width * scale
            drawImage(
                picture, dstOffset = IntOffset((size.width.toInt() - side) / 2, (size.height.toInt() - side) / 2), dstSize = IntSize(side, side),
                filterQuality = FilterQuality.None,
            )
        }
    }
}

/** Of the window's height, so that a phone that lies on its side shows the code whole too. */
private const val SHARE_OF_HEIGHT = 0.8f

/** Digits in groups of four, three groups to a line: of one shape on both phones, so that they can be compared line by line. One sign stands between two groups. */
internal fun inLines(digits: String): String = digits.chunked(GROUP).withIndex().joinToString("") { (at, group) -> (if (at == 0) "" else if (at % 3 == 0) "\n" else " ") + group }

private const val GROUP = 4

/**
 * The digits as they are typed, as the phone shows those they are compared with ([inLines]); the field itself holds digits alone. In the same figures as
 * there too, whichever the keyboard writes: groups of Arabic ones would stand in the reverse order, even in a text from left to right.
 */
internal object GroupedDigits : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = text.length
        return TransformedText(
            AnnotatedString(inLines(text.text.map { '0' + Character.digit(it, 10) }.joinToString(""))),
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = if (offset == 0) 0 else offset + (offset - 1) / GROUP
                override fun transformedToOriginal(offset: Int) = (offset / (GROUP + 1) * GROUP + minOf(offset % (GROUP + 1), GROUP)).coerceAtMost(digits)
            },
        )
    }
}

/** What a screen reader says of [digits]: each of them, with a pause after four. Together they would be a number. */
internal fun spokenDigits(digits: String): String = digits.chunked(4).joinToString(", ") { it.toList().joinToString(" ") }

/**
 * Whether a page is left for good as it goes: by the user, or with its screen. Not where Android ends the screen to draw it anew, or to make room while
 * another app is in front: then the page comes back from what was kept for it.
 */
private fun leftForGood(activity: Activity?, owner: LifecycleOwner): Boolean = activity?.isFinishing != false || owner.lifecycle.currentState != Lifecycle.State.DESTROYED

/** Calls [end] once the page is left for good ([leftForGood]). */
@Composable
internal fun WhenLeftForGood(key: Any?, end: () -> Unit) {
    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(key) { onDispose { if (leftForGood(activity, owner)) end() } }
}

/**
 * The phone's own camera app, for a photo of a code (ADR 0071, decision 11; ADR 0035's way): what this returns opens it. The photo goes to [onPhoto], open
 * and with no file left behind it; [onNone] is called where no camera app takes one. The name of the file outlives the page, so that a photo that comes
 * back after Android closed the app is found, read and deleted; whatever else is in the folder belongs to nobody any more. A page offers it only where
 * Android lets this app open a camera app ([CameraRight.opensCameraApp]); where that ended since the page was drawn, nothing opens and [onRefused] is called.
 */
@Composable
internal fun rememberCodeCamera(onPhoto: (Picture<ParcelFileDescriptor>) -> Unit, onNone: () -> Unit, onRefused: () -> Unit): () -> Unit {
    val context = LocalContext.current.applicationContext
    val photos = Pictures.photos
    var waiting by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val file = waiting?.let { photos.file(context, it) } ?: return@rememberLauncherForActivityResult
        waiting = null
        photos.revoke(context, photos.uri(context, file))
        val taken = result.resultCode == Activity.RESULT_OK
        val photo = PhotoFiles.finish(file, taken) { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        // A camera that says it took one and left nothing: said as a picture that cannot be read.
        if (photo != null) onPhoto(Picture(photo::close) { photo }) else if (taken) onPhoto(Picture { null })
    }
    DisposableEffect(Unit) {
        photos.deleteLeftovers(context, keep = waiting)
        onDispose { }
    }
    WhenLeftForGood(Unit) {
        waiting?.let { photos.file(context, it) }?.let { file -> PhotoFiles.abandon(file) { photos.revoke(context, photos.uri(context, file)) } }
        waiting = null
    }
    return open@{
        // A second tap before the camera came: one photo at a time, or the first one's file would be left.
        if (waiting != null) return@open
        val file = photos.newFile(context)
        val uri = photos.uri(context, file)
        val intent = photos.intent(context, uri)
        waiting = file.name
        try {
            camera.launch(intent ?: throw ActivityNotFoundException())
        } catch (_: ActivityNotFoundException) {
            waiting = null
            PhotoFiles.abandon(file) { photos.revoke(context, uri) }
            onNone()
        } catch (_: SecurityException) {
            waiting = null
            PhotoFiles.abandon(file) { photos.revoke(context, uri) }
            onRefused()
        }
    }
}

/** Android's own picker, for pictures of codes that are on the phone already: what this returns opens it, or calls [onNone] where the phone has none. They stay where they are. */
@Composable
internal fun rememberCodePicker(onPictures: (List<Picture<ParcelFileDescriptor>>) -> Unit, onNone: () -> Unit): () -> Unit {
    val context = LocalContext.current.applicationContext
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Pictures.MOST)) { picked ->
        // Android's screen for documents, where there is no picker, hands over as many as the user marks.
        if (picked.isNotEmpty()) onPictures(picked.take(Pictures.MOST).map { uri -> Picture { Pictures.open(context, uri) } })
    }
    return {
        try {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            // Neither of the two on this phone: the camera is the way.
            onNone()
        }
    }
}
