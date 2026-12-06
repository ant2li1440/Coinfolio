package com.coinfolio.portfolio;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.widget.Toast;
import com.coinfolio.portfolio.data.CloudRepository;
import com.coinfolio.portfolio.ui.settings.SettingsItem;
import com.google.firebase.auth.FirebaseAuth;
import java.util.function.Consumer;

/**
 * Native Android screen. Firestore owns the persistent, account-scoped cache. The activity only
 * holds the parts, each built once and wired to it, and hands Android's calls to them; the tests
 * reach the parts by these field names. Resume, pause and destroy go to [ScreenLifecycle].
 */
public class MainActivity extends androidx.activity.ComponentActivity {
    final Appearance look = new Appearance(this);          // light or dark, and its colors
    final TabMemory tabs = new TabMemory();                 // where each bottom tab was scrolled to
    final Handler handler = new Handler(Looper.getMainLooper());
    final RenderQueue renders = new RenderQueue(handler, this::render); // never redraws under a finger
    final AccountSession account = new AccountSession(this, () -> this.signIn.currentUser());
    final Navigator nav = new Navigator();                  // where the user is and what was drawn last
    final PageGraph pages = new PageGraph(this);            // the pages and their parts
    final ServiceGraph services = new ServiceGraph(this);   // the parts behind the pages
    final ScreenRenderer screen = new ScreenRenderer(this); // draws the page the navigator points at
    final AccountSwitch switcher = new AccountSwitch(this); // opens an account or another portfolio
    final OpenLedger records = new OpenLedger(new LedgerFigures(this)); // open portfolio and its figures
    final AmountPrivacy amounts = new AmountPrivacy(this);  // whether amounts are hidden
    final SavedScreen saved = new SavedScreen(this);        // what survives recreation
    final DisplayCurrency currency = new DisplayCurrency(this);
    final SignIn signIn = new SignIn(this);                 // Google sign-in and sign-out
    final BackupFolder folder = new BackupFolder(this);     // the folder for automatic backups
    final ViewModels models = new ViewModels(this);         // created on first use
    final LedgerEvents events = new LedgerEvents(this);     // reactions to ledger and history changes
    final PageActions go = new PageActions(this);           // moves between pages
    final ScreenLifecycle life = new ScreenLifecycle(this); // sets up and tears down with the activity
    final ActivityResults results = new ActivityResults(this); // answers from started screens

    FirebaseAuth auth;
    FirebaseAuth.AuthStateListener authListener;
    AuroraMotion motion;
    CoinLogoLoader logos;
    ViewKit kit;                                            // view building blocks shared by every screen
    boolean foregroundActive;
    boolean assetDetailsExpanded;

    @Override public void onCreate(Bundle state) {
        life.beforeCreate();
        super.onCreate(state);
        life.created(state);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        saved.save(state);
        super.onSaveInstanceState(state);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        return renders.around(event, super::dispatchTouchEvent);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        pages.settingsPage().onPermissionResult(request);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        results.answered(request, result, data);
    }

    @Override public void onBackPressed() {
        if (nav.canGoBack()) go.returnToPreviousScreen();
        else super.onBackPressed();
    }

    // Short names the pages and the tests use.
    AccountSession account() { return account; }
    Navigator nav() { return nav; }
    void render() { screen.render(); }
    void requestRender() { renders.request(); }   // background updates
    void updateCloudStatus() { screen.updateCloudStatus(); }
    void loadQuotes() { services.quoteControls().load(); }
    void openSettingsItem(SettingsItem item) { pages.settingsPage().open(item); }

    AccountDialogs dialogs() { return pages.dialogs(); }
    boolean requireLedgerReady() { return services.requireLedgerReady(); }

    void operation(Consumer<CloudRepository.Completion> action) {
        services.sync().operation(account.repository, action);
    }

    void toast(String value) {
        Toast.makeText(this, I18n.tr(value), Toast.LENGTH_LONG).show();
    }
}
