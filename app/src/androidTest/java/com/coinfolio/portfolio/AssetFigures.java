package com.coinfolio.portfolio;

import androidx.lifecycle.ViewModelProvider;

import com.coinfolio.portfolio.ui.asset.AssetViewModel;
import com.coinfolio.portfolio.ui.asset.Figure;

/** Reads the coin page's figures (drawn by Compose) from the state the page renders. */
final class AssetFigures {
    private AssetFigures() {}

    /**
     * The value shown under [label] (the text the page says, in the app's language) on the open coin page, or null
     * when the page has no such figure.
     */
    static String value(MainActivity activity, String label) {
        AssetViewModel model = new ViewModelProvider(activity).get(AssetViewModel.class);
        for (kotlin.Pair<Figure, Figure> row : model.getState().getValue().getStatement()) {
            if (Texts.get(activity, row.getFirst().getLabel()).equals(label)) return row.getFirst().getValue();
            if (Texts.get(activity, row.getSecond().getLabel()).equals(label)) return row.getSecond().getValue();
        }
        return null;
    }
}
