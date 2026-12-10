package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;

import com.coinfolio.portfolio.ui.kit.OptionsView;
import com.coinfolio.portfolio.ui.kit.PageButtonView;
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
        AlertDialog.Builder dialog();
        /** A question (a title, a text and buttons), drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        void show(AlertDialog dialog);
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
        // Language names stay in their own language, so they can be found in either.
        CharSequence[] labels = {"Русский", "English", I18n.getEnglish() ? "As on the phone" : "Как в системе"};
        int selected = Arrays.asList(modes).indexOf(I18n.mode(activity));
        new AlertDialog.Builder(activity).setTitle(I18n.getEnglish() ? "Interface language" : "Язык интерфейса")
                .setSingleChoiceItems(labels, selected, (d, index) -> {
                    d.dismiss();
                    if (index == selected) return;
                    host.settings().setLanguage(modes[index]);
                    PortfolioWidget.updateAll(activity);
                    host.recreate();
                }).setNegativeButton(I18n.getEnglish() ? "Cancel" : "Отмена", null).show();
    }

    /** «Уведомления»: only the daily summary, at a time the user chooses. */
    void showNotifications() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(kit.dp(20), kit.dp(6), kit.dp(20), kit.dp(6));
        Switch daily = new Switch(activity);
        daily.setText("Ежедневная сводка");
        daily.setTextColor(kit.ink);
        daily.setMinHeight(kit.dp(48));
        daily.setChecked(DailySummary.enabled(activity) && DailySummary.permitted(activity));
        box.addView(daily, new LinearLayout.LayoutParams(-1, -2));
        kit.addNote(box, "Раз в день: как изменился портфель за сутки и какие монеты повлияли сильнее всего. "
                + "Если суммы скрыты, в уведомлении будут только проценты.", 12, kit.muted);
        PageButtonView time = kit.dialogButton("Время: " + DailySummary.time(activity), () -> {});
        time.setAction(() -> new TimePickerDialog(activity, (picker, h, m) -> {
            host.settings().setDailySummaryTime(h, m);
            // Said in the interface's language: the button translates what it is given, as it draws it.
            time.setTitle("Время: " + DailySummary.time(activity));
            host.render();
        }, DailySummary.time(activity).getHour(), DailySummary.time(activity).getMinute(), true).show());
        box.addView(time);
        daily.setOnCheckedChangeListener((b, on) -> {
            if (on) host.requestNotifications();
            host.settings().setDailySummary(on);
            host.render();
        });
        host.dialog().setTitle("Уведомления").setView(box).setPositiveButton("Готово", null).show();
    }

    /** «Внешний вид»: theme, motion, rounding, display currency and the artworks. */
    void showAppearance() {
        String[] modes = {"light", "dark", "system"};
        LinearLayout appearance = new LinearLayout(activity);
        appearance.setOrientation(LinearLayout.VERTICAL);
        appearance.setPadding(kit.dp(20), kit.dp(6), kit.dp(20), kit.dp(6));
        RadioGroup themes = new RadioGroup(activity);
        themes.setOrientation(RadioGroup.VERTICAL);
        String[] labels = {"Светлая", "Тёмная", "Авто"};
        for (int i = 0; i < labels.length; i++) {
            RadioButton option = new RadioButton(activity);
            option.setId(View.generateViewId());
            option.setMinimumHeight(kit.dp(48));
            option.setText(labels[i]);
            option.setTextColor(kit.ink);
            themes.addView(option);
            if (modes[i].equals(AuroraTheme.getMode(activity))) themes.check(option.getId());
        }
        appearance.addView(themes);
        Switch toggle = new Switch(activity);
        toggle.setText("Анимация интерфейса");
        toggle.setTextColor(kit.ink);
        toggle.setMinHeight(kit.dp(48));
        toggle.setChecked(motion.preferenceEnabled());
        toggle.setOnCheckedChangeListener((button, checked) -> motion.setEnabled(checked));
        appearance.addView(toggle, new LinearLayout.LayoutParams(-1, -2));
        kit.addNote(appearance, "Плавные переходы и эффекты", 12, kit.muted);
        Switch rounding = new Switch(activity);
        rounding.setText("Округлять суммы");
        rounding.setTextColor(kit.ink);
        rounding.setMinHeight(kit.dp(48));
        rounding.setChecked(Formats.getRounded());
        rounding.setOnCheckedChangeListener((button, checked) -> {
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
        AlertDialog dialog = host.dialog().setTitle("Внешний вид").setView(scroll)
                .setNegativeButton("Закрыть", null).create();
        themes.setOnCheckedChangeListener((choices, id) -> {
            for (int i = 0; i < choices.getChildCount(); i++) if (choices.getChildAt(i).getId() == id) {
                dialog.dismiss();
                host.setAppearance(modes[i]);
                return;
            }
        });
        host.show(dialog);
    }

    /** Living Art: on/off, when it changes, categories and how strongly it shows. Saved per device. */
    private void addLivingArt(LinearLayout box) {
        kit.addNote(box, "Художественные изображения", 19, kit.ink);
        Switch enabled = new Switch(activity);
        enabled.setText("Показывать изображения");
        enabled.setTextColor(kit.ink);
        enabled.setMinHeight(kit.dp(48));
        enabled.setChecked(LivingArt.enabled(activity));
        enabled.setOnCheckedChangeListener((b, on) -> {
            LivingArt.setEnabled(activity, on);
            host.render();
        });
        box.addView(enabled, new LinearLayout.LayoutParams(-1, -2));
        String[] modes = {LivingArt.MODE_LAUNCH, LivingArt.MODE_CARD, LivingArt.MODE_DAILY, LivingArt.MODE_FIXED};
        String[] labels = {"Смена при запуске", "Смена при открытии карточек", "Смена раз в день",
            "Постоянное изображение"};
        RadioGroup when = new RadioGroup(activity);
        for (int i = 0; i < modes.length; i++) {
            RadioButton option = new RadioButton(activity);
            option.setId(View.generateViewId());
            option.setText(labels[i]);
            option.setTextColor(kit.ink);
            option.setMinHeight(kit.dp(44));
            when.addView(option);
            if (modes[i].equals(LivingArt.mode(activity))) when.check(option.getId());
            String mode = modes[i];
            option.setOnClickListener(v -> {
                LivingArt.setMode(activity, mode);
                if (LivingArt.MODE_FIXED.equals(mode)) chooseFixedArt();
                else host.render();
            });
        }
        box.addView(when);
        kit.addNote(box, "Категории", 12, kit.muted, true);
        Set<String> chosen = new HashSet<>(LivingArt.categories(activity));
        Set<String> available = new HashSet<>();
        for (LivingArt.Art art : LivingArt.all()) available.add(art.getCategory());
        for (Map.Entry<String, String> category : LivingArt.CATEGORIES.entrySet()) {
            if (!available.contains(category.getKey())) continue;  // only categories with artworks in the app
            CheckBox check = new CheckBox(activity);
            check.setText(category.getValue());
            check.setTextColor(kit.ink);
            check.setMinHeight(kit.dp(44));
            check.setChecked(chosen.contains(category.getKey()));
            check.setOnCheckedChangeListener((b, on) -> {
                if (on) chosen.add(category.getKey());
                else chosen.remove(category.getKey());
                LivingArt.setCategories(activity, new HashSet<>(chosen));
                host.render();
            });
            box.addView(check);
        }
        kit.addNote(box, "Интенсивность", 12, kit.muted, true);
        SeekBar strength = new SeekBar(activity);
        strength.setMax(70);
        strength.setProgress(LivingArt.intensity(activity) - 10);
        strength.setContentDescription("Интенсивность изображений");
        strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (user) LivingArt.setIntensity(activity, value + 10);
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {}

            @Override public void onStopTrackingTouch(SeekBar bar) {
                host.render();
            }
        });
        box.addView(strength, new LinearLayout.LayoutParams(-1, kit.dp(48)));
    }

    private void chooseFixedArt() {
        List<LivingArt.Art> arts = LivingArt.all();
        String[] names = new String[arts.size()];
        for (int i = 0; i < arts.size(); i++)
            names[i] = LivingArt.CATEGORIES.get(arts.get(i).getCategory()) + " · " + (i + 1);
        host.dialog().setTitle("Постоянное изображение").setItems(names, (d, index) -> {
            LivingArt.setFixed(activity, arts.get(index).getName());
            host.render();
        }).setNegativeButton("Закрыть", null).show();
    }
}
