package org.visadahyu.datapavan.audit

/**
 * Whether the app is as its first install left it: Android gives both dates the same moment then, on every version the
 * lab measured, and an update changes the second alone.
 */
fun PhoneInstalls.neverUpdated(app: AppFacts): Boolean = app.firstInstall == app.lastUpdate

/** Why the installer of record did not run an install that Android names no app for ([InstallRecords.refuted]). */
enum class Refuted {
    /**
     * By the package source, which Android 13 and later keep with an install: an install a phone of Android 13 or later ran
     * for the app on record would name that app, so one with a source and no name was run otherwise. In the lab's rows only
     * adb leaves this, on Android 13.
     */
    BY_SOURCE,

    /**
     * By the dates: the app was installed or updated after the phone already named the apps that ran its installs, so
     * Android 10 is not why none is named. Reasoned from the rows and not run on a phone updated from Android 10; a clock that
     * was wrong breaks it.
     */
    BY_DATES,
}

/** What an install's record tells beside its names, on the apps of one phone together (ADR 0050, decision 1). */
object InstallRecords {
    /** Android's source where none is recorded: what an install by an older Android reads as (PackageInstaller.PACKAGE_SOURCE_UNSPECIFIED). */
    private const val NO_SOURCE = 0

    /** 2020-09-08, the day Android 11 was released: no phone named the app that ran an install before, whatever its clock said. */
    private const val ANDROID_11_RELEASED = 1_599_523_200_000L

    /** How many installs must name their app before a later one counts: one or two could carry a wrong clock's date. */
    private const val NAMED_BEFORE = 3

    /** How far from the phone's first apps an app's first install may be to count as its setup's. */
    private const val SETUP_MS = 60 * 60 * 1000L

    /**
     * The moment from which this phone is seen to name the apps that ran its installs, or null: the date of the third such
     * install, by the last update's date, which goes with the record.
     */
    fun namedSince(apps: List<AppFacts>): Long? =
        apps.filter { it.initiating != null && it.lastUpdate >= ANDROID_11_RELEASED }.map { it.lastUpdate }.sorted().getOrNull(NAMED_BEFORE - 1)

    /** Whether, and by what, the installer on [app]'s record is shown not to have run the install that nobody is named for. */
    fun refuted(app: AppFacts, namedSince: Long?): Refuted? = when {
        app.installer == null || app.initiating != null -> null
        (app.packageSource ?: NO_SOURCE) != NO_SOURCE -> Refuted.BY_SOURCE
        namedSince != null && app.lastUpdate > namedSince -> Refuted.BY_DATES
        else -> null
    }

    /**
     * Whether something supports that the phone's own setup installed [app], which has nothing on record: it was never
     * updated, it came within an hour of the first of the phone's other apps that are not system apps, and no source is
     * kept for it. An install over adb before Android 14, and one by an app that was uninstalled since, have nothing on
     * record either, so this alone sets the setup's apart, and an install within that hour passes for it.
     */
    fun likeSetup(app: AppFacts, apps: List<AppFacts>): Boolean {
        if (app.isSystem || app.installer != null || app.initiating != null) return false
        if (!PhoneInstalls.neverUpdated(app) || (app.packageSource ?: NO_SOURCE) != NO_SOURCE) return false
        val first = apps.filter { !it.isSystem && it.packageName != app.packageName }.minOfOrNull { it.firstInstall } ?: return false
        return kotlin.math.abs(app.firstInstall - first) <= SETUP_MS
    }

    /** [apps] with what their records tell only together. */
    fun judged(apps: List<AppFacts>): List<AppFacts> {
        val since = namedSince(apps)
        return apps.map { it.copy(refuted = refuted(it, since), likeSetup = likeSetup(it, apps)) }
    }
}
