package com.coinfolio.portfolio;

import org.junit.Test;

/**
 * The older checks written as main() programs (PortfolioSmoke and the others). The unit test
 * run never started them; each one now runs here, and any failed check fails its test.
 */
public class SmokeChecksTest {
    @Test public void portfolio() throws Exception { PortfolioSmoke.main(new String[0]); }

    @Test public void portfolioAnalytics() throws Exception { PortfolioAnalyticsSmoke.main(new String[0]); }

    @Test public void balanceHistory() throws Exception { BalanceHistorySmoke.main(new String[0]); }

    @Test public void historicalPriceClient() throws Exception { HistoricalPriceClientSmoke.main(new String[0]); }

    @Test public void coinbaseHistoricalPriceClient() throws Exception {
        CoinbaseHistoricalPriceClientSmoke.main(new String[0]);
    }
}
