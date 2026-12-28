package com.coinfolio.portfolio;

import android.app.Application;
import android.content.Context;
import androidx.test.runner.AndroidJUnitRunner;

/**
 * The instrumented tests check Russian texts, while CI emulators run in English. Fix the
 * interface language to Russian before the application starts. The upgrade check runs this in the app of 2.0.9 too,
 * so nothing here may name a class of the app that came later: the language is written as its code.
 */
public final class RussianTestRunner extends AndroidJUnitRunner {
    @Override public void callApplicationOnCreate(Application app) {
        app.getSharedPreferences("coinfolio_language_v1", Context.MODE_PRIVATE).edit().putString("mode", "ru").commit();
        super.callApplicationOnCreate(app);
    }
}
