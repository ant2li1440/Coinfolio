package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;

import com.coinfolio.portfolio.ui.kit.DialogForm;
import com.coinfolio.portfolio.ui.kit.FormButton;
import com.coinfolio.portfolio.ui.kit.FormCheck;
import com.coinfolio.portfolio.ui.kit.FormChoices;
import com.coinfolio.portfolio.ui.kit.FormEdges;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormSlider;
import com.coinfolio.portfolio.ui.kit.FormSwitch;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitEyeSamples;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitFormControls;
import com.coinfolio.portfolio.ui.settings.SettingsViewModel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The settings dialogs that only change device preferences: «Внешний вид» with the artworks,
 * «Язык», «Уведомления», «Отчёты о сбоях» and «О приложении» with
 * the privacy policy. Writes go through the settings ViewModel; the
 * activity redraws, recreates or asks Android for permission when a dialog says so.
 */
final class SettingsDialogs {
    /** What the dialogs need from the activity that shows them. */
    interface Host {
        SettingsViewModel settings();
        /** A question (a title, a text and buttons) or a form, drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        /** Shows [dialog] with the app's motion and theme (AccountDialogs.show). */
        void show(Dialog dialog);
        void render();
        /** Rebuilds the activity, for a new interface language. */
        void recreate();
        /** Asks Android for permission to post notifications when it is not granted yet. */
        void requestNotifications();
        void setAppearance(String mode);
        void setDisplayCurrency(String code);
        /** Rounding changed: amounts are formatted anew. */
        void formatChanged();
        String versionName();
        /** The alert forms; none where the settings are drawn without them. */
        default AlertForms alerts() {
            return null;
        }
    }

    private final Activity activity;
    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;

    SettingsDialogs(Activity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.motion = motion;
        this.host = host;
    }

    void showAbout() {
        host.question().setTitle("Coinfolio")
                .setMessage("Coinfolio 3.2 — Vogue Edition\n" + text(R.string.about_version, host.versionName())
                        + "\n\n" + text(R.string.about_text) + translated() + "\n\nFinance meets Art.")
                .setNeutralButton(text(R.string.privacy_policy), (d, w) -> openPrivacyPolicy())
                .setPositiveButton(text(R.string.close), null).show();
    }

    /**
     * The privacy policy in the browser, in the app's language (the page on GitHub Pages, site/ in the repository).
     * With no browser on the phone, its address is shown instead, to be typed elsewhere.
     */
    void openPrivacyPolicy() {
        openPage(R.string.privacy_policy, text(R.string.privacy_policy_url));
    }

    /** The page [url] in the browser; with no browser on the phone, its address under [title]. */
    void openPage(int title, String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException ignored) {
            host.question().setTitle(text(title)).setMessage(text(R.string.link_not_opened, url))
                    .setPositiveButton(text(R.string.close), null).show();
        }
    }

    /** That the texts were translated by a machine, where they were. */
    private String translated() {
        return AppLanguage.getCurrent().getAutomatic() ? "\n\n" + text(R.string.language_automatic) : "";
    }

    /**
     * «Отзыв и предложения»: a letter to the developer in the phone's mail app (FeedbackLetter). With no mail app on
     * the phone, the address is shown instead.
     */
    void sendFeedback() {
        try {
            activity.startActivity(FeedbackLetter.intent(activity));
        } catch (ActivityNotFoundException ignored) {
            host.question().setTitle(text(R.string.feedback))
                    .setMessage(text(R.string.feedback_no_mail, FeedbackLetter.ADDRESS))
                    .setPositiveButton(text(R.string.close), null).show();
        }
    }

    /** «Язык»: the phone's language or one of the app's ([Language]). Applies at once to every screen. */
    void showLanguage() {
        Language[] languages = Language.values();
        String[] modes = new String[languages.length + 1];
        CharSequence[] labels = new CharSequence[modes.length];
        modes[0] = AppLanguage.SYSTEM;
        labels[0] = text(R.string.language_system);
        for (int i = 0; i < languages.length; i++) {
            modes[i + 1] = languages[i].getCode();
            labels[i + 1] = languages[i].getTitle();   // in its own language, so that everyone finds theirs
        }
        int selected = Arrays.asList(modes).indexOf(AppLanguage.mode(activity));
        host.question().setTitle(text(R.string.interface_language))
                .setSingleChoiceItems(labels, selected, (d, index) -> {
                    d.dismiss();
                    if (index == selected) return;
                    host.settings().setLanguage(modes[index]);
                    PortfolioWidget.updateAll(activity);
                    host.recreate();
                }).setNegativeButton(text(R.string.cancel), null).show();
    }

    /** «Уведомления»: only the daily summary, at a time the user chooses. */
    void showNotifications() {
        FormSwitch daily = new FormSwitch(text(R.string.daily_summary),
                DailySummary.enabled(activity) && DailySummary.permitted(activity), on -> {
                    if (on) host.requestNotifications();
                    host.settings().setDailySummary(on);
                    host.render();
                });
        FormButton time = new FormButton(summaryTime(), false, () -> {});
        time.setAction(() -> new TimePickerDialog(activity, (picker, h, m) -> {
            host.settings().setDailySummaryTime(h, m);
            time.setTitle(summaryTime());
            host.render();
        }, DailySummary.time(activity).getHour(), DailySummary.time(activity).getMinute(), true).show());
        List<FormPart> form = new ArrayList<>(Arrays.asList(
                KitFormControls.toggle(daily),
                KitForm.remark(text(R.string.daily_summary_note), 12, FormTone.MUTED, false),
                KitForm.button(time)));
        AlertForms alerts = host.alerts();
        KitDialog[] shown = new KitDialog[1];
        if (alerts != null) form.add(KitForm.button(new FormButton(text(R.string.alerts_channel), false, () -> {
            shown[0].dismiss();
            alerts.showList();
        })));
        shown[0] = host.question().setTitle(text(R.string.notifications))
                .setForm(new DialogForm(activity, form, kit.formLook(), new FormEdges(20, 6)))
                .setPositiveButton(text(R.string.done), null).show();
    }

    /** «Отчёты о сбоях»: sent to Firebase Crashlytics only once the user turns them on here. */
    void showCrashReports() {
        FormSwitch send = new FormSwitch(text(R.string.send_crash_reports), host.settings().crashReports(),
                on -> host.settings().setCrashReports(on));
        List<FormPart> form = Arrays.asList(
                KitFormControls.toggle(send),
                KitForm.remark(text(R.string.crash_reports_note), 12, FormTone.MUTED, false));
        host.question().setTitle(text(R.string.crash_reports))
                .setForm(new DialogForm(activity, form, kit.formLook(), new FormEdges(20, 6)))
                .setPositiveButton(text(R.string.done), null).show();
    }

    /** «Статистика использования»: sent to Google Analytics for Firebase only once the user turns it on here. */
    void showUsageStats() {
        FormSwitch send = new FormSwitch(text(R.string.send_usage_stats), host.settings().usageStats(),
                on -> host.settings().setUsageStats(on));
        List<FormPart> form = Arrays.asList(
                KitFormControls.toggle(send),
                KitForm.remark(text(R.string.usage_stats_note), 12, FormTone.MUTED, false));
        host.question().setTitle(text(R.string.usage_stats))
                .setForm(new DialogForm(activity, form, kit.formLook(), new FormEdges(20, 6)))
                .setPositiveButton(text(R.string.done), null).show();
    }

    /** «Внешний вид»: theme, what the eye hides, motion, rounding, display currency and the artworks. */
    void showAppearance() {
        String[] modes = {"light", "dark", "system"};
        int theme = Arrays.asList(modes).indexOf(AuroraTheme.getMode(activity));
        KitDialog[] dialog = new KitDialog[1];
        List<String> labels = Arrays.asList(text(R.string.theme_light), text(R.string.theme_dark),
                text(R.string.theme_auto));
        FormChoices themes = new FormChoices(labels, theme, 48, index -> {
            // As a RadioGroup heard it: the theme chosen already, chosen again, changes nothing.
            if (index == theme) return;
            dialog[0].dismiss();
            host.setAppearance(modes[index]);
        });
        List<FormPart> form = new ArrayList<>();
        form.add(KitFormControls.choices(themes));
        addEye(form);
        form.add(KitFormControls.toggle(
                new FormSwitch(text(R.string.interface_animation), motion.preferenceEnabled(), motion::setEnabled)));
        form.add(KitForm.remark(text(R.string.interface_animation_note), 12, FormTone.MUTED, false));
        form.add(KitFormControls.toggle(new FormSwitch(text(R.string.round_amounts), Formats.getRounded(), checked -> {
            host.settings().setRounded(checked);
            host.formatChanged();
        })));
        form.add(KitForm.remark(text(R.string.round_amounts_note), 12, FormTone.MUTED, false));
        form.add(KitForm.remark(text(R.string.display_currency), 12, FormTone.MUTED, true));
        // A button with the currency: a tap opens the list of them. The dialog stays open after a choice, its button
        // saying the currency now chosen, even before its rate comes.
        FormButton currency = new FormButton(DisplayCurrencies.row(activity, Formats.getCurrency()), false, () -> { });
        currency.setAction(() -> DisplayCurrencies.choose(host.question(), activity, Formats.getCurrency(), code -> {
            host.setDisplayCurrency(code);
            currency.setTitle(DisplayCurrencies.row(activity, code));
        }));
        form.add(KitForm.button(currency));
        form.add(KitForm.remark(text(R.string.display_currency_note), 12, FormTone.MUTED, false));
        addLivingArt(form);
        // Taller than a phone's screen: it scrolls between the title and «Закрыть».
        dialog[0] = host.question().setTitle(text(R.string.appearance))
                .setForm(new DialogForm(activity, form, kit.formLook(), new FormEdges(20, 6)))
                .setNegativeButton(text(R.string.close), null).create();
        host.show(dialog[0]);
    }

    /**
     * «Глаз»: what a closed eye hides, the amounts alone or the percents with them, under a small example of a page
     * as it then looks. A choice applies at once, to amounts hidden already too; whether they are hidden is the eye's
     * own to say.
     */
    private void addEye(List<FormPart> form) {
        int leaves = 0;
        FormChoices hides = new FormChoices(
                Arrays.asList(text(R.string.eye_hides_amounts), text(R.string.eye_hides_all)),
                host.settings().eyeKeepsPercents() ? leaves : 1, 48, index -> {
                    host.settings().setEyeKeepsPercents(index == leaves);
                    host.render();
                });
        form.add(KitForm.remark(text(R.string.eye_settings), 19, FormTone.INK, false));
        form.add(KitForm.remark(text(R.string.eye_note), 12, FormTone.MUTED, false));
        form.add(KitEyeSamples.part(hides, leaves));
        form.add(KitFormControls.choices(hides));
    }

    /** Living Art: on/off, when it changes, categories and how strongly it shows. Saved per device. */
    private void addLivingArt(List<FormPart> form) {
        form.add(KitForm.remark(text(R.string.artworks), 19, FormTone.INK, false));
        FormSwitch show = new FormSwitch(text(R.string.show_artworks), LivingArt.enabled(activity), on -> {
            LivingArt.setEnabled(activity, on);
            host.render();
        });
        form.add(KitFormControls.toggle(show));
        String[] modes = {LivingArt.MODE_LAUNCH, LivingArt.MODE_CARD, LivingArt.MODE_DAILY, LivingArt.MODE_FIXED};
        String[] labels = {text(R.string.art_change_at_launch), text(R.string.art_change_on_cards),
            text(R.string.art_change_daily), text(R.string.art_fixed)};
        int current = Arrays.asList(modes).indexOf(LivingArt.mode(activity));
        // Each tap is heard, of the change chosen already too: «Постоянное изображение» asks for the artwork again.
        form.add(KitFormControls.choices(new FormChoices(Arrays.asList(labels), current, 44, index -> {
            LivingArt.setMode(activity, modes[index]);
            if (LivingArt.MODE_FIXED.equals(modes[index])) chooseFixedArt();
            else host.render();
        })));
        form.add(KitForm.remark(text(R.string.categories), 12, FormTone.MUTED, true));
        Set<String> chosen = new HashSet<>(LivingArt.categories(activity));
        Set<String> available = new HashSet<>();
        for (LivingArt.Art art : LivingArt.all()) available.add(art.getCategory());
        for (Map.Entry<String, Integer> category : LivingArt.CATEGORIES.entrySet()) {
            if (!available.contains(category.getKey())) continue;  // only categories with artworks in the app
            boolean checked = chosen.contains(category.getKey());
            form.add(KitFormControls.check(new FormCheck(text(category.getValue()), checked, 44, on -> {
                if (on) chosen.add(category.getKey());
                else chosen.remove(category.getKey());
                LivingArt.setCategories(activity, new HashSet<>(chosen));
                host.render();
            })));
        }
        form.add(KitForm.remark(text(R.string.intensity), 12, FormTone.MUTED, true));
        // 0 to 70 for an intensity of 10 to 80; the page is drawn again once a finger lets go of it.
        FormSlider strength = new FormSlider(text(R.string.artwork_intensity), LivingArt.intensity(activity) - 10, 70,
                value -> LivingArt.setIntensity(activity, value + 10), host::render);
        form.add(KitFormControls.slider(strength));
    }

    private void chooseFixedArt() {
        List<LivingArt.Art> arts = LivingArt.all();
        String[] names = new String[arts.size()];
        for (int i = 0; i < arts.size(); i++)
            names[i] = text(LivingArt.CATEGORIES.get(arts.get(i).getCategory())) + " · " + (i + 1);
        host.question().setTitle(text(R.string.art_fixed)).setItems(names, (d, index) -> {
            LivingArt.setFixed(activity, arts.get(index).getName());
            host.render();
        }).setNegativeButton(text(R.string.close), null).show();
    }

    /** The «Время» button: the summary's time, in the app's language. */
    private String summaryTime() {
        return text(R.string.summary_time, DailySummary.time(activity).toString());
    }

    /** The app's text [id] in the language it shows ([Texts]). */
    private String text(int id) {
        return Texts.get(activity, id);
    }

    /** The app's text [id] in the language it shows, with [args] in its places. */
    private String text(int id, Object... args) {
        return Texts.get(activity, id, args);
    }
}
