#!/system/bin/sh
# BH10's install sources (lab/install-sources/run.sh copies this to an emulator and runs it with `su 0`):
#
#   device.sh system   lays the system fixture (system.apk), its permission's allowance and the preinstalled fixture
#                      (preinstalled.apk) beside this script over /system/priv-app and /system/etc/permissions, with an
#                      overlay in memory that the emulator's next boot forgets; the framework finds the apps at its next
#                      start, which run.sh asks for. Prints "laid"
#   device.sh stored   what the package service has stored of the lab's installed app: the attributes of its entries in
#                      packages.xml and in user 0's package-restrictions.xml that tell of its install
HERE=${0%/*}
APP=org.visadahyu.lab.installsource.app
AT=/mnt/install-sources

case "$(getprop ro.kernel.qemu)$(getprop ro.boot.qemu)" in
    *1*) ;;
    *) echo "not an emulator"; exit 2 ;;
esac

case $1 in
    system)
        # In init's mounts, which the framework's processes start from.
        if [ -z "$2" ] && command -v nsenter >/dev/null; then exec nsenter --mount=/proc/1/ns/mnt -- sh "$0" system here; fi
        mkdir -p $AT && mount -t tmpfs -o mode=755 tmpfs $AT || exit 1
        mkdir -p $AT/priv-app/InstallSourceSystem $AT/priv-app/InstallSourcePreinstalled $AT/permissions || exit 1
        cp "$HERE/preinstalled.apk" $AT/priv-app/InstallSourcePreinstalled/InstallSourcePreinstalled.apk || exit 1
        cp "$HERE/system.apk" $AT/priv-app/InstallSourceSystem/InstallSourceSystem.apk || exit 1
        cp "$HERE/privapp-permissions-installsource.xml" $AT/permissions/ || exit 1
        chown -R root:root $AT/priv-app $AT/permissions
        chmod 755 $AT/priv-app $AT/priv-app/InstallSourceSystem $AT/priv-app/InstallSourcePreinstalled $AT/permissions
        chmod 644 $AT/priv-app/*/*.apk $AT/permissions/privapp-permissions-installsource.xml
        chcon -R u:object_r:system_file:s0 $AT/priv-app $AT/permissions || exit 1
        # The permission first: an app under priv-app without its allowance keeps the framework from starting.
        mount -t overlay -o lowerdir=$AT/permissions:/system/etc/permissions overlay /system/etc/permissions || exit 1
        [ -s /system/etc/permissions/privapp-permissions-installsource.xml ] && [ -s /system/etc/permissions/platform.xml ] || exit 1
        mount -t overlay -o lowerdir=$AT/priv-app:/system/priv-app overlay /system/priv-app || exit 1
        [ -s /system/priv-app/InstallSourceSystem/InstallSourceSystem.apk ] && [ "$(ls /system/priv-app | wc -l)" -gt 2 ] || exit 1
        [ -s /system/priv-app/InstallSourcePreinstalled/InstallSourcePreinstalled.apk ] || exit 1
        grep -q ' /system/priv-app overlay ' /proc/1/mounts || exit 1
        echo laid
        ;;
    stored)
        for file in /data/system/packages.xml /data/system/users/0/package-restrictions.xml; do
            # Android's binary XML from 12 on, which its own tool reads.
            if [ "$(head -c 3 $file)" = ABX ]; then abx2xml $file -; else cat $file; fi |
                tr '<' '\n' | grep -F "name=\"$APP\"" | tr ' ' '\n' |
                grep -E '^(installer|installInitiator|installOriginator|installerUid|updateOwner|packageSource|isOrphaned|installInitiatorUninstalled|install-reason)=' |
                tr -d '/>' | while read -r word; do echo "${file##*/} $word"; done
        done
        ;;
    *) echo "usage: device.sh system|stored"; exit 2 ;;
esac
