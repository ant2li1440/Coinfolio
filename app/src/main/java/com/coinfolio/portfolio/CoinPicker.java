package com.coinfolio.portfolio;

import android.app.Dialog;
import android.content.DialogInterface;
import android.widget.LinearLayout;

import androidx.activity.ComponentActivity;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.FormButton;
import com.coinfolio.portfolio.ui.kit.FormCoin;
import com.coinfolio.portfolio.ui.kit.FormColumnView;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import kotlinx.coroutines.CoroutineScope;

/**
 * Choosing the coin of an operation: the list of known coins, the CoinGecko search and the form
 * for a coin's id, name and ticker. A new coin is shown at once and saved through the activity;
 * if the cloud refuses it, the previous definition comes back.
 */
final class CoinPicker {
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

    private int dp(int n) {
        return kit.dp(n);
    }

    private LinearLayout box(int vertical) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(vertical), dp(18), dp(vertical));
        return box;
    }

    /** «Выберите монету»: a list of every known coin, or «Добавить монету». */
    void choose(Consumer<Portfolio.Asset> picked) {
        BooleanSupplier session = host.session();
        List<Portfolio.Asset> available = host.assets();
        LinearLayout box = box(12);
        CoinChoiceView choice = new CoinChoiceView(activity, available, kit.coinChoiceLook(available));
        box.addView(choice, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        KitDialog dialog = host.question().setTitle("Выберите монету").setView(box)
                .setPositiveButton("Продолжить", (d, w) -> {
                    if (session.getAsBoolean()) picked.accept(available.get(choice.getChosen()));
                })
                .setNeutralButton("Добавить монету", (d, w) -> {
                    if (session.getAsBoolean()) search(picked);
                })
                .setNegativeButton("Отмена", null).create();
        host.show(dialog);
    }

    /** «Добавить монету»: search CoinGecko by name or ticker, or enter the coin by hand. */
    void search(Consumer<Portfolio.Asset> picked) {
        if (!host.canSave()) return;
        BooleanSupplier session = host.session();
        // The search is the work of the account that opened the dialog: when another one opens, it is cancelled.
        CoroutineScope work = host.sessionScope();
        KitFieldState query = new KitFieldState("");
        KitLineText status = new KitLineText();
        FormButton search = new FormButton("Найти", false, () -> {});
        FormFinds results = new FormFinds();
        List<FormPart> form = Arrays.asList(
                KitForm.field("Название или тикер монеты", query, FormParts.NO_WORDS, KitKeyboard.TEXT),
                KitForm.line(status, 13, new FormTint(FormTone.MUTED), false),
                KitForm.button(search),
                KitForm.found(results));
        KitDialog dialog = host.question().setTitle("Добавить монету")
                .setView(new FormColumnView(activity, form, kit.formLook(), kit.motion(), new FormEdges(18, 10)))
                .setNegativeButton("Закрыть", null)
                .setNeutralButton("Ввести вручную", (d, w) -> {
                    if (session.getAsBoolean()) confirm(null, picked);
                }).create();
        search.setAction(() -> {
            String term = query.getText().trim();
            if (term.isEmpty()) {
                status.setText("Введите название или тикер.");
                return;
            }
            search.setUsable(false);
            results.clear();
            status.setText("Ищем монеты…");
            AppContainer.of(activity).getCoinSearch().searchIn(work, term, (found, problem) -> {
                if (!dialog.isShowing()) return;
                search.setUsable(true);
                if (found == null) {
                    status.setText(problem);
                    return;
                }
                status.setText(found.isEmpty() ? "Монеты не найдены" : "");
                List<FormFind> finds = new ArrayList<>();
                for (Portfolio.Asset a : found) finds.add(result(a, dialog, session, picked));
                results.list(finds);
            });
        });
        host.show(dialog);
    }

    /** One search result; choosing it opens the coin form. */
    private FormFind result(Portfolio.Asset a, Dialog dialog, BooleanSupplier session,
                            Consumer<Portfolio.Asset> picked) {
        return new FormFind(kit.coinSign(a), ViewKit.assetTitle(a, true),
                "Выбрать " + a.name + ", " + a.symbol + ", ID " + a.id, () -> {
                    if (session.getAsBoolean()) {
                        dialog.dismiss();
                        confirm(a, picked);
                    }
                });
    }

    /** «Данные монеты»: the CoinGecko id, name and ticker, with a preview of the row. */
    void confirm(Portfolio.Asset proposed, Consumer<Portfolio.Asset> picked) {
        if (!host.canSave()) return;
        BooleanSupplier session = host.session();
        FormCoin preview = new FormCoin();
        if (proposed != null) preview.show(kit.coinSign(proposed), ViewKit.assetTitle(proposed, false));
        KitFieldState id = new KitFieldState(proposed == null ? "" : proposed.id);
        KitFieldState name = new KitFieldState(proposed == null ? "" : proposed.name);
        KitFieldState symbol = new KitFieldState(proposed == null ? "" : proposed.symbol);
        KitLineText error = new KitLineText();
        // In each language's word order: I18n.tr leaves a text without Cyrillic letters as it is.
        List<FormPart> form = Arrays.asList(KitForm.asset(preview, 17),
                KitForm.field(I18n.t("ID CoinGecko", "CoinGecko ID"), id, FormParts.NO_WORDS,
                        KitKeyboard.NO_SUGGESTIONS),
                KitForm.field("Название монеты", name, FormParts.NO_WORDS, KitKeyboard.TEXT),
                KitForm.field("Тикер", symbol, FormParts.NO_WORDS, KitKeyboard.CAPITALS),
                KitForm.line(error, 12, new FormTint(FormTone.NEGATIVE), false));
        KitDialog dialog = host.question().setTitle("Данные монеты")
                .setView(new FormColumnView(activity, form, kit.formLook(), kit.motion(), new FormEdges(18, 10)))
                .setPositiveButton("Добавить", null).setNegativeButton("Отмена", null).create();
        final String[] previewId = {null};
        MainTimer previewUpdate = timers.timer(() -> {
            if (session.getAsBoolean() && dialog.isShowing()) {
                String exactId = previewId[0];
                String label = name.getText().trim();
                String ticker = symbol.getText().trim().toUpperCase(Locale.ROOT);
                Portfolio.Asset typed = new Portfolio.Asset(exactId, ticker.isEmpty() ? exactId : ticker,
                        label.isEmpty() ? "Монета" : label, "◈");
                preview.show(kit.coinSign(typed), ViewKit.assetTitle(typed, false));
            }
        });
        id.hear(typed -> {
            previewUpdate.cancel();
            preview.hide();
            String exactId = typed.trim().toLowerCase(Locale.ROOT);
            if (!Portfolio.validCoinId(exactId)) return;
            previewId[0] = exactId;
            previewUpdate.schedule(800);
        });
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
