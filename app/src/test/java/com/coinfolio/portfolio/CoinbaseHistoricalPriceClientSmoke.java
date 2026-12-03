package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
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

/** Standalone offline fixtures using real org.json and intercepted HTTPS connections. */
public final class CoinbaseHistoricalPriceClientSmoke {
    private static final long DAY = HistoricalPriceClient.DAY;
    private static final String PRIVATE_ECHO = "private-provider-body-must-not-be-exposed";
    private static final List<FakeConnection> connections = Collections.synchronizedList(new ArrayList<>());
    private static volatile Responder responder;
    private static volatile CountDownLatch enteredRead;
    private static volatile CountDownLatch firstResponse;
    private static int checks;

    @FunctionalInterface private interface Action { void run() throws Exception; }
    @FunctionalInterface private interface Responder { Reply get(URL url); }

    private static final class Reply {
        final String body;
        int status = 200;
        long contentLength = -1;
        boolean timeout, networkFailure, blocked;
        Reply(String body) { this.body = body; }
    }

    private static void check(boolean condition, String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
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

    private static long at(String day) { return LocalDate.parse(day).toEpochDay() * DAY; }
    private static String iso(long at) { return LocalDate.ofEpochDay(Math.floorDiv(at, DAY)).toString(); }
    private static long today() { return Math.floorDiv(System.currentTimeMillis(), DAY) * DAY; }

    private static String candle(long millis, double close) {
        return "[" + millis / 1000L + ",1,100000,2," + close + ",3]";
    }

    private static String parameter(URL url, String name) {
        for (String pair : url.getQuery().split("&"))
            if (pair.startsWith(name + "=")) return pair.substring(name.length() + 1);
        throw new AssertionError("Missing " + name);
    }

    private static Reply normal(URL url) {
        String path = url.getPath();
        if (path.startsWith("/currencies/")) {
            String base = path.substring("/currencies/".length());
            String name = Map.of("BTC", "Bitcoin", "DOT", "Polkadot", "STRK", "Starknet Token",
                "ETH", "Ethereum").get(base);
            return new Reply("{\"id\":\"" + base + "\",\"name\":\"" + name + "\"}");
        }
        if (!path.endsWith("/candles")) {
            String pair = path.substring("/products/".length());
            return new Reply("{\"id\":\"" + pair + "\",\"base_currency\":\""
                + pair.substring(0, pair.length() - 4) + "\",\"quote_currency\":\"USD\"}");
        }
        long start = at(parameter(url, "start").substring(0, 10));
        long end = at(parameter(url, "end").substring(0, 10));
        // API candles are reverse chronological. Include its end boundary with
        // an intentionally wrong value: it must be discarded for this page.
        StringBuilder rows = new StringBuilder("[").append(candle(end, 99999));
        for (long day = end - DAY; day >= start; day -= DAY)
            rows.append(',').append(candle(day, 10 + Math.floorMod(day / DAY, 1000)));
        return new Reply(rows.append(']').toString());
    }

    private static void reset() {
        connections.clear();
        responder = CoinbaseHistoricalPriceClientSmoke::normal;
        enteredRead = new CountDownLatch(1);
        firstResponse = new CountDownLatch(1);
    }

    private static HistoricalPriceClient.Result fetch(List<String> ids, String start, String end) throws IOException {
        return CoinbaseHistoricalPriceClient.fetchHistory(ids, start, end, null, null);
    }

    /** Runs every check below as one JUnit test (these checks were written as a main program). */
    @org.junit.Test public void allChecks() throws Exception { main(new String[0]); }

    public static void main(String[] args) throws Exception {
        parser();
        FakeHttps.use(url -> {
            FakeConnection connection = new FakeConnection(url, responder.get(url));
            connections.add(connection);
            return connection;
        });
        validation(); identities(); oldHistoryAndPagination(); gaps(); transport(); cancellation();
        System.out.println("PASS: " + checks + " Coinbase Exchange offline checks (real JSON, identity, old-history pagination, UTC candle closes, safe transport, cancellation)");
    }

    private static void parser() throws Exception {
        long day = at("2024-02-29");
        Map<String, Double> parsed = CoinbaseHistoricalPriceClient.parseCandles("[" + candle(day + DAY, 30)
            + "," + candle(day, 20) + "," + candle(day - DAY, 10) + "," + candle(day + DAY / 2, 999) + "]",
            "2024-02-29", "2024-03-01");
        check(parsed.equals(Map.of("2024-02-29", 20.0, "2024-03-01", 30.0)), "close field 4 belongs to same UTC candle date");
        check(new ArrayList<>(parsed.keySet()).equals(List.of("2024-02-29", "2024-03-01")), "reverse API rows sorted by day");
        immutable(parsed::clear, "parsed series");
        check(CoinbaseHistoricalPriceClient.parseCandles("[" + candle(day + DAY / 2, 20) + "]",
            "2024-02-29", "2024-02-29").isEmpty(), "intraday candle cannot become daily close");
        check(CoinbaseHistoricalPriceClient.parseCandles("[" + candle(today(), 20) + "]",
            "2024-02-29", "2024-02-29").isEmpty(), "future or current day outside requested completed bounds ignored");
        check(CoinbaseHistoricalPriceClient.parseCandles("[" + candle(day, 20) + "," + candle(day, 20) + "]",
            "2024-02-29", "2024-02-29").size() == 1, "equal duplicate candles deduplicated");
        rejects(() -> CoinbaseHistoricalPriceClient.parseCandles("[" + candle(day, 20) + "," + candle(day, 21) + "]",
            "2024-02-29", "2024-02-29"), "conflicting duplicate closes");
        String seconds = String.valueOf(day / 1000L);
        for (String invalid : new String[]{"{}", "[null]", "[[" + seconds + ",1,2,1,2]]",
                "[[\"" + seconds + "\",1,2,1,2,3]]", "[[" + seconds + ".1,1,2,1,2,3]]",
                "[[9007199254740992,1,2,1,2,3]]", "[[-1,1,2,1,2,3]]",
                "[[" + seconds + ",\"1\",2,1,2,3]]", "[[" + seconds + ",1,\"2\",1,2,3]]",
                "[[" + seconds + ",1,2,\"1\",2,3]]", "[[" + seconds + ",1,2,1,\"2\",3]]",
                "[[" + seconds + ",1,2,1,2,\"3\"]]", "[[" + seconds + ",0,2,1,2,3]]",
                "[[" + seconds + ",1,2,1,0,3]]", "[[" + seconds + ",1,2,1,2,-1]]",
                "[[" + seconds + ",1,2,1,1e400,3]]", "[[" + seconds + ",2,1,2,2,3]]",
                "[[" + seconds + ",1,2,3,2,3]]", "[[" + seconds + ",1,2,1,3,3]]",
                "[]true", "/*comment*/[]", "[[01,1,2,1,2,3]]", "[[+1,1,2,1,2,3]]", "[[],]"})
            rejects(() -> CoinbaseHistoricalPriceClient.parseCandles(invalid, "2024-02-29", "2024-02-29"), "malformed candle/schema/numeric types");
        check(CoinbaseHistoricalPriceClient.parseCandles("[[" + seconds + ",1,2,1,2,0]]",
            "2024-02-29", "2024-02-29").size() == 1, "zero volume accepted, positive OHLC required");
        StringBuilder tooMany = new StringBuilder("[");
        for (int i = 0; i < 301; i++) { if (i > 0) tooMany.append(','); tooMany.append(candle(day, 20)); }
        tooMany.append(']');
        rejects(() -> CoinbaseHistoricalPriceClient.parseCandles(tooMany.toString(), "2024-02-29", "2024-02-29"), "more than API 300 row bound");
        rejects(() -> CoinbaseHistoricalPriceClient.parseCandles(" ".repeat(HistoricalPriceClient.MAX_BYTES + 1),
            "2024-02-29", "2024-02-29"), "8 MB parser bound");
    }

    private static void validation() throws Exception {
        reset();
        for (String invalid : new String[]{"2023-02-29", "2024-04-31", "1969-12-31", "2024-2-29", ""})
            rejects(() -> fetch(List.of("bitcoin"), invalid, "2024-03-01"), "bad start date");
        rejects(() -> fetch(List.of("bitcoin"), "2024-03-01", "2024-02-29"), "reversed range");
        rejects(() -> fetch(List.of("bitcoin"), iso(today()), iso(today())), "unfinished UTC day");
        rejects(() -> fetch(List.of("bitcoin"), iso(today() - 3661 * DAY), iso(today() - DAY)), "more than 3660 completed days");
        rejects(() -> fetch(null, "2024-02-29", "2024-02-29"), "null IDs");
        rejects(() -> fetch(Collections.nCopies(501, "bitcoin"), "2024-02-29", "2024-02-29"), "more than 500 coins");
        for (String invalid : new String[]{"BTC", "../bitcoin", "bitcoin?key=x", ""})
            rejects(() -> fetch(List.of(invalid), "2024-02-29", "2024-02-29"), "unsafe ID");
        check(connections.isEmpty(), "all input validation before HTTP");
        HistoricalPriceClient.Result unsupported = fetch(List.of("dydx-chain", "tron", "usd-coin", "invented-ton", "polygon-ecosystem-token"),
            "2022-01-01", "2022-01-01");
        check(connections.isEmpty() && unsupported.prices.isEmpty() && unsupported.failures.size() == 5,
            "no ticker guessing or unsupported USD substitution");
        check(unsupported.completed == 5 && unsupported.total == 5, "unsupported coins progress counted explicitly");
    }

    private static void identities() throws Exception {
        for (String badProduct : new String[]{
                "{\"id\":\"STRK-USD\",\"base_currency\":\"STRK\",\"quote_currency\":\"USDT\"}",
                "{\"id\":\"OTHER-USD\",\"base_currency\":\"STRK\",\"quote_currency\":\"USD\"}",
                "{\"id\":\"STRK-USD\",\"base_currency\":\"OTHER\",\"quote_currency\":\"USD\"}"}) {
            reset(); responder = url -> new Reply(badProduct);
            HistoricalPriceClient.Result rejected = fetch(List.of("starknet"), "2024-03-01", "2024-03-01");
            check(rejected.prices.isEmpty() && rejected.failures.containsKey("starknet") && connections.size() == 1,
                "product ID/base and actual USD quote mandatory before candles");
        }
        for (String badCurrency : new String[]{"{\"id\":\"STRK\",\"name\":\"Strike\"}",
                "{\"id\":\"STRIKE\",\"name\":\"Starknet\"}", "{\"id\":\"STRK\",\"name\":123}"}) {
            reset(); responder = url -> url.getPath().startsWith("/currencies/") ? new Reply(badCurrency) : normal(url);
            HistoricalPriceClient.Result rejected = fetch(List.of("starknet"), "2024-03-01", "2024-03-01");
            check(rejected.prices.isEmpty() && rejected.failures.containsKey("starknet") && connections.size() == 2,
                "STRK identity collision rejected before candle request");
        }
        reset(); responder = url -> url.getPath().startsWith("/currencies/")
            ? new Reply("{\"id\":\"STRK\",\"name\":\"  STARKNET   Token  \"}") : normal(url);
        HistoricalPriceClient.Result starknet = fetch(List.of("starknet"), "2024-03-01", "2024-03-02");
        check(starknet.prices.get("starknet").size() == 2 && starknet.failures.isEmpty(),
            "exact normalized allowlisted Starknet Token name accepts 2024 history");
    }

    private static void oldHistoryAndPagination() throws Exception {
        reset(); List<String> progress = new ArrayList<>();
        HistoricalPriceClient.Result result = CoinbaseHistoricalPriceClient.fetchHistory(Arrays.asList("polkadot", "polkadot"),
            "2022-01-01", "2022-12-31", null,
            (done, total, coin, message) -> progress.add(done + "/" + total + ":" + coin));
        Map<String, Double> prices = result.prices.get("polkadot");
        check(prices.size() == 365 && prices.containsKey("2022-01-01") && prices.containsKey("2022-12-31"),
            "old DOT 2022 retained without 365 day clamp");
        check(prices.values().stream().noneMatch(value -> value == 99999.0), "page end boundary never mistaken for requested close");
        check(result.failures.isEmpty() && "coinbase".equals(result.source) && result.fetchedAt > 0, "provider provenance and complete coverage");
        check(result.completed == 1 && result.total == 1 && progress.equals(List.of("1/1:polkadot")), "deduplicated progress");
        immutable(result.prices::clear, "result outer prices");
        immutable(prices::clear, "result inner prices");
        immutable(result.failures::clear, "result failures");
        check(connections.size() == 4, "two identity requests followed by two pages");
        check(connections.get(0).getURL().getPath().equals("/products/DOT-USD")
            && connections.get(1).getURL().getPath().equals("/currencies/DOT"), "product and currency verified before candles");
        for (int i = 0; i < connections.size(); i++) {
            FakeConnection connection = connections.get(i);
            check("api.exchange.coinbase.com".equals(connection.getURL().getHost())
                && "https".equals(connection.getURL().getProtocol()), "fixed HTTPS host for every request");
            check(!connection.getInstanceFollowRedirects() && !connection.getUseCaches()
                && connection.getConnectTimeout() == 12000 && connection.getReadTimeout() == 20000
                && connection.disconnected, "secure bounded transport and disconnect");
            check(connection.getRequestProperty("x-cg-demo-api-key") == null
                && connection.getRequestProperty("Authorization") == null, "keyless provider sends no stored CoinGecko or other credentials");
            if (i > 0) check(connection.openedAt - connections.get(i - 1).finishedAt >= 380_000_000L,
                "400ms spacing includes metadata and page requests");
            if (i > 1) {
                URL url = connection.getURL();
                long start = at(parameter(url, "start").substring(0, 10));
                long end = at(parameter(url, "end").substring(0, 10));
                check("86400".equals(parameter(url, "granularity")) && end - start <= 299 * DAY,
                    "pages at most 299 completed UTC days");
            }
        }
        check(parameter(connections.get(2).getURL(), "end").equals(parameter(connections.get(3).getURL(), "start")),
            "contiguous pages with no skipped boundary date");
        reset();
        HistoricalPriceClient.Result yesterday = fetch(List.of("bitcoin"), iso(today() - DAY), null);
        check(yesterday.prices.get("bitcoin").containsKey(iso(today() - DAY)) && yesterday.failures.isEmpty(),
            "null end means previous completed UTC day");
    }

    private static void gaps() throws Exception {
        reset(); responder = url -> url.getPath().endsWith("/candles")
            ? new Reply("[" + candle(at("2024-03-01"), 10) + "," + candle(at("2024-03-03"), 30) + "]") : normal(url);
        HistoricalPriceClient.Result gaps = fetch(List.of("starknet"), "2024-02-29", "2024-03-03");
        check(gaps.prices.get("starknet").equals(Map.of("2024-03-01", 10.0, "2024-03-03", 30.0)),
            "no fill before listing or internal missing day");
        check(gaps.failures.get("starknet").contains("2/4") && gaps.failures.get("starknet").contains("2024-02-29")
            && gaps.failures.get("starknet").contains("листинг"), "explicit per-coin requested coverage and listing/gap explanation");
        check(gaps.failures.get("starknet").contains("первая пропущенная дата: 2024-02-29; последняя: 2024-03-02"),
            "disjoint gaps described by first and last missing dates, not a false continuous range");
        reset(); responder = url -> url.getPath().endsWith("/candles") ? new Reply("[]") : normal(url);
        HistoricalPriceClient.Result empty = fetch(List.of("polkadot"), "2022-01-01", "2022-01-02");
        check(empty.prices.isEmpty() && empty.failures.get("polkadot").contains("0/2"), "empty old exchange history remains absent with coverage");
    }

    private static void transport() throws Exception {
        reset(); responder = url -> { Reply reply = new Reply(PRIVATE_ECHO); reply.status = 429; return reply; };
        HistoricalPriceClient.Result limited = fetch(List.of("bitcoin", "polkadot", "starknet"), "2024-03-01", "2024-03-01");
        check(connections.size() == 1 && limited.completed == 1 && limited.total == 3 && limited.failures.size() == 3,
            "429 stops whole batch and accounts for remaining coins");
        check(!limited.failures.toString().contains(PRIVATE_ECHO), "HTTP body never shown");
        reset(); responder = url -> {
            if (url.getPath().startsWith("/products/BTC")) { Reply reply = new Reply(PRIVATE_ECHO); reply.status = 404; return reply; }
            return normal(url);
        };
        HistoricalPriceClient.Result missing = fetch(List.of("bitcoin", "polkadot"), "2024-03-01", "2024-03-01");
        check(missing.completed == 2 && missing.prices.containsKey("polkadot") && missing.failures.containsKey("bitcoin")
            && connections.stream().filter(connection -> connection.getURL().getPath().startsWith("/products/BTC")).count() == 1,
            "404 stops coin immediately and allows next coin");
        for (int mode = 0; mode < 7; mode++) {
            reset(); final int fault = mode;
            responder = url -> {
                Reply reply = new Reply(fault == 0 ? "{\"echo\":\"" + PRIVATE_ECHO + "\"}" : PRIVATE_ECHO);
                if (fault == 1) reply.timeout = true;
                if (fault == 2) reply.networkFailure = true;
                if (fault == 3) reply.contentLength = HistoricalPriceClient.MAX_BYTES + 1L;
                if (fault == 4) reply.status = 302;
                if (fault == 5) reply.status = 403;
                if (fault == 6) return url.getPath().endsWith("/candles") ? reply : normal(url);
                return reply;
            };
            HistoricalPriceClient.Result failure = fetch(List.of("bitcoin"), "2024-03-01", "2024-03-01");
            check(failure.prices.isEmpty() && failure.failures.size() == 1 && !failure.failures.toString().contains(PRIVATE_ECHO),
                "safe identity/timeout/network/size/redirect/access/JSON errors " + mode);
            if (mode == 1) check(failure.failures.get("bitcoin").contains("вовремя"), "timeout is per-coin error, not cancellation");
        }
        reset(); responder = url -> {
            Reply reply = normal(url);
            if (url.getPath().endsWith("/candles") && parameter(url, "start").startsWith("2022-10-27")) {
                reply = new Reply(PRIVATE_ECHO); reply.status = 429;
            }
            return reply;
        };
        HistoricalPriceClient.Result partial = fetch(List.of("polkadot", "bitcoin"), "2022-01-01", "2022-12-31");
        check(partial.prices.get("polkadot").size() == 299 && partial.completed == 1 && partial.failures.size() == 2
            && partial.failures.get("polkadot").contains("299/365"), "later rate failure retains verified prior page with explicit incomplete coverage");
    }

    private static void cancellation() throws Exception {
        reset(); HistoricalPriceClient.Cancellation pre = new HistoricalPriceClient.Cancellation(); pre.cancel();
        check(rejects(() -> CoinbaseHistoricalPriceClient.fetchHistory(List.of("bitcoin"), "2024-03-01", "2024-03-01", pre, null),
            "pre-cancel") instanceof InterruptedIOException && connections.isEmpty(), "pre-cancel exits before network");
        reset(); HistoricalPriceClient.Cancellation spacing = new HistoricalPriceClient.Cancellation();
        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try { CoinbaseHistoricalPriceClient.fetchHistory(List.of("bitcoin"), "2024-03-01", "2024-03-01", spacing, null); }
            catch (Throwable failure) { error.set(failure); }
        }, "coinbase-spacing-fixture");
        worker.setDaemon(true); worker.start();
        check(firstResponse.await(2, TimeUnit.SECONDS), "first metadata response reached");
        spacing.cancel(); worker.join(1000);
        check(!worker.isAlive() && error.get() instanceof InterruptedIOException && connections.size() == 1,
            "cancellation wakes metadata spacing before a second request");
        reset(); responder = url -> { Reply reply = normal(url); reply.blocked = true; return reply; };
        HistoricalPriceClient.Cancellation reading = new HistoricalPriceClient.Cancellation(); error.set(null);
        Thread reader = new Thread(() -> {
            try { CoinbaseHistoricalPriceClient.fetchHistory(List.of("bitcoin"), "2024-03-01", "2024-03-01", reading, null); }
            catch (Throwable failure) { error.set(failure); }
        }, "coinbase-read-fixture");
        reader.setDaemon(true); reader.start();
        check(enteredRead.await(2, TimeUnit.SECONDS), "in-flight response read started");
        reading.cancel(); reader.join(1000);
        check(!reader.isAlive() && error.get() instanceof InterruptedIOException && connections.get(0).disconnected,
            "cancellation disconnects blocked request");
        check(!error.get().toString().contains(PRIVATE_ECHO) && error.get().getCause() == null, "cancellation never includes untrusted cause");
    }

    private static final class FakeConnection extends HttpURLConnection {
        final Reply reply;
        final long openedAt = System.nanoTime();
        volatile boolean disconnected;
        volatile long finishedAt;
        FakeConnection(URL url, Reply reply) { super(url); this.reply = reply; }
        @Override public void connect() {}
        @Override public boolean usingProxy() { return false; }
        @Override public synchronized void disconnect() {
            disconnected = true;
            if (finishedAt == 0) finishedAt = System.nanoTime();
            firstResponse.countDown();
            notifyAll();
        }
        @Override public int getResponseCode() throws IOException {
            if (reply.timeout) throw new SocketTimeoutException(PRIVATE_ECHO);
            if (reply.networkFailure) throw new IOException(PRIVATE_ECHO);
            return reply.status;
        }
        @Override public long getContentLengthLong() { return reply.contentLength; }
        @Override public InputStream getInputStream() {
            if (!reply.blocked) return new ByteArrayInputStream(reply.body.getBytes(StandardCharsets.UTF_8));
            return new InputStream() {
                @Override public int read() throws IOException {
                    enteredRead.countDown();
                    synchronized (FakeConnection.this) {
                        while (!disconnected) {
                            try { FakeConnection.this.wait(); }
                            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IOException(PRIVATE_ECHO); }
                        }
                    }
                    throw new IOException(PRIVATE_ECHO);
                }
            };
        }
    }
}
