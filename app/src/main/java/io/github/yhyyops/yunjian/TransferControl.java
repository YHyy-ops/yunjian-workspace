package io.github.yhyyops.yunjian;

import java.io.*;
import java.net.*;
import java.util.concurrent.CancellationException;
import org.eclipse.jgit.transport.http.*;

/** One transfer owns its worker and its HTTP connection. Never disconnect another Git operation. */
final class TransferControl {
    private volatile boolean cancelled;
    private Thread worker;
    private HttpURLConnection connection;

    synchronized void start() {
        check();
        worker = Thread.currentThread();
    }

    synchronized void finish() {
        worker = null;
        connection = null;
        if (cancelled) Thread.interrupted(); // cleanup must still be able to use file channels
    }

    boolean cancelled() { return cancelled; }

    void check() {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    synchronized void watch(HttpURLConnection c) {
        check();
        connection = c;
    }

    synchronized void cancel() {
        if (cancelled) return;
        cancelled = true;
        if (worker != null) worker.interrupt();
        HttpURLConnection active = connection;
        if (active != null) {
            // Some Android implementations block in disconnect(). Never wait for them on the UI thread.
            new Thread(() -> {
                try { active.disconnect(); } catch (RuntimeException ignored) {}
            }, "stop-download").start();
        }
    }

    /** Retain JGit's standard HTTP adapter, including its TLS and proxy handling. */
    final HttpConnectionFactory gitHttp = new HttpConnectionFactory() {
        @Override public HttpConnection create(URL url) throws IOException { return create(url, null); }

        @Override public HttpConnection create(URL url, Proxy proxy) throws IOException {
            check();
            HttpURLConnection c = (HttpURLConnection)(proxy == null ? url.openConnection() : url.openConnection(proxy));
            watch(c);
            // JDKHttpConnection's public extension point accepts a URL, not a connection.
            URL tracked = new URL(null, url.toExternalForm(), new URLStreamHandler() {
                @Override protected URLConnection openConnection(URL ignored) { return c; }
            });
            return new JDKHttpConnection(tracked) {
                @Override public int getResponseCode() throws IOException { check(); return super.getResponseCode(); }
                @Override public InputStream getInputStream() throws IOException {
                    check();
                    return new FilterInputStream(super.getInputStream()) {
                        @Override public int read() throws IOException { check(); return super.read(); }
                        @Override public int read(byte[] b, int off, int len) throws IOException {
                            check();
                            return super.read(b, off, len);
                        }
                    };
                }
            };
        }
    };
}
