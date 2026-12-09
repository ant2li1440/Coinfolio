package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingButton;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.portfolio.InnerBrand;
import com.coinfolio.portfolio.ui.portfolio.InnerBrandView;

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
        /** The eye that hides and shows amounts. */
        HeadingEye eye();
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
    /** The «Coinfolio» row drawn last; the theme change grows from its theme switch. */
    InnerBrandView brand;

    PageHeader(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    /** The «Coinfolio» row with its buttons. */
    void addBrand(LinearLayout content) {
        boolean signedIn = host.signedIn();
        // Search belongs to the asset list; pages like «Анализ портфеля» have nothing to search.
        boolean list = signedIn && !host.subpage();
        Runnable search = list ? host::toggleSearch : null;
        Runnable menu = list ? this::showMenu : null;
        HeadingEye eye = signedIn && !host.home() ? host.eye() : null;
        brand = kit.brand(new InnerBrand(kit.palette.dark, host::toggleTheme, search, menu, eye));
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
