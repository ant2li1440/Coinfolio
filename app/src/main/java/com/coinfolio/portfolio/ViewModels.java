package com.coinfolio.portfolio;

import androidx.lifecycle.ViewModelProvider;

import com.coinfolio.portfolio.ui.asset.AssetViewModel;
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel;
import com.coinfolio.portfolio.ui.purchases.PurchasesViewModel;
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel;
import com.coinfolio.portfolio.ui.settings.SettingsViewModel;

import java.util.Map;

/**
 * The activity's ViewModels, each created on first use from the app container and kept across
 * rotation by the ViewModel store. The screen tests reach them by these method names.
 */
final class ViewModels {
    private final MainActivity a;
    private QuotesViewModel quotesModel;
    private SettingsViewModel settingsModel;
    private PortfolioViewModel portfolioModel;

    ViewModels(MainActivity a) {
        this.a = a;
    }

    /** Prices, ranks, the refresh state and its timer. */
    QuotesViewModel quotesModel() {
        if (quotesModel == null) quotesModel = new ViewModelProvider(a, QuotesViewModel.factory(
                AppContainer.of(a).getQuotes(), settings().autoPrices(), settings().priceMinutes()))
                .get(QuotesViewModel.class);
        return quotesModel;
    }

    /** The last known price of each coin. */
    Map<String, Double> quotes() {
        return quotesModel().getPrices();
    }

    /** Settings reads and writes; the same ViewModel the settings list uses. */
    SettingsViewModel settings() {
        if (settingsModel == null) settingsModel = new ViewModelProvider(a,
                SettingsViewModel.factory(AppContainer.of(a).getSettings())).get(SettingsViewModel.class);
        return settingsModel;
    }

    /** Purchases: order kept in SavedStateHandle, rows built lazily in Compose. */
    PurchasesViewModel purchasesModel() {
        return new ViewModelProvider(a).get(PurchasesViewModel.class);
    }

    PortfolioViewModel portfolioModel() {
        if (portfolioModel == null) portfolioModel = new ViewModelProvider(a,
                PortfolioViewModel.factory(AppContainer.of(a).getSettings())).get(PortfolioViewModel.class);
        return portfolioModel;
    }

    AssetViewModel assetModel() {
        return new ViewModelProvider(a).get(AssetViewModel.class);
    }

    /** The activity is going away: the prices stop calling back into it. */
    void destroy() {
        if (quotesModel != null) quotesModel.detach();
    }
}
