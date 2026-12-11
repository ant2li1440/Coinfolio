package com.coinfolio.portfolio;

import androidx.activity.OnBackPressedCallback;

/**
 * Back, the app's way, through the activity's OnBackPressedDispatcher (as Android's predictive back gesture sends
 * it): one step back inside the app ([Navigator.back]) while there is somewhere to go — a coin's page, its history,
 * any page but the home list — and out of the app from the home list, as Android does it.
 *
 * With predictive back Android has to know before a back gesture starts whether the app takes it: from the home list
 * it does not, so Android can show the gesture leading home. Whether the app takes Back is set each time the screen is
 * drawn ([update]).
 */
final class BackNavigation {
    private final MainActivity a;
    private final OnBackPressedCallback callback = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            back();
        }
    };

    BackNavigation(MainActivity a) {
        this.a = a;
    }

    /** Takes Back from the activity while it is started; called once, as the activity is created. */
    void attach() {
        a.getOnBackPressedDispatcher().addCallback(a, callback);
    }

    /** The app takes Back while it has somewhere to go inside it. */
    void update() {
        callback.setEnabled(a.nav.canGoBack());
    }

    private void back() {
        if (a.nav.canGoBack()) {
            a.go.returnToPreviousScreen();
            return;
        }
        // Nowhere left to go inside the app, and the screen not drawn since: Back leaves it, as Android does.
        callback.setEnabled(false);
        a.getOnBackPressedDispatcher().onBackPressed();
    }
}
