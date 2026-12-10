package com.coinfolio.portfolio;

import android.app.AlertDialog;
import android.content.pm.PackageManager;

import androidx.activity.ComponentActivity;

import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingButton;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.settings.SettingsHost;
import com.coinfolio.portfolio.ui.settings.SettingsItem;
import com.coinfolio.portfolio.ui.settings.SettingsViewModel;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * «Настройки»: the header, the Compose list of sections ([SettingsHost]) and what a tap on a
 * section opens: appearance, language, notifications and «О приложении» ([SettingsDialogs]),
 * prices, exchanges, backups and the account.
 */
final class SettingsPage {
    /** What the settings page needs from the activity. */
    interface Host {
        SettingsViewModel settings();
        /** The control that shows or hides all amounts. */
        HeadingEye eye();
        void back();
        /** The settings list is on screen: its cloud status line is filled in. */
        void shown();
        void openPrices();
        void openExchanges();
        void openBackups();
        /** The signed-in account's e-mail, or null. */
        String email();
        void signOut();
        /** True while the account that opened a dialog is still the signed-in one. */
        BooleanSupplier session();
        AlertDialog.Builder dialog();
        /** A question (a title, a text and buttons), drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        void show(AlertDialog dialog);
        void render();
        void setAppearance(String mode);
        void setDisplayCurrency(String code);
        /** Rounding changed: amounts are formatted anew. */
        void formatChanged();
    }

    /** The request code of the notification permission. */
    static final int NOTIFICATIONS = 4107;

    private final ComponentActivity activity;
    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;
    private SettingsHost settingsHost;
    private SettingsDialogs dialogs;
    private boolean shown;

    SettingsPage(ComponentActivity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.motion = motion;
        this.host = host;
    }

    /** The Compose list, created on first use. */
    SettingsHost settingsHost() {
        if (settingsHost == null) settingsHost = new SettingsHost(host.settings(), motion::enabled, item -> {
            open(item);
            return kotlin.Unit.INSTANCE;
        });
        return settingsHost;
    }

    /** True while the settings list is the screen on display. */
    boolean shown() {
        return shown;
    }

    /** The screen is rebuilt: the list is not on display until it is drawn again. */
    void forget() {
        shown = false;
    }

    /** The page as [parts] of a page drawn as one Compose view: its heading and the list of sections. */
    void addTo(List<PagePart> parts) {
        HeadingButton back = new HeadingButton("back", "К портфелю", host::back);
        Heading heading = new Heading("Настройки", 22, back, "settings", host.eye(), Collections.emptyList());
        parts.add(kit.headingPart(heading));
        parts.add(settingsHost().part(kit.palette));
        shown = true;
        host.shown();
    }

    /** A tap on a settings row. */
    void open(SettingsItem item) {
        switch (item) {
            case APPEARANCE: dialogs().showAppearance(); break;
            case DATA: host.openPrices(); break;
            case EXCHANGES: host.openExchanges(); break;
            case LANGUAGE: dialogs().showLanguage(); break;
            case NOTIFICATIONS: dialogs().showNotifications(); break;
            case BACKUP: host.openBackups(); break;
            case ACCOUNT: showAccount(); break;
            case ABOUT: dialogs().showAbout(); break;
        }
    }

    /** Appearance, language, notifications and «О приложении», created on first use. */
    SettingsDialogs dialogs() {
        if (dialogs == null) dialogs = new SettingsDialogs(activity, kit, motion, new SettingsDialogs.Host() {
            @Override public SettingsViewModel settings() { return host.settings(); }
            @Override public AlertDialog.Builder dialog() { return host.dialog(); }
            @Override public KitDialog.Builder question() { return host.question(); }
            @Override public void show(AlertDialog dialog) { host.show(dialog); }
            @Override public void render() { host.render(); }
            @Override public void recreate() { activity.recreate(); }
            @Override public void requestNotifications() { SettingsPage.this.requestNotifications(); }
            @Override public void setAppearance(String mode) { host.setAppearance(mode); }
            @Override public void setDisplayCurrency(String code) { host.setDisplayCurrency(code); }
            @Override public void formatChanged() { host.formatChanged(); }
            @Override public String versionName() { return SettingsPage.this.versionName(); }
        });
        return dialogs;
    }

    private void requestNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED)
            activity.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATIONS);
    }

    /**
     * Android answered the notification request: when it refused, the daily summary is turned off
     * and the user is told where to allow it. Returns false for any other request.
     */
    boolean onPermissionResult(int request) {
        if (request != NOTIFICATIONS) return false;
        if (!DailySummary.permitted(activity)) {
            DailySummary.setEnabled(activity, false);
            host.question().setTitle("Уведомления выключены")
                    .setMessage("Android не разрешил приложению показывать уведомления. "
                            + "Включить их можно в настройках телефона: Приложения → Coinfolio → Уведомления.")
                    .setPositiveButton("Понятно", null).show();
        }
        host.render();
        return true;
    }

    /** «Аккаунт и синхронизация»: the e-mail and «Выйти из аккаунта». */
    private void showAccount() {
        String email = host.email();
        showActions("Аккаунт и синхронизация", email == null ? "Личный аккаунт" : email,
                new String[]{"Выйти из аккаунта"}, new Runnable[]{host::signOut});
    }

    /**
     * A list of actions under [title] (and [message], when given); a choice made after the account
     * changed does nothing.
     */
    void showActions(String title, String message, String[] labels, Runnable[] actions) {
        BooleanSupplier session = host.session();
        KitDialog.Builder builder = host.question().setTitle(title)
                .setItems(labels, (dialog, index) -> {
                    if (session.getAsBoolean()) actions[index].run();
                }).setNegativeButton("Закрыть", null);
        if (message != null) builder.setTitle(title + "\n" + message);
        builder.show();
    }

    private String versionName() {
        try {
            return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            return "";
        }
    }
}
