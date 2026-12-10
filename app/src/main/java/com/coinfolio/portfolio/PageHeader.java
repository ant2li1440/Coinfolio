package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Rect;
import android.view.View;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingButton;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.KitPages;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.portfolio.InnerBrand;
import com.coinfolio.portfolio.ui.portfolio.InnerBrandView;

import java.util.Collections;
import java.util.List;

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
    /** The «Coinfolio» row drawn last as a View of the page's column; the theme change grows from its theme switch. */
    InnerBrandView brand;
    /** Where the theme switch of the row drawn last in a page's Compose view is: the view, and where in it. */
    private View drawnIn;
    private Rect drawnAt;

    PageHeader(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    /** The «Coinfolio» row with its buttons. */
    void addBrand(LinearLayout content) {
        brand = kit.brand(innerBrand());
        drawnIn = null;
        drawnAt = null;
        content.addView(brand);
    }

    /** The «Coinfolio» row with its buttons, as a part of a page drawn as one Compose view. */
    void addBrand(List<PagePart> page) {
        brand = null;
        drawnIn = null;
        drawnAt = null;
        page.add(kit.brandPart(innerBrand(), (view, at) -> {
            drawnIn = view;
            drawnAt = at;
        }));
    }

    private InnerBrand innerBrand() {
        boolean signedIn = host.signedIn();
        // Search belongs to the asset list; pages like «Анализ портфеля» have nothing to search.
        boolean list = signedIn && !host.subpage();
        Runnable search = list ? host::toggleSearch : null;
        Runnable menu = list ? this::showMenu : null;
        HeadingEye eye = signedIn && !host.home() ? host.eye() : null;
        return new InnerBrand(kit.palette.dark, host::toggleTheme, search, menu, eye);
    }

    /** The view the theme switch drawn last is in, or null; the theme change grows from it. */
    View themeSwitchView() {
        return brand != null ? brand : drawnIn;
    }

    /** Where in [themeSwitchView] the theme switch is, or null where not known. */
    Rect themeSwitchPlace() {
        return brand != null ? brand.getThemeSwitch() : drawnAt;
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
        content.addView(kit.heading(back(title)));
    }

    /** The back button and the title of an inner page drawn as one Compose view. */
    void addBack(List<PagePart> page, String title) {
        page.add(kit.headingPart(back(title)));
    }

    private Heading back(String title) {
        HeadingButton back = new HeadingButton("back", "Назад", host::back);
        return new Heading(title, 20, back, null, null, Collections.emptyList());
    }

    /**
     * The picture above the sign-in form, as a part of the page drawn as one Compose view: an artwork as wide as the
     * page, 128dp high, 4dp under the row over it.
     */
    void addPicture(List<PagePart> page) {
        LivingArt.Art art = LivingArt.pick(activity, "welcome", null, kit.palette.dark);
        page.add(KitPages.spaced(LivingArtKt.artPart(art, kit.dp(128), true), 4, 0));
    }

    /** The picture above the sign-in form: an artwork as wide as the page, 128dp high, 4dp under the row over it. */
    void addPicture(LinearLayout content) {
        LivingArt.Art art = LivingArt.pick(activity, "welcome", null, kit.palette.dark);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, kit.dp(128));
        place.setMargins(0, kit.dp(4), 0, 0);
        content.addView(new LivingArtView(activity, art, true), place);
    }
}
