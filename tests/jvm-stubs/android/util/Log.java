package android.util;

/** JVM-only adapter for transport warning logs; never included in the Android app. */
public final class Log {
    private Log() {}
    public static int w(String tag, String message) {
        System.err.println(tag + ": " + message);
        return 0;
    }
}
