package com.coinfolio.portfolio;

import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.function.Function;

/**
 * Offline HTTPS for tests. The JVM accepts a URL stream handler factory only once, so it is
 * installed once and each test supplies its own fake connections through {@link #use}.
 */
final class FakeHttps {
    private static volatile Function<URL, URLConnection> handler;
    private static boolean installed;

    private FakeHttps() {}

    static synchronized void use(Function<URL, URLConnection> next) {
        handler = next;
        if (installed) return;
        URL.setURLStreamHandlerFactory(protocol -> "https".equals(protocol) ? new URLStreamHandler() {
            @Override protected URLConnection openConnection(URL url) { return handler.apply(url); }
        } : null);
        installed = true;
    }
}
