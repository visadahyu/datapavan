package org.visadahyu.datapavan.verifier

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.system.ErrnoException
import android.view.Surface
import android.view.SurfaceHolder
import org.visadahyu.datapavan.BuildConfig

/**
 * Android's permission for the camera, which Basic alone declares (src/camera/AndroidManifest.xml; ADR 0071, decision 11). It is asked for at "Scan" and nowhere
 * else, and given back once no check is open.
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

/** The camera that a scan uses: its [id], the size of its pictures as the sensor gives them, by how much it is [turned] in the phone, and how it [focuses]. */
internal data class ScanCamera(val id: String, val width: Int, val height: Int, val turned: Int, val focuses: Int?) {
    /** Width over height of the picture as it stands on a screen that is turned by [screen] degrees. */
    fun aspect(screen: Int): Float = if ((turned + screen) % 180 == 0) width.toFloat() / height else height.toFloat() / width

    companion object {
        /** The longest and the shortest side of a frame: what every camera gives beside a picture on the screen, and a code of 97 modules with 8 pixels each. */
        private const val LONG = 1_920
        private const val SHORT = 1_080

        /** The best of [sizes], widths and heights, for a code, which is square: the longest shorter side within the bounds, and no more beside it than has to be. */
        fun best(sizes: List<Pair<Int, Int>>): Pair<Int, Int>? = sizes.filter { (width, height) -> maxOf(width, height) <= LONG && minOf(width, height) in 1..SHORT }
            .maxWithOrNull(compareBy({ minOf(it.first, it.second) }, { -maxOf(it.first, it.second) }))

        /** The camera on this phone's back, else one that is plugged in, else the one on its front; null on a phone without any that gives both the pictures. */
        fun of(context: Context): ScanCamera? {
            val cameras = context.getSystemService(CameraManager::class.java)
            return try {
                cameras.cameraIdList.map { it to cameras.getCameraCharacteristics(it) }
                    .sortedBy { (_, about) -> ORDER.indexOf(about[CameraCharacteristics.LENS_FACING]).let { if (it < 0) ORDER.size else it } }
                    .firstNotNullOfOrNull { (id, about) -> of(id, about) }
            } catch (_: CameraAccessException) {
                null
            } catch (_: IllegalArgumentException) {
                // One that was unplugged just now.
                null
            }
        }

        private val ORDER = listOf(CameraMetadata.LENS_FACING_BACK, CameraMetadata.LENS_FACING_EXTERNAL, CameraMetadata.LENS_FACING_FRONT)

        private fun of(id: String, about: CameraCharacteristics): ScanCamera? {
            val map = about[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP] ?: return null
            val onScreen = map.getOutputSizes(SurfaceHolder::class.java).orEmpty().toSet()
            // One size for the screen and the reader, so that whoever aims sees just what is read.
            val sizes = map.getOutputSizes(ImageFormat.YUV_420_888).orEmpty().filter { it in onScreen }
            val (width, height) = best(sizes.map { it.width to it.height }) ?: return null
            val focus = about[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]?.firstOrNull { it == CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE }
            return ScanCamera(id, width, height, about[CameraCharacteristics.SENSOR_ORIENTATION] ?: 0, focus)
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
    private val pictures = ImageReader.newInstance(camera.width, camera.height, ImageFormat.YUV_420_888, 2)

    /** Set as the page lets go, so that what fails of it after that is no failure. */
    @Volatile
    private var isLeft = false

    // These two on the cameras' thread alone.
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
            val outputs = listOf(OutputConfiguration(screen), OutputConfiguration(pictures.surface))
            tried { device.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, { THREAD.post(it) }, begun)) }
        }

        override fun onDisconnected(device: CameraDevice) = lost(device)

        override fun onError(device: CameraDevice, error: Int) = lost(device)

        private fun lost(device: CameraDevice) {
            device.close()
            end()
        }
    }

    private val begun = object : CameraCaptureSession.StateCallback() {
        override fun onConfigured(session: CameraCaptureSession) {
            if (isClosed) return
            tried {
                val request = session.device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                request.addTarget(screen)
                request.addTarget(pictures.surface)
                camera.focuses?.let { request[CaptureRequest.CONTROL_AF_MODE] = it }
                session.setRepeatingRequest(request.build(), null, THREAD)
            }
        }

        override fun onConfigureFailed(session: CameraCaptureSession) = end()
    }

    // After everything that the other thread asks for.
    init {
        pictures.setOnImageAvailableListener({ tried { it.acquireLatestImage()?.use(::took) } }, THREAD)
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
            pictures.close()
            slot.close()
        }
    }

    private companion object {
        /** One thread for every scan: as a turned phone draws the page anew, its next camera opens only once the last one is closed. */
        val THREAD = Handler(HandlerThread("second-phone-camera").apply { start() }.looper)
    }
}
