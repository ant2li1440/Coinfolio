package com.coinfolio.portfolio;

import android.app.Dialog;
import android.content.DialogInterface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;

import androidx.activity.ComponentActivity;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.PageButtonView;
import com.coinfolio.portfolio.ui.kit.KitFormLineView;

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
        Spinner spinner = new Spinner(activity);
        ArrayAdapter<Portfolio.Asset> adapter = new ArrayAdapter<Portfolio.Asset>(activity,
                android.R.layout.simple_spinner_item, available) {
            @Override public View getView(int position, View reused, ViewGroup parent) {
                return kit.spinnerRow(getItem(position), 15, false);
            }

            @Override public View getDropDownView(int position, View reused, ViewGroup parent) {
                LinearLayout row = kit.spinnerRow(getItem(position), 14, true);
                row.setPadding(dp(12), dp(6), dp(12), dp(6));
                return row;
            }
        };
        spinner.setAdapter(adapter);
        box.addView(spinner);
        KitDialog dialog = host.question().setTitle("Выберите монету").setView(box)
                .setPositiveButton("Продолжить", (d, w) -> {
                    if (session.getAsBoolean()) picked.accept(available.get(spinner.getSelectedItemPosition()));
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
        LinearLayout box = box(10);
        KitFieldState query = new KitFieldState("");
        kit.field(box, "Название или тикер монеты", query, FormParts.NO_WORDS, KitKeyboard.TEXT);
        KitFormLineView status = kit.formLine(13, kit.muted, false);
        box.addView(status);
        LinearLayout results = new LinearLayout(activity);
        results.setOrientation(LinearLayout.VERTICAL);
        PageButtonView search = kit.dialogButton("Найти", () -> {});
        box.addView(search);
        box.addView(results);
        ScrollView container = new ScrollView(activity);
        container.addView(box);
        KitDialog dialog = host.question().setTitle("Добавить монету").setView(container)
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
            search.setEnabled(false);
            results.removeAllViews();
            status.setText("Ищем монеты…");
            AppContainer.of(activity).getCoinSearch().searchIn(work, term, (found, problem) -> {
                if (!dialog.isShowing()) return;
                search.setEnabled(true);
                if (found == null) {
                    status.setText(problem);
                    return;
                }
                status.setText(found.isEmpty() ? "Монеты не найдены" : "");
                for (Portfolio.Asset a : found) results.addView(result(a, dialog, session, picked));
            });
        });
        host.show(dialog);
    }

    /** One search result; choosing it opens the coin form. */
    private LinearLayout result(Portfolio.Asset a, Dialog dialog, BooleanSupplier session,
                                Consumer<Portfolio.Asset> picked) {
        LinearLayout result = kit.assetRow(a, 14, true);
        result.setPadding(dp(8), dp(10), dp(8), dp(10));
        // Its role, so the open dialog gives it the new theme's colour (AccountDialogs.styleView).
        result.setTag("aurora.raisedRow");
        result.setBackground(kit.background(kit.palette.raised));
        result.setClickable(true);
        result.setFocusable(true);
        result.setContentDescription("Выбрать " + a.name + ", " + a.symbol + ", ID " + a.id);
        result.setOnClickListener(v -> {
            if (session.getAsBoolean()) {
                dialog.dismiss();
                confirm(a, picked);
            }
        });
        return result;
    }

    /** «Данные монеты»: the CoinGecko id, name and ticker, with a preview of the row. */
    void confirm(Portfolio.Asset proposed, Consumer<Portfolio.Asset> picked) {
        if (!host.canSave()) return;
        BooleanSupplier session = host.session();
        LinearLayout box = box(10);
        LinearLayout preview = new LinearLayout(activity);
        preview.setOrientation(LinearLayout.VERTICAL);
        box.addView(preview);
        if (proposed != null) preview.addView(kit.assetRow(proposed, 17, false));
        KitFieldState id = new KitFieldState(proposed == null ? "" : proposed.id);
        // In each language's word order: I18n.tr leaves a text without Cyrillic letters as it is.
        kit.field(box, I18n.t("ID CoinGecko", "CoinGecko ID"), id, FormParts.NO_WORDS, KitKeyboard.NO_SUGGESTIONS);
        KitFieldState name = new KitFieldState(proposed == null ? "" : proposed.name);
        kit.field(box, "Название монеты", name, FormParts.NO_WORDS, KitKeyboard.TEXT);
        KitFieldState symbol = new KitFieldState(proposed == null ? "" : proposed.symbol);
        kit.field(box, "Тикер", symbol, FormParts.NO_WORDS, KitKeyboard.CAPITALS);
        KitFormLineView error = kit.formLine(12, 0xffc84d62, false);
        box.addView(error);
        ScrollView container = new ScrollView(activity);
        container.addView(box);
        KitDialog dialog = host.question().setTitle("Данные монеты").setView(container)
                .setPositiveButton("Добавить", null).setNegativeButton("Отмена", null).create();
        final String[] previewId = {null};
        MainTimer previewUpdate = timers.timer(() -> {
            if (session.getAsBoolean() && dialog.isShowing()) {
                String exactId = previewId[0];
                String label = name.getText().trim();
                String ticker = symbol.getText().trim().toUpperCase(Locale.ROOT);
                preview.removeAllViews();
                preview.addView(kit.assetRow(new Portfolio.Asset(exactId, ticker.isEmpty() ? exactId : ticker,
                        label.isEmpty() ? "Монета" : label, "◈"), 17, false));
            }
        });
        id.hear(typed -> {
            previewUpdate.cancel();
            preview.removeAllViews();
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
