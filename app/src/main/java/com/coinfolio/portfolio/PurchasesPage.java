package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingButton;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.PageAction;
import com.coinfolio.portfolio.ui.purchases.PurchasesHost;
import com.coinfolio.portfolio.ui.purchases.PurchasesTable;
import com.coinfolio.portfolio.ui.purchases.PurchasesTableState;
import com.coinfolio.portfolio.ui.purchases.PurchasesViewModel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * «Покупки»: the header with back, order and export, the count and column labels, and the rows,
 * which Compose builds lazily ([PurchasesHost]); the page scrolls by itself.
 */
final class PurchasesPage {
    /** What the page needs from the activity. */
    interface Host {
        boolean amountsHidden();
        /** True when purchases, assets and operations are loaded without errors. */
        boolean ledgerReady();
        List<Portfolio.Purchase> purchases();
        Portfolio.Asset asset(String coin);
        PurchasesViewModel model();
        /** The control that shows or hides all amounts. */
        HeadingEye eye();
        void back();
        void chooseExport();
        void addPurchase();
        void purchaseActions(Portfolio.Purchase purchase);
        /** Puts [page] where the scrolling column was. */
        void showComposePage(View page);
        /** True while the account that opened a dialog is still the signed-in one. */
        BooleanSupplier session();
        AlertDialog.Builder dialog();
        void render();
    }

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    private PurchasesHost purchasesHost;

    PurchasesPage(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    /** The Compose rows, created on first use. */
    PurchasesHost purchasesHost() {
        if (purchasesHost == null) purchasesHost = new PurchasesHost(activity, host.model(),
                purchase -> {
                    host.purchaseActions(purchase);
                    return kotlin.Unit.INSTANCE;
                });
        return purchasesHost;
    }

    /** Another account: the rows' scroll position starts again. */
    void reset() {
        if (purchasesHost != null) purchasesHost.reset();
    }

    /** Draws the page: [content] becomes the first item of the Compose list. */
    void render(LinearLayout content) {
        HeadingButton back = new HeadingButton("back", "К портфелю", host::back);
        content.addView(kit.heading(new Heading("Покупки", 22, back, null, host.eye(), Arrays.asList(
                new HeadingButton("filter", "Порядок покупок", this::showOrder),
                new HeadingButton("download", "Экспорт", host::chooseExport)))));
        List<Portfolio.Purchase> purchases = host.purchases();
        Map<String, String> symbols = new HashMap<>();
        for (Portfolio.Purchase p : purchases) symbols.put(p.coin, host.asset(p.coin).symbol);
        boolean ready = host.ledgerReady();
        host.model().show(new ArrayList<>(purchases), symbols, host.amountsHidden(), ready);
        PageAction add = new PageAction(new ButtonLabel("+  Добавить покупку", null), kit.pageButtonLook(1), true,
                host::addPurchase);
        PurchasesTableState table;
        PageAction below = null;
        if (!ready) {
            table = new PurchasesTableState(true, "", false, null);
        } else {
            int count = purchases.size();
            String label = count + " " + Formats.plural(count, "покупка", "покупки", "покупок");
            // A long table keeps the button above the rows, a short one below them (as before).
            boolean above = count > 12;
            table = new PurchasesTableState(false, label, count == 0, above ? add : null);
            if (!above) below = add;
        }
        content.addView(new PurchasesTable(activity).view(table, KitColors.from(kit.palette), kit.motion()));
        host.showComposePage(purchasesHost().getView());
        purchasesHost().attach(content, below, kit.palette, 12, kit.motion());
    }

    /** «Сначала новые» or «Сначала старые». */
    void showOrder() {
        BooleanSupplier session = host.session();
        PurchasesViewModel model = host.model();
        host.dialog().setTitle("Порядок покупок")
                .setSingleChoiceItems(new String[]{"Сначала новые", "Сначала старые"},
                        model.getNewestFirst() ? 0 : 1, (dialog, index) -> {
                            dialog.dismiss();
                            if (!session.getAsBoolean()) return;
                            model.setNewestFirst(index == 0);
                            host.render();
                        }).setNegativeButton("Закрыть", null).show();
    }
}
