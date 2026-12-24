package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.kit.DialogForm;
import com.coinfolio.portfolio.ui.kit.FormChoice;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormTint;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;
import com.coinfolio.portfolio.ui.kit.KitPages;
import com.coinfolio.portfolio.ui.kit.LedgerLine;
import com.coinfolio.portfolio.ui.kit.PagePart;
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
        /**
         * What the exchanges counted in the portfolio hold, in USD, as the home page's value counts them; by default
         * nothing.
         */
        default double exchangesValue() {
            return 0;
        }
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
        /** Where the form is kept across a recreation (FormMemory); by default nowhere: a memory no one saves. */
        default FormMemory forms() {
            return new FormMemory();
        }
    }

    static final String PRIVATE_VALUE = "••••";
    /** The other-asset form in FormMemory. */
    static final String KIND = "otherAsset";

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
     * The «Другие активы» page under its heading: the list, the add button and the total capital (the portfolio's
     * value as the home page says it, with its exchanges, and the other assets), as a part of the page's Compose
     * view; null until the ledger is loaded.
     */
    PagePart part() {
        if (!host.ledgerReady()) return null;
        List<AssetRow> rows = new ArrayList<>();
        for (Portfolio.OtherAsset a : host.otherAssets()) {
            Double usd = Formats.toUsd(a.value, a.currency);
            String converted = "USD".equals(a.currency) && "USD".equals(Formats.getCurrency()) ? ""
                    : usd == null ? text(R.string.rate_not_loaded) : money(usd);
            String value = host.amountsHidden() ? PRIVATE_VALUE : Formats.moneyIn(a.value, a.currency);
            String spoken = Texts.get(activity, R.string.other_asset_said, a.name, a.currency, value);
            rows.add(new AssetRow(new LedgerLine(a.name, a.currency, value, converted, kit.ink, spoken),
                    () -> showEditor(a)));
        }
        Double total = rows.isEmpty() ? null : totalUsd();
        PortfolioAnalytics.Snapshot snapshot = host.snapshot();
        String capital = total != null && snapshot != null && snapshot.complete
                ? money(snapshot.totalValue + host.exchangesValue() + total) : null;
        return page.part(new OtherAssetsState(rows, capital), KitColors.from(kit.palette), motion.enabled());
    }

    /**
     * Home: one row with the other assets' total that opens their page, easy to find, 10dp under what is over it, as
     * a part of the page; null while the ledger loads, and with no other asset: the first one is added where a coin
     * is, on the page the «+» opens («Добавить другой актив»).
     */
    PagePart entry() {
        if (!host.ledgerReady()) return null;
        List<Portfolio.OtherAsset> assets = host.otherAssets();
        if (assets.isEmpty()) return null;
        Double total = totalUsd();
        String amount = host.amountsHidden() ? PRIVATE_VALUE
                : total == null ? text(R.string.rate_not_loaded) : money(total);
        String detail = Texts.plural(activity, R.plurals.assets_count, assets.size(), assets.size());
        OtherEntryLook look = new OtherEntryLook(detail, amount, kit.ink, kit.ink, kit.muted);
        String spoken = Texts.get(activity, R.string.other_assets_said, amount);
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
        String link = closedExpanded ? text(R.string.collapse)
                : Texts.get(activity, R.string.show_count, closed.size());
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
        String sold = Texts.get(activity, R.string.sold_quantity,
                host.amountsHidden() ? PRIVATE_VALUE : Formats.quantity(row.holding.soldQuantity));
        String spoken = Texts.get(activity, R.string.sold_coin_said, a.name, result);
        LedgerLine line = new LedgerLine(a.symbol, a.name, result, sold, kit.tone(r < 0 ? kit.negative : kit.positive),
                spoken);
        return new SectionRow(line, () -> host.openOperations(coin));
    }

    /** The add / edit form; [existing] is null for a new asset. */
    void showEditor(Portfolio.OtherAsset existing) {
        if (!host.canEdit()) return;
        BooleanSupplier session = host.session();
        FormMemory.Form kept = host.forms().open(KIND, args(existing));
        KitFieldState name = kept.field("name", existing == null ? "" : existing.name);
        KitFieldState value = kept.field("value", existing == null ? "" : Double.toString(existing.value));
        List<String> codes = Arrays.asList("USD", "RUB", "EUR");
        String shown = Formats.getCurrency();
        // The currency chosen, kept with the form.
        String[] currency = kept.words("currency", 1);
        if (currency[0] == null) currency[0] = existing != null ? existing.currency
                : "RUB".equals(shown) || "EUR".equals(shown) ? shown : "USD";
        FormChoice currencies = new FormChoice(codes, codes.indexOf(currency[0]), text(R.string.currency_said),
                i -> currency[0] = codes.get(i));
        KitLineText error = new KitLineText();
        // «Стоимость» apart from its field: the currencies go between them.
        List<FormPart> form = Arrays.asList(
                KitForm.field(text(R.string.other_asset_name_hint), name, NO_WORDS, KitKeyboard.TEXT),
                KitForm.note(text(R.string.value), 13, FormTone.MUTED), KitForm.options(currencies),
                KitForm.field(null, value, NO_WORDS, KitKeyboard.DECIMAL),
                KitForm.line(error, 12, new FormTint(FormTone.NEGATIVE), false));
        KitDialog.Builder builder = host.question()
                .setTitle(text(existing == null ? R.string.other_asset : R.string.edit_asset))
                .setForm(new DialogForm(activity, form, kit.formLook()))
                .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.save), null);
        if (existing != null) builder.setNeutralButton(text(R.string.delete), (d, w) -> {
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
                error.setText(ex instanceof NumberFormatException ? text(R.string.enter_value_as_number)
                        : ex.getMessage());
            }
        });
        host.showForm(dialog);
        kept.shown(dialog);
    }

    /** What opens the form of [existing] (null: a new asset) again: the asset as it was when the form opened. */
    private static Bundle args(Portfolio.OtherAsset existing) {
        Bundle args = new Bundle();
        if (existing == null) return args;
        args.putString("asset", existing.id);
        args.putString("name", existing.name);
        args.putDouble("value", existing.value);
        args.putString("currency", existing.currency);
        return args;
    }

    /**
     * Opens the form kept before a recreation (FormMemory) again, for the asset it edited or a new one. The other
     * assets may come after the rest of the portfolio has loaded: an asset not among them yet is edited as the form
     * had it.
     */
    void reopen(Bundle args) {
        String id = args.getString("asset");
        Portfolio.OtherAsset existing = null;
        for (Portfolio.OtherAsset a : host.otherAssets()) if (a.id.equals(id)) existing = a;
        if (id != null && existing == null) {
            existing = new Portfolio.OtherAsset(id, args.getString("name"), args.getDouble("value"),
                    args.getString("currency"));
        }
        showEditor(existing);
    }

    private String text(int id) {
        return Texts.get(activity, id);
    }
}
