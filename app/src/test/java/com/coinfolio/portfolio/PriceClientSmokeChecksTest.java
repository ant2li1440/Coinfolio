package com.coinfolio.portfolio;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The checks of the history price clients read what a client says of a coin: the dates it could not give
 * (HistoricalPriceClientSmoke), its gaps («первая пропущенная дата», «листинг») and a timeout («вовремя»)
 * (CoinbaseHistoricalPriceClientSmoke). The clients take those texts from the app's resources, so the checks
 * run with them, in Russian, the app's own language (a test application starts in the language of Robolectric's
 * en-US).
 * Both run here, in one Robolectric sandbox: FakeHttps installs its stream handler once for the JVM, from the class
 * loader that runs it first.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class PriceClientSmokeChecksTest {
    @Before public void russian() {
        AppLanguage.use(false);
    }

    @Test public void historicalPriceClient() throws Exception {
        HistoricalPriceClientSmoke.main(new String[0]);
    }

    @Test public void coinbaseHistoricalPriceClient() throws Exception {
        CoinbaseHistoricalPriceClientSmoke.main(new String[0]);
    }
}
