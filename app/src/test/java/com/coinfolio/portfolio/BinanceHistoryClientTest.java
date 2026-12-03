package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import static org.junit.Assert.*;

import java.io.IOException;
import java.util.Map;
import org.junit.Test;

public class BinanceHistoryClientTest {
    private static final long DAY = 86_400_000L;
    private static final long D0 = 1517961600000L; // 2018-02-07

    private static String row(long open, String high, String low, String close, long closeTime) {
        return "[" + open + ",\"1\",\"" + high + "\",\"" + low + "\",\"" + close + "\",\"10\"," + closeTime + ",\"0\",1,\"0\",\"0\",\"0\"]";
    }

    @Test public void parsesClosesIncludingAnExchangeHalt() throws IOException {
        String raw = "[" + row(D0, "9", "7", "8.5", D0 + DAY - 1) + ","
                + row(D0 + DAY, "8.4", "8.0", "8.2791", D0 + DAY + 1_695_786) + "]";
        Map<Long, Double> closes = BinanceHistoryClient.parse(raw, D0, D0 + DAY, DAY);
        assertEquals(2, closes.size());
        assertEquals(8.5, closes.get(D0), 0);
        assertEquals(8.2791, closes.get(D0 + DAY), 0);
    }

    @Test public void rejectsCandlesOutsideTheRequestOrInconsistent() {
        String[] bad = {
            "[" + row(D0 - DAY, "9", "7", "8", D0 - 1) + "]",           // before the requested range
            "[" + row(D0, "9", "7", "10", D0 + DAY - 1) + "]",          // close above high
            "[" + row(D0 + 5, "9", "7", "8", D0 + DAY - 1) + "]",       // not aligned to the interval
            "[" + row(D0, "9", "7", "8", D0 + DAY - 1) + "," + row(D0, "9", "7", "8", D0 + DAY - 1) + "]",
            "{\"code\":-1121}",
        };
        for (String raw : bad) {
            try { BinanceHistoryClient.parse(raw, D0, D0 + DAY, DAY); fail(raw); }
            catch (IOException expected) { /* rejected */ }
        }
    }

    @Test public void onlyCuratedIdsAreMapped() {
        assertEquals("BNBUSDT", BinanceHistoryClient.symbol("binancecoin"));
        assertEquals("BTCUSDT", BinanceHistoryClient.symbol("bitcoin"));
        assertNull(BinanceHistoryClient.symbol("BTC"));
        assertNull(BinanceHistoryClient.symbol("some-new-token"));
    }
}
