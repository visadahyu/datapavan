package org.visadahyu.datapavan.identityprobe;

import android.app.Activity;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.telephony.TelephonyManager;
import android.util.Log;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;

/**
 * The identity lab's probe: what an ordinary app is told of the phone's identity, one line per result under the tag
 * DatapavanIdentityProbe, then "lines=N done" with how many came before it, since Android's log may lose one without a
 * word, and the activity finishes. The extra "label" names the run in its first line;
 * the extra "chain" ("true") also logs each attestation certificate as base64 DER in parts, for a reading off the
 * device. Lines:
 *
 * <ul>
 *   <li>{@code start}: package, target SDK, the device's API level and release, READ_PHONE_STATE declared and
 *       granted;</li>
 *   <li>{@code tel ...}: the telephony features, modem counts, each slot's SIM state, and for the type allocation
 *       code ({@code getTypeAllocationCode(slot)}, and the call without a slot), the MEID's manufacturer code, and
 *       the IMEI, MEID, device ID and serial calls, of which an ordinary app should be refused the last four: the
 *       length of what came back, or the exception's class (never a value, never an exception's message);</li>
 *   <li>{@code key ...}: the keystore features, then two throwaway P-256 keys with an attestation challenge, as
 *       Datapavan's hardware check makes them (android/app/.../audit/Collectors.kt), the second with
 *       {@code setDevicePropertiesAttestationIncluded(true)} (Android 12+): the outcome (a failure's classes, the
 *       keystore's numeric code, and {@code km=CANNOT_ATTEST_IDS} when a message names it, never a message), the
 *       chain's subject and issuer as attribute types with their values' lengths (never a value: a factory
 *       intermediate names a serial of the secure hardware), signature algorithms and extension OIDs, whether
 *       Samsung's integrity extension (1.3.6.1.4.1.236.11.3.23.7) is in any certificate and its length, and the
 *       leaf's key description (security levels, challenge, and the tags of each list; the attested brand, device,
 *       product, manufacturer and model, 710 to 712, 716 and 717, in clear, since they name a model; the serial,
 *       IMEI, MEID and second IMEI, 713 to 715 and 723, by length only); the keys are deleted after;</li>
 *   <li>{@code build ...}: Build's identity fields, the fingerprinted partitions against {@code Build.FINGERPRINT};</li>
 *   <li>{@code setting ...}: developer options, USB and wireless debugging as {@code Settings.Global} gives them.</li>
 * </ul>
 */
public class ProbeActivity extends Activity {
    private static final String TAG = "DatapavanIdentityProbe";
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String ATTESTATION_OID = "1.3.6.1.4.1.11129.2.1.17";
    private static final String SAMSUNG_OID = "1.3.6.1.4.1.236.11.3.23.7";

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String label = getIntent().getStringExtra("label");
        boolean chain = "true".equals(getIntent().getStringExtra("chain"));
        new Thread(() -> {
            try {
                start(label == null ? "-" : label);
                telephony();
                keys(chain);
                build();
                settings();
            } catch (Throwable t) {
                line("probe failed " + describe(t));
            }
            line("lines=" + said + " done");
            runOnUiThread(this::finish);
        }).start();
    }

    private void start(String label) throws Exception {
        PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), PackageManager.GET_PERMISSIONS);
        boolean declared = info.requestedPermissions != null
            && Arrays.asList(info.requestedPermissions).contains(android.Manifest.permission.READ_PHONE_STATE);
        boolean granted = checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)
            == PackageManager.PERMISSION_GRANTED;
        line("start label=" + label + " package=" + getPackageName() + " target=" + getApplicationInfo().targetSdkVersion
            + " sdk=" + Build.VERSION.SDK_INT + " release=" + Build.VERSION.RELEASE
            + " read_phone_state_declared=" + declared + " read_phone_state_granted=" + granted);
    }

    // ---- 1. Telephony: the type allocation code against the IMEI ----

    private void telephony() {
        PackageManager pm = getPackageManager();
        line("tel features telephony=" + pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
            + " gsm=" + pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_GSM)
            + " cdma=" + pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CDMA)
            + " radio_access=" + pm.hasSystemFeature("android.hardware.telephony.radio.access")
            + " subscription=" + pm.hasSystemFeature("android.hardware.telephony.subscription"));
        TelephonyManager tm = getSystemService(TelephonyManager.class);
        if (tm == null) {
            line("tel manager null");
            return;
        }
        int active = -1;
        int supported = -1;
        if (Build.VERSION.SDK_INT >= 30) {
            active = tm.getActiveModemCount();
            supported = tm.getSupportedModemCount();
        }
        @SuppressWarnings("deprecation") int phones = tm.getPhoneCount();
        line("tel modems active=" + active + " supported=" + supported + " phone_count=" + phones
            + " phone_type=" + tm.getPhoneType());
        // The type allocation code and the MEID's manufacturer code are the first eight digits of an IMEI and a MEID:
        // logged as those are, by length alone, so that no byte of a phone identifier is logged (ADR 0056, item 1, the
        // TAC check, is not built).
        line("tel tac_default " + secret(tm::getTypeAllocationCode));
        line("tel manufacturer_code_default " + secret(tm::getManufacturerCode));
        int slots = Math.max(Math.max(active, supported), Math.max(phones, 1));
        // One slot past the last, to see what an absent slot answers.
        for (int slot = 0; slot <= slots; slot++) {
            final int s = slot;
            line("tel slot=" + s + " sim_state=" + call(() -> String.valueOf(tm.getSimState(s)))
                + " tac=" + secret(() -> tm.getTypeAllocationCode(s))
                + " manufacturer_code=" + secret(() -> tm.getManufacturerCode(s)));
        }
        // An ordinary app should be refused each of these: what comes back is logged only as present or absent and
        // its length, never the value, so that the log holds no whole identifier even where a call answers.
        line("tel imei_default " + secret(tm::getImei));
        for (int slot = 0; slot < slots; slot++) {
            final int s = slot;
            line("tel imei slot=" + s + " " + secret(() -> tm.getImei(s)));
        }
        line("tel meid_default " + secret(tm::getMeid));
        line("tel device_id " + secret(tm::getDeviceId));
        line("tel serial " + secret(Build::getSerial));
    }

    // ---- 2. Key attestation, with and without the device properties ----

    private void keys(boolean chain) throws Exception {
        StringBuilder features = new StringBuilder("key features");
        for (FeatureInfo f : getPackageManager().getSystemAvailableFeatures()) {
            String n = f.name;
            if (n != null && (n.contains("keystore") || n.contains("attestation") || n.contains("strongbox"))) {
                features.append(' ').append(n).append('=').append(f.version);
            }
        }
        line(features.toString());
        attest("plain", false, chain);
        if (Build.VERSION.SDK_INT >= 31) {
            attest("props", true, chain);
        } else {
            line("key props unavailable sdk=" + Build.VERSION.SDK_INT + " (setDevicePropertiesAttestationIncluded is API 31)");
        }
    }

    private void attest(String name, boolean props, boolean chain) throws Exception {
        String alias = "identity-probe-" + name;
        KeyStore store = KeyStore.getInstance(KEYSTORE);
        store.load(null);
        byte[] challenge = new byte[32];
        new SecureRandom().nextBytes(challenge);
        long began = System.nanoTime();
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE);
            KeyGenParameterSpec.Builder spec = new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setAttestationChallenge(challenge);
            if (props) {
                spec.setDevicePropertiesAttestationIncluded(true);
            }
            generator.initialize(spec.build());
            generator.generateKeyPair();
        } catch (Throwable t) {
            line("key " + name + " generate failed ms=" + ms(began) + " " + describe(t));
            store.deleteEntry(alias);
            return;
        }
        Certificate[] certs = store.getCertificateChain(alias);
        line("key " + name + " generate ok ms=" + ms(began) + " chain=" + (certs == null ? 0 : certs.length));
        try {
            for (int i = 0; certs != null && i < certs.length; i++) {
                X509Certificate c = (X509Certificate) certs[i];
                Set<String> oids = new TreeSet<>();
                if (c.getCriticalExtensionOIDs() != null) oids.addAll(c.getCriticalExtensionOIDs());
                if (c.getNonCriticalExtensionOIDs() != null) oids.addAll(c.getNonCriticalExtensionOIDs());
                line("key " + name + " cert " + i + " subject=" + nameShape(c.getSubjectX500Principal().getEncoded())
                    + " issuer=" + nameShape(c.getIssuerX500Principal().getEncoded()) + " sigalg=" + c.getSigAlgName()
                    + " key=" + c.getPublicKey().getAlgorithm() + " oids=" + String.join(",", oids));
                byte[] samsung = c.getExtensionValue(SAMSUNG_OID);
                line("key " + name + " cert " + i + " samsung_integrity="
                    + (samsung == null ? "absent" : "present len=" + samsung.length));
                if (chain) {
                    String b64 = Base64.getEncoder().encodeToString(c.getEncoded());
                    int parts = (b64.length() + 799) / 800;
                    for (int p = 0; p < parts; p++) {
                        line("key " + name + " chain " + (i + 1) + "/" + certs.length + " part " + (p + 1) + "/" + parts
                            + " " + b64.substring(p * 800, Math.min(b64.length(), (p + 1) * 800)));
                    }
                }
            }
            if (certs != null && certs.length > 0) {
                description(name, (X509Certificate) certs[0], challenge);
            }
        } finally {
            store.deleteEntry(alias);
        }
    }

    /** The leaf's KeyDescription (the attestation extension), with the attested IDs in clear. */
    private void description(String name, X509Certificate leaf, byte[] challenge) {
        byte[] ext = leaf.getExtensionValue(ATTESTATION_OID);
        if (ext == null) {
            line("key " + name + " description absent");
            return;
        }
        try {
            Tlv octets = new Der(ext, 0, ext.length).next();
            Der seq = new Der(ext, octets.start, octets.end).next().in(ext);
            BigInteger attVersion = seq.next().integer(ext);
            int attLevel = seq.next().integer(ext).intValue();
            BigInteger kmVersion = seq.next().integer(ext);
            int kmLevel = seq.next().integer(ext).intValue();
            byte[] gotChallenge = seq.next().bytes(ext);
            byte[] uniqueId = seq.next().bytes(ext);
            line("key " + name + " description attestation_version=" + attVersion + " attestation_level=" + level(attLevel)
                + " keymint_version=" + kmVersion + " keymint_level=" + level(kmLevel)
                + " challenge=" + (Arrays.equals(challenge, gotChallenge) ? "match" : "MISMATCH")
                + " unique_id_len=" + uniqueId.length);
            list(name, "software", seq.next().in(ext), ext);
            list(name, "hardware", seq.next().in(ext), ext);
        } catch (RuntimeException e) {
            line("key " + name + " description unparsed " + describe(e));
        }
    }

    private void list(String name, String which, Der list, byte[] b) {
        List<String> tags = new ArrayList<>();
        StringBuilder values = new StringBuilder();
        while (list.more()) {
            Tlv entry = list.next();
            tags.add(String.valueOf(entry.tag));
            Tlv inner = new Der(b, entry.start, entry.end).next();
            int t = (int) entry.tag;
            if (t == 713 || t == 714 || t == 715 || t == 723) {
                // The phone's own identifiers: their length only, never a byte of them.
                values.append(' ').append(idName(t)).append("_len=").append(inner.end - inner.start);
            } else if (t >= 710 && t <= 717) {
                values.append(' ').append(idName(t)).append("=\"")
                    .append(new String(b, inner.start, inner.end - inner.start, StandardCharsets.UTF_8)).append('"');
            } else if (t == 705 || t == 706 || t == 718 || t == 719) {
                values.append(' ').append(t).append('=').append(inner.integer(b));
            } else if (t == 704) {
                Der rot = inner.in(b);
                byte[] bootKey = rot.next().bytes(b);
                boolean locked = (b[rot.next().start] & 0xff) != 0;
                int state = rot.next().integer(b).intValue();
                boolean zero = true;
                for (byte x : bootKey) zero &= x == 0;
                values.append(" root_of_trust(locked=").append(locked).append(" state=").append(bootState(state))
                    .append(" boot_key_len=").append(bootKey.length).append(" boot_key_zero=").append(zero).append(')');
            }
        }
        line("key " + name + " " + which + " tags=" + String.join(",", tags) + values);
    }

    private static String idName(int tag) {
        switch (tag) {
            case 710: return "brand";
            case 711: return "device";
            case 712: return "product";
            case 713: return "serial";
            case 714: return "imei";
            case 715: return "meid";
            case 716: return "manufacturer";
            case 717: return "model";
            case 723: return "second_imei";
            default: return String.valueOf(tag);
        }
    }

    private static String level(int l) {
        switch (l) {
            case 0: return "software";
            case 1: return "trusted_environment";
            case 2: return "strongbox";
            default: return "unknown_" + l;
        }
    }

    private static String bootState(int s) {
        switch (s) {
            case 0: return "verified";
            case 1: return "self_signed";
            case 2: return "unverified";
            case 3: return "failed";
            default: return "unknown_" + s;
        }
    }

    // ---- 3. Build and the fingerprinted partitions ----

    private void build() {
        line("build fingerprint=" + Build.FINGERPRINT);
        line("build brand=" + Build.BRAND + " device=" + Build.DEVICE + " product=" + Build.PRODUCT
            + " manufacturer=" + Build.MANUFACTURER + " model=\"" + Build.MODEL + "\" board=" + Build.BOARD
            + " hardware=" + Build.HARDWARE + " type=" + Build.TYPE + " tags=" + Build.TAGS
            + " security_patch=" + Build.VERSION.SECURITY_PATCH + " radio=" + Build.getRadioVersion()
            + (Build.VERSION.SDK_INT >= 31 ? " soc=" + Build.SOC_MANUFACTURER + "/" + Build.SOC_MODEL : ""));
        List<Build.Partition> partitions = Build.getFingerprintedPartitions();
        line("build partitions count=" + partitions.size());
        for (Build.Partition p : partitions) {
            line("build partition name=" + p.getName() + " same_as_build=" + Build.FINGERPRINT.equals(p.getFingerprint())
                + " time=" + p.getBuildTimeMillis() + " fingerprint=" + p.getFingerprint());
        }
    }

    // ---- 4. Developer options ----

    private void settings() {
        for (String key : new String[] {Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, Settings.Global.ADB_ENABLED, "adb_wifi_enabled"}) {
            line("setting global " + key + "=" + call(() -> String.valueOf(Settings.Global.getString(getContentResolver(), key))));
        }
    }

    // ---- helpers ----

    /** The lines since the activity's start, all from its one thread. */
    private int said;

    private void line(String s) {
        Log.i(TAG, s);
        said++;
    }

    private static long ms(long began) {
        return (System.nanoTime() - began) / 1_000_000;
    }

    private static String call(Callable<String> c) {
        try {
            String v = c.call();
            return v == null ? "null" : v;
        } catch (Throwable t) {
            return "threw " + describe(t);
        }
    }

    /** For calls that would give a whole identifier: never the value, only whether one came back. */
    private static String secret(Callable<String> c) {
        try {
            String v = c.call();
            return v == null ? "returned null" : v.isEmpty() ? "returned empty" : "returned a value of length " + v.length();
        } catch (Throwable t) {
            return "threw " + describe(t);
        }
    }

    /**
     * Each cause's class, a keystore error's numeric code (API 33), and {@code km=CANNOT_ATTEST_IDS} when a message
     * names KeyMint's code; never a message, which on Android 17 echoes the attestation IDs, the challenge and the
     * package (the lab's EMULATOR.md).
     */
    private static String describe(Throwable t) {
        StringBuilder s = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (s.length() > 0) s.append(" <- ");
            s.append(c.getClass().getName());
            if (Build.VERSION.SDK_INT >= 33 && c instanceof android.security.KeyStoreException) {
                s.append("[numeric=").append(((android.security.KeyStoreException) c).getNumericErrorCode()).append(']');
            }
            String m = c.getMessage();
            if (m != null && m.contains("CANNOT_ATTEST_IDS")) s.append("[km=CANNOT_ATTEST_IDS]");
            if (c.getCause() == c) break;
        }
        return s.toString();
    }

    /**
     * An X.500 name's shape: each attribute's type (its OID) and its value's length, never the value, since a
     * factory-provisioned intermediate's subject names a serial of the unit or its batch (ADR 0040, "The lab
     * record").
     */
    private static String nameShape(byte[] name) {
        List<String> parts = new ArrayList<>();
        try {
            Der rdns = new Der(name, 0, name.length).next().in(name);
            while (rdns.more()) {
                Der set = rdns.next().in(name);
                while (set.more()) {
                    Der atv = set.next().in(name);
                    Tlv type = atv.next();
                    Tlv value = atv.next();
                    parts.add(oid(name, type) + ":len=" + (value.end - value.start));
                }
            }
        } catch (RuntimeException e) {
            return "unparsed";
        }
        return "[" + String.join(",", parts) + "]";
    }

    /** An OBJECT IDENTIFIER's dotted form. */
    private static String oid(byte[] b, Tlv t) {
        StringBuilder s = new StringBuilder();
        long v = 0;
        boolean first = true;
        for (int i = t.start; i < t.end; i++) {
            v = (v << 7) | (b[i] & 0x7f);
            if ((b[i] & 0x80) == 0) {
                if (first) {
                    long top = v < 40 ? 0 : v < 80 ? 1 : 2;
                    s.append(top).append('.').append(v - 40 * top);
                    first = false;
                } else {
                    s.append('.').append(v);
                }
                v = 0;
            }
        }
        return s.toString();
    }

    /** One DER element: its class, tag number and the bounds of its content. */
    private static final class Tlv {
        final int cls;
        final long tag;
        final int start;
        final int end;

        Tlv(int cls, long tag, int start, int end) {
            this.cls = cls;
            this.tag = tag;
            this.start = start;
            this.end = end;
        }

        Der in(byte[] b) {
            return new Der(b, start, end);
        }

        byte[] bytes(byte[] b) {
            return Arrays.copyOfRange(b, start, end);
        }

        BigInteger integer(byte[] b) {
            return new BigInteger(bytes(b));
        }
    }

    /** A reader of DER elements between two offsets. */
    private static final class Der {
        private final byte[] b;
        private int p;
        private final int end;

        Der(byte[] b, int start, int end) {
            this.b = b;
            this.p = start;
            this.end = end;
        }

        boolean more() {
            return p < end;
        }

        Tlv next() {
            int first = b[p++] & 0xff;
            long tag = first & 0x1f;
            if (tag == 0x1f) {
                tag = 0;
                int x;
                do {
                    x = b[p++] & 0xff;
                    tag = (tag << 7) | (x & 0x7f);
                } while ((x & 0x80) != 0);
            }
            int len = b[p++] & 0xff;
            if (len >= 0x80) {
                int n = len & 0x7f;
                len = 0;
                for (int i = 0; i < n; i++) len = (len << 8) | (b[p++] & 0xff);
            }
            if (len < 0 || p + len > end) throw new IllegalArgumentException("DER length out of bounds at " + p);
            Tlv t = new Tlv(first >> 6, tag, p, p + len);
            p += len;
            return t;
        }
    }
}
