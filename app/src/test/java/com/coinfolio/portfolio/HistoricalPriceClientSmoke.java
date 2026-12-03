package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Standalone provider fixtures: requires real org.json, never Android's no-op test stub. */
public final class HistoricalPriceClientSmoke {
    private static int checks;
    private static final long DAY = HistoricalPriceClient.DAY;
    private static final String SECRET = "cg-test-private-echo";
    private static final List<FakeConnection> connections = Collections.synchronizedList(new ArrayList<>());
    private static volatile int status = 200;
    private static volatile String response;
    private static volatile boolean blockedRead;
    private static volatile boolean networkFailure;
    private static volatile boolean timeout;
    private static volatile long contentLength = -1;
    private static volatile CountDownLatch enteredRead;

    @FunctionalInterface private interface Action { void run() throws Exception; }
    private static void check(boolean condition, String label) {
        checks++; if (!condition) throw new AssertionError(label);
    }
    private static IOException rejects(Action action, String label) throws Exception {
        checks++;
        try { action.run(); } catch (IOException expected) { return expected; }
        throw new AssertionError("Accepted " + label);
    }
    private static void immutable(Action action, String label) throws Exception {
        checks++;
        try { action.run(); } catch (UnsupportedOperationException expected) { return; }
        throw new AssertionError("Mutable " + label);
    }
    private static String file(String prices) {
        return "{\"version\":1,\"currency\":\"usd\",\"convention\":\"utc-next-midnight\",\"prices\":" + prices + "}";
    }
    private static String series(String value) { return "{\"bitcoin\":{\"2024-02-29\":" + value + "}}"; }
    private static String iso(long at) { return LocalDate.ofEpochDay(Math.floorDiv(at, DAY)).toString(); }
    private static long at(String date) { return LocalDate.parse(date).toEpochDay() * DAY; }
    private static void reset(String body) {
        connections.clear(); response = body; status = 200; blockedRead = false;
        networkFailure = false; timeout = false; contentLength = -1; enteredRead = new CountDownLatch(1);
    }

    /** Runs every check below as one JUnit test (these checks were written as a main program). */
    @org.junit.Test public void allChecks() throws Exception { main(new String[0]); }

    public static void main(String[] args) throws Exception {
        files(); strictSyntax(); limits(); dailyPoints();
        FakeHttps.use(url -> { FakeConnection result = new FakeConnection(url); connections.add(result); return result; });
        transport(); cancellation();
        System.out.println("PASS: " + checks + " historical-price provider checks (real JSON, UTC closes, limits, safe transport, cancellation)");
    }

    private static void files() throws Exception {
        HistoricalPriceClient.Result result = HistoricalPriceClient.parsePriceFile(file(series("12.5")));
        check(result.prices.get("bitcoin").get("2024-02-29") == 12.5, "actual numeric file price");
        check("file".equals(result.source) && result.fetchedAt == 0 && result.failures.isEmpty(), "file provenance");
        check(result.completed == 1 && result.total == 1, "file counts");
        immutable(result.prices::clear, "outer price map");
        immutable(result.prices.get("bitcoin")::clear, "inner price map");
        immutable(result.failures::clear, "failure map");
        for (Field field : HistoricalPriceClient.Result.class.getFields())
            check(Modifier.isFinal(field.getModifiers()), "immutable Result." + field.getName());
        for (String invalid : new String[]{"\"12.5\"", "0", "-1", "true", "null", "1e400", "1.1e30"})
            rejects(() -> HistoricalPriceClient.parsePriceFile(file(series(invalid))), "nonpositive/nonnumeric price " + invalid);
        for (String invalid : new String[]{"2023-02-29", "2024-04-31", "1969-12-31", "2024-2-29", "2024-02-29T00:00:00Z"})
            rejects(() -> HistoricalPriceClient.parsePriceFile(file("{\"bitcoin\":{\"" + invalid + "\":1}}")), "invalid date " + invalid);
        for (String invalid : new String[]{"Bitcoin", "../bitcoin", "bitcoin?x=1", ""})
            rejects(() -> HistoricalPriceClient.parsePriceFile(file("{\"" + invalid + "\":{\"2024-02-29\":1}}")), "unsafe coin ID");
        rejects(() -> HistoricalPriceClient.parsePriceFile("{\"version\":1,\"purchases\":[],\"operations\":[]}"), "ledger JSON");
        rejects(() -> HistoricalPriceClient.parsePriceFile(file("{}")), "empty prices");
        rejects(() -> HistoricalPriceClient.parsePriceFile(file(series("1")).replace("\"version\":1", "\"version\":\"1\"")), "coerced version");
        rejects(() -> HistoricalPriceClient.parsePriceFile(file(series("1")).replace("\"usd\"", "\"eur\"")), "non-USD currency");
        rejects(() -> HistoricalPriceClient.parsePriceFile(file(series("1")).replace("utc-next-midnight", "utc-midnight")), "wrong convention");
        rejects(() -> HistoricalPriceClient.parsePriceFile(file(series("1")).replace("\"prices\":", "\"purchases\":[],\"prices\":")), "ledger fields embedded in price file");
        check(HistoricalPriceClient.parsePriceFile(file(series("1e30"))).prices.get("bitcoin").size() == 1, "bounded max valid price");
    }

    private static void strictSyntax() throws Exception {
        String good = file(series("1"));
        for (String invalid : new String[]{good + "true", "/*comment*/" + good, good.replace("\"version\"", "version"),
                good.replace("\"usd\"", "'usd'"), good.replace("\"version\":1", "\"version\":01"),
                good.replace("\"version\":1", "\"version\":+1"), good.replace("\"version\":1", "\"version\":1."),
                good.replace("\"version\":1", "\"version\":0x1"), good.replace("\"usd\"", "\"u\\u００７３d\""),
                good.substring(0, good.length() - 1) + ",}"})
            rejects(() -> HistoricalPriceClient.parsePriceFile(invalid), "lenient/non-JSON syntax");
        rejects(() -> HistoricalPriceClient.parsePriceFile(" ".repeat(HistoricalPriceClient.MAX_BYTES + 1)), "oversized file");
        rejects(() -> HistoricalPriceClient.parsePriceFile("я".repeat(HistoricalPriceClient.MAX_BYTES / 2 + 1)), "UTF-8 byte bound");
        String deep = file(series("1")).replace("12.5", "1");
        deep = "[".repeat(40) + deep + "]".repeat(40);
        final String tooDeep = deep;
        rejects(() -> HistoricalPriceClient.parsePriceFile(tooDeep), "bounded parser depth");
    }

    private static void limits() throws Exception {
        StringBuilder coins = new StringBuilder("{");
        for (int i = 0; i <= HistoricalPriceClient.MAX_COINS; i++) {
            if (i != 0) coins.append(',');
            coins.append('"').append("coin-").append(i).append("\":{\"2024-02-29\":1}");
        }
        coins.append('}');
        rejects(() -> HistoricalPriceClient.parsePriceFile(file(coins.toString())), "501 coins");
        StringBuilder dates = new StringBuilder("{");
        for (int i = 0; i <= HistoricalPriceClient.MAX_DAYS; i++) {
            if (i != 0) dates.append(',');
            dates.append('"').append(LocalDate.of(2000, 1, 1).plusDays(i)).append("\":1");
        }
        dates.append('}');
        rejects(() -> HistoricalPriceClient.parsePriceFile(file("{\"bitcoin\":" + dates + "}")), "3661 dates per coin");
        String oneSeries = dates.substring(0, dates.lastIndexOf(",")) + "}";
        StringBuilder points = new StringBuilder("{");
        for (int i = 0; i < 55; i++) {
            if (i != 0) points.append(',');
            points.append('"').append("coin-").append(i).append("\":").append(oneSeries);
        }
        points.append('}');
        rejects(() -> HistoricalPriceClient.parsePriceFile(file(points.toString())), "more than 200000 points");
    }

    private static void dailyPoints() throws Exception {
        long midnight = at("2024-03-01");
        Map<String, Double> parsed = HistoricalPriceClient.parseCoinGecko("{\"prices\":[[" + midnight
            + ",10],[" + (midnight + DAY / 2) + ",999],[" + (midnight + DAY) + ",20],["
            + (midnight - DAY) + ",1]]}", "2024-02-29", "2024-03-01");
        check(parsed.equals(Map.of("2024-02-29", 10.0, "2024-03-01", 20.0)), "next exact UTC midnight maps to preceding date only");
        immutable(parsed::clear, "parsed daily points");
        check(HistoricalPriceClient.parseCoinGecko("{\"prices\":[[" + (midnight + 1) + ",10]]}",
            "2024-02-29", "2024-02-29").isEmpty(), "latest intraday point never becomes close");
        check(HistoricalPriceClient.parseCoinGecko("{\"prices\":[[" + midnight + ",10],[" + midnight + ",10]]}",
            "2024-02-29", "2024-02-29").size() == 1, "equal duplicates tolerated");
        for (String invalid : new String[]{"{}", "{\"prices\":{}}", "{\"prices\":[null]}",
                "{\"prices\":[[" + midnight + ",10,12]]}", "{\"prices\":[[\"" + midnight + "\",10]]}",
                "{\"prices\":[[" + midnight + ",\"10\"]]}", "{\"prices\":[[1.1,10]]}",
                "{\"prices\":[[9007199254740992,10]]}", "{\"prices\":[[" + midnight + ",0]]}",
                "{\"prices\":[[" + midnight + ",10],[" + midnight + ",11]]}"})
            rejects(() -> HistoricalPriceClient.parseCoinGecko(invalid, "2024-02-29", "2024-03-01"), "bad API point/schema");
    }

    private static void transport() throws Exception {
        long today = Math.floorDiv(System.currentTimeMillis(), DAY) * DAY;
        String yesterday = iso(today - DAY), oldest = iso(today - 365 * DAY);
        reset("{\"prices\":[[" + (today - 364 * DAY) + ",123],[" + today + ",456],[" + (today - 1234) + ",999]]}");
        List<String> progress = new ArrayList<>();
        HistoricalPriceClient.Result good = HistoricalPriceClient.fetchHistory(Arrays.asList("bitcoin", "bitcoin"),
            iso(today - 366 * DAY), yesterday, SECRET, new HistoricalPriceClient.Cancellation(),
            (completed, total, coin, message) -> progress.add(completed + "/" + total + ":" + coin));
        check(good.completed == 1 && good.total == 1 && progress.equals(Collections.singletonList("1/1:bitcoin")), "deduplicated progress");
        check(good.prices.get("bitcoin").get(oldest) == 123.0 && good.prices.get("bitcoin").get(yesterday) == 456.0,
            "oldest supported ledger date and yesterday accepted");
        check(good.prices.get("bitcoin").size() == 2 && good.failures.get("bitcoin").contains(oldest), "intraday ignored and older ledger dates explicit");
        check("coingecko".equals(good.source) && good.fetchedAt > 0, "network provenance");
        FakeConnection connection = connections.get(0);
        String url = connection.getURL().toString();
        check(url.startsWith("https://api.coingecko.com/api/v3/coins/bitcoin/market_chart/range?vs_currency=usd&"), "fixed HTTPS USD endpoint");
        check(url.contains("from=" + (today - 364 * DAY) / 1000) && url.contains("to=" + (today / 1000 + 1))
            && url.endsWith("&interval=daily"), "rolling safe request timestamp boundaries");
        check(!url.contains(SECRET) && SECRET.equals(connection.getRequestProperty("x-cg-demo-api-key")), "key in header only");
        check(!connection.getInstanceFollowRedirects() && !connection.getUseCaches()
            && connection.getConnectTimeout() == 12000 && connection.getReadTimeout() == 20000 && connection.disconnected,
            "bounded secure transport cleanup");
        reset("{\"prices\":[]}");
        HistoricalPriceClient.Result old = HistoricalPriceClient.fetchHistory(List.of("bitcoin", "ethereum"),
            iso(today - 400 * DAY), iso(today - 366 * DAY), "", null, null);
        check(connections.isEmpty() && old.completed == 2 && old.failures.size() == 2, "fully unsupported old dates make no HTTP calls");
        for (int denied : new int[]{401, 403, 429}) {
            reset(SECRET); status = denied;
            HistoricalPriceClient.Result failure = HistoricalPriceClient.fetchHistory(List.of("bitcoin", "ethereum", "tether"),
                yesterday, yesterday, SECRET, null, null);
            check(connections.size() == 1 && failure.completed == 1 && failure.total == 3 && failure.failures.size() == 3,
                "stop remaining requests on HTTP " + denied);
            check(!failure.failures.toString().contains(SECRET) && failure.prices.isEmpty(), "safe HTTP failure " + denied);
        }
        for (int mode = 0; mode < 4; mode++) {
            reset("{\"prices\":[" + SECRET); networkFailure = mode == 1; timeout = mode == 2;
            contentLength = mode == 3 ? HistoricalPriceClient.MAX_BYTES + 1L : -1;
            HistoricalPriceClient.Result bad = HistoricalPriceClient.fetchHistory(List.of("bitcoin"), yesterday, yesterday, SECRET, null, null);
            check(bad.failures.size() == 1 && bad.prices.isEmpty() && !bad.failures.toString().contains(SECRET), "sanitized malformed/network/timeout/size " + mode);
        }
        reset("{\"prices\":[]}");
        for (String invalidKey : new String[]{"a b", "a\nb", "a\u007fb", "a".repeat(257)})
            rejects(() -> HistoricalPriceClient.fetchHistory(List.of("bitcoin"), yesterday, yesterday, invalidKey, null, null), "bad API key");
        rejects(() -> HistoricalPriceClient.fetchHistory(List.of("bitcoin"), yesterday, iso(today), "", null, null), "unfinished UTC day");
        rejects(() -> HistoricalPriceClient.fetchHistory(List.of("bitcoin"), iso(today - 3661 * DAY), yesterday, "", null, null), "range over 3660 days");
        check(connections.isEmpty(), "validation occurs before transport");
    }

    private static void cancellation() throws Exception {
        long today = Math.floorDiv(System.currentTimeMillis(), DAY) * DAY;
        String yesterday = iso(today - DAY);
        reset("{\"prices\":[[" + today + ",1]]}");
        HistoricalPriceClient.Cancellation cancelled = new HistoricalPriceClient.Cancellation(); cancelled.cancel();
        check(rejects(() -> HistoricalPriceClient.fetchHistory(List.of("bitcoin"), yesterday, yesterday, "", cancelled, null),
            "pre-cancelled load") instanceof InterruptedIOException && connections.isEmpty() && cancelled.isCancelled(), "pre-cancel behavior");
        HistoricalPriceClient.Cancellation spacing = new HistoricalPriceClient.Cancellation();
        CountDownLatch progress = new CountDownLatch(1);
        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try { HistoricalPriceClient.fetchHistory(List.of("bitcoin", "ethereum"), yesterday, yesterday, "", spacing,
                (done, total, coin, message) -> progress.countDown()); }
            catch (Throwable failure) { error.set(failure); }
        }, "historical-spacing-fixture");
        worker.setDaemon(true); worker.start();
        check(progress.await(2, TimeUnit.SECONDS), "first coin reached progress");
        Thread.sleep(50);
        long began = System.nanoTime(); spacing.cancel(); worker.join(1000);
        check(!worker.isAlive() && error.get() instanceof InterruptedIOException && connections.size() == 1
            && System.nanoTime() - began < 1_000_000_000L, "cancel wakes inter-coin spacing without a second request");
        reset("unused"); blockedRead = true;
        HistoricalPriceClient.Cancellation reading = new HistoricalPriceClient.Cancellation(); error.set(null);
        Thread reader = new Thread(() -> {
            try { HistoricalPriceClient.fetchHistory(List.of("bitcoin"), yesterday, yesterday, SECRET, reading, null); }
            catch (Throwable failure) { error.set(failure); }
        }, "historical-read-fixture");
        reader.setDaemon(true); reader.start();
        check(enteredRead.await(2, TimeUnit.SECONDS), "request entered blocking response read");
        reading.cancel(); reader.join(1000);
        check(!reader.isAlive() && error.get() instanceof InterruptedIOException && connections.get(0).disconnected,
            "cancel disconnects in-flight read and exits worker");
        check(!error.get().toString().contains(SECRET) && error.get().getCause() == null, "cancel has no echoed-key cause");
    }

    private static final class FakeConnection extends HttpURLConnection {
        volatile boolean disconnected;
        FakeConnection(URL url) { super(url); }
        @Override public void connect() {}
        @Override public boolean usingProxy() { return false; }
        @Override public synchronized void disconnect() { disconnected = true; notifyAll(); }
        @Override public int getResponseCode() throws IOException {
            if (networkFailure) throw new IOException(SECRET);
            if (timeout) throw new SocketTimeoutException(SECRET);
            return status;
        }
        @Override public long getContentLengthLong() { return contentLength; }
        @Override public InputStream getInputStream() {
            if (!blockedRead) return new ByteArrayInputStream(response.getBytes(StandardCharsets.UTF_8));
            return new InputStream() {
                @Override public int read() throws IOException {
                    enteredRead.countDown();
                    synchronized (FakeConnection.this) {
                        while (!disconnected) {
                            try { FakeConnection.this.wait(); }
                            catch (InterruptedException ignored) { Thread.currentThread().interrupt(); throw new IOException(SECRET); }
                        }
                    }
                    throw new IOException(SECRET);
                }
            };
        }
    }
}
