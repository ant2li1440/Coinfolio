package com.coinfolio.portfolio;

import org.junit.Test;

/**
 * The older checks written as main() programs (PortfolioSmoke and the others). The unit test
 * run never started them; each one now runs here, and any failed check fails its test. The checks of the history
 * price clients read the clients' messages, so they run with the app's resources: PriceClientSmokeChecksTest.
 */
public class SmokeChecksTest {
    @Test public void portfolio() throws Exception { PortfolioSmoke.main(new String[0]); }

    @Test public void portfolioAnalytics() throws Exception { PortfolioAnalyticsSmoke.main(new String[0]); }

    @Test public void balanceHistory() throws Exception { BalanceHistorySmoke.main(new String[0]); }
}
