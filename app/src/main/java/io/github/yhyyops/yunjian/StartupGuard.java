package io.github.yhyyops.yunjian;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** The OS can terminate the host process inside WebView before any error callback runs.
 *  Keep one empty file outside the repositories until the bundled home screen is mounted.
 *  Access is serialized with the other local I/O on MainActivity's worker. */
final class StartupGuard {
    enum Mode { FULL, SHORTCUT, RECOVERY, NO_STORAGE }
    private final File pending;

    StartupGuard(File directory) {
        pending = directory == null ? null : new File(directory, "web-starting");
    }

    Mode begin(boolean shortcut) {
        if (shortcut) return Mode.SHORTCUT;
        if (pending != null) {
            try { return pending.createNewFile() ? Mode.FULL : Mode.RECOVERY; }
            catch (IOException | SecurityException ignored) {}
        }
        return Mode.NO_STORAGE;
    }

    // Only a ready web interface or an explicit request to retry can clear the marker.
    boolean clear() {
        if (pending == null) return false;
        try {
            Files.deleteIfExists(pending.toPath());
            return true;
        } catch (IOException | SecurityException e) { return false; }
    }
}
