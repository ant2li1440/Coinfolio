package com.coinfolio.portfolio;

import android.content.Context;
import android.graphics.Rect;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingButton;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.PageAction;
import com.coinfolio.portfolio.ui.kit.PageContent;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.kit.RevealsTop;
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
 * «Покупки», a page drawn by Compose: the heading with back, order and export, the count and column labels, and the
 * rows, which Compose builds lazily ([PurchasesHost]); the page scrolls by itself. Its heading and table are parts of
 * the page, at the top of the list.
 */
final class PurchasesPage {
    /** What the page needs from the activity. */
    interface Host {
        boolean amountsHidden();
        /** True when purchases, assets and operations are loaded without errors. */
        boolean ledgerReady();
        List<Portfolio.Purchase> purchases();
        /** [purchases] as the pages show them, in their order: each at the rate of its day (DisplayLedger). */
        default List<Portfolio.Purchase> shownPurchases() {
            return purchases();
        }
        Portfolio.Asset asset(String coin);
        PurchasesViewModel model();
        /** The control that shows or hides all amounts. */
        HeadingEye eye();
        void back();
        void chooseExport();
        void addPurchase();
        void purchaseActions(Portfolio.Purchase purchase);
        /** Shows [page], drawn by Compose with [top] as its top row, where the scrolling column was. */
        void showPage(PageContent page, RevealsTop top);
        /** True while the account that opened a dialog is still the signed-in one. */
        BooleanSupplier session();
        KitDialog.Builder question();
        void render();
    }

    private final Context context;
    private final ViewKit kit;
    private final Host host;
    private PurchasesHost purchasesHost;
    /** The button to add a purchase under the rows, from the last [addTo]; null when it is above them. */
    private PageAction below;

    PurchasesPage(Context context, ViewKit kit, Host host) {
        this.context = context;
        this.kit = kit;
        this.host = host;
    }

    /** The Compose rows, created on first use. */
    PurchasesHost purchasesHost() {
        if (purchasesHost == null) purchasesHost = new PurchasesHost(host.model(),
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

    /** Adds the page's parts above the rows to [parts]: the heading, then the table. */
    void addTo(List<PagePart> parts) {
        HeadingButton back = new HeadingButton("back", text(R.string.to_portfolio), host::back);
        parts.add(kit.headingPart(new Heading(text(R.string.purchases), 22, back, null, host.eye(), Arrays.asList(
                new HeadingButton("filter", text(R.string.purchase_order), this::showOrder),
                new HeadingButton("download", text(R.string.export), host::chooseExport)))));
        List<Portfolio.Purchase> purchases = host.purchases();
        Map<String, String> symbols = new HashMap<>();
        for (Portfolio.Purchase p : purchases) symbols.put(p.coin, host.asset(p.coin).symbol);
        boolean ready = host.ledgerReady();
        host.model().show(new ArrayList<>(purchases), symbols, host.amountsHidden(), ready,
                new ArrayList<>(host.shownPurchases()));
        PageAction add = new PageAction(new ButtonLabel(text(R.string.add_purchase_button), null),
                kit.pageButtonLook(1), true, host::addPurchase);
        PurchasesTableState table;
        below = null;
        if (!ready) {
            table = new PurchasesTableState(true, "", false, null);
        } else {
            int count = purchases.size();
            String label = Texts.plural(context, R.plurals.purchases_count, count, count);
            // A long table keeps the button above the rows, a short one below them (as before).
            boolean above = count > 12;
            table = new PurchasesTableState(false, label, count == 0, above ? add : null);
            if (!above) below = add;
        }
        parts.add(PurchasesTable.part(table, KitColors.from(kit.palette), kit.motion()));
    }

    /**
     * Shows the page: its list, with [parts] (the page's parts, [addTo] among them) and the column's [padding] (in
     * pixels) round them at its top, where the scrolling column was.
     */
    void show(List<PagePart> parts, Rect padding) {
        purchasesHost().attach(parts, padding, below, kit.palette, kit.motion());
        host.showPage(purchasesHost(), purchasesHost());
    }

    /** «Сначала новые» or «Сначала старые». */
    void showOrder() {
        BooleanSupplier session = host.session();
        PurchasesViewModel model = host.model();
        host.question().setTitle(text(R.string.purchase_order))
                .setSingleChoiceItems(new String[]{text(R.string.newest_first), text(R.string.oldest_first)},
                        model.getNewestFirst() ? 0 : 1, (dialog, index) -> {
                            dialog.dismiss();
                            if (!session.getAsBoolean()) return;
                            model.setNewestFirst(index == 0);
                            host.render();
                        }).setNegativeButton(text(R.string.close), null).show();
    }

    private String text(int id) {
        return Texts.get(context, id);
    }
}
