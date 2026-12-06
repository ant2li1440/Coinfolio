package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingButton;

import java.util.Collections;

/**
 * The top of a page: the «Coinfolio» row with the theme switch, search, the portfolio menu and
 * the eye; the «Назад» row of an inner page; the picture over the sign-in form.
 */
final class PageHeader {
    interface Host {
        boolean signedIn();
        /** A page with a back header: no search or menu in its brand row. */
        boolean subpage();
        boolean home();
        void toggleTheme();
        /** Opens the home list and shows or hides its search field. */
        void toggleSearch();
        /** The button that hides and shows amounts. */
        View eye();
        AlertDialog.Builder dialog();
        String uid();
        long generation();
        /** [uid]'s session [generation] is still the open one. */
        boolean sameSession(String uid, long generation);
        void openHistory();
        void refreshPrices();
        void exportExcel();
        void exportJson();
        void importJson();
        void openSettings();
        void back();
    }

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    /** The theme switch drawn last; the theme change grows from it. */
    View themeToggle;

    PageHeader(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    /** The «Coinfolio» row with its buttons. */
    void addBrand(LinearLayout content) {
        boolean dark = kit.palette.dark;
        LinearLayout brand = kit.horizontal();
        TextView title = kit.text("Coinfolio", 23, kit.ink, false);
        title.setTypeface(VogueTheme.logo(activity));
        title.setTextSize(27);
        title.setLetterSpacing(0f);
        brand.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        String switchTo = dark ? "Включить светлую тему" : "Включить тёмную тему";
        View toggle = kit.icon(dark ? "sun" : "moon", switchTo, host::toggleTheme);
        brand.addView(toggle, new LinearLayout.LayoutParams(kit.dp(48), kit.dp(48)));
        themeToggle = toggle;
        // Search belongs to the asset list; pages like «Анализ портфеля» have nothing to search.
        boolean page = host.subpage();
        if (host.signedIn()) {
            if (!page) kit.addIcon(brand, "search", "Поиск активов", host::toggleSearch);
            if (!page) kit.addIcon(brand, "more", "Действия портфеля", this::showMenu);
            if (!host.home()) brand.addView(host.eye(), new LinearLayout.LayoutParams(kit.dp(48), kit.dp(48)));
        }
        content.addView(brand);
    }

    /** The «Портфель» menu; a choice made after the account changed does nothing. */
    void showMenu() {
        String uid = host.uid();
        long generation = host.generation();
        String[] items = {"История портфеля", "Обновить цены", "Экспорт в Excel", "Экспорт JSON", "Импорт JSON",
                "Настройки"};
        host.dialog().setTitle("Портфель").setItems(items, (d, index) -> {
            if (!host.sameSession(uid, generation)) return;
            if (index == 0) host.openHistory();
            else if (index == 1) host.refreshPrices();
            else if (index == 2) host.exportExcel();
            else if (index == 3) host.exportJson();
            else if (index == 4) host.importJson();
            else host.openSettings();
        }).setNegativeButton("Закрыть", null).show();
    }

    /** The back button and the title of an inner page. */
    void addBack(LinearLayout content, String title) {
        HeadingButton back = new HeadingButton("back", "Назад", host::back);
        content.addView(kit.heading(new Heading(title, 20, back, null, null, Collections.emptyList())));
    }

    /** The picture above the sign-in form, with an optional caption. */
    void addPicture(LinearLayout content, String title, String subtitle) {
        FrameLayout frame = new FrameLayout(activity);
        LivingArt.Art art = LivingArt.pick(activity, "welcome", null, kit.palette.dark);
        frame.addView(new LivingArtView(activity, art, true), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout caption = new LinearLayout(activity);
        caption.setOrientation(LinearLayout.VERTICAL);
        caption.setPadding(kit.dp(14), kit.dp(12), kit.dp(12), 0);
        if (!title.isEmpty()) {
            kit.addText(caption, title, 18, kit.ink, true);
            kit.addText(caption, subtitle, 12, kit.muted, false);
            frame.addView(caption, new FrameLayout.LayoutParams(-1, -2));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, kit.dp(128));
        lp.setMargins(0, kit.dp(4), 0, 0);
        content.addView(frame, lp);
    }
}
