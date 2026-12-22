package org.visadahyu.lab.installsource;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

/**
 * BH10's install sources: what Android tells an app of another app's install, by the calls Datapavan's audit can make.
 * The answer is the broadcast's result, one fact a line, "key=value" words; "null" is a value Android does not give,
 * "unavailable" a call the version lacks.
 * <ul>
 *   <li>what=app: the lab's installed app: "app" (version, first install and last update in ms), "source"
 *       (getInstallSourceInfo, Android 11 and later), "record" (getInstallerPackageName), "named" for each package the
 *       two name (whether it is a system app, holds INSTALL_PACKAGES, and carries the key that signs the package
 *       "android"), "initiating-key" (the initiating package's certificates, as the install recorded them), and
 *       "installer" for the phone's package installer as the audit's safety floor finds it;</li>
 *   <li>what=phone: "holder" for every app that holds INSTALL_PACKAGES; "pair" for each installer of record and app that
 *       ran the install that go together, with how many apps have them; "count" for what the audit's rules on the dates
 *       and on the phone's setup would find; and with packages=true "package" for every installed app with its source and
 *       dates. Without it no line names an app that was installed: an installer that is no system app is "other".</li>
 * </ul>
 */
public final class InstallSourceReader extends BroadcastReceiver {
    private static final String INSTALL = "android.permission.INSTALL_PACKAGES";

    @Override
    public void onReceive(Context context, Intent intent) {
        StringBuilder out = new StringBuilder();
        try {
            PackageManager packages = context.getPackageManager();
            out.append("reader package=").append(context.getPackageName()).append(" sdk=").append(Build.VERSION.SDK_INT)
                    .append(" holds_install=").append(holds(packages, context.getPackageName())).append('\n');
            if ("phone".equals(intent.getStringExtra("what"))) phone(packages, out, "true".equals(intent.getStringExtra("packages")));
            else app(packages, out);
            out.append("done\n");
        } catch (Throwable t) {
            out.append(InstallSourceAct.error(t)).append('\n');
        }
        setResultData(out.toString());
    }

    private static void app(PackageManager packages, StringBuilder out) throws Exception {
        PackageInfo info;
        try {
            info = packages.getPackageInfo(InstallSourceAct.APP, 0);
        } catch (PackageManager.NameNotFoundException e) {
            out.append("app answer=absent\n");
            return;
        }
        out.append("app answer=read version=").append(info.getLongVersionCode())
                .append(" system=").append(system(info.applicationInfo))
                .append(" first=").append(info.firstInstallTime).append(" last=").append(info.lastUpdateTime).append('\n');
        Set<String> named = new LinkedHashSet<>();
        String source = source(packages, InstallSourceAct.APP, named);
        out.append("source ").append(source).append('\n');
        String record = packages.getInstallerPackageName(InstallSourceAct.APP);
        out.append("record installer=").append(record).append('\n');
        if (record != null) named.add(record);
        for (String name : named) out.append("named ").append(facts(packages, name)).append('\n');
        if (Build.VERSION.SDK_INT >= 30) {
            SigningInfo signing = packages.getInstallSourceInfo(InstallSourceAct.APP).getInitiatingPackageSigningInfo();
            out.append("initiating-key answer=").append(signing == null ? "null" : "read platform_key="
                    + platform(packages, signing.getApkContentsSigners())).append('\n');
        }
        Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(
                Uri.parse("content://org.visadahyu.datapavan/app.apk"), "application/vnd.android.package-archive");
        Intent delete = new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", InstallSourceAct.APP, null));
        for (Intent intent : new Intent[] {view, delete}) {
            ResolveInfo found = packages.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            String name = found == null ? null : found.activityInfo.packageName;
            out.append("installer by=").append(intent == view ? "view" : "delete").append(' ')
                    .append(name == null ? "package=null" : facts(packages, name)).append('\n');
        }
    }

    private static void phone(PackageManager packages, StringBuilder out, boolean all) throws PackageManager.NameNotFoundException {
        List<PackageInfo> installed = packages.getInstalledPackages(0);
        for (PackageInfo info : installed) {
            if (holds(packages, info.packageName)) out.append("holder ").append(facts(packages, info.packageName)).append('\n');
        }
        records(packages, installed, out);
        if (!all) return;
        for (PackageInfo info : installed) {
            out.append("package name=").append(info.packageName).append(" system=").append(system(info.applicationInfo))
                    .append(" first=").append(info.firstInstallTime).append(" last=").append(info.lastUpdateTime)
                    .append(' ').append(source(packages, info.packageName, new LinkedHashSet<>())).append('\n');
        }
    }

    /** 2020-09-08, and the count and the hour of the audit's rules (InstallRecords.kt), so that a phone's numbers speak of them. */
    private static final long ANDROID_11_RELEASED = 1_599_523_200_000L;
    private static final int NAMED_BEFORE = 3;
    private static final long SETUP_MS = 60 * 60 * 1000L;

    /** Who installed the user's apps and the updates of the phone's own, in numbers. */
    private static void records(PackageManager packages, List<PackageInfo> installed, StringBuilder out) throws PackageManager.NameNotFoundException {
        TreeMap<String, int[]> pairs = new TreeMap<>();
        List<Long> named = new ArrayList<>();
        List<Long> unnamed = new ArrayList<>();
        List<PackageInfo> nothing = new ArrayList<>();
        for (PackageInfo info : installed) {
            boolean user = !system(info.applicationInfo);
            if (!user && (info.applicationInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) continue;
            String installer = packages.getInstallerPackageName(info.packageName);
            String initiating = null;
            if (Build.VERSION.SDK_INT >= 30) {
                InstallSourceInfo source = packages.getInstallSourceInfo(info.packageName);
                installer = source.getInstallingPackageName();
                initiating = source.getInitiatingPackageName();
            }
            boolean platform = platform(packages,
                    packages.getPackageInfo(info.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo.getApkContentsSigners());
            String key = "record=" + shown(packages, installer) + " initiating=" + shown(packages, initiating) + " system=" + !user;
            int[] count = pairs.computeIfAbsent(key, k -> new int[2]);
            count[0]++;
            if (platform) count[1]++;
            if (initiating != null && info.lastUpdateTime >= ANDROID_11_RELEASED) named.add(info.lastUpdateTime);
            if (initiating == null && installer != null) unnamed.add(info.lastUpdateTime);
            if (user && initiating == null && installer == null && platform) nothing.add(info);
        }
        pairs.forEach((key, count) -> out.append("pair ").append(key).append(" apps=").append(count[0])
                .append(" platform_key=").append(count[1]).append('\n'));
        Collections.sort(named);
        Long since = named.size() < NAMED_BEFORE ? null : named.get(NAMED_BEFORE - 1);
        long after = since == null ? 0 : unnamed.stream().filter(last -> last > since).count();
        out.append("count named=").append(named.size()).append(" unnamed=").append(unnamed.size()).append(" unnamed_after_named=").append(after).append('\n');
        int like = 0;
        for (PackageInfo info : nothing) {
            long first = installed.stream().filter(other -> !system(other.applicationInfo) && !other.packageName.equals(info.packageName))
                    .mapToLong(other -> other.firstInstallTime).min().orElse(Long.MIN_VALUE / 2);
            if (info.firstInstallTime == info.lastUpdateTime && Math.abs(info.firstInstallTime - first) <= SETUP_MS) like++;
        }
        out.append("count platform_key_nothing_on_record=").append(nothing.size()).append(" like_setup=").append(like).append('\n');
    }

    /** An installer by its package where it is a system app, or this lab's; any other as "other". */
    private static String shown(PackageManager packages, String name) {
        if (name == null) return "null";
        try {
            return name.startsWith("org.visadahyu.lab.") || system(packages.getApplicationInfo(name, 0)) ? name : "other";
        } catch (PackageManager.NameNotFoundException e) {
            return "gone";
        }
    }

    /** getInstallSourceInfo of the package, its names added to {@code named}. */
    private static String source(PackageManager packages, String name, Set<String> named) {
        if (Build.VERSION.SDK_INT < 30) {
            return "answer=unavailable installer=" + packages.getInstallerPackageName(name);
        }
        try {
            InstallSourceInfo source = packages.getInstallSourceInfo(name);
            if (source.getInstallingPackageName() != null) named.add(source.getInstallingPackageName());
            if (source.getInitiatingPackageName() != null) named.add(source.getInitiatingPackageName());
            return "answer=read installing=" + source.getInstallingPackageName()
                    + " initiating=" + source.getInitiatingPackageName()
                    + " originating=" + source.getOriginatingPackageName()
                    + " owner=" + (Build.VERSION.SDK_INT >= 34 ? source.getUpdateOwnerPackageName() : "unavailable")
                    + " package_source=" + (Build.VERSION.SDK_INT >= 33 ? String.valueOf(source.getPackageSource()) : "unavailable");
        } catch (Exception e) {
            return "answer=refused " + InstallSourceAct.error(e);
        }
    }

    /** What the rule may ask of an installer: a system app, INSTALL_PACKAGES, the phone's system key. */
    private static String facts(PackageManager packages, String name) {
        try {
            PackageInfo info = packages.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES);
            return "package=" + name + " answer=read system=" + system(info.applicationInfo)
                    + " updated=" + ((info.applicationInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
                    + " enabled=" + info.applicationInfo.enabled + " holds_install=" + holds(packages, name)
                    + " platform_key=" + (info.signingInfo == null ? "null" : platform(packages, info.signingInfo.getApkContentsSigners()));
        } catch (Exception e) {
            return "package=" + name + " answer=refused " + InstallSourceAct.error(e);
        }
    }

    private static boolean system(ApplicationInfo app) {
        return (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
    }

    private static boolean holds(PackageManager packages, String name) {
        return packages.checkPermission(INSTALL, name) == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean platform(PackageManager packages, Signature[] signers) {
        try {
            Signature[] android = packages.getPackageInfo("android", PackageManager.GET_SIGNING_CERTIFICATES).signingInfo.getApkContentsSigners();
            return signers != null && Arrays.asList(android).containsAll(Arrays.asList(signers));
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
