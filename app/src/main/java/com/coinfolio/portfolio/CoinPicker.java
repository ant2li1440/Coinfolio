package com.coinfolio.portfolio;

import android.app.AlertDialog;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.ComponentActivity;

import com.coinfolio.portfolio.domain.Portfolio;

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
        AlertDialog.Builder dialog();
        void show(AlertDialog dialog);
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
                return kit.assetRow(getItem(position), 15, false, 0);
            }

            @Override public View getDropDownView(int position, View reused, ViewGroup parent) {
                LinearLayout row = kit.assetRow(getItem(position), 14, true, 0);
                row.setPadding(dp(12), dp(6), dp(12), dp(6));
                return row;
            }
        };
        spinner.setAdapter(adapter);
        box.addView(spinner);
        AlertDialog dialog = host.dialog().setTitle("Выберите монету").setView(box)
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
        EditText query = kit.input(box, "Название или тикер монеты", "", InputType.TYPE_CLASS_TEXT);
        TextView status = kit.text("", 13, kit.muted, false);
        box.addView(status);
        LinearLayout results = new LinearLayout(activity);
        results.setOrientation(LinearLayout.VERTICAL);
        Button search = kit.styledButton("Найти", () -> {}, 0, false);
        box.addView(search);
        box.addView(results);
        ScrollView container = new ScrollView(activity);
        container.addView(box);
        AlertDialog dialog = host.dialog().setTitle("Добавить монету").setView(container)
                .setNegativeButton("Закрыть", null)
                .setNeutralButton("Ввести вручную", (d, w) -> {
                    if (session.getAsBoolean()) confirm(null, picked);
                }).create();
        search.setOnClickListener(v -> {
            String term = query.getText().toString().trim();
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
    private LinearLayout result(Portfolio.Asset a, AlertDialog dialog, BooleanSupplier session,
                                Consumer<Portfolio.Asset> picked) {
        LinearLayout result = kit.assetRow(a, 14, true, 0);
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
        if (proposed != null) preview.addView(kit.assetRow(proposed, 17, false, 0));
        // In each language's word order: I18n.tr leaves a text without Cyrillic letters as it is.
        EditText id = kit.input(box, I18n.t("ID CoinGecko", "CoinGecko ID"), proposed == null ? "" : proposed.id,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText name = kit.input(box, "Название монеты", proposed == null ? "" : proposed.name,
                InputType.TYPE_CLASS_TEXT);
        EditText symbol = kit.input(box, "Тикер", proposed == null ? "" : proposed.symbol,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        TextView error = kit.text("", 12, 0xffc84d62, false);
        box.addView(error);
        ScrollView container = new ScrollView(activity);
        container.addView(box);
        AlertDialog dialog = host.dialog().setTitle("Данные монеты").setView(container)
                .setPositiveButton("Добавить", null).setNegativeButton("Отмена", null).create();
        final String[] previewId = {null};
        MainTimer previewUpdate = timers.timer(() -> {
            if (session.getAsBoolean() && dialog.isShowing()) {
                String exactId = previewId[0];
                String label = name.getText().toString().trim();
                String ticker = symbol.getText().toString().trim().toUpperCase(Locale.ROOT);
                preview.removeAllViews();
                preview.addView(kit.assetRow(new Portfolio.Asset(exactId, ticker.isEmpty() ? exactId : ticker,
                        label.isEmpty() ? "Монета" : label, "◈"), 17, false, 0));
            }
        });
        id.addTextChangedListener(afterChange(() -> {
            previewUpdate.cancel();
            preview.removeAllViews();
            String exactId = id.getText().toString().trim().toLowerCase(Locale.ROOT);
            if (!Portfolio.validCoinId(exactId)) return;
            previewId[0] = exactId;
            previewUpdate.schedule(800);
        }));
        dialog.setOnDismissListener(d -> previewUpdate.cancel());
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            try {
                Portfolio.Asset a = new Portfolio.Asset(id.getText().toString().trim().toLowerCase(Locale.ROOT),
                        symbol.getText().toString().trim().toUpperCase(Locale.ROOT),
                        name.getText().toString().trim(), "◈");
                Portfolio.validateAsset(a);
                add(a, session);
                dialog.dismiss();
                if (picked != null) picked.accept(a);
            } catch (IllegalArgumentException ex) {
                error.setText(ex.getMessage());
            }
        }));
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

    private static TextWatcher afterChange(Runnable after) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int afterCount) {}

            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override public void afterTextChanged(Editable e) {
                after.run();
            }
        };
    }
}
