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
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Optional keyless Coinbase Exchange USD daily candles. A candle's close is the
 * last traded price within THAT UTC day, rather than CoinGecko's next-midnight
 * point. Missing candles are never replaced with quotes or interpolated values.
 * Call on a worker thread; no key, ledger data or prices are read from storage.
 */
public final class CoinbaseHistoricalPriceClient {
    private static final long DAY = HistoricalPriceClient.DAY;
    private static final long DAY_SECONDS = DAY / 1000L;
    private static final int PAGE_DAYS = 299;
    private static final long SPACING_MS = 400L;
    private static final String API = "https://api.exchange.coinbase.com";
    private static final String INVALID_RESPONSE = "Coinbase Exchange вернул некорректные исторические котировки.";
    private static final String INVALID_IDENTITY =
        "Coinbase Exchange: идентичность монеты или пары USD не подтверждена; котировки не загружены.";
    private static final Map<String, Asset> ASSETS = assets();

    private CoinbaseHistoricalPriceClient() {}

    private static final class Asset {
        public final String base;
        public final Set<String> names;
        public Asset(String base, String... names) {
            this.base = base;
            Set<String> allowed = new LinkedHashSet<>();
            for (String name : names) allowed.add(normalizeName(name));
            this.names = Collections.unmodifiableSet(allowed);
        }
        public String pair() { return base + "-USD"; }
    }

    private static Map<String, Asset> assets() {
        Map<String, Asset> out = new LinkedHashMap<>();
        // These are CoinGecko IDs, never symbols entered by the user. Metadata
        // must independently confirm both the pair and the currency identity.
        out.put("bitcoin", new Asset("BTC", "Bitcoin"));
        out.put("polkadot", new Asset("DOT", "Polkadot"));
        out.put("starknet", new Asset("STRK", "Starknet", "Starknet Token"));
        out.put("ethereum", new Asset("ETH", "Ethereum", "Ether"));
        out.put("solana", new Asset("SOL", "Solana"));
        out.put("cardano", new Asset("ADA", "Cardano"));
        out.put("dogecoin", new Asset("DOGE", "Dogecoin"));
        out.put("chainlink", new Asset("LINK", "Chainlink"));
        out.put("avalanche-2", new Asset("AVAX", "Avalanche"));
        out.put("ripple", new Asset("XRP", "XRP"));
        out.put("litecoin", new Asset("LTC", "Litecoin"));
        out.put("uniswap", new Asset("UNI", "Uniswap"));
        out.put("near", new Asset("NEAR", "NEAR Protocol"));
        out.put("aptos", new Asset("APT", "Aptos"));
        out.put("sui", new Asset("SUI", "Sui"));
        out.put("the-open-network", new Asset("TON", "Toncoin"));
        out.put("binancecoin", new Asset("BNB", "BNB"));
        out.put("shiba-inu", new Asset("SHIB", "Shiba Inu"));
        out.put("tether", new Asset("USDT", "Tether"));
        out.put("stellar", new Asset("XLM", "Stellar"));
        out.put("cosmos", new Asset("ATOM", "Cosmos"));
        out.put("algorand", new Asset("ALGO", "Algorand"));
        out.put("hedera-hashgraph", new Asset("HBAR", "Hedera", "Hedera Hashgraph"));
        out.put("ethereum-classic", new Asset("ETC", "Ether Classic", "Ethereum Classic"));
        out.put("filecoin", new Asset("FIL", "Filecoin"));
        out.put("internet-computer", new Asset("ICP", "Internet Computer"));
        out.put("optimism", new Asset("OP", "Optimism"));
        out.put("arbitrum", new Asset("ARB", "Arbitrum"));
        out.put("aave", new Asset("AAVE", "Aave"));
        out.put("pepe", new Asset("PEPE", "Pepe"));
        out.put("sei-network", new Asset("SEI", "Sei"));
        out.put("injective-protocol", new Asset("INJ", "Injective Protocol", "Injective"));
        return Collections.unmodifiableMap(out);
    }

    public static boolean hasMapping(String id) { return ASSETS.containsKey(id); }

    public static final class HistorySession {
        private final Requests requests;
        private final Set<String> verified = new LinkedHashSet<>();
        public HistorySession(HistoricalPriceClient.Cancellation cancel) { requests = new Requests(cancel); }
        private Asset verify(String id) throws IOException {
            Asset asset = ASSETS.get(id);
            if (asset == null) throw new IOException(INVALID_IDENTITY);
            if (!verified.contains(id)) {
                validateProduct(requests.get("/products/" + asset.pair()), asset);
                validateCurrency(requests.get("/currencies/" + asset.base), asset);
                verified.add(id);
            }
            return asset;
        }
        public Map<String, Double> daily(String id, LocalDate from, LocalDate through) throws IOException {
            Asset asset = verify(id);
            String raw = requests.get("/products/" + asset.pair() + "/candles?granularity=86400"
                    + "&start=" + from + "T00:00:00Z&end=" + through.plusDays(1) + "T00:00:00Z");
            return parseCandles(raw, from.toString(), through.toString());
        }
        public Map<Long, Double> hourly(String id, long firstClose, long lastClose) throws IOException {
            Asset asset = verify(id);
            long start = firstClose-3600;
            String raw = requests.get("/products/" + asset.pair() + "/candles?granularity=3600"
                    + "&start=" + java.time.Instant.ofEpochSecond(start)
                    + "&end=" + java.time.Instant.ofEpochSecond(lastClose));
            Map<Long, Double> result = new LinkedHashMap<>();
            parseCloses(raw,start,lastClose-3600,3600).forEach((open,price)->result.put(open+3600,price));
            return result;
        }
    }

    /** Inclusive completed UTC days; null end means yesterday in UTC. */
    public static HistoricalPriceClient.Result fetchHistory(Collection<String> coinIds,
            String startDate, String endDate, HistoricalPriceClient.Cancellation cancel,
            HistoricalPriceClient.ProgressListener callback) throws IOException {
        HistoricalPriceClient.Cancellation token = cancel == null
            ? new HistoricalPriceClient.Cancellation() : cancel;
        token.check();
        long today = Math.floorDiv(System.currentTimeMillis(), DAY) * DAY;
        if (endDate == null) endDate = iso(today - DAY);
        long start = date(startDate), end = date(endDate);
        if (end < start || end >= today || (end - start) / DAY >= HistoricalPriceClient.MAX_DAYS)
            throw new IOException("Выберите завершённые дни в пределах 10 лет.");
        if (coinIds == null || coinIds.size() > HistoricalPriceClient.MAX_COINS)
            throw new IOException("Некорректный список монет.");
        Set<String> unique = new LinkedHashSet<>();
        for (String id : coinIds) {
            if (!Portfolio.validCoinId(id)) throw new IOException("Некорректный список монет.");
            unique.add(id);
        }
        List<String> ids = new ArrayList<>(unique);
        Map<String, Map<String, Double>> prices = new LinkedHashMap<>();
        Map<String, String> failures = new LinkedHashMap<>();
        Requests requests = new Requests(token);
        int completed = 0, points = 0;
        for (String id : ids) {
            token.check();
            Map<String, Double> series = new LinkedHashMap<>();
            String message = "";
            boolean stop = false;
            Asset asset = ASSETS.get(id);
            if (asset == null) {
                message = "Coinbase Exchange: для этой монеты нет проверенного соответствия паре USD; "
                    + "выберите другой источник.";
            } else {
                try {
                    validateProduct(requests.get("/products/" + asset.pair()), asset);
                    validateCurrency(requests.get("/currencies/" + asset.base), asset);
                    for (long from = start; from <= end;) {
                        token.check();
                        // At most 299 completed days. The API may include an end
                        // boundary candle or earlier rows; accept page bounds only.
                        long through = Math.min(end, from + (PAGE_DAYS - 1L) * DAY);
                        String raw = requests.get("/products/" + asset.pair()
                            + "/candles?granularity=86400&start=" + iso(from) + "T00:00:00Z"
                            + "&end=" + iso(through + DAY) + "T00:00:00Z");
                        Map<String, Double> page = parseCandles(raw, iso(from), iso(through));
                        token.check();
                        if (points + series.size() + page.size() > HistoricalPriceClient.MAX_POINTS)
                            throw new ServiceException(
                                "Достигнут предел 200 000 точек котировок. Сократите период или список монет.", true);
                        series.putAll(page);
                        from = through + DAY;
                    }
                } catch (InterruptedIOException interrupted) {
                    throw interrupted;
                } catch (HistoryRateLimit limited) {
                    message = "Лимит запросов Coinbase Exchange исчерпан. Повторите загрузку позже.";
                    stop = true;
                } catch (ServiceException failure) {
                    message = failure.getMessage();
                    stop = failure.stopBatch;
                } catch (IOException failure) {
                    // Parsers only emit fixed, local messages, never JSON bodies.
                    message = failure.getMessage();
                }
                if (!series.isEmpty()) prices.put(id, series);
                message = join(message, coverage(series, start, end));
            }
            token.check();
            points += series.size();
            completed++;
            if (!message.isEmpty()) failures.put(id, message);
            if (callback != null) callback.onProgress(completed, ids.size(), id, message);
            token.check();
            if (stop) {
                for (int index = completed; index < ids.size(); index++)
                    failures.put(ids.get(index),
                        "Не запрошено после ограничения запросов Coinbase Exchange или предела числа точек.");
                break;
            }
        }
        token.check();
        return new HistoricalPriceClient.Result(prices, "coinbase", System.currentTimeMillis(),
            failures, completed, ids.size());
    }

    /** Real JSON fixtures use the same strict parser as network responses. */
    public static Map<String, Double> parseCandles(String raw, String startDate, String endDate) throws IOException {
        long start = date(startDate) / 1000, end = date(endDate) / 1000;
        Map<String, Double> out = new LinkedHashMap<>();
        parseCloses(raw,start,end,DAY_SECONDS).forEach((time,price)->out.put(iso(time*1000),price));
        return Collections.unmodifiableMap(out);
    }

    private static Map<Long, Double> parseCloses(String raw,long start,long end,long step) throws IOException {
        checkBodySize(raw);
        try {
            new HistoricalPriceClient.JsonSyntax(raw).validate();
            JSONArray rows = new JSONArray(raw);
            if (rows.length() > 300) throw new IOException(INVALID_RESPONSE);
            Map<Long, Double> out = new TreeMap<>();
            for (int index = 0; index < rows.length(); index++) {
                Object supplied = rows.opt(index);
                if (!(supplied instanceof JSONArray)) throw new IOException(INVALID_RESPONSE);
                JSONArray row = (JSONArray) supplied;
                if (row.length() != 6 || !integerTime(row.opt(0))
                        || !positive(row.opt(1)) || !positive(row.opt(2))
                        || !positive(row.opt(3)) || !positive(row.opt(4))
                        || !nonnegative(row.opt(5))) throw new IOException(INVALID_RESPONSE);
                long seconds = ((Number) row.opt(0)).longValue();
                double low = ((Number) row.opt(1)).doubleValue();
                double high = ((Number) row.opt(2)).doubleValue();
                double open = ((Number) row.opt(3)).doubleValue();
                double close = ((Number) row.opt(4)).doubleValue();
                if (low > high || open < low || open > high || close < low || close > high)
                    throw new IOException(INVALID_RESPONSE);
                if (seconds % step != 0 || seconds < start || seconds > end) continue;
                Double previous = out.put(seconds, close);
                if (previous != null && previous.doubleValue() != close) throw new IOException(INVALID_RESPONSE);
            }
            return Collections.unmodifiableMap(new LinkedHashMap<>(out));
        } catch (JSONException | IllegalArgumentException invalid) {
            throw new IOException(INVALID_RESPONSE);
        }
    }

    private static void validateProduct(String raw, Asset asset) throws IOException {
        JSONObject product = object(raw);
        if (!asset.pair().equals(product.opt("id"))
                || !asset.base.equals(product.opt("base_currency"))
                || !"USD".equals(product.opt("quote_currency"))) throw new IOException(INVALID_IDENTITY);
    }

    private static void validateCurrency(String raw, Asset asset) throws IOException {
        JSONObject currency = object(raw);
        Object name = currency.opt("name");
        if (!asset.base.equals(currency.opt("id")) || !(name instanceof String)
                || !asset.names.contains(normalizeName((String) name))) throw new IOException(INVALID_IDENTITY);
    }

    private static String normalizeName(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static JSONObject object(String raw) throws IOException {
        checkBodySize(raw);
        try {
            new HistoricalPriceClient.JsonSyntax(raw).validate();
            return new JSONObject(raw);
        } catch (JSONException | IllegalArgumentException invalid) {
            throw new IOException(INVALID_RESPONSE);
        }
    }

    private static String coverage(Map<String, Double> series, long start, long end) {
        int expected = (int) ((end - start) / DAY) + 1;
        if (series.size() == expected) return "";
        String firstMissing = null, lastMissing = null;
        for (long at = start; at <= end; at += DAY) {
            String day = iso(at);
            if (!series.containsKey(day)) {
                if (firstMissing == null) firstMissing = day;
                lastMissing = day;
            }
        }
        return "Охват Coinbase Exchange: " + series.size() + "/" + expected + " дней за "
            + iso(start) + "—" + iso(end) + "; нет свечей за " + (expected - series.size())
            + " дн. (первая пропущенная дата: " + firstMissing + "; последняя: " + lastMissing
            + "). Возможны поздний листинг, дни без сделок или пробелы источника; пропуски не заполняются.";
    }

    private static final class Requests {
        public final HistoricalPriceClient.Cancellation token;
        public boolean requested;
        public Requests(HistoricalPriceClient.Cancellation token) { this.token = token; }

        public String get(String path) throws IOException {
            token.check();
            if (requested) token.pause(SPACING_MS);
            requested = true;
            HttpURLConnection connection = null;
            try {
                token.check();
                // Every path is constructed from the fixed allowlist and dates.
                connection = (HttpURLConnection) new URL(API + path).openConnection();
                connection.setConnectTimeout(12_000);
                connection.setReadTimeout(20_000);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setRequestMethod("GET");
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("User-Agent", "Coinfolio-Android/1.10");
                token.attach(connection);
                int status = connection.getResponseCode();
                token.check();
                if (status == 429)
                    throw HistoryRateLimit.from(connection);
                if (status == 404)
                    throw new ServiceException(
                        "Coinbase Exchange: торговая пара или валюта недоступна (HTTP 404).", false, status);
                if (status != HttpURLConnection.HTTP_OK)
                    throw new ServiceException(
                        "Coinbase Exchange временно недоступен (HTTP " + status + ").", false, status);
                if (connection.getContentLengthLong() > HistoricalPriceClient.MAX_BYTES)
                    throw new ServiceException("Ответ Coinbase Exchange слишком велик.", false);
                try (InputStream input = connection.getInputStream();
                        ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    while (true) {
                        token.check();
                        int count = input.read(buffer);
                        token.check();
                        if (count == -1) break;
                        if (count > HistoricalPriceClient.MAX_BYTES - output.size())
                            throw new ServiceException("Ответ Coinbase Exchange слишком велик.", false);
                        output.write(buffer, 0, count);
                    }
                    return new String(output.toByteArray(), StandardCharsets.UTF_8);
                }
            } catch (InterruptedIOException interrupted) {
                token.check();
                if (interrupted instanceof SocketTimeoutException)
                    throw new ServiceException(
                        "Coinbase Exchange не ответил вовремя. Повторите загрузку позже.", false);
                throw new InterruptedIOException("Загрузка истории отменена.");
            } catch (HistoryRateLimit | ServiceException safe) {
                throw safe;
            } catch (IOException untrusted) {
                token.check();
                throw new ServiceException(
                    "Не удалось соединиться с Coinbase Exchange. Проверьте интернет и повторите.", false);
            } finally {
                if (connection != null) {
                    token.detach(connection);
                    connection.disconnect();
                }
            }
        }
    }

    private static boolean positive(Object raw) {
        return raw instanceof Number && Double.isFinite(((Number) raw).doubleValue())
            && ((Number) raw).doubleValue() > 0;
    }

    private static boolean nonnegative(Object raw) {
        return raw instanceof Number && Double.isFinite(((Number) raw).doubleValue())
            && ((Number) raw).doubleValue() >= 0;
    }

    private static boolean integerTime(Object raw) {
        if (!(raw instanceof Number)) return false;
        double value = ((Number) raw).doubleValue();
        return Double.isFinite(value) && value >= 0 && value <= 9_007_199_254_740_991d
            && value == Math.rint(value);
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

    private static String join(String first, String second) {
        if (first.isEmpty()) return second;
        return second.isEmpty() ? first : first + " " + second;
    }

    private static void checkBodySize(String raw) throws IOException {
        if (raw == null || raw.length() > HistoricalPriceClient.MAX_BYTES
                || raw.getBytes(StandardCharsets.UTF_8).length > HistoricalPriceClient.MAX_BYTES)
            throw new IOException("Ответ Coinbase Exchange слишком велик.");
    }

    private static final class ServiceException extends AutomaticHistory.ProviderFailure {
        public final boolean stopBatch;
        public ServiceException(String message, boolean stopBatch) { this(message,stopBatch,0); }
        public ServiceException(String message,boolean stopBatch,int status){
            super(message,status);this.stopBatch=stopBatch;
        }
    }
}
