# SPDX-License-Identifier: Apache-2.0
"""Tests of the lane-2 gate (audit-T-plan C2, C3): every grade and all four match types, on toy inputs; and, where the
SDK's build tools and the dex_classes example are present, on the project's own fixture APK, whose inert class is
named like Pawns's package."""
import os
import shutil
import sys
import tempfile
import unittest
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import lane2  # noqa: E402

TABLE = [("relay", "class", "com.relay.Peer"), ("relay", "class-prefix", "com.relay.sdk."),
         ("relay", "manifest-component", "com.relay.sdk.PeerService"), ("relay", "native-lib", "librelay.so")]
XMLTREE = """N: android=http://schemas.android.com/apk/res/android (line=2)
  E: manifest (line=2)
    A: package="org.example" (Raw: "org.example")
      E: application (line=5)
          E: service (line=6)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.relay.sdk.PeerService" (Raw: "x")
              E: intent-filter (line=7)
                  E: action (line=8)
                    A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.net.VpnService"
          E: activity (line=9)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)=".Main" (Raw: ".Main")
          E: receiver (line=10)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="Boot" (Raw: "Boot")
"""


def put(path, text, mode="w"):
    with open(path, mode, encoding="utf-8") as f:
        f.write(text)


def get(path, mode="r"):
    with open(path, mode, **({} if "b" in mode else {"encoding": "utf-8"})) as f:
        return f.read()



class Gate(unittest.TestCase):
    def test_each_match_type(self):
        self.assertEqual(lane2.match(TABLE, ["com.relay.Peer"], [], []), [TABLE[0]])
        self.assertEqual(lane2.match(TABLE, ["com.relay.sdk.internal.X"], [], []), [TABLE[1]])
        self.assertEqual(lane2.match(TABLE, [], ["com.relay.sdk.PeerService"], []), [TABLE[2]])
        self.assertEqual(lane2.match(TABLE, [], [], ["librelay.so"]), [TABLE[3]])
        self.assertEqual(lane2.match(TABLE, ["com.relayx.Y", "com.relay.PeerX"], ["Other"], ["libother.so"]), [])

    def test_every_grade_of_every_traffic_sharing_sdk(self):
        rows = lane2.signatures("traffic-sharing")
        self.assertEqual({r[0] for r in rows}, {"pawns", "bright", "massive", "honeygain", "repocket"})
        # Bright's and Honeygain's rows are grade 4, which the phone's matcher leaves out; the gate keeps them.
        self.assertIn(("bright", "class-prefix", "brdat.sdk."), rows)
        self.assertIn(("honeygain", "class-prefix", "com.honeygain.hgsdk."), rows)
        self.assertIn(("pawns", "native-lib", "libpawns_ndk.so"), rows)
        self.assertFalse({r[0] for r in rows} & {"cobrowse", "teamviewer-screen"})

    def test_unknown_match_type_fails(self):
        with tempfile.TemporaryDirectory() as d:
            sdks, sigs = os.path.join(d, "sdks.tsv"), os.path.join(d, "signatures.tsv")
            put(sdks, "x\tX\tV\ttraffic-sharing\t\t\t-\n")
            put(sigs, "x\tdex-string\tfoo\thigh\t1\n")
            with self.assertRaises(ValueError):
                lane2.signatures("traffic-sharing", sdks, sigs)

    def test_manifest_components(self):
        self.assertEqual(lane2.manifest_components(XMLTREE),
                         ["com.relay.sdk.PeerService", "org.example.Boot", "org.example.Main"])

    def test_native_libraries_and_queue(self):
        with tempfile.TemporaryDirectory() as d:
            apk = os.path.join(d, "a.apk")
            with zipfile.ZipFile(apk, "w") as z:
                z.writestr("lib/arm64-v8a/librelay.so", b"x")
                z.writestr("assets/lib/notthis.so", b"x")
                z.writestr("classes.dex", b"dex")
            self.assertEqual(lane2.native_libraries(apk), ["librelay.so"])
            self.assertEqual([os.path.basename(p) for p in lane2.extract_dex(apk, os.path.join(d, "dex"))], ["classes.dex"])
            queue = os.path.join(d, "lane-2", "queue", "real-apps.tsv")
            lane2.queue_line(queue, "2026-11-28", "org.example", 7, "pawns")
            self.assertEqual(get(queue), "2026-11-28\torg.example\t7\tpawns\n")
            lane2.queue_line(queue, "2026-11-28", "org.other", 3, ["pawns", "bright", "pawns"])
            self.assertEqual(get(queue).splitlines()[1], "2026-11-28\torg.other\t3\tbright,pawns")
            self.assertEqual(lane2.queued(queue), {"org.example", "org.other"})

    def test_a_corrupt_manifest_is_unreadable(self):
        # The review's R12: a manifest aapt2 cannot dump is reported, so that the caller stops the app at lane 2.
        try:
            lane2.aapt2_path()
        except FileNotFoundError:
            self.skipTest("needs the Android SDK's aapt2")
        from unittest import mock
        with tempfile.TemporaryDirectory() as d:
            apk = os.path.join(d, "base.apk")
            with zipfile.ZipFile(apk, "w") as z:
                z.writestr("AndroidManifest.xml", b"\x03\x00\x08\x00not a binary manifest")
                z.writestr("lib/arm64-v8a/libother.so", b"x")
            with mock.patch.object(lane2, "dex_classes_path", lambda build=True: "/bin/false"):
                classes, components, libraries, unreadable = lane2.read_apks([apk], os.path.join(d, "work"))
        self.assertEqual((unreadable, components, libraries), ([apk], set(), {"libother.so"}))

    FIXTURE = os.path.join(lane2.ROOT, "build", "fixture", "fixture.apk")

    @unittest.skipUnless(os.access(lane2.DEX_CLASSES, os.X_OK) and os.path.exists(FIXTURE) and shutil.which("unzip"),
                         "needs core's dex_classes example and scripts/fixture-app/build.sh's APK, both built already")
    def test_the_fixture_apk(self):
        apk = self.FIXTURE
        with tempfile.TemporaryDirectory() as d:
            classes, components, libraries, unreadable = lane2.read_apks([apk], d)
        self.assertEqual(unreadable, [])
        self.assertIn("org.visadahyu.datapavan.fixture.FixtureVpnService", components)
        self.assertEqual(lane2.match(lane2.signatures("traffic-sharing"), classes, components, libraries),
                         [("pawns", "class-prefix", "com.pawns.sdk.")])


if __name__ == "__main__":
    unittest.main()
