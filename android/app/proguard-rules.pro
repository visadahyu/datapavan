# The default optimize rules already keep the names of classes with native methods,
# which the Rust JNI library depends on. Add app-specific rules here only when needed.

# scripts/check-receivers.py --apk finds every call of a registerReceiver method in the release dex inside this one
# method, as many as its source makes, so R8 must neither inline nor rename it (ADR 0049, decision 3; the review of
# 2026-12-02, K-5).
-keep class org.visadahyu.datapavan.safety.SystemBroadcasts {
    public void register(android.content.Context, android.content.BroadcastReceiver, android.content.IntentFilter, boolean);
}
