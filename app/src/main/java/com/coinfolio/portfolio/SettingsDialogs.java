package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.coinfolio.portfolio.ui.kit.FormButton;
import com.coinfolio.portfolio.ui.kit.FormColumnView;
import com.coinfolio.portfolio.ui.kit.FormEdges;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormSwitch;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitCheckView;
import com.coinfolio.portfolio.ui.kit.KitChoicesView;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitFormControls;
import com.coinfolio.portfolio.ui.kit.KitSliderView;
import com.coinfolio.portfolio.ui.kit.KitSwitchView;
import com.coinfolio.portfolio.ui.kit.OptionsView;
import com.coinfolio.portfolio.ui.settings.SettingsViewModel;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The settings dialogs that only change device preferences: «Внешний вид» with the artworks,
 * «Язык», «Уведомления» and «О приложении». Writes go through the settings ViewModel; the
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
                .setMessage("Coinfolio 3.2 — Vogue Edition\n" + I18n.t("Версия ", "Version ") + host.versionName()
                        + "\n\n"
                        + I18n.t("Личный портфель: криптовалюта и другие активы. "
                                        + "Данные хранятся в вашем аккаунте, ключи бирж — только на телефоне.",
                                "A personal portfolio of crypto and other assets. "
                                        + "Data stays in your account; exchange keys stay on this phone.")
                        + "\n\nFinance meets Art.")
                .setPositiveButton("Закрыть", null).show();
    }

    /** «Язык»: Russian, English or the phone's language. Applies at once to every screen. */
    void showLanguage() {
        String[] modes = {I18n.RU, I18n.EN, I18n.SYSTEM};
        // Language names stay in their own language, so they can be found in either: «Русский» is not translated.
        CharSequence[] labels = {"Русский", "English", "Как в системе"};
        int selected = Arrays.asList(modes).indexOf(I18n.mode(activity));
        host.question().setTitle("Язык интерфейса")
                .setSingleChoiceItems(labels, selected, (d, index) -> {
                    d.dismiss();
                    if (index == selected) return;
                    host.settings().setLanguage(modes[index]);
                    PortfolioWidget.updateAll(activity);
                    host.recreate();
                }).setNegativeButton("Отмена", null).show();
    }

    /** «Уведомления»: only the daily summary, at a time the user chooses. */
    void showNotifications() {
        FormSwitch daily = new FormSwitch("Ежедневная сводка",
                DailySummary.enabled(activity) && DailySummary.permitted(activity), on -> {
                    if (on) host.requestNotifications();
                    host.settings().setDailySummary(on);
                    host.render();
                });
        FormButton time = new FormButton("Время: " + DailySummary.time(activity), false, () -> {});
        time.setAction(() -> new TimePickerDialog(activity, (picker, h, m) -> {
            host.settings().setDailySummaryTime(h, m);
            // Said in the interface's language: the button translates what it is given, as it draws it.
            time.setTitle("Время: " + DailySummary.time(activity));
            host.render();
        }, DailySummary.time(activity).getHour(), DailySummary.time(activity).getMinute(), true).show());
        List<FormPart> form = Arrays.asList(
                KitFormControls.toggle(daily),
                KitForm.remark("Раз в день: как изменился портфель за сутки и какие монеты повлияли сильнее всего. "
                        + "Если суммы скрыты, в уведомлении будут только проценты.", 12, FormTone.MUTED, false),
                KitForm.button(time));
        host.question().setTitle("Уведомления")
                .setView(new FormColumnView(activity, form, kit.formLook(), kit.motion(), new FormEdges(20, 6)))
                .setPositiveButton("Готово", null).show();
    }

    /** «Внешний вид»: theme, motion, rounding, display currency and the artworks. */
    void showAppearance() {
        String[] modes = {"light", "dark", "system"};
        LinearLayout appearance = new LinearLayout(activity);
        appearance.setOrientation(LinearLayout.VERTICAL);
        appearance.setPadding(kit.dp(20), kit.dp(6), kit.dp(20), kit.dp(6));
        int theme = Arrays.asList(modes).indexOf(AuroraTheme.getMode(activity));
        KitChoicesView themes = new KitChoicesView(activity, Arrays.asList("Светлая", "Тёмная", "Авто"), theme, 48,
                kit.ink);
        appearance.addView(themes);
        KitSwitchView animation = toggle("Анимация интерфейса", motion.preferenceEnabled());
        animation.setOnCheckedChange(motion::setEnabled);
        appearance.addView(animation, new LinearLayout.LayoutParams(-1, -2));
        kit.addNote(appearance, "Плавные переходы и эффекты", 12, kit.muted);
        KitSwitchView rounding = toggle("Округлять суммы", Formats.getRounded());
        rounding.setOnCheckedChange(checked -> {
            host.settings().setRounded(checked);
            host.formatChanged();
        });
        appearance.addView(rounding, new LinearLayout.LayoutParams(-1, -2));
        kit.addNote(appearance, "$12 836 вместо $12 835,50 и −60% вместо −59,98%", 12, kit.muted);
        kit.addNote(appearance, "Валюта отображения", 12, kit.muted, true);
        int currency = Arrays.asList(Formats.CURRENCIES).indexOf(Formats.getCurrency());
        OptionsView[] currencies = new OptionsView[1];
        currencies[0] = kit.options(Formats.CURRENCIES, currency, "Валюта: ", index -> {
            host.setDisplayCurrency(Formats.CURRENCIES[index]);
            // The dialog stays open: its row shows the currency now chosen, even before its rate comes.
            currencies[0].showChosen(Arrays.asList(Formats.CURRENCIES).indexOf(Formats.getCurrency()));
        });
        appearance.addView(currencies[0], new LinearLayout.LayoutParams(-1, -2));
        kit.addNote(appearance, "Суммы вводятся в USD и пересчитываются по текущему курсу.", 12, kit.muted);
        addLivingArt(appearance);
        // Taller than a phone's screen: it scrolls between the title and «Закрыть».
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(appearance);
        KitDialog dialog = host.question().setTitle("Внешний вид").setView(scroll)
                .setNegativeButton("Закрыть", null).create();
        themes.setOnChoose(index -> {
            // As a RadioGroup heard it: the theme chosen already, chosen again, changes nothing.
            if (index == theme) return;
            dialog.dismiss();
            host.setAppearance(modes[index]);
        });
        host.show(dialog);
    }

    /** Living Art: on/off, when it changes, categories and how strongly it shows. Saved per device. */
    private void addLivingArt(LinearLayout box) {
        kit.addNote(box, "Художественные изображения", 19, kit.ink);
        KitSwitchView enabled = toggle("Показывать изображения", LivingArt.enabled(activity));
        enabled.setOnCheckedChange(on -> {
            LivingArt.setEnabled(activity, on);
            host.render();
        });
        box.addView(enabled, new LinearLayout.LayoutParams(-1, -2));
        String[] modes = {LivingArt.MODE_LAUNCH, LivingArt.MODE_CARD, LivingArt.MODE_DAILY, LivingArt.MODE_FIXED};
        String[] labels = {"Смена при запуске", "Смена при открытии карточек", "Смена раз в день",
            "Постоянное изображение"};
        int current = Arrays.asList(modes).indexOf(LivingArt.mode(activity));
        KitChoicesView when = new KitChoicesView(activity, Arrays.asList(labels), current, 44, kit.ink);
        // Each tap is heard, of the change chosen already too: «Постоянное изображение» asks for the artwork again.
        when.setOnChoose(index -> {
            LivingArt.setMode(activity, modes[index]);
            if (LivingArt.MODE_FIXED.equals(modes[index])) chooseFixedArt();
            else host.render();
        });
        box.addView(when);
        kit.addNote(box, "Категории", 12, kit.muted, true);
        Set<String> chosen = new HashSet<>(LivingArt.categories(activity));
        Set<String> available = new HashSet<>();
        for (LivingArt.Art art : LivingArt.all()) available.add(art.getCategory());
        for (Map.Entry<String, String> category : LivingArt.CATEGORIES.entrySet()) {
            if (!available.contains(category.getKey())) continue;  // only categories with artworks in the app
            KitCheckView check = new KitCheckView(activity, category.getValue(), kit.ink, 44);
            check.setChecked(chosen.contains(category.getKey()));
            check.setOnCheckedChange(on -> {
                if (on) chosen.add(category.getKey());
                else chosen.remove(category.getKey());
                LivingArt.setCategories(activity, new HashSet<>(chosen));
                host.render();
            });
            box.addView(check);
        }
        kit.addNote(box, "Интенсивность", 12, kit.muted, true);
        // 0 to 70 for an intensity of 10 to 80; the page is drawn again once a finger lets go of it.
        KitSliderView strength = new KitSliderView(activity, "Интенсивность изображений", 70);
        strength.setValue(LivingArt.intensity(activity) - 10);
        strength.setOnChange(value -> LivingArt.setIntensity(activity, value + 10));
        strength.setOnDone(host::render);
        box.addView(strength, new LinearLayout.LayoutParams(-1, kit.dp(48)));
    }

    /** A switch of a dialog, drawn by Compose: [label] in the theme's ink, on when [on]. */
    private KitSwitchView toggle(String label, boolean on) {
        KitSwitchView toggle = new KitSwitchView(activity, label, kit.ink);
        toggle.setChecked(on);
        return toggle;
    }

    private void chooseFixedArt() {
        List<LivingArt.Art> arts = LivingArt.all();
        String[] names = new String[arts.size()];
        for (int i = 0; i < arts.size(); i++)
            names[i] = LivingArt.CATEGORIES.get(arts.get(i).getCategory()) + " · " + (i + 1);
        host.question().setTitle("Постоянное изображение").setItems(names, (d, index) -> {
            LivingArt.setFixed(activity, arts.get(index).getName());
            host.render();
        }).setNegativeButton("Закрыть", null).show();
    }
}
