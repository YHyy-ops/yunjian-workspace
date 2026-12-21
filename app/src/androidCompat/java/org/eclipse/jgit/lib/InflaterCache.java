package org.eclipse.jgit.lib;

import java.util.zip.Inflater;

/**
 * Android-only implementation of the two public methods used by JGit 5.13.
 *
 * Android's InflaterInputStream can end a caller-supplied inflater before
 * closing PackInputStream. At that point the upstream pool's reset() is
 * invalid. Use one inflater per checkout reader and discard it on release.
 * end() is idempotent, including when the Android stream already called it.
 * No file contents are buffered here. Keep JGit's normal streaming limits.
 */
public final class InflaterCache {
    private InflaterCache() {}

    public static Inflater get() {
        return new Inflater();
    }

    public static void release(Inflater inflater) {
        if (inflater != null) inflater.end();
    }
}
