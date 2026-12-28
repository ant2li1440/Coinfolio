package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;

import com.coinfolio.portfolio.domain.*;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Public CoinGecko USD data. Call on a worker thread, never on the UI thread. */
public final class CoinGeckoClient {
    private static final String API = "https://api.coingecko.com/api/v3";
    private static final int TIMEOUT_MS = 12_000;
    private static final int MAX_BODY_BYTES = 5 * 1024 * 1024;
    private static final int PRICE_BATCH_SIZE = 50;
    private static final int MAX_SEARCH_RESULTS = 40;
    private static volatile long retryAfter = 0;

    private static final Map<String, String> LOGOS = Collections.synchronizedMap(
        new LinkedHashMap<String, String>(64, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, String> entry) {
                return size() > 512;
            }
        });
    static {
        LOGOS.put("bitcoin", "https://coin-images.coingecko.com/coins/images/1/small/bitcoin.png");
        LOGOS.put("ethereum", "https://coin-images.coingecko.com/coins/images/279/small/ethereum.png");
        LOGOS.put("the-open-network", "https://coin-images.coingecko.com/coins/images/17980/small/ton_symbol.png");
    }

    private CoinGeckoClient() {}

    /** Public derived metadata only: no account identifiers or portfolio records. */
    public static String cachedLogoUrl(String id) { return LOGOS.get(id); }

    /** 24-hour price change in percent from the latest market refresh (coin id → percent). */
    public static final Map<String, Double> CHANGE_24H = new java.util.concurrent.ConcurrentHashMap<>();

    public static boolean validLogoUrl(String value) {
        if (value == null || value.length() > 4096 || !value.equals(value.trim())
                || hasControlCharacters(value)) return false;
        try {
            URL url = new URL(value);
            String host = url.getHost().toLowerCase(Locale.ROOT);
            return "https".equalsIgnoreCase(url.getProtocol()) && url.getUserInfo() == null
                && (url.getPort() == -1 || url.getPort() == 443) && url.getRef() == null
                && ("assets.coingecko.com".equals(host) || "coin-images.coingecko.com".equals(host)
                    || "static.coingecko.com".equals(host));
        } catch (java.net.MalformedURLException invalid) { return false; }
    }

    /** Exact CoinGecko ID lookup; never searches or guesses by a shared ticker. */
    public static String logoUrl(String id) throws IOException {
        if (!Portfolio.validCoinId(id)) throw new IOException(UserTexts.get(R.string.coingecko_id_invalid));
        String cached = LOGOS.get(id);
        return cached != null ? cached : refreshLogoUrl(id);
    }

    public static String refreshLogoUrl(String id) throws IOException {
        if (!Portfolio.validCoinId(id)) throw new IOException(UserTexts.get(R.string.coingecko_id_invalid));
        JSONObject coin = json(get("/coins/" + encode(id)
            + "?localization=false&tickers=false&market_data=false&community_data=false&developer_data=false"));
        Object returnedId = coin.opt("id");
        if (!(returnedId instanceof String) || !id.equals(returnedId)) throw invalidResponse(null);
        String url = imageUrl(coin.optJSONObject("image"));
        if (url != null) LOGOS.put(id, url);
        return url;
    }

    private static String imageUrl(JSONObject image) {
        if (image == null) return null;
        for (String size : new String[]{"small", "thumb", "large"}) {
            Object raw = image.opt(size);
            if (raw instanceof String && validLogoUrl((String) raw)) return (String) raw;
        }
        return null;
    }

    /** Keeps CoinGecko's search order and exact IDs; duplicate symbols are distinct assets. */
    public static List<Portfolio.Asset> search(String query) throws IOException {
        if (query == null || query.trim().isEmpty()) return new ArrayList<>();
        String term = query.trim();
        if (term.length() > 100)
            throw new IOException(UserTexts.get(R.string.coingecko_search_too_long));
        JSONObject root = json(get("/search?query=" + encode(term)));
        JSONArray coins = root.optJSONArray("coins");
        if (coins == null) throw invalidResponse(null);
        List<Portfolio.Asset> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < coins.length() && result.size() < MAX_SEARCH_RESULTS; i++) {
            JSONObject coin = coins.optJSONObject(i);
            if (coin == null) continue;
            Object rawId = coin.opt("id"), rawName = coin.opt("name"), rawSymbol = coin.opt("symbol");
            if (!(rawId instanceof String) || !(rawName instanceof String)
                    || !(rawSymbol instanceof String)) continue;
            String id = (String) rawId;
            String name = ((String) rawName).trim();
            String symbol = ((String) rawSymbol).trim().toUpperCase(Locale.ROOT);
            if (!Portfolio.validCoinId(id) || seen.contains(id)) continue;
            Portfolio.Asset asset = new Portfolio.Asset(id, symbol, name, "◈");
            try {
                Portfolio.validateAsset(asset);
            } catch (IllegalArgumentException invalidMetadata) {
                continue;
            }
            // Never shorten a ticker into a different token's ticker.
            if (symbol.length() > 24 || hasControlCharacters(name) || hasControlCharacters(symbol)) continue;
            String logo = imageUrl(coin);
            if (logo != null) LOGOS.put(id, logo);
            seen.add(id);
            result.add(asset);
        }
        return result;
    }

    /**
     * Units of each currency of {@link Deal#CURRENCIES} (EUR, RUB, ILS, …) and of BTC and ETH per one US dollar,
     * from CoinGecko's USDT, BTC and ETH prices (USDT tracks the dollar closely). Missing currencies are left out, and
     * so is a rate that comes out endless or zero.
     */
    public static Map<String, Double> fiatRates() throws IOException {
        return parseFiatRates(get(fiatRatesPath()));
    }

    /** The request of {@link #fiatRates()}: tether, bitcoin and ethereum in USD and in every currency of a deal. */
    static String fiatRatesPath() {
        StringBuilder codes = new StringBuilder("usd");
        for (String code : Deal.CURRENCIES) codes.append(',').append(code.toLowerCase(Locale.ROOT));
        return "/simple/price?ids=tether,bitcoin,ethereum&vs_currencies=" + codes;
    }

    /** {@link #fiatRates()} from CoinGecko's answer; no network is performed here. */
    public static Map<String, Double> parseFiatRates(String raw) throws IOException {
        JSONObject root = json(raw);
        Map<String, Double> rates = new LinkedHashMap<>();
        JSONObject usdt = root.optJSONObject("tether");
        double usd = usdt == null ? Double.NaN : usdt.optDouble("usd", Double.NaN);
        if (usd > 0) {
            for (String code : Deal.CURRENCIES) {
                double rate = usdt.optDouble(code.toLowerCase(Locale.ROOT), Double.NaN) / usd;
                if (usable(rate)) rates.put(code, rate);
            }
        }
        coinRate(root, "bitcoin", "BTC", rates);
        coinRate(root, "ethereum", "ETH", rates);
        return rates;
    }

    /**
     * Puts into [rates], under [code], how much of the coin [id] one dollar buys by its price in [root]; nothing for
     * a price that is missing, zero or below it.
     */
    private static void coinRate(JSONObject root, String id, String code, Map<String, Double> rates) {
        JSONObject coin = root.optJSONObject(id);
        double usd = coin == null ? Double.NaN : coin.optDouble("usd", Double.NaN);
        if (usable(1 / usd)) rates.put(code, 1 / usd);
    }

    /**
     * CoinGecko's record of bitcoin on [day] at 00:00 UTC, with its price in USD and the other currencies it quotes
     * (DealRates reads it). The free history covers only the last 365 days.
     */
    static String bitcoinOn(java.time.LocalDate day) throws IOException {
        return get("/coins/bitcoin/history?localization=false&date="
                + day.format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.ROOT)));
    }

    private static boolean usable(double rate) {
        return Double.isFinite(rate) && rate > 0;
    }

    /**
     * One coherent refresh of USD prices and CoinGecko's global market-cap ranks, with where each
     * price came from and when it was quoted (epoch ms), for the priced coins whose source said so.
     */
    public static final class MarketSnapshot {
        public final Map<String, Double> prices;
        public final Map<String, Integer> ranks;
        public final Map<String, PriceSource> sources;
        public final Map<String, Long> quotedAt;
        /** The 24-hour price change in percent, for the coins whose source gave one. */
        public final Map<String, Double> changes;
        /** How many of each coin circulate, for those whose source told, also without a price. */
        public final Map<String, Double> supplies;

        public MarketSnapshot(Map<String, Double> prices, Map<String, Integer> ranks) {
            this(prices, ranks, Collections.emptyMap(), Collections.emptyMap());
        }

        public MarketSnapshot(Map<String, Double> prices, Map<String, Integer> ranks,
                              Map<String, PriceSource> sources, Map<String, Long> quotedAt) {
            this(prices, ranks, sources, quotedAt, Collections.emptyMap());
        }

        /**
         * A source, quote time or change for a coin without a price is dropped, and so is a change that is
         * not a finite number.
         */
        public MarketSnapshot(Map<String, Double> prices, Map<String, Integer> ranks,
                              Map<String, PriceSource> sources, Map<String, Long> quotedAt,
                              Map<String, Double> changes) {
            this(prices, ranks, sources, quotedAt, changes, Collections.emptyMap());
        }

        /** As above, with how many of each coin circulate. */
        public MarketSnapshot(Map<String, Double> prices, Map<String, Integer> ranks,
                              Map<String, PriceSource> sources, Map<String, Long> quotedAt,
                              Map<String, Double> changes, Map<String, Double> supplies) {
            this.prices = Collections.unmodifiableMap(new LinkedHashMap<>(prices));
            this.ranks = Collections.unmodifiableMap(new LinkedHashMap<>(ranks));
            this.sources = Collections.unmodifiableMap(priced(sources));
            this.quotedAt = Collections.unmodifiableMap(priced(quotedAt));
            Map<String, Double> finite = priced(changes);
            finite.values().removeIf(change -> !Double.isFinite(change));
            this.changes = Collections.unmodifiableMap(finite);
            this.supplies = Collections.unmodifiableMap(new LinkedHashMap<>(supplies));
        }

        private <T> Map<String, T> priced(Map<String, T> values) {
            Map<String, T> kept = new LinkedHashMap<>();
            for (Map.Entry<String, T> entry : values.entrySet()) {
                if (entry.getValue() != null && prices.containsKey(entry.getKey())) {
                    kept.put(entry.getKey(), entry.getValue());
                }
            }
            return kept;
        }
    }

    /**
     * The coins CoinGecko lists under each of [tickers] (upper case, each one {@link TickerLogos#askable}): every
     * coin of a ticker that several share, for {@link TickerLogos#choose} to tell them apart. One request for each
     * 50 tickers. Only for logos: nothing here prices or counts an asset.
     */
    public static List<SymbolCoin> symbolCoins(Collection<String> tickers) throws IOException {
        List<String> ordered = new ArrayList<>();
        for (String ticker : new LinkedHashSet<>(tickers)) {
            if (ticker == null || !TickerLogos.askable(ticker)) throw invalidResponse(null);
            ordered.add(ticker.toLowerCase(Locale.ROOT));
        }
        List<SymbolCoin> coins = new ArrayList<>();
        for (int offset = 0; offset < ordered.size(); offset += PRICE_BATCH_SIZE) {
            List<String> batch = ordered.subList(offset, Math.min(ordered.size(), offset + PRICE_BATCH_SIZE));
            coins.addAll(TickerLogos.parse(get("/coins/markets?vs_currency=usd&symbols="
                    + encode(String.join(",", batch))
                    + "&include_tokens=all&order=market_cap_desc&per_page=250&page=1&sparkline=false")));
        }
        return coins;
    }

    /**
     * Ranks are the API's market_cap_rank, never positions within this portfolio.
     * Missing prices/ranks remain absent. A failed or malformed batch throws before
     * a snapshot is returned, so callers retain their previous coherent refresh.
     */
    public static MarketSnapshot markets(Collection<String> ids) throws IOException {
        List<String> ordered = new ArrayList<>(validatedIds(ids));
        Map<String, Double> prices = new LinkedHashMap<>();
        Map<String, Integer> ranks = new LinkedHashMap<>();
        Map<String, PriceSource> sources = new LinkedHashMap<>();
        Map<String, Long> quotedAt = new LinkedHashMap<>();
        Map<String, Double> changes = new LinkedHashMap<>();
        Map<String, Double> supplies = new LinkedHashMap<>();
        for (int offset = 0; offset < ordered.size(); offset += PRICE_BATCH_SIZE) {
            List<String> batch = ordered.subList(offset, Math.min(ordered.size(), offset + PRICE_BATCH_SIZE));
            MarketSnapshot parsed = parseMarkets(get("/coins/markets?vs_currency=usd&ids="
                    + encode(String.join(",", batch))
                    + "&order=market_cap_desc&per_page=250&page=1&sparkline=false"), batch);
            prices.putAll(parsed.prices);
            ranks.putAll(parsed.ranks);
            sources.putAll(parsed.sources);
            quotedAt.putAll(parsed.quotedAt);
            changes.putAll(parsed.changes);
            supplies.putAll(parsed.supplies);
        }
        return new MarketSnapshot(prices, ranks, sources, quotedAt, changes, supplies);
    }

    /**
     * Package-visible for offline parser fixtures; no network is performed here. Each price's source is
     * CoinGecko, its quote time the row's last_updated, when that is a readable date and time, and its
     * change the row's price_change_percentage_24h, when that is a finite number. How many of a coin circulate is
     * the row's circulating_supply, when that is above zero.
     */
    public static MarketSnapshot parseMarkets(String raw, Collection<String> ids) throws IOException {
        Set<String> requested = validatedIds(ids);
        final JSONArray rows;
        try {
            rows = new JSONArray(raw);
        } catch (JSONException invalidJson) {
            throw invalidResponse(invalidJson);
        }
        Map<String, Double> prices = new LinkedHashMap<>();
        Map<String, Integer> ranks = new LinkedHashMap<>();
        Map<String, Long> quotedAt = new LinkedHashMap<>();
        Map<String, Double> changes = new LinkedHashMap<>();
        Map<String, Double> supplies = new LinkedHashMap<>();
        Map<String, String> logos = new LinkedHashMap<>();
        Set<String> seen = new LinkedHashSet<>();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) throw invalidResponse(null);
            Object rawId = row.opt("id");
            if (!(rawId instanceof String)) throw invalidResponse(null);
            String id = (String) rawId;
            if (!requested.contains(id) || !seen.add(id)) throw invalidResponse(null);
            Object rawPrice = row.opt("current_price");
            if (rawPrice instanceof Number) {
                double price = ((Number) rawPrice).doubleValue();
                if (Double.isFinite(price) && price > 0) prices.put(id, price);
            }
            Long at = epochMillis(row.opt("last_updated"));
            if (at != null) quotedAt.put(id, at);
            Object rawRank = row.opt("market_cap_rank");
            if (rawRank instanceof Number) {
                double rank = ((Number) rawRank).doubleValue();
                if (Double.isFinite(rank) && rank > 0 && rank <= Integer.MAX_VALUE
                        && rank == Math.rint(rank)) ranks.put(id, (int) rank);
            }
            Object rawChange = row.opt("price_change_percentage_24h");
            if (rawChange instanceof Number && Double.isFinite(((Number) rawChange).doubleValue())) {
                changes.put(id, ((Number) rawChange).doubleValue());
                CHANGE_24H.put(id, ((Number) rawChange).doubleValue());
            }
            Object rawSupply = row.opt("circulating_supply");
            if (rawSupply instanceof Number && usable(((Number) rawSupply).doubleValue())) {
                supplies.put(id, ((Number) rawSupply).doubleValue());
            }
            Object rawImage = row.opt("image");
            if (rawImage instanceof String && validLogoUrl((String) rawImage)) {
                logos.put(id, (String) rawImage);
            }
        }
        // Do not retain URLs from a response whose later row failed ID validation.
        LOGOS.putAll(logos);
        Map<String, PriceSource> sources = new LinkedHashMap<>();
        for (String id : prices.keySet()) sources.put(id, PriceSource.COINGECKO);
        return new MarketSnapshot(prices, ranks, sources, quotedAt, changes, supplies);
    }

    /** A date and time with its offset, such as CoinGecko's last_updated, as epoch ms; null when unreadable. */
    static Long epochMillis(Object raw) {
        if (!(raw instanceof String)) return null;
        try {
            long at = OffsetDateTime.parse((String) raw).toInstant().toEpochMilli();
            return at > 0 ? at : null;
        } catch (DateTimeParseException | ArithmeticException unreadable) {
            return null;
        }
    }

    private static Set<String> validatedIds(Collection<String> ids) throws IOException {
        Set<String> unique = new LinkedHashSet<>();
        if (ids != null) for (String id : ids) {
            if (!Portfolio.validCoinId(id))
                throw new IOException(UserTexts.get(R.string.coingecko_invalid_asset_id));
            unique.add(id);
        }
        return unique;
    }

    /**
     * Missing/unpriced IDs are omitted. A failed HTTP request throws, including when
     * a later batch fails; callers must not mistake an incomplete refresh for success.
     */
    public static Map<String, Double> prices(Collection<String> ids) throws IOException {
        Map<String, Double> result = new LinkedHashMap<>();
        if (ids == null || ids.isEmpty()) return result;
        Set<String> unique = new LinkedHashSet<>();
        for (String id : ids) {
            if (!Portfolio.validCoinId(id))
                throw new IOException(UserTexts.get(R.string.coingecko_invalid_asset_id));
            unique.add(id);
        }
        List<String> ordered = new ArrayList<>(unique);
        for (int offset = 0; offset < ordered.size(); offset += PRICE_BATCH_SIZE) {
            List<String> batch = ordered.subList(offset, Math.min(ordered.size(), offset + PRICE_BATCH_SIZE));
            JSONObject data = json(get("/simple/price?ids=" + encode(String.join(",", batch))
                    + "&vs_currencies=usd"));
            for (String id : batch) {
                JSONObject quote = data.optJSONObject(id);
                if (quote == null) continue;
                Object raw = quote.opt("usd");
                if (!(raw instanceof Number)) continue;
                double usd = ((Number) raw).doubleValue();
                if (Double.isFinite(usd) && usd > 0) result.put(id, usd);
            }
        }
        return result;
    }

    private static JSONObject json(String raw) throws IOException {
        try {
            JSONObject result = new JSONObject(raw);
            if (result.has("error")) throw invalidResponse(null);
            JSONObject status = result.optJSONObject("status");
            if (status != null && status.has("error_code")) throw invalidResponse(null);
            return result;
        } catch (JSONException invalidJson) {
            throw invalidResponse(invalidJson);
        }
    }

    private static String encode(String value) throws IOException {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static String get(String path) throws IOException {
        if (System.currentTimeMillis() < retryAfter)
            throw new ApiException(UserTexts.get(R.string.coingecko_rate_limited));
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(API + path).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("User-Agent", "Coinfolio-Android/1.2");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                try (InputStream error = connection.getErrorStream()) {
                    // Do not display untrusted HTML/error bodies to the user.
                }
                if (status == 429) {
                    long now = System.currentTimeMillis();
                    long delay = 60_000L;
                    String hint = connection.getHeaderField("Retry-After");
                    if (hint != null) try {
                        delay = Math.max(delay, Math.multiplyExact(Long.parseLong(hint.trim()), 1000L));
                    } catch (ArithmeticException | NumberFormatException invalidSeconds) {
                        delay = Math.max(delay, connection.getHeaderFieldDate("Retry-After", now) - now);
                    }
                    retryAfter = now + Math.min(delay, Long.MAX_VALUE - now);
                    throw new ApiException(UserTexts.get(R.string.coingecko_rate_limited));
                }
                if (status == 401 || status == 403)
                    throw new ApiException(UserTexts.get(R.string.coingecko_access_denied, status));
                if (status >= 500)
                    throw new ApiException(UserTexts.get(R.string.coingecko_unavailable_retry, status));
                throw new ApiException(UserTexts.get(R.string.coingecko_http_error, status));
            }
            if (connection.getContentLengthLong() > MAX_BODY_BYTES)
                throw new ApiException(UserTexts.get(R.string.coingecko_response_too_big));
            try (InputStream input = connection.getInputStream();
                    ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (count > MAX_BODY_BYTES - output.size())
                        throw new ApiException(UserTexts.get(R.string.coingecko_response_too_big));
                    output.write(buffer, 0, count);
                }
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (ApiException error) {
            throw error;
        } catch (SocketTimeoutException timeout) {
            throw new IOException(UserTexts.get(R.string.coingecko_timeout), timeout);
        } catch (IOException networkError) {
            throw new IOException(UserTexts.get(R.string.coingecko_no_connection), networkError);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean hasControlCharacters(String value) {
        for (int i = 0; i < value.length(); i++) if (Character.isISOControl(value.charAt(i))) return true;
        return false;
    }

    private static IOException invalidResponse(Exception cause) {
        return new IOException(UserTexts.get(R.string.coingecko_invalid_data), cause);
    }

    private static final class ApiException extends IOException {
        public ApiException(String message) { super(message); }
    }
}
