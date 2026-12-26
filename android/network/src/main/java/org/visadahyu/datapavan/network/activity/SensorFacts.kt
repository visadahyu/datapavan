package org.visadahyu.datapavan.network.activity

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import java.time.ZoneId
import org.visadahyu.datapavan.audit.InstallReader

/**
 * What the phone says now of the apps in the lists of the sensor log and of its cameras, for [SensorUses]: read off the main thread, each
 * app once while the view is open and again once an app changed, or the log was cleared ([forget]). How an app came to the phone is
 * told by the audit's own rule ([InstallReader.came], ADR 0050), of which the lists say one half: with the phone, or later.
 */
internal class SensorFacts(context: Context) {
    private val packages = context.packageManager
    private val own = context.packageName
    private val cameraService = context.getSystemService(CameraManager::class.java)
    private val known = HashMap<String, SensorUses.OnPhone?>()
    private var installs = reader()

    private fun reader() = InstallReader(packages, own, Build.MANUFACTURER.orEmpty())

    fun forget() {
        known.clear()
        installs = reader()
    }

    fun of(apps: Set<String>, now: Long = System.currentTimeMillis()): SensorUses.Phone {
        val found = apps.mapNotNull { app -> known.getOrPut(app) { read(app) }?.let { app to it } }.toMap()
        return SensorUses.Phone(found, cameras(), now, ZoneId.systemDefault())
    }

    private fun read(app: String): SensorUses.OnPhone? = try {
        val info = packages.getApplicationInfo(app, 0)
        SensorUses.OnPhone.of(
            packages.getApplicationLabel(info), info.uid, withPhone = installs.came(app)?.withPhone == true,
            shares = packages.getPackagesForUid(info.uid).orEmpty().filter { it != app },
        )
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun cameras(): Map<String, SensorUses.Facing> = try {
        cameraService.cameraIdList.associateWith {
            when (cameraService.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_FRONT -> SensorUses.Facing.FRONT
                CameraCharacteristics.LENS_FACING_BACK -> SensorUses.Facing.BACK
                else -> SensorUses.Facing.OTHER
            }
        }
    } catch (e: CameraAccessException) {
        emptyMap()
    } catch (e: IllegalArgumentException) {
        // One taken out between the two questions.
        emptyMap()
    }
}
