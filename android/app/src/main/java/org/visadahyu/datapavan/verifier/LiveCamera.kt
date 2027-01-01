package org.visadahyu.datapavan.verifier

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.system.ErrnoException
import android.util.Size
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import org.visadahyu.datapavan.BuildConfig
import kotlin.math.roundToInt

/**
 * Android's permission for the camera, which Basic alone declares (src/camera/AndroidManifest.xml; ADR 0071, decision 11). It is asked for at "Scan" and nowhere
 * else, and given back as the app is left once a check is over.
 */
internal object CameraRight {
    const val NAME = Manifest.permission.CAMERA

    private val isDeclared = NAME in BuildConfig.ALLOWED_PERMISSIONS.split(',')

    fun isHeld(context: Context): Boolean = context.checkSelfPermission(NAME) == PackageManager.PERMISSION_GRANTED

    /**
     * Whether Android lets this app open the phone's own camera app for a photo: an app that declares the permission and does not hold it may not
     * (MediaStore.ACTION_IMAGE_CAPTURE), and one that never declares it, as Advanced, always may.
     */
    fun opensCameraApp(context: Context): Boolean = !isDeclared || isHeld(context)

    /** Gives the permission back where this app holds it, from Android 13 on. Android takes it once the app is not in front any more, and ends the app's processes with it. */
    fun giveBack(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && isDeclared && isHeld(context)) context.revokeSelfPermissionOnKill(NAME)
    }
}

/** Width and height of a camera's picture, as its sensor gives it. */
internal data class Sides(val width: Int, val height: Int) {
    val longer get() = maxOf(width, height)
    val shorter get() = minOf(width, height)
}

/**
 * The camera that a scan uses: its [id], the size of its picture on the [screen], those of its [frames] in the order in which they are tried, by how much it is
 * [turned] in the phone, how it [focuses], and the [middle] of its sensor that it looks at, null where it does not tell how large that is.
 */
internal data class ScanCamera(val id: String, val screen: Sides, val frames: List<Sides>, val turned: Int, val focuses: Int?, val middle: Rect?) {
    /** Width over height of the picture as it stands on a screen that is turned by [turn] degrees. */
    fun aspect(turn: Int): Float = if ((turned + turn) % 180 == 0) screen.width.toFloat() / screen.height else screen.height.toFloat() / screen.width

    companion object {
        /** No frame is larger: a code of 97 modules that fills it then has ten pixels each, and more would take longer to read. */
        private val MOST = Sides(1_920, 1_080)

        /** The best of [sizes] within [bound] for a code, which is square: the longest shorter side, and no more beside it than has to be. */
        private fun best(sizes: List<Sides>, bound: Sides): Sides? = sizes.filter { it.shorter in 1..minOf(bound.shorter, MOST.shorter) && it.longer <= minOf(bound.longer, MOST.longer) }
            .maxWithOrNull(compareBy({ it.shorter }, { -it.longer }))

        /**
         * The size on the screen, and those of the frames, of a camera that gives [onScreen] to a screen and [read] to a reader, on a phone whose [display] has so
         * many pixels. Every camera gives two pictures at once that are no larger than the display (Android's table of guaranteed combinations); most give a
         * larger frame beside the smaller picture, which a small display's phone needs to read a dense code, so that is tried first. All are of one shape:
         * whoever aims sees just what is read. Null where the two have no size in common.
         */
        fun sizes(onScreen: List<Sides>, read: List<Sides>, display: Sides): Pair<Sides, List<Sides>>? {
            val small = best(read.filter { it in onScreen }, display) ?: return null
            val larger = best(read.filter { it.width * small.height == it.height * small.width && it.shorter > small.shorter }, MOST)
            return small to listOfNotNull(larger, small)
        }

        /** So much nearer the scan looks than the camera does by itself. */
        private const val NEARER = 2f

        /**
         * The part of a [sensor] that the scan looks at, about its middle, for frames of the size [frame]: half of it in each direction. A phone camera sees wide:
         * at a hand's length a module of our denser code has some three pixels of the whole picture, and reads only where it is sharp; of this part it has six or
         * seven, and the code still fits into it from some 13 cm on. No more than the camera can ([most]), nor than its sensor has points for.
         */
        fun part(sensor: Sides, frame: Sides, most: Float): Sides {
            val nearer = minOf(NEARER, most, minOf(sensor.longer.toFloat() / frame.longer, sensor.shorter.toFloat() / frame.shorter)).coerceAtLeast(1f)
            return Sides((sensor.width / nearer).roundToInt(), (sensor.height / nearer).roundToInt())
        }

        /** The camera on this phone's back, else one that is plugged in, else the one on its front; null on a phone without any that gives both the pictures. */
        fun of(context: Context): ScanCamera? {
            val cameras = context.getSystemService(CameraManager::class.java)
            val mode = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.mode
            val display = if (mode == null) MOST else Sides(mode.physicalWidth, mode.physicalHeight)
            return told { cameras.cameraIdList }.orEmpty().mapNotNull { id -> told { id to cameras.getCameraCharacteristics(id) } }
                .sortedBy { (_, about) -> ORDER.indexOf(about[CameraCharacteristics.LENS_FACING]).let { if (it < 0) ORDER.size else it } }
                .firstNotNullOfOrNull { (id, about) -> of(id, about, display) }
        }

        /** What Android tells of its cameras, or null: one that gives no answer, as one that was unplugged just now, does not stand for the others. */
        private fun <T> told(ask: () -> T): T? = try {
            ask()
        } catch (_: CameraAccessException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        private val ORDER = listOf(CameraMetadata.LENS_FACING_BACK, CameraMetadata.LENS_FACING_EXTERNAL, CameraMetadata.LENS_FACING_FRONT)

        private fun of(id: String, about: CameraCharacteristics, display: Sides): ScanCamera? {
            val map = about[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP] ?: return null
            fun sides(all: Array<Size>?) = all.orEmpty().map { Sides(it.width, it.height) }
            val (screen, frames) = sizes(sides(map.getOutputSizes(SurfaceHolder::class.java)), sides(map.getOutputSizes(ImageFormat.YUV_420_888)), display) ?: return null
            val focus = about[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]?.firstOrNull { it == CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE }
            val middle = about[CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE]?.let { whole ->
                val sensor = Sides(whole.width(), whole.height())
                val (width, height) = part(sensor, frames.first(), about[CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM] ?: 1f)
                val (left, top) = (sensor.width - width) / 2 to (sensor.height - height) / 2
                Rect(left, top, left + width, top + height)
            }
            return ScanCamera(id, screen, frames, about[CameraCharacteristics.SENSOR_ORIENTATION] ?: 0, focus, middle)
        }
    }
}

/**
 * The live camera of a scan, by Android's own interface (Camera2), on from when it is made until [close]. Its pictures go to two places: to the [screen], which
 * this app never sees, and as [Frame]s to [onFrame], through one memory that is written over and wiped at the end ([FrameSlot]). Nothing of them is kept,
 * and this process looks at nothing in them. [onEnd] is called where the camera cannot be opened or is taken away.
 */
internal class LiveCamera(
    private val context: Context, private val camera: ScanCamera, private val screen: Surface, private val onFrame: (Frame, () -> Unit) -> Unit,
    private val onEnd: () -> Unit,
) : AutoCloseable {
    private val slot = FrameSlot()

    /** Set as the page lets go, so that what fails of it after that is no failure. */
    @Volatile
    private var isLeft = false

    // These on the cameras' thread alone.
    private val sizes = camera.frames.iterator()
    private var pictures: ImageReader? = null
    private var device: CameraDevice? = null
    private var isClosed = false

    // Looked for here; lint asks for it in Advanced's manifest, which has it not and needs it not: no page of Advanced leads here, and its release build has none of this.
    @SuppressLint("MissingPermission")
    private fun open() {
        if (isClosed) return
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return end()
        tried { context.getSystemService(CameraManager::class.java).openCamera(camera.id, opened, THREAD) }
    }

    private val opened = object : CameraDevice.StateCallback() {
        override fun onOpened(device: CameraDevice) {
            // The scan ended while it opened.
            if (isClosed) return device.close()
            this@LiveCamera.device = device
            begin(device)
        }

        override fun onDisconnected(device: CameraDevice) = lost(device)

        override fun onError(device: CameraDevice, error: Int) = lost(device)

        private fun lost(device: CameraDevice) {
            device.close()
            end()
        }
    }

    /** Has [device] give both pictures, the frames in the next of the sizes: the first, or after one that this camera could not give beside the screen's. */
    private fun begin(device: CameraDevice): Unit = tried {
        pictures?.close()
        if (!sizes.hasNext()) return@tried end()
        val size = sizes.next()
        val next = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
        pictures = next
        next.setOnImageAvailableListener({ tried { it.acquireLatestImage()?.use(::took) } }, THREAD)
        val outputs = listOf(OutputConfiguration(screen), OutputConfiguration(next.surface))
        device.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, { THREAD.post(it) }, begun))
    }

    private val begun = object : CameraCaptureSession.StateCallback() {
        override fun onConfigured(session: CameraCaptureSession) {
            val pictures = pictures
            if (isClosed || pictures == null) return
            tried {
                val request = session.device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                request.addTarget(screen)
                request.addTarget(pictures.surface)
                camera.focuses?.let { request[CaptureRequest.CONTROL_AF_MODE] = it }
                // Of both pictures, so that whoever aims sees what is read.
                camera.middle?.let { request[CaptureRequest.SCALER_CROP_REGION] = it }
                session.setRepeatingRequest(request.build(), null, THREAD)
            }
        }

        override fun onConfigureFailed(session: CameraCaptureSession) {
            if (!isClosed) begin(session.device)
        }
    }

    // After everything that the other thread asks for.
    init {
        THREAD.post(::open)
    }

    private fun end() {
        if (!isLeft) onEnd()
    }

    /** One picture, of which the brightness alone is taken, as it stands in the camera's own memory. */
    private fun took(image: Image) {
        val brightness = image.planes[0]
        slot.offer(brightness.buffer, image.width, image.height, brightness.rowStride, onFrame)
    }

    /** [work], whose failure of any kind that Android names ends the scan: the page then says that there is no camera. */
    private fun tried(work: () -> Unit) = try {
        work()
    } catch (_: CameraAccessException) {
        end()
    } catch (_: ErrnoException) {
        end()
    } catch (_: SecurityException) {
        end()
    } catch (_: IllegalStateException) {
        end()
    } catch (_: IllegalArgumentException) {
        // A screen that went while the camera opened.
        end()
    }

    /** Turns the camera off, and wipes the memory. Waits for neither. */
    override fun close() {
        if (isLeft) return
        isLeft = true
        THREAD.post {
            isClosed = true
            device?.close()
            pictures?.close()
            slot.close()
        }
    }

    private companion object {
        /** One thread for every scan: as a turned phone draws the page anew, its next camera opens only once the last one is closed. */
        val THREAD = Handler(HandlerThread("second-phone-camera").apply { start() }.looper)
    }
}
