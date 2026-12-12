package com.coinfolio.portfolio;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;

import androidx.activity.ComponentActivity;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.DialogForm;
import com.coinfolio.portfolio.ui.kit.FormButton;
import com.coinfolio.portfolio.ui.kit.FormCoin;
import com.coinfolio.portfolio.ui.kit.FormEdges;
import com.coinfolio.portfolio.ui.kit.FormFind;
import com.coinfolio.portfolio.ui.kit.FormFinds;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormTint;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import kotlinx.coroutines.CoroutineScope;

/**
 * Choosing the coin of an operation: the list of known coins, the CoinGecko search and the form
 * for a coin's id, name and ticker. A new coin is shown at once and saved through the activity;
 * if the cloud refuses it, the previous definition comes back. Chosen for what is not a form itself (a new
 * purchase), the open one of them is kept across a recreation (FormMemory) and opens again ([reopen]).
 */
final class CoinPicker {
    /** The coin picker's forms in FormMemory: the list of coins, the search and a coin's details. */
    static final String CHOICE = "coinChoice";
    static final String SEARCH = "coinSearch";
    static final String DETAILS = "coinDetails";

    /** What the dialogs need from the activity. */
    interface Host {
        /** True while the account that opened a dialog is still the signed-in one. */
        BooleanSupplier session();
        /** Where the open account's work runs; cancelled when another account or portfolio is opened. */
        CoroutineScope sessionScope();
        /** False without a cloud repository: coins cannot be added then. */
        boolean canSave();
        /** Every coin the portfolio knows: the built-in ones, the added ones and those in the ledger. */
        List<Portfolio.Asset> assets();
        /** The coins added by the user, by id; changed in place. */
        Map<String, Portfolio.Asset> customAssets();
        /** Saves [asset] in the cloud; [answered] gets null or the error. */
        void save(Portfolio.Asset asset, Consumer<String> answered);
        /** A question (a title, a text and buttons) or a form, drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        /** Shows [dialog] with the app's motion and theme (AccountDialogs.show). */
        void show(Dialog dialog);
        void render();
        /** The open form and what is typed in it, kept across a recreation; by default kept by nobody. */
        default FormMemory forms() {
            return new FormMemory();
        }
    }

    private final ComponentActivity activity;
    private final ViewKit kit;
    private final Host host;
    private final MainTimers timers;

    CoinPicker(ComponentActivity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
        this.timers = new MainTimers(activity);
    }

    private String text(int id) {
        return Texts.get(activity, id);
    }

    /** Whether [kind] is one of the coin picker's forms kept in FormMemory. */
    static boolean kept(String kind) {
        return CHOICE.equals(kind) || SEARCH.equals(kind) || DETAILS.equals(kind);
    }

    /** «Выберите монету» for a form that is kept itself: it is not kept. */
    void choose(Consumer<Portfolio.Asset> picked) {
        choose(null, picked);
    }

    /**
     * «Выберите монету»: a list of every known coin, or «Добавить монету». [kept] is what opens it, and the search and
     * the coin's details after it, again after a recreation (FormMemory: what the coin is chosen for); null when they
     * are not kept.
     */
    void choose(Bundle kept, Consumer<Portfolio.Asset> picked) {
        BooleanSupplier session = host.session();
        List<Portfolio.Asset> available = host.assets();
        FormMemory.Form memory = kept == null ? null : host.forms().open(CHOICE, kept);
        String[] coin = memory == null ? new String[1] : memory.words("coin", 1);
        CoinChoice choice = new CoinChoice(available, kit.coinSigns(available), place(available, coin[0]),
                at -> coin[0] = available.get(at).id);
        List<FormPart> form = Collections.singletonList(choice.part());
        KitDialog dialog = host.question().setTitle(text(R.string.choose_coin))
                .setForm(new DialogForm(activity, form, kit.formLook(), new FormEdges(18, 12)))
                .setPositiveButton(text(R.string.proceed), (d, w) -> {
                    if (session.getAsBoolean()) picked.accept(available.get(choice.getChosen()));
                })
                .setNeutralButton(text(R.string.add_coin), (d, w) -> {
                    if (session.getAsBoolean()) search(kept, picked);
                })
                .setNegativeButton(text(R.string.cancel), null).create();
        host.show(dialog);
        if (memory != null) memory.shown(dialog);
    }

    /** The place of the coin [id] in [coins]; -1 if it is not there. */
    private static int place(List<Portfolio.Asset> coins, String id) {
        for (int i = 0; i < coins.size(); i++) if (coins.get(i).id.equals(id)) return i;
        return -1;
    }

    /**
     * Opens the coin picker's form [kind] kept before a recreation (FormMemory) again, for what [args] says; the coin
     * chosen in it goes to [picked].
     */
    void reopen(String kind, Bundle args, Consumer<Portfolio.Asset> picked) {
        if (CHOICE.equals(kind)) choose(args, picked);
        else if (SEARCH.equals(kind)) search(args, picked);
        else if (DETAILS.equals(kind)) confirm(null, args, picked);
    }

    /** «Добавить монету», not kept. */
    void search(Consumer<Portfolio.Asset> picked) {
        search(null, picked);
    }

    /**
     * «Добавить монету»: search CoinGecko by name or ticker, or enter the coin by hand. Kept for [kept] (see [choose]):
     * what is typed to search for; what was found is searched for again.
     */
    void search(Bundle kept, Consumer<Portfolio.Asset> picked) {
        if (!host.canSave()) return;
        BooleanSupplier session = host.session();
        // The search is the work of the account that opened the dialog: when another one opens, it is cancelled.
        CoroutineScope work = host.sessionScope();
        FormMemory.Form memory = kept == null ? null : host.forms().open(SEARCH, kept);
        KitFieldState query = field(memory, "query", "");
        KitLineText status = new KitLineText();
        FormButton search = new FormButton(text(R.string.find), false, () -> {});
        FormFinds results = new FormFinds();
        List<FormPart> form = Arrays.asList(
                KitForm.field(text(R.string.coin_name_or_ticker), query, FormParts.NO_WORDS, KitKeyboard.TEXT),
                KitForm.line(status, 13, new FormTint(FormTone.MUTED), false),
                KitForm.button(search),
                KitForm.found(results));
        KitDialog dialog = host.question().setTitle(text(R.string.add_coin))
                .setForm(new DialogForm(activity, form, kit.formLook(), new FormEdges(18, 10)))
                .setNegativeButton(text(R.string.close), null)
                .setNeutralButton(text(R.string.enter_manually), (d, w) -> {
                    if (session.getAsBoolean()) confirm(null, kept, picked);
                }).create();
        search.setAction(() -> {
            String term = query.getText().trim();
            if (term.isEmpty()) {
                status.setText(text(R.string.enter_name_or_ticker));
                return;
            }
            search.setUsable(false);
            results.clear();
            status.setText(text(R.string.searching_coins));
            AppContainer.of(activity).getCoinSearch().searchIn(work, term, (found, problem) -> {
                if (!dialog.isShowing()) return;
                search.setUsable(true);
                if (found == null) {
                    status.setText(problem);
                    return;
                }
                status.setText(found.isEmpty() ? text(R.string.no_coins_found) : "");
                List<FormFind> finds = new ArrayList<>();
                for (Portfolio.Asset a : found) finds.add(result(a, dialog, session, kept, picked));
                results.list(finds);
            });
        });
        host.show(dialog);
        if (memory != null) memory.shown(dialog);
    }

    /** One search result; choosing it opens the coin form, kept for [kept]. */
    private FormFind result(Portfolio.Asset a, Dialog dialog, BooleanSupplier session, Bundle kept,
                            Consumer<Portfolio.Asset> picked) {
        return new FormFind(kit.coinSign(a), ViewKit.assetTitle(a, true),
                Texts.get(activity, R.string.choose_coin_said, a.name, a.symbol, a.id), () -> {
                    if (session.getAsBoolean()) {
                        dialog.dismiss();
                        confirm(a, kept, picked);
                    }
                });
    }

    /** The field [name] of [memory] holding [initial], or a field not kept when there is no memory. */
    private static KitFieldState field(FormMemory.Form memory, String name, String initial) {
        return memory == null ? new KitFieldState(initial) : memory.field(name, initial);
    }

    /** «Данные монеты», not kept. */
    void confirm(Portfolio.Asset proposed, Consumer<Portfolio.Asset> picked) {
        confirm(proposed, null, picked);
    }

    /**
     * «Данные монеты»: the CoinGecko id, name and ticker, with a preview of the row. Kept for [kept] (see [choose]):
     * the id, name and ticker as typed; the row is shown again from them.
     */
    void confirm(Portfolio.Asset proposed, Bundle kept, Consumer<Portfolio.Asset> picked) {
        if (!host.canSave()) return;
        BooleanSupplier session = host.session();
        FormMemory.Form memory = kept == null ? null : host.forms().open(DETAILS, kept);
        FormCoin preview = new FormCoin();
        if (proposed != null) preview.show(kit.coinSign(proposed), ViewKit.assetTitle(proposed, false));
        KitFieldState id = field(memory, "id", proposed == null ? "" : proposed.id);
        KitFieldState name = field(memory, "name", proposed == null ? "" : proposed.name);
        KitFieldState symbol = field(memory, "symbol", proposed == null ? "" : proposed.symbol);
        KitLineText error = new KitLineText();
        List<FormPart> form = Arrays.asList(KitForm.asset(preview, 17),
                KitForm.field(text(R.string.coingecko_id), id, FormParts.NO_WORDS, KitKeyboard.NO_SUGGESTIONS),
                KitForm.field(text(R.string.coin_name), name, FormParts.NO_WORDS, KitKeyboard.TEXT),
                KitForm.field(text(R.string.ticker), symbol, FormParts.NO_WORDS, KitKeyboard.CAPITALS),
                KitForm.line(error, 12, new FormTint(FormTone.NEGATIVE), false));
        KitDialog dialog = host.question().setTitle(text(R.string.coin_details))
                .setForm(new DialogForm(activity, form, kit.formLook(), new FormEdges(18, 10)))
                .setPositiveButton(text(R.string.add), null).setNegativeButton(text(R.string.cancel), null).create();
        final String[] previewId = {null};
        MainTimer previewUpdate = timers.timer(() -> {
            if (session.getAsBoolean() && dialog.isShowing()) {
                String exactId = previewId[0];
                String label = name.getText().trim();
                String ticker = symbol.getText().trim().toUpperCase(Locale.ROOT);
                Portfolio.Asset typed = new Portfolio.Asset(exactId, ticker.isEmpty() ? exactId : ticker,
                        label.isEmpty() ? text(R.string.coin) : label, "◈");
                preview.show(kit.coinSign(typed), ViewKit.assetTitle(typed, false));
            }
        });
        Consumer<String> idTyped = typed -> {
            previewUpdate.cancel();
            preview.hide();
            String exactId = typed.trim().toLowerCase(Locale.ROOT);
            if (!Portfolio.validCoinId(exactId)) return;
            previewId[0] = exactId;
            previewUpdate.schedule(800);
        };
        id.hear(idTyped);
        // Opened again with what was typed: the row is shown for it, as once it was typed.
        if (memory != null && memory.reopened()) idTyped.accept(id.getText());
        dialog.setOnDismissListener(d -> previewUpdate.cancel());
        // «Добавить» adds only a coin whose data are right, and says what is wrong otherwise: the form stays open.
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            try {
                Portfolio.Asset a = new Portfolio.Asset(id.getText().trim().toLowerCase(Locale.ROOT),
                        symbol.getText().trim().toUpperCase(Locale.ROOT), name.getText().trim(), "◈");
                Portfolio.validateAsset(a);
                add(a, session);
                dialog.dismiss();
                if (picked != null) picked.accept(a);
            } catch (IllegalArgumentException ex) {
                error.setText(ex.getMessage());
            }
        });
        host.show(dialog);
        if (memory != null) memory.shown(dialog);
    }

    /** Shows [a] at once and saves it; a refused save brings back the previous definition. */
    private void add(Portfolio.Asset a, BooleanSupplier session) {
        Map<String, Portfolio.Asset> custom = host.customAssets();
        Portfolio.Asset previous = custom.put(a.id, a);
        host.render();
        host.save(a, problem -> {
            if (session.getAsBoolean() && problem != null) {
                if (previous == null) custom.remove(a.id);
                else custom.put(a.id, previous);
                host.render();
            }
        });
    }
}
