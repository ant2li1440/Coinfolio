package com.coinfolio.portfolio.data;

import static com.coinfolio.portfolio.data.HistoricalPriceClient.MAX_BYTES;
import static com.coinfolio.portfolio.data.HistoricalPriceClient.cancelled;

import com.coinfolio.portfolio.R;
import com.coinfolio.portfolio.domain.UserTexts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * One CoinGecko market_chart/range request for HistoricalPriceClient: a fixed HTTPS host, a
 * bounded body, cancellable reads, and errors that never echo the provider body or the key.
 */
final class CoinGeckoHistoryRequest {
    private static final int CONNECT_TIMEOUT_MS = 12_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final String API = "https://api.coingecko.com/api/v3/coins/";

    private CoinGeckoHistoryRequest() {}

    static String get(String id, long from, long to, String key, HistoricalPriceClient.Cancellation token,
            boolean daily)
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
                throw new ServiceException(
                    UserTexts.get(R.string.coingecko_demo_key_denied, status), true, status);
            if (status == 429)
                throw HistoryRateLimit.from(connection);
            if (status != HttpURLConnection.HTTP_OK)
                throw new ServiceException(UserTexts.get(R.string.coingecko_unavailable, status), false, status);
            if (connection.getContentLengthLong() > MAX_BYTES)
                throw new ServiceException(UserTexts.get(R.string.coingecko_response_too_large), false);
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
                        throw new ServiceException(UserTexts.get(R.string.coingecko_response_too_large), false);
                    output.write(buffer, 0, count);
                }
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (InterruptedIOException interrupted) {
            // SocketTimeoutException also extends InterruptedIOException. Only a
            // real token/thread cancellation aborts the whole operation.
            token.check();
            if (interrupted instanceof SocketTimeoutException)
                throw new ServiceException(UserTexts.get(R.string.coingecko_history_timeout), false);
            throw cancelled();
        } catch (HistoryRateLimit | ServiceException safe) {
            throw safe;
        } catch (IOException untrusted) {
            token.check();
            // Never expose a provider body, JSON excerpt, URL or echoed API key.
            throw new ServiceException(UserTexts.get(R.string.coingecko_no_connection), false);
        } finally {
            if (connection != null) {
                token.detach(connection);
                connection.disconnect();
            }
        }
    }

    static final class ServiceException extends AutomaticHistory.ProviderFailure {
        public final boolean stopBatch;
        public ServiceException(String message, boolean stopBatch) { this(message,stopBatch,0); }
        public ServiceException(String message,boolean stopBatch,int status){
            super(message,status);this.stopBatch=stopBatch;
        }
    }
}
