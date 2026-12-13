package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;
import com.coinfolio.portfolio.domain.*;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Keyless Binance spot market data (USDT pairs) for multi-year daily and hourly history.
 *
 * <p>Binance has daily candles from each pair's listing (BTC, ETH, BNB since 2017), which
 * covers the years CoinGecko's free API no longer serves. Quotes are in USDT, which tracks
 * USD closely; the chart labels the source. Only curated CoinGecko IDs are mapped, never
 * a ticker typed by the user, so a shared ticker can never pull another token's prices.
 * Call on a worker thread.
 */
public final class BinanceHistoryClient {
    private static final String API = "https://data-api.binance.vision/api/v3";
    private static final long DAY = 86_400_000L;
    private static final long HOUR = 3_600_000L;
    private static final int LIMIT = 1000;
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Map<String, String> BASES = bases();

    private BinanceHistoryClient() {}

    private static Map<String, String> bases() {
        // CoinGecko id -> Binance base asset; each checked against both catalogs.
        String[] pairs = {
            "bitcoin", "BTC", "ethereum", "ETH", "solana", "SOL", "binancecoin", "BNB", "ripple", "XRP",
            "usd-coin", "USDC", "dogecoin", "DOGE", "cardano", "ADA", "tron", "TRX", "avalanche-2", "AVAX",
            "chainlink", "LINK", "polkadot", "DOT", "sui", "SUI", "litecoin", "LTC", "shiba-inu", "SHIB",
            "uniswap", "UNI", "near", "NEAR", "aptos", "APT", "stellar", "XLM", "cosmos", "ATOM",
            "algorand", "ALGO", "hedera-hashgraph", "HBAR", "ethereum-classic", "ETC", "filecoin", "FIL",
            "internet-computer", "ICP", "optimism", "OP", "arbitrum", "ARB", "aave", "AAVE", "pepe", "PEPE",
            "sei-network", "SEI", "injective-protocol", "INJ", "bitcoin-cash", "BCH",
            "polygon-ecosystem-token", "POL", "render-token", "RENDER", "the-graph", "GRT",
            "worldcoin-wld", "WLD", "celestia", "TIA", "fetch-ai", "FET", "dogwifcoin", "WIF", "bonk", "BONK",
            "floki", "FLOKI", "ethena", "ENA", "ondo-finance", "ONDO", "jupiter-exchange-solana", "JUP",
            "pyth-network", "PYTH", "blockstack", "STX", "vechain", "VET", "theta-token", "THETA",
            "tezos", "XTZ", "iota", "IOTA", "neo", "NEO", "zcash", "ZEC", "dash", "DASH",
            "curve-dao-token", "CRV", "lido-dao", "LDO", "the-sandbox", "SAND", "decentraland", "MANA",
            "axie-infinity", "AXS", "gala", "GALA", "immutable-x", "IMX", "flow", "FLOW", "chiliz", "CHZ",
            "1inch", "1INCH", "pancakeswap-token", "CAKE", "trust-wallet-token", "TWT", "notcoin", "NOT",
            "bittensor", "TAO", "wrapped-bitcoin", "WBTC", "official-trump", "TRUMP", "hyperliquid", "HYPE",
            "starknet", "STRK", "layerzero", "ZRO", "linea", "LINEA",
        };
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put(pairs[i], pairs[i + 1]);
        return Collections.unmodifiableMap(out);
    }

    public static boolean hasMapping(String coinId) { return BASES.containsKey(coinId); }

    /** The CoinGecko ID of the Binance base asset {@code base} (BTC: bitcoin); null when it is not one checked. */
    public static String coinOf(String base) {
        for (Map.Entry<String, String> entry : BASES.entrySet()) {
            if (entry.getValue().equals(base)) return entry.getKey();
        }
        return null;
    }

    public static String symbol(String coinId) {
        String base = BASES.get(coinId);
        return base == null ? null : base + "USDT";
    }

    /** Daily closes for the inclusive UTC dates; a day's close is its last trade. */
    public static Map<String, Double> daily(String coinId, LocalDate from, LocalDate through,
                                     HistoricalPriceClient.Cancellation cancel) throws IOException {
        Map<String, Double> out = new LinkedHashMap<>();
        for (Map.Entry<Long, Double> e : closes(coinId, "1d", from.toEpochDay() * DAY,
                through.toEpochDay() * DAY, DAY, cancel).entrySet())
            out.put(LocalDate.ofEpochDay(e.getKey() / DAY).toString(), e.getValue());
        return out;
    }

    /** Hourly closes keyed by the epoch second at which each hour closes. */
    public static Map<Long, Double> hourly(String coinId, long firstCloseSecond, long lastCloseSecond,
                                    HistoricalPriceClient.Cancellation cancel) throws IOException {
        Map<Long, Double> out = new LinkedHashMap<>();
        for (Map.Entry<Long, Double> e : closes(coinId, "1h", firstCloseSecond * 1000 - HOUR,
                lastCloseSecond * 1000 - HOUR, HOUR, cancel).entrySet())
            out.put((e.getKey() + HOUR) / 1000, e.getValue());
        return out;
    }

    /** Candle closes keyed by candle open time (ms), for opens in [firstOpen, lastOpen]. */
    private static Map<Long, Double> closes(String coinId, String interval, long firstOpen, long lastOpen,
                                            long step, HistoricalPriceClient.Cancellation cancel) throws IOException {
        String symbol = symbol(coinId);
        if (symbol == null)
            throw new AutomaticHistory.ProviderFailure(UserTexts.get(R.string.binance_coin_not_mapped), 404);
        Map<Long, Double> out = new LinkedHashMap<>();
        long cursor = firstOpen;
        while (cursor <= lastOpen) {
            long end = Math.min(lastOpen, cursor + (LIMIT - 1) * step);
            String raw = get("/klines?symbol=" + symbol + "&interval=" + interval
                    + "&startTime=" + cursor + "&endTime=" + end + "&limit=" + LIMIT, cancel);
            Map<Long, Double> page = parse(raw, cursor, end, step);
            out.putAll(page);
            cursor = end + step;
        }
        return out;
    }

    public static Map<Long, Double> parse(String raw, long firstOpen, long lastOpen, long step) throws IOException {
        Map<Long, Double> out = new LinkedHashMap<>();
        try {
            JSONArray rows = new JSONArray(raw);
            for (int i = 0; i < rows.length(); i++) {
                JSONArray row = rows.getJSONArray(i);
                long open = row.getLong(0);
                double high = Double.parseDouble(row.getString(2));
                double low = Double.parseDouble(row.getString(3));
                double close = Double.parseDouble(row.getString(4));
                long closeTime = row.getLong(6);
                // Exchange halts end a candle early (e.g. 2018-02-08); its close is still that day's last trade.
                if (open % step != 0 || open < firstOpen || open > lastOpen || closeTime <= open
                        || closeTime > open + step - 1
                        || !(close > 0) || !Double.isFinite(close) || close < low || close > high)
                    throw new IOException(UserTexts.get(R.string.binance_invalid_quotes));
                if (out.put(open, close) != null)
                    throw new IOException(UserTexts.get(R.string.binance_duplicate_quotes));
            }
        } catch (JSONException | NumberFormatException invalid) {
            throw new IOException(UserTexts.get(R.string.binance_invalid_quotes));
        }
        return out;
    }

    private static String get(String path, HistoricalPriceClient.Cancellation token) throws IOException {
        token.check();
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(API + path).openConnection();
            connection.setConnectTimeout(12_000);
            connection.setReadTimeout(20_000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("User-Agent", "Coinfolio-Android");
            token.attach(connection);
            int status = connection.getResponseCode();
            token.check();
            if (status == 429 || status == 418) throw HistoryRateLimit.from(connection);
            if (status == 400)  // unknown or retired symbol
                throw new AutomaticHistory.ProviderFailure(UserTexts.get(R.string.binance_pair_unavailable), 404);
            if (status != HttpURLConnection.HTTP_OK)
                throw new AutomaticHistory.ProviderFailure(
                    UserTexts.get(R.string.binance_unavailable, status), status);
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1; ) {
                    token.check();
                    if (count > MAX_BYTES - output.size())
                        throw new IOException(UserTexts.get(R.string.binance_response_too_large));
                    output.write(buffer, 0, count);
                }
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (InterruptedIOException interrupted) {
            token.check();
            if (interrupted instanceof SocketTimeoutException)
                throw new AutomaticHistory.ProviderFailure(UserTexts.get(R.string.binance_timeout), 0);
            throw new InterruptedIOException(UserTexts.get(R.string.history_download_cancelled));
        } catch (HistoryRateLimit | AutomaticHistory.ProviderFailure safe) {
            throw safe;
        } catch (IOException network) {
            token.check();
            throw new AutomaticHistory.ProviderFailure(UserTexts.get(R.string.binance_no_connection), 0);
        } finally {
            if (connection != null) {
                token.detach(connection);
                connection.disconnect();
            }
        }
    }
}
