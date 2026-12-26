package android.media;

/** A stand-in of Android's for ShapesMicrophoneTest: whether a recording is given silence. */
public final class AudioRecordingConfiguration {
    private final boolean silenced;

    AudioRecordingConfiguration(boolean silenced) {
        this.silenced = silenced;
    }

    public boolean isClientSilenced() {
        return silenced;
    }
}
