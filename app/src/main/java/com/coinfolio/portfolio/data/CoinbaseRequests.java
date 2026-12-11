package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.R;
import com.coinfolio.portfolio.domain.UserTexts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Spaced, cancellable GET requests to Coinbase Exchange for CoinbaseHistoricalPriceClient: a
 * fixed HTTPS host, a bounded body, and errors that never echo the provider body.
 */
final class CoinbaseRequests {
    private static final long SPACING_MS = 400L;
    private static final String API = "https://api.exchange.coinbase.com";

    public final HistoricalPriceClient.Cancellation token;
    public boolean requested;
    public CoinbaseRequests(HistoricalPriceClient.Cancellation token) { this.token = token; }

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
                    UserTexts.get(R.string.coinbase_pair_unavailable), false, status);
            if (status != HttpURLConnection.HTTP_OK)
                throw new ServiceException(
                    UserTexts.get(R.string.coinbase_unavailable, status), false, status);
            if (connection.getContentLengthLong() > HistoricalPriceClient.MAX_BYTES)
                throw new ServiceException(UserTexts.get(R.string.coinbase_response_too_large), false);
            try (InputStream input = connection.getInputStream();
                    ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                while (true) {
                    token.check();
                    int count = input.read(buffer);
                    token.check();
                    if (count == -1) break;
                    if (count > HistoricalPriceClient.MAX_BYTES - output.size())
                        throw new ServiceException(UserTexts.get(R.string.coinbase_response_too_large), false);
                    output.write(buffer, 0, count);
                }
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (InterruptedIOException interrupted) {
            token.check();
            if (interrupted instanceof SocketTimeoutException)
                throw new ServiceException(
                    UserTexts.get(R.string.coinbase_timeout), false);
            throw new InterruptedIOException(UserTexts.get(R.string.history_download_cancelled));
        } catch (HistoryRateLimit | ServiceException safe) {
            throw safe;
        } catch (IOException untrusted) {
            token.check();
            throw new ServiceException(
                UserTexts.get(R.string.coinbase_no_connection), false);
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
