package io.github.yhyyops.yunjian;

import java.io.File;
import java.util.TimeZone;
import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.storage.file.WindowCacheConfig;
import org.eclipse.jgit.util.FS;
import org.eclipse.jgit.util.SystemReader;

/** No dependency on a host git installation, HOME or system gitconfig. */
final class GitEnvironment extends SystemReader {
    private final File home;

    static synchronized void install(File home) {
        home.mkdirs();
        SystemReader.setInstance(new GitEnvironment(home));
        FS.DETECTED.setUserHome(home);
        FS.DETECTED.setGitSystemConfig(null);
        WindowCacheConfig cache = new WindowCacheConfig();
        cache.setPackedGitLimit(12 * 1024 * 1024);
        cache.setDeltaBaseCacheLimit(4 * 1024 * 1024);
        cache.setStreamFileThreshold(2 * 1024 * 1024);
        cache.install();
    }

    GitEnvironment(File home) { this.home = home; }
    @Override public String getHostname() { return "tablet.local"; }
    @Override public String getenv(String name) { return null; }
    @Override public String getProperty(String name) {
        return "user.home".equals(name) ? home.getAbsolutePath() : System.getProperty(name);
    }
    @Override public FileBasedConfig openUserConfig(Config parent, FS fs) {
        return new FileBasedConfig(parent, new File(home, "user.config"), fs);
    }
    @Override public FileBasedConfig openSystemConfig(Config parent, FS fs) {
        return new FileBasedConfig(parent, new File(home, "system.config"), fs);
    }
    @Override public FileBasedConfig openJGitConfig(Config parent, FS fs) {
        return new FileBasedConfig(parent, new File(home, "jgit.config"), fs);
    }
    @Override public long getCurrentTime() { return System.currentTimeMillis(); }
    @Override public int getTimezone(long when) { return TimeZone.getDefault().getOffset(when) / 60000; }
}
