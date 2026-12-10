package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitPages;
import com.coinfolio.portfolio.ui.kit.LedgerLine;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.kit.KitFormLineView;
import com.coinfolio.portfolio.ui.others.AssetRow;
import com.coinfolio.portfolio.ui.others.OtherAssetsEntry;
import com.coinfolio.portfolio.ui.others.OtherEntryFrame;
import com.coinfolio.portfolio.ui.others.OtherAssetsPage;
import com.coinfolio.portfolio.ui.others.OtherAssetsState;
import com.coinfolio.portfolio.ui.others.OtherEntryLook;
import com.coinfolio.portfolio.ui.portfolio.SectionRow;
import com.coinfolio.portfolio.ui.portfolio.SoldCoins;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * «Другие активы» (cash, deposits, gold, property: part of total capital, kept out of crypto
 * analytics), their row on the home page and the coins sold out. Only draws and collects input:
 * saving goes through the activity, which owns the cloud repository.
 */
final class OtherAssetsScreen {
    /** What the page needs from the activity that shows it. */
    interface Host {
        boolean amountsHidden();
        /** True when purchases, assets and operations are loaded without errors. */
        boolean ledgerReady();
        List<Portfolio.OtherAsset> otherAssets();
        /** The portfolio figures, or null when they cannot be calculated. */
        PortfolioAnalytics.Snapshot snapshot();
        Portfolio.Asset asset(String coin);
        void openOperations(String coin);
        void openOtherAssets();
        void render();
        /** Says why when an edit cannot start now (amounts hidden, no account, ledger loading). */
        boolean canEdit();
        /** True while the account that opened a form is still the signed-in one. */
        BooleanSupplier session();
        void save(Portfolio.OtherAsset asset);
        void delete(String id);
        KitDialog.Builder question();
        void showForm(Dialog dialog);
    }

    static final String PRIVATE_VALUE = "••••";

    /** What the form's fields say: no hint, and a screen reader reads each as it is, as it read their EditTexts. */
    private static final KitFieldWords NO_WORDS = new KitFieldWords("", "");
    /** The row «Другие активы» on the home page is 10dp under what is over it. */
    private static final int ENTRY_TOP = 10;

    private final Activity activity;
    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;
    private final OtherAssetsPage page;
    private boolean closedExpanded;

    OtherAssetsScreen(Activity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.motion = motion;
        this.host = host;
        this.page = new OtherAssetsPage(() -> showEditor(null));
    }

    private String money(double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.money(value);
    }

    /** USD value of the manual assets with a known rate; null when one has no rate yet. */
    Double totalUsd() {
        double sum = 0;
        for (Portfolio.OtherAsset a : host.otherAssets()) {
            Double usd = Formats.toUsd(a.value, a.currency);
            if (usd == null) return null;
            sum += usd;
        }
        return sum;
    }

    /**
     * The «Другие активы» page under its heading: the list, the add button and the total capital, as a part of the
     * page's Compose view; null until the ledger is loaded.
     */
    PagePart part() {
        if (!host.ledgerReady()) return null;
        List<AssetRow> rows = new ArrayList<>();
        for (Portfolio.OtherAsset a : host.otherAssets()) {
            Double usd = Formats.toUsd(a.value, a.currency);
            String converted = "USD".equals(a.currency) && "USD".equals(Formats.getCurrency()) ? ""
                    : usd == null ? "курс не загружен" : money(usd);
            String value = host.amountsHidden() ? PRIVATE_VALUE : Formats.moneyIn(a.value, a.currency);
            String spoken = a.name + " " + a.currency + ". " + value + ". Изменить или удалить";
            rows.add(new AssetRow(new LedgerLine(a.name, a.currency, value, converted, kit.ink, spoken),
                    () -> showEditor(a)));
        }
        Double total = rows.isEmpty() ? null : totalUsd();
        PortfolioAnalytics.Snapshot snapshot = host.snapshot();
        String capital = total != null && snapshot != null && snapshot.complete
                ? money(snapshot.totalValue + total) : null;
        return page.part(new OtherAssetsState(rows, capital), KitColors.from(kit.palette), motion.enabled());
    }

    /**
     * Home: one row with the other assets' total that opens their page, easy to find, 10dp under what is over it, as
     * a part of the page; null while the ledger loads.
     */
    PagePart entry() {
        if (!host.ledgerReady()) return null;
        List<Portfolio.OtherAsset> assets = host.otherAssets();
        Double total = totalUsd();
        String amount = assets.isEmpty() ? I18n.t("Добавить", "Add") : host.amountsHidden() ? PRIVATE_VALUE
                : total == null ? I18n.t("курс не загружен", "rate not loaded") : money(total);
        String detail = assets.isEmpty() ? I18n.t("наличные, вклады, золото", "cash, deposits, gold")
                : assets.size() + " " + Formats.plural(assets.size(), "актив", "актива", "активов");
        OtherEntryLook look = new OtherEntryLook(detail, amount, assets.isEmpty() ? kit.accent : kit.ink, kit.ink,
                kit.muted);
        String spoken = I18n.t("Другие активы: ", "Other assets: ") + amount + ". " + I18n.t("Открыть", "Open");
        OtherEntryFrame frame = new OtherEntryFrame(kit.lightSurface(kit.palette.card, kit.line, 1, 14), spoken,
                host::openOtherAssets);
        return KitPages.spaced(OtherAssetsEntry.part(look, frame, motion::enabled), ENTRY_TOP, 0);
    }

    /** Opens or folds the list of coins sold out, as its «Показать» / «Свернуть» link does. */
    void setClosedExpanded(boolean expanded) {
        closedExpanded = expanded;
    }

    /**
     * «Проданные монеты» for the home page: coins sold out keep their history, their realised result and their
     * operations one tap away. Null while the ledger loads, or when no coin is sold out.
     */
    SoldCoins closed() {
        if (!host.ledgerReady()) return null;
        PortfolioAnalytics.Snapshot data = host.snapshot();
        if (data == null) return null;
        List<PortfolioAnalytics.Row> closed = new ArrayList<>();
        for (PortfolioAnalytics.Row row : data.rows)
            if (row.holding != null && row.holding.balanceValid && row.holding.quantity == 0
                    && row.holding.purchasedQuantity > 0) closed.add(row);
        if (closed.isEmpty()) return null;
        String link = closedExpanded ? I18n.t("Свернуть", "Collapse")
                : I18n.t("Показать · ", "Show · ") + closed.size();
        List<SectionRow> rows = new ArrayList<>();
        if (closedExpanded) {
            for (PortfolioAnalytics.Row row : closed) rows.add(soldRow(row));
        }
        return new SoldCoins(link, () -> {
            closedExpanded = !closedExpanded;
            host.render();
        }, rows);
    }

    /** A coin sold out: its realised result and how much was sold; it opens its operations. */
    private SectionRow soldRow(PortfolioAnalytics.Row row) {
        Portfolio.Asset a = host.asset(row.coin);
        String coin = row.coin;
        double r = row.holding.realized;
        String result = host.amountsHidden() ? PRIVATE_VALUE : Formats.signedMoney(r);
        String sold = I18n.t("продано ", "sold ")
                + (host.amountsHidden() ? PRIVATE_VALUE : Formats.quantity(row.holding.soldQuantity));
        String spoken = a.name + ": " + I18n.t("продана, результат ", "sold, result ") + result + ". "
                + I18n.t("Открыть операции", "Open operations");
        LedgerLine line = new LedgerLine(a.symbol, a.name, result, sold, kit.tone(r < 0 ? kit.negative : kit.positive),
                spoken);
        return new SectionRow(line, () -> host.openOperations(coin));
    }

    /** The add / edit form; [existing] is null for a new asset. */
    void showEditor(Portfolio.OtherAsset existing) {
        if (!host.canEdit()) return;
        BooleanSupplier session = host.session();
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(kit.dp(20), kit.dp(8), kit.dp(20), kit.dp(8));
        KitFieldState name = new KitFieldState(existing == null ? "" : existing.name);
        kit.field(box, "Название (например, «Вклад в банке»)", name, NO_WORDS, KitKeyboard.TEXT);
        // «Стоимость» apart from its field: the currencies go between them.
        kit.addFormNote(box, "Стоимость", 13, kit.muted);
        KitFieldState value = new KitFieldState(existing == null ? "" : Double.toString(existing.value));
        kit.field(box, value, NO_WORDS, KitKeyboard.DECIMAL);
        String[] codes = {"USD", "RUB", "EUR"};
        String shown = Formats.getCurrency();
        String[] currency = {existing != null ? existing.currency
                : "RUB".equals(shown) || "EUR".equals(shown) ? shown : "USD"};
        View[] holder = new View[1];
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            if (holder[0] != null) box.removeView(holder[0]);
            holder[0] = kit.options(codes, Arrays.asList(codes).indexOf(currency[0]), "Валюта: ", i -> {
                currency[0] = codes[i];
                draw[0].run();
            });
            box.addView(holder[0], 2);
        };
        draw[0].run();
        KitFormLineView error = kit.formLine(12, kit.negative, false);
        box.addView(error);
        ScrollView container = new ScrollView(activity);
        container.addView(box);
        KitDialog.Builder builder = host.question().setTitle(existing == null ? "Другой актив" : "Изменить актив")
                .setView(container).setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null);
        if (existing != null) builder.setNeutralButton("Удалить", (d, w) -> {
            if (session.getAsBoolean()) host.delete(existing.id);
        });
        KitDialog dialog = builder.create();
        // «Сохранить» saves only what is right, and says what is wrong otherwise: the form stays open until then.
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            try {
                Portfolio.OtherAsset asset = new Portfolio.OtherAsset(
                        existing == null ? UUID.randomUUID().toString() : existing.id,
                        name.getText().trim(), ViewKit.number(value.getText()), currency[0]);
                Portfolio.validate(asset);
                host.save(asset);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException ? "Укажите стоимость числом." : ex.getMessage());
            }
        });
        host.showForm(dialog);
    }
}
