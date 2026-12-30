# The default optimize rules keep the classes with native methods and those methods' names: the calls
# from Kotlin into the Rust library (Engine.kt). They do not keep the methods the Rust library calls
# back by name through JNI (core/network-jni/src/lib.rs). Until 2026-11-10 R8 renamed them in the release
# build, so its engine could neither protect its sockets, nor name a flow's app, nor write the log; until W9's
# threat model's fixes (K-1) it removed localAllowed and toolRefused, so that on Android 17 every local flow was
# refused and a refusal of the tool's port woke no search. verifyApkRelease (build.gradle.kts) reads every
# callback's name and signature from lib.rs and fails if any is missing from the APK's code.
-keepclassmembers class org.visadahyu.datapavan.network.NetworkVpnService {
    public int ownerUid(int, byte[], int, byte[], int);
    public boolean protectSocket(int, long);
    public void logRecords(byte[]);
    public void statesWanted();
    public java.lang.String resolveEndpoint(java.lang.String);
    public java.lang.String routeOfApp(int);
    public boolean exchange(long, int, java.lang.String, byte[], byte[], byte[]);
    public void dnsChanged();
    public int localAllowed(int);
    public long inUseLeft(int);
    public void toolRefused(boolean);
}
