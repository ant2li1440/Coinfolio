package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;

import com.coinfolio.portfolio.domain.*;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Completed-day USD history, separate from current quotes and from ledger JSON.
 * Call on a worker thread. No prices, API keys or portfolio data are persisted.
 */
public final class HistoricalPriceClient {
    public static final long DAY = 86_400_000L;
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    public static final int MAX_COINS = 500;
    public static final int MAX_DAYS = 3660;
    public static final int MAX_POINTS = 200_000;
    private static final long SPACING_MS = 2200L;
    private static final int CONNECT_TIMEOUT_MS = 12_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final String API = "https://api.coingecko.com/api/v3/coins/";
    private static final String INVALID_RESPONSE = "CoinGecko вернул некорректные исторические котировки.";
    private static final String INVALID_FILE =
        "Ожидается отдельный JSON-файл котировок версии 1 в USD с convention utc-next-midnight.";

    private HistoricalPriceClient() {}

    public interface ProgressListener {
        /** Runs on the calling worker thread; UI callers must post to the main thread. */
        public void onProgress(int completed, int total, String coin, String message);
    }

    /** One-shot cancellation; wakes spacing waits and disconnects all active requests. */
    public static final class Cancellation {
        private volatile boolean cancelled;
        private final Set<HttpURLConnection> active = new LinkedHashSet<>();

        public Cancellation() {}

        public void cancel() {
            final List<HttpURLConnection> connections;
            synchronized (this) {
                cancelled = true;
                connections = new ArrayList<>(active);
                notifyAll();
            }
            // Disconnect outside the monitor so a finishing request can detach.
            for (HttpURLConnection connection : connections) connection.disconnect();
        }

        public boolean isCancelled() { return cancelled; }

        public synchronized void attach(HttpURLConnection connection) throws InterruptedIOException {
            check();
            active.add(connection);
        }

        public synchronized void detach(HttpURLConnection connection) { active.remove(connection); }

        public void check() throws InterruptedIOException {
            if (cancelled || Thread.currentThread().isInterrupted()) throw cancelled();
        }

        public synchronized void pause(long millis) throws InterruptedIOException {
            long deadline = System.nanoTime() + millis * 1_000_000L;
            while (true) {
                check();
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) return;
                try {
                    wait(Math.max(1, remaining / 1_000_000L));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw cancelled();
                }
            }
        }
    }

    public static final class Result {
        public final Map<String, Map<String, Double>> prices;
        public final String source;
        /** Epoch milliseconds for fetched history; 0 for a file with no fetch time. */
        public final long fetchedAt;
        public final Map<String, String> failures;
        public final int completed;
        public final int total;

        public Result(Map<String, Map<String, Double>> prices, String source, long fetchedAt,
                Map<String, String> failures, int completed, int total) {
            Map<String, Map<String, Double>> copy = new LinkedHashMap<>();
            for (Map.Entry<String, Map<String, Double>> entry : prices.entrySet())
                copy.put(entry.getKey(), Collections.unmodifiableMap(new LinkedHashMap<>(entry.getValue())));
            this.prices = Collections.unmodifiableMap(copy);
            this.source = source;
            this.fetchedAt = fetchedAt;
            this.failures = Collections.unmodifiableMap(new LinkedHashMap<>(failures));
            this.completed = completed;
            this.total = total;
        }
    }

    /** Imports only the independent prices-file format, never a portfolio/ledger file. */
    public static Result parsePriceFile(String text) throws IOException {
        checkBodySize(text, "Файл котировок должен быть не больше 8 МБ.");
        JSONObject input = object(text, INVALID_FILE);
        Object version = input.opt("version");
        if (!(version instanceof Number) || ((Number) version).doubleValue() != 1
                || !"usd".equals(input.opt("currency"))
                || !"utc-next-midnight".equals(input.opt("convention"))
                || input.length() != 4 || !(input.opt("prices") instanceof JSONObject))
            throw new IOException(INVALID_FILE);
        JSONObject supplied = (JSONObject) input.opt("prices");
        if (supplied.length() > MAX_COINS) throw new IOException("В файле слишком много монет.");
        Map<String, Map<String, Double>> prices = new LinkedHashMap<>();
        int count = 0;
        for (Iterator<String> ids = supplied.keys(); ids.hasNext();) {
            String id = ids.next();
            Object raw = supplied.opt(id);
            if (!Portfolio.validCoinId(id) || !(raw instanceof JSONObject))
                throw new IOException("Некорректный идентификатор или список котировок.");
            JSONObject series = (JSONObject) raw;
            if (series.length() > MAX_DAYS) throw new IOException("В файле слишком много дат одной монеты.");
            count += series.length();
            if (count > MAX_POINTS) throw new IOException("В файле слишком много точек котировок.");
            Map<String, Double> dates = new LinkedHashMap<>();
            for (Iterator<String> keys = series.keys(); keys.hasNext();) {
                String date = keys.next();
                date(date);
                Object price = series.opt(date);
                if (!positive(price)) throw new IOException("Цена в USD должна быть положительным конечным числом.");
                dates.put(date, ((Number) price).doubleValue());
            }
            prices.put(id, dates);
        }
        if (count == 0) throw new IOException("Файл не содержит котировок.");
        return new Result(prices, "file", 0L, Collections.emptyMap(), prices.size(), prices.size());
    }

    /**
     * Requests assets sequentially with cancellable spacing. Only exact 00:00 UTC
     * points price the PRECEDING ledger date. Intraday/latest values remain absent.
     * Access/rate-limit failures stop the batch; other failures remain per-asset.
     */
    public static Result fetchHistory(Collection<String> coinIds, String startDate, String endDate,
            String optionalDemoKey, Cancellation cancel, ProgressListener callback) throws IOException {
        Cancellation token = cancel == null ? new Cancellation() : cancel;
        token.check();
        long today = Math.floorDiv(System.currentTimeMillis(), DAY) * DAY;
        if (endDate == null) endDate = iso(today - DAY);
        long start = date(startDate), end = date(endDate);
        if (end < start || end >= today || (end - start) / DAY >= MAX_DAYS)
            throw new IOException("Выберите завершённые дни в пределах 10 лет.");
        if (coinIds == null || coinIds.size() > MAX_COINS)
            throw new IOException("Некорректный список монет.");
        Set<String> unique = new LinkedHashSet<>();
        for (String id : coinIds) {
            if (!Portfolio.validCoinId(id)) throw new IOException("Некорректный список монет.");
            unique.add(id);
        }
        String key = optionalDemoKey == null ? "" : optionalDemoKey;
        validateKey(key);
        List<String> ids = new ArrayList<>(unique);
        Map<String, Map<String, Double>> prices = new LinkedHashMap<>();
        Map<String, String> failures = new LinkedHashMap<>();
        long minimum = today - 365 * DAY;
        // The oldest supported ledger close is minimum + one day. Keep the
        // request safely inside the service's rolling 365-day timestamp window.
        long from = Math.max(start, minimum + DAY);
        long to = end + DAY + 1000L;
        boolean requested = false;
        int completed = 0;
        for (String id : ids) {
            token.check();
            String message = "";
            boolean stop = false;
            if (end < minimum) {
                message = "Все даты находятся за пределами последних 365 дней Demo API.";
            } else {
                if (requested) token.pause(SPACING_MS);
                requested = true;
                try {
                    String raw = request(id, from, to, key, token);
                    Map<String, Double> series = parseCoinGecko(raw, iso(Math.max(start, minimum)), endDate);
                    token.check();
                    prices.put(id, series);
                    if (series.isEmpty()) message = "Нет точек на 00:00 UTC для выбранного периода.";
                    if (start < minimum) message = join(message,
                        "Даты до " + iso(minimum) + " не загружены: ограничение Demo API.");
                } catch (InterruptedIOException interrupted) {
                    throw interrupted;
                } catch (HistoryRateLimit limited) {
                    message = "Лимит запросов CoinGecko исчерпан. Повторите загрузку позже.";
                    stop = true;
                } catch (ServiceException failure) {
                    message = failure.getMessage();
                    stop = failure.stopBatch;
                } catch (IOException failure) {
                    message = failure.getMessage();
                }
            }
            token.check();
            completed++;
            if (!message.isEmpty()) failures.put(id, message);
            if (callback != null) callback.onProgress(completed, ids.size(), id, message);
            token.check();
            if (stop) {
                for (int index = completed; index < ids.size(); index++)
                    failures.put(ids.get(index), "Не запрошено после ограничения доступа или лимита сервиса.");
                break;
            }
        }
        token.check();
        return new Result(prices, "coingecko", System.currentTimeMillis(), failures, completed, ids.size());
    }

    /** Package-visible parser for offline fixtures; no network or synthetic fallback. */
    public static Map<String, Double> fetchDailyPage(String id, LocalDate from, LocalDate through,
                                                Cancellation cancel) throws IOException {
        long beginning = Math.max(from.toEpochDay()*DAY, System.currentTimeMillis()-365*DAY+60_000);
        long end = Math.min(System.currentTimeMillis(), through.plusDays(1).toEpochDay()*DAY + 1000);
        return parseCoinGecko(request(id, beginning, end, "", cancel),
                from.toString(), through.toString());
    }

    public static Map<Long, Double> fetchHourlyPage(String id, long firstClose, long lastClose,
                                              Cancellation cancel) throws IOException {
        // CoinGecko's raw series uses irregular timestamps. Take the last real quote within
        // each completed UTC hour, with a maximum age of 15 minutes at the hour boundary.
        String raw = request(id, (firstClose-3600)*1000, lastClose*1000, "", cancel, false);
        return parseHourly(raw, firstClose, lastClose);
    }

    public static Map<Long, Double> parseHourly(String raw, long firstClose, long lastClose) throws IOException {
        checkBodySize(raw, "Ответ CoinGecko слишком велик.");
        Object payload = object(raw, INVALID_RESPONSE).opt("prices");
        if (!(payload instanceof JSONArray) || ((JSONArray) payload).length() > 50_000)
            throw new IOException(INVALID_RESPONSE);
        JSONArray rows = (JSONArray) payload;
        Map<Long, Long> observed = new LinkedHashMap<>();
        Map<Long, Double> closes = new LinkedHashMap<>();
        for (int i=0;i<rows.length();i++) {
            Object item=rows.opt(i);
            if (!(item instanceof JSONArray)) throw new IOException(INVALID_RESPONSE);
            JSONArray row=(JSONArray)item;
            Object date=row.opt(0), usd=row.opt(1);
            if (row.length()!=2 || !(date instanceof Number) || !positive(usd))
                throw new IOException(INVALID_RESPONSE);
            double timestamp=((Number)date).doubleValue();
            if (!Double.isFinite(timestamp) || timestamp < 0 || timestamp > 9_007_199_254_740_991d
                    || timestamp != Math.rint(timestamp)) throw new IOException(INVALID_RESPONSE);
            long at=((Number)date).longValue();
            long close=((at+3_599_999)/3_600_000)*3600;
            if (close<firstClose || close>lastClose || close*1000-at>15*60_000) continue;
            long previous=observed.getOrDefault(close,-1L);
            if (previous==at && closes.get(close).doubleValue()!=((Number)usd).doubleValue())
                throw new IOException(INVALID_RESPONSE);
            if (at>previous) {
                observed.put(close,at);closes.put(close,((Number)usd).doubleValue());
            }
        }
        return closes;
    }

    public static Map<String, Double> parseCoinGecko(String raw, String startDate, String endDate) throws IOException {
        long start = date(startDate), end = date(endDate);
        checkBodySize(raw, "Ответ CoinGecko слишком велик.");
        JSONObject payload = object(raw, INVALID_RESPONSE);
        Object rawRows = payload.opt("prices");
        if (!(rawRows instanceof JSONArray) || ((JSONArray) rawRows).length() > 50_000)
            throw new IOException(INVALID_RESPONSE);
        JSONArray rows = (JSONArray) rawRows;
        Map<String, Double> out = new LinkedHashMap<>();
        for (int index = 0; index < rows.length(); index++) {
            Object rawRow = rows.opt(index);
            if (!(rawRow instanceof JSONArray)) throw new IOException(INVALID_RESPONSE);
            JSONArray row = (JSONArray) rawRow;
            Object timestamp = row.opt(0), price = row.opt(1);
            if (row.length() != 2 || !(timestamp instanceof Number) || !positive(price))
                throw new IOException(INVALID_RESPONSE);
            double number = ((Number) timestamp).doubleValue();
            if (!Double.isFinite(number) || number < 0 || number > 9_007_199_254_740_991d
                    || number != Math.rint(number)) throw new IOException(INVALID_RESPONSE);
            long at = ((Number) timestamp).longValue();
            if (at % DAY != 0) continue;
            long ledgerDay = at - DAY;
            if (ledgerDay < start || ledgerDay > end) continue;
            String date = iso(ledgerDay);
            double usd = ((Number) price).doubleValue();
            Double previous = out.put(date, usd);
            if (previous != null && previous.doubleValue() != usd) throw new IOException(INVALID_RESPONSE);
        }
        return Collections.unmodifiableMap(out);
    }

    private static String request(String id, long from, long to, String key, Cancellation token)
            throws IOException {
        return request(id,from,to,key,token,true);
    }

    private static String request(String id,long from,long to,String key,Cancellation token,boolean daily)
            throws IOException {
        HttpURLConnection connection = null;
        try {
            token.check();
            URL url = new URL(API + URLEncoder.encode(id, "UTF-8")
                + "/market_chart/range?vs_currency=usd&from=" + from / 1000L
                + "&to=" + to / 1000L + (daily ? "&interval=daily" : ""));
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("User-Agent", "Coinfolio-Android/1.9");
            // The optional key is sent only to this fixed HTTPS host, only as a header.
            if (!key.isEmpty()) connection.setRequestProperty("x-cg-demo-api-key", key);
            token.attach(connection);
            int status = connection.getResponseCode();
            token.check();
            if (status == 401 || status == 403)
                throw new ServiceException("CoinGecko отказал в доступе (HTTP " + status
                    + "). Введите действующий ключ Demo API; "
                    + "история старше лимита тарифа также может быть недоступна.", true, status);
            if (status == 429)
                throw HistoryRateLimit.from(connection);
            if (status != HttpURLConnection.HTTP_OK)
                throw new ServiceException("CoinGecko временно недоступен (HTTP " + status + ").", false, status);
            if (connection.getContentLengthLong() > MAX_BYTES)
                throw new ServiceException("Ответ CoinGecko слишком велик.", false);
            try (InputStream input = connection.getInputStream();
                    ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while (true) {
                    token.check();
                    count = input.read(buffer);
                    token.check();
                    if (count == -1) break;
                    if (count > MAX_BYTES - output.size())
                        throw new ServiceException("Ответ CoinGecko слишком велик.", false);
                    output.write(buffer, 0, count);
                }
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (InterruptedIOException interrupted) {
            // SocketTimeoutException also extends InterruptedIOException. Only a
            // real token/thread cancellation aborts the whole operation.
            token.check();
            if (interrupted instanceof SocketTimeoutException)
                throw new ServiceException("CoinGecko не ответил вовремя. Повторите загрузку позже.", false);
            throw cancelled();
        } catch (HistoryRateLimit | ServiceException safe) {
            throw safe;
        } catch (IOException untrusted) {
            token.check();
            // Never expose a provider body, JSON excerpt, URL or echoed API key.
            throw new ServiceException("Не удалось соединиться с CoinGecko. Проверьте интернет и повторите.", false);
        } finally {
            if (connection != null) {
                token.detach(connection);
                connection.disconnect();
            }
        }
    }

    private static void validateKey(String key) throws IOException {
        if (key.length() > 256) throw new IOException("Некорректный ключ CoinGecko Demo.");
        for (int index = 0; index < key.length(); index++) {
            char c = key.charAt(index);
            if (Character.isWhitespace(c) || Character.isISOControl(c))
                throw new IOException("Некорректный ключ CoinGecko Demo.");
        }
    }

    private static boolean positive(Object raw) {
        if (!(raw instanceof Number)) return false;
        double price = ((Number) raw).doubleValue();
        return Double.isFinite(price) && price > 0 && price <= 1e30;
    }

    private static long date(String value) throws IOException {
        if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                || value.compareTo("1970-01-01") < 0)
            throw new IOException("Котировки требуют корректную дату ГГГГ-ММ-ДД не раньше 1970 года.");
        try {
            return LocalDate.parse(value).toEpochDay() * DAY;
        } catch (DateTimeException invalid) {
            throw new IOException("Некорректная дата котировки.");
        }
    }

    private static String iso(long at) { return LocalDate.ofEpochDay(Math.floorDiv(at, DAY)).toString(); }

    private static String join(String first, String second) { return first.isEmpty() ? second : first + " " + second; }

    private static InterruptedIOException cancelled() {
        return new InterruptedIOException("Загрузка истории отменена.");
    }

    private static void checkBodySize(String text, String message) throws IOException {
        if (text == null || text.length() > MAX_BYTES || text.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES)
            throw new IOException(message);
    }

    private static JSONObject object(String raw, String message) throws IOException {
        try {
            // Android's org.json is deliberately lenient. Enforce JSON syntax
            // before parsing so imports cannot use comments, coercions or tails.
            new JsonSyntax(raw).validate();
            return new JSONObject(raw);
        } catch (JSONException | IllegalArgumentException invalid) {
            // JSONException can contain response excerpts, including echoed keys.
            throw new IOException(message);
        }
    }

    private static final class ServiceException extends AutomaticHistory.ProviderFailure {
        public final boolean stopBatch;
        public ServiceException(String message, boolean stopBatch) { this(message,stopBatch,0); }
        public ServiceException(String message,boolean stopBatch,int status){
            super(message,status);this.stopBatch=stopBatch;
        }
    }

    /** Small bounded JSON grammar check; values are still parsed by Android org.json. */
    public static final class JsonSyntax {
        private final String text;
        private int at;
        public JsonSyntax(String text) { this.text = text; }
        public void validate() { space(); value(0); space(); if (at != text.length()) invalid(); }
        private void value(int depth) {
            if (depth > 32 || at >= text.length()) invalid();
            char c = text.charAt(at);
            if (c == '{') {
                at++; space(); if (take('}')) return;
                while (true) {
                    string(); space(); expect(':'); space(); value(depth + 1); space();
                    if (take('}')) return; expect(','); space();
                }
            } else if (c == '[') {
                at++; space(); if (take(']')) return;
                while (true) {
                    value(depth + 1); space(); if (take(']')) return; expect(','); space();
                }
            } else if (c == '"') string();
            else if (c == 't') literal("true");
            else if (c == 'f') literal("false");
            else if (c == 'n') literal("null");
            else number();
        }
        private void string() {
            expect('"');
            while (at < text.length()) {
                char c = text.charAt(at++);
                if (c == '"') return;
                if (c < 0x20) invalid();
                if (c == '\\') {
                    if (at >= text.length()) invalid();
                    char escape = text.charAt(at++);
                    if (escape == 'u') {
                        for (int index = 0; index < 4; index++) {
                            if (at >= text.length()) invalid();
                            char hex = text.charAt(at++);
                            if (!(hex >= '0' && hex <= '9') && !(hex >= 'a' && hex <= 'f')
                                    && !(hex >= 'A' && hex <= 'F')) invalid();
                        }
                    } else if ("\"\\/bfnrt".indexOf(escape) < 0) invalid();
                }
            }
            invalid();
        }
        private void number() {
            take('-');
            if (!take('0')) digits();
            if (take('.')) digits();
            if (take('e') || take('E')) { if (!take('+')) take('-'); digits(); }
        }
        private void digits() {
            int first = at;
            while (at < text.length() && text.charAt(at) >= '0' && text.charAt(at) <= '9') at++;
            if (first == at) invalid();
        }
        private void literal(String value) {
            if (!text.startsWith(value, at)) invalid();
            at += value.length();
        }
        private void space() {
            while (at < text.length() && " \t\r\n".indexOf(text.charAt(at)) >= 0) at++;
        }
        private boolean take(char c) {
            if (at < text.length() && text.charAt(at) == c) { at++; return true; }
            return false;
        }
        private void expect(char c) { if (!take(c)) invalid(); }
        private void invalid() { throw new IllegalArgumentException("Invalid JSON"); }
    }
}
