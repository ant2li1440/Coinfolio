package com.coinfolio.portfolio;

import android.app.Dialog;
import android.content.pm.PackageManager;

import androidx.activity.ComponentActivity;
import androidx.annotation.RequiresApi;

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
        /** «Разделы» (SectionsScreen). */
        void openSections();
        /** «Безопасность» (SecurityScreen). */
        void openSecurity();
        void openBackups();
        /** The signed-in account's e-mail, or null. */
        String email();
        void signOut();
        /** «Удалить аккаунт и все данные» (AccountDeletionDialogs). */
        void deleteAccount();
        /** True while the account that opened a dialog is still the signed-in one. */
        BooleanSupplier session();
        /** A question (a title, a text and buttons) or a form, drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        /** Shows [dialog] with the app's motion and theme (AccountDialogs.show). */
        void show(Dialog dialog);
        void render();
        void setAppearance(String mode);
        void setDisplayCurrency(String code);
        /** Rounding changed: amounts are formatted anew. */
        void formatChanged();
        /** Asks Android for the permission to show notifications; the answer comes to [notificationsAnswered]. */
        @RequiresApi(33)
        void askNotifications();
        /** The alert forms, opened from «Уведомления»; none where the settings are drawn without them. */
        default AlertForms alerts() {
            return null;
        }
    }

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
        HeadingButton back = new HeadingButton("back", text(R.string.to_portfolio), host::back);
        Heading heading = new Heading(text(R.string.settings), 22, back, "settings", host.eye(),
                Collections.emptyList());
        parts.add(kit.headingPart(heading));
        parts.add(settingsHost().part(kit.palette));
        shown = true;
        host.shown();
    }

    /** A tap on a settings row. */
    void open(SettingsItem item) {
        switch (item) {
            case APPEARANCE: dialogs().showAppearance(); break;
            case SECTIONS: host.openSections(); break;
            case DATA: host.openPrices(); break;
            case EXCHANGES: host.openExchanges(); break;
            case SECURITY: host.openSecurity(); break;
            case LANGUAGE: dialogs().showLanguage(); break;
            case NOTIFICATIONS: dialogs().showNotifications(); break;
            case BACKUP: host.openBackups(); break;
            case ACCOUNT: showAccount(); break;
            case CRASH_REPORTS: dialogs().showCrashReports(); break;
            case USAGE_STATS: dialogs().showUsageStats(); break;
            case ABOUT: dialogs().showAbout(); break;
            case FEEDBACK: dialogs().sendFeedback(); break;
        }
    }

    /** Appearance, language, notifications and «О приложении», created on first use. */
    SettingsDialogs dialogs() {
        if (dialogs == null) dialogs = new SettingsDialogs(activity, kit, motion, new SettingsDialogs.Host() {
            @Override public SettingsViewModel settings() { return host.settings(); }
            @Override public KitDialog.Builder question() { return host.question(); }
            @Override public void show(Dialog dialog) { host.show(dialog); }
            @Override public void render() { host.render(); }
            @Override public void recreate() { activity.recreate(); }
            @Override public void requestNotifications() { SettingsPage.this.requestNotifications(); }
            @Override public void setAppearance(String mode) { host.setAppearance(mode); }
            @Override public void setDisplayCurrency(String code) { host.setDisplayCurrency(code); }
            @Override public void formatChanged() { host.formatChanged(); }
            @Override public String versionName() { return SettingsPage.this.versionName(); }
            @Override public AlertForms alerts() { return host.alerts(); }
        });
        return dialogs;
    }

    /** Asks for the permission to show notifications, when Android wants it asked for and it is not given. */
    void requestNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED)
            host.askNotifications();
    }

    /**
     * Android answered the notification request: when it refused, the daily summary is turned off
     * and the user is told where to allow it.
     */
    void notificationsAnswered() {
        if (!DailySummary.permitted(activity)) {
            DailySummary.setEnabled(activity, false);
            host.question().setTitle(text(R.string.notifications_refused))
                    .setMessage(text(R.string.notifications_refused_note))
                    .setPositiveButton(text(R.string.understood), null).show();
        }
        host.render();
    }

    /** «Аккаунт и синхронизация»: the e-mail, «Выйти из аккаунта» and «Удалить аккаунт и все данные». */
    private void showAccount() {
        String email = host.email();
        showActions(text(R.string.account_and_sync), email == null ? text(R.string.personal_account) : email,
                new String[]{text(R.string.sign_out), text(R.string.delete_account)},
                new Runnable[]{host::signOut, host::deleteAccount});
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
                }).setNegativeButton(text(R.string.close), null);
        if (message != null) builder.setTitle(title + "\n" + message);
        builder.show();
    }

    /** The app's text [id] in the language it shows ([Texts]). */
    private String text(int id) {
        return Texts.get(activity, id);
    }

    private String versionName() {
        try {
            return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            return "";
        }
    }
}
