package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.asset.AssetViewModel;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The forms that record operations — purchase, sale, swap, income, fee and actual balance — and
 * the menus that edit or delete them. They check the input and the coin balances and pass the
 * finished record to the activity, which writes it to the cloud. OperationFormsTest pins what
 * each form writes.
 */
final class OperationForms {
    /** What the forms need from the activity that shows them. */
    interface Host {
        boolean amountsHidden();
        /** Says why when amounts are hidden. */
        boolean requireRevealed();
        /** Says why while the ledger is loading. */
        boolean requireLedgerReady();
        boolean signedIn();
        /** True while the account that opened a form is still the signed-in one. */
        BooleanSupplier session();
        Portfolio.Asset asset(String coin);
        /** The coin's current holding; null when the portfolio never had it. */
        Portfolio.Holding holding(String coin);
        /** Today's price; null when not loaded. */
        Double quote(String coin);
        /** The coin shown on screen, or null on the home page. */
        String selectedCoin();
        List<Portfolio.Purchase> purchases();
        List<Portfolio.BalanceOperation> operations();
        /** Throws when the candidate records would deepen a coin's deficit. */
        void checkBalances(List<Portfolio.Purchase> purchases, List<Portfolio.BalanceOperation> operations);
        void savePurchase(Portfolio.Purchase purchase);
        void deletePurchase(String id);
        void saveOperation(Portfolio.BalanceOperation operation);
        void deleteOperation(String id);
        /** A swap's purchase and sale share one id and are written together. */
        void saveSwap(Portfolio.Purchase in, Portfolio.BalanceOperation out);
        void deleteSwap(String id);
        void chooseAsset(Consumer<Portfolio.Asset> picked);
        AlertDialog.Builder dialog();
        void showForm(AlertDialog dialog);
        void show(Dialog dialog);
        void toast(String message);
    }

    static final String PRIVATE_VALUE = "••••";
    private static final int DECIMAL = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;

    OperationForms(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    private String money(double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.money(value);
    }

    private String signedMoney(double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.signedMoney(value);
    }

    private String quantity(double n) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.quantity(n);
    }

    private String signedQuantity(double n) {
        return host.amountsHidden() ? PRIVATE_VALUE : (n > 0 ? "+" : "") + quantity(n);
    }

    private double currentQuantity(String coin) {
        Portfolio.Holding h = host.holding(coin);
        return h == null ? 0 : h.quantity;
    }

    private static double number(EditText field) {
        return ViewKit.number(field);
    }

    private static TextWatcher watch(Runnable after) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int afterCount) {}

            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override public void afterTextChanged(Editable e) {
                after.run();
            }
        };
    }

    private static String newId() {
        return UUID.randomUUID().toString();
    }

    /** The price an edited operation had, otherwise today's quote, otherwise empty. */
    private static String defaultPrice(Portfolio.BalanceOperation existing, Double quote) {
        return existing != null ? Double.toString(existing.price) : quote != null ? Double.toString(quote) : "";
    }

    private static String date(EditText field) {
        return Portfolio.parseDisplayDate(field.getText().toString().trim());
    }

    private boolean canEdit() {
        return host.requireRevealed() && host.signedIn() && host.requireLedgerReady();
    }

    /** The purchases with [replacement] in place of the record with its id, without [deletedId]. */
    List<Portfolio.Purchase> changedPurchases(Portfolio.Purchase replacement, String deletedId) {
        List<Portfolio.Purchase> result = new ArrayList<>();
        for (Portfolio.Purchase p : host.purchases())
            if (!p.id.equals(deletedId) && (replacement == null || !p.id.equals(replacement.id))) result.add(p);
        if (replacement != null) result.add(replacement);
        return result;
    }

    /** The operations with [replacement] in place of the record with its id, without [deletedId]. */
    List<Portfolio.BalanceOperation> changedOperations(Portfolio.BalanceOperation replacement, String deletedId) {
        List<Portfolio.BalanceOperation> result = new ArrayList<>();
        for (Portfolio.BalanceOperation o : host.operations())
            if (!o.id.equals(deletedId) && (replacement == null || !o.id.equals(replacement.id))) result.add(o);
        if (replacement != null) result.add(replacement);
        return result;
    }

    /** Opens the date picker on the date in [field] (today if it does not parse); writes the choice back. */
    private void pickDate(EditText field) {
        LocalDate selected = LocalDate.now();
        try {
            selected = LocalDate.parse(date(field));
        } catch (IllegalArgumentException ignored) {
        }
        DatePickerDialog picker = new DatePickerDialog(activity,
                (view, y, m, day) -> field.setText(String.format(Locale.ROOT, "%02d-%02d-%04d", day, m + 1, y)),
                selected.getYear(), selected.getMonthValue() - 1, selected.getDayOfMonth());
        picker.getDatePicker().setMaxDate(System.currentTimeMillis());
        host.show(picker);
    }

    private LinearLayout box() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(kit.dp(20), kit.dp(8), kit.dp(20), kit.dp(8));
        return box;
    }

    private ScrollView scroll(LinearLayout box) {
        ScrollView container = new ScrollView(activity);
        container.addView(box);
        return container;
    }

    private TextView preview(LinearLayout box) {
        TextView preview = kit.text("", 13, kit.ink, true);
        box.addView(preview);
        return preview;
    }

    private TextView error(LinearLayout box) {
        TextView error = kit.text("", 12, kit.negative, false);
        box.addView(error);
        return error;
    }

    /** «Изменить покупку» / «Удалить покупку»; a swap's purchase opens the swap. */
    void purchaseActions(Portfolio.Purchase purchase) {
        if (!host.requireRevealed()) return;
        if (purchase.id.startsWith("swap_")) {
            swapActions(purchase.id);
            return;
        }
        BooleanSupplier session = host.session();
        host.dialog().setTitle(host.asset(purchase.coin).symbol + " · " + Portfolio.displayDate(purchase.date))
                .setItems(new String[]{"Изменить покупку", "Удалить покупку"}, (d, index) -> {
                    if (!session.getAsBoolean()) return;
                    if (index == 0) showPurchase(purchase);
                    else confirmDelete(purchase);
                }).setNegativeButton("Закрыть", null).show();
    }

    /** A new purchase of the coin on screen, or of one chosen first; [existing] opens for editing. */
    void showPurchase(Portfolio.Purchase existing) {
        if (!canEdit()) return;
        if (existing != null) {
            showPurchaseFor(existing, existing.coin);
            return;
        }
        String selected = host.selectedCoin();
        if (selected != null) {
            showPurchaseFor(null, selected);
            return;
        }
        host.chooseAsset(a -> showPurchaseFor(null, a.id));
    }

    /** The full-screen purchase form: date, price, quantity and the amount paid with fees. */
    void showPurchaseFor(Portfolio.Purchase existing, String coinId) {
        if (!canEdit()) return;
        BooleanSupplier session = host.session();
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(kit.dp(12), kit.dp(6), kit.dp(12), kit.dp(8));
        box.setTag("aurora.purchasePage");
        box.setFocusableInTouchMode(true);
        LinearLayout heading = kit.horizontal();
        kit.addIcon(heading, "back", "Закрыть форму", dialog::dismiss);
        heading.addView(kit.text(existing == null ? "Добавить покупку" : "Изменить покупку", 21, kit.ink, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(heading);
        Portfolio.Asset definition = host.asset(coinId);
        LinearLayout selection = formRow(box);
        selection.addView(kit.coinIcon(definition, 38));
        TextView coin = kit.text(definition.name + " · " + definition.symbol, 15, kit.ink, true);
        coin.setPadding(kit.dp(11), 0, 0, 0);
        selection.addView(coin, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout dateRow = formRow(box);
        EditText date = formField(dateRow, "calendar", "Дата покупки",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date),
                InputType.TYPE_CLASS_TEXT);
        date.setHint("ДД-ММ-ГГГГ");
        kit.addIcon(dateRow, "calendar", "Выбрать дату", () -> pickDate(date));
        EditText price = formField(formRow(box), "currency", "Цена за 1 " + definition.symbol + " (USD)",
                existing == null ? "" : Double.toString(existing.price), DECIMAL);
        EditText qty = formField(formRow(box), "coins", "Количество (" + definition.symbol + ")",
                existing == null ? "" : Double.toString(existing.quantity), DECIMAL);
        EditText amount = formField(formRow(box), "fee", "Вложено с комиссией (USD)",
                existing == null ? "" : Double.toString(existing.invested), DECIMAL);
        TextView calculation = kit.text("", 12, kit.muted, false);
        box.addView(calculation);
        final boolean[] manual = {existing != null}, programmatic = {false};
        Runnable recalculate = () -> {
            try {
                double nominal = number(price) * number(qty);
                if (!Double.isFinite(nominal)) return;
                if (!manual[0]) {
                    programmatic[0] = true;
                    amount.setText(Double.toString(nominal));
                    programmatic[0] = false;
                }
                double actual = number(amount);
                calculation.setText("Цена × количество: " + money(nominal) + "\nРазница с вложенной суммой: "
                        + money(actual - nominal));
            } catch (IllegalArgumentException ignored) {
                calculation.setText("");
            }
        };
        TextWatcher tradeWatcher = watch(recalculate);
        price.addTextChangedListener(tradeWatcher);
        qty.addTextChangedListener(tradeWatcher);
        amount.addTextChangedListener(watch(() -> {
            if (!programmatic[0]) {
                manual[0] = true;
                recalculate.run();
            }
        }));
        box.addView(kit.styledButton("Подставить цену × количество", () -> {
            manual[0] = false;
            recalculate.run();
        }, 0, false));
        if (existing != null) recalculate.run();
        TextView error = kit.text("", 12, kit.negative, false);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(error);
        LinearLayout actions = kit.horizontal();
        actions.addView(kit.styledButton("Отмена", dialog::dismiss, 0, false), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(0, -2, 1.25f);
        saveParams.leftMargin = kit.dp(8);
        actions.addView(kit.styledButton(existing == null ? "✓  Добавить" : "✓  Сохранить", () -> {
            if (!dialog.isShowing()) return;
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            try {
                Portfolio.Purchase purchase = new Portfolio.Purchase(existing == null ? newId() : existing.id, coinId,
                        number(qty), number(price), date(date), number(amount));
                Portfolio.validate(purchase);
                if (!host.requireLedgerReady()) return;
                host.checkBalances(changedPurchases(purchase, null), host.operations());
                host.savePurchase(purchase);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException
                        ? "Укажите корректную цену, количество и вложенную сумму." : ex.getMessage());
            }
        }, 1, false), saveParams);
        box.addView(actions);
        box.addView(new View(activity), new LinearLayout.LayoutParams(-1, 0, 1));

        ScrollView formScroll = new ScrollView(activity);
        formScroll.setFillViewport(true);
        formScroll.addView(box);
        dialog.setContentView(formScroll);
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        box.requestFocus();
        host.show(dialog);
        if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private LinearLayout formRow(LinearLayout box) {
        LinearLayout row = kit.horizontal();
        row.setMinimumHeight(kit.dp(52));
        row.setPadding(kit.dp(10), kit.dp(2), kit.dp(10), kit.dp(2));
        row.setTag("aurora.purchaseRow");
        row.setBackground(kit.lightSurface(kit.palette.card, kit.palette.card, kit.line, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = kit.dp(6);
        box.addView(row, params);
        return row;
    }

    private EditText formField(LinearLayout row, String icon, String title, String value, int type) {
        AuroraIconView glyph = kit.glyph(icon, kit.accent);
        glyph.setTag("aurora.purchaseGlyph");
        row.addView(glyph, new LinearLayout.LayoutParams(kit.dp(30), kit.dp(30)));
        TextView label = kit.text(title, 13, kit.ink, false);
        label.setPadding(kit.dp(7), 0, kit.dp(3), 0);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1.15f));
        EditText field = new NumberField(activity);
        field.setId(View.generateViewId());
        field.setTag("aurora.purchaseField");
        field.setSingleLine(true);
        field.setInputType(type);
        field.setTextSize(15);
        field.setTextColor(kit.ink);
        field.setHintTextColor(kit.muted);
        field.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        field.setPadding(0, kit.dp(4), 0, kit.dp(4));
        field.setMinimumHeight(kit.dp(48));
        field.setBackgroundColor(Color.TRANSPARENT);
        field.setText(value);
        label.setLabelFor(field.getId());
        row.addView(field, new LinearLayout.LayoutParams(0, -2, 1.3f));
        // A tap anywhere on the row edits the value, with the cursor after the last digit.
        View.OnClickListener edit = v -> {
            field.requestFocus();
            field.setSelection(field.length());
            InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.showSoftInput(field, 0);
        };
        label.setOnClickListener(edit);
        row.setOnClickListener(edit);
        return field;
    }

    private void confirmDelete(Portfolio.Purchase p) {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return;
        BooleanSupplier session = host.session();
        host.dialog().setTitle("Удалить покупку?")
                .setMessage("Покупка будет удалена с телефона и из облака. Восстановление — из JSON-копии.")
                .setNegativeButton("Отмена", null).setPositiveButton("Удалить", (d, w) -> {
                    if (session.getAsBoolean() && host.requireLedgerReady()) try {
                        host.checkBalances(changedPurchases(null, p.id), host.operations());
                        host.deletePurchase(p.id);
                    } catch (IllegalArgumentException ex) {
                        host.toast(ex.getMessage());
                    }
                }).show();
    }

    /** «Изменить операцию» / «Удалить операцию»; a swap's sale opens the swap. */
    void operationActions(Portfolio.BalanceOperation o) {
        if (o.id.startsWith("swap_")) {
            swapActions(o.id);
            return;
        }
        if (!host.requireRevealed()) return;
        BooleanSupplier session = host.session();
        host.dialog().setTitle(AssetViewModel.title(o) + " · " + Portfolio.displayDate(o.date))
                .setItems(new String[]{"Изменить операцию", "Удалить операцию"}, (d, index) -> {
                    if (!session.getAsBoolean()) return;
                    if (index == 0) {
                        if (o.isSale()) showSale(o, o.coin);
                        else if (o.isIncome()) showIncome(o, o.coin);
                        else showBalanceOperation(o, o.coin, "fee".equals(o.type));
                    } else confirmDeleteOperation(o);
                }).setNegativeButton("Закрыть", null).show();
    }

    private void confirmDeleteOperation(Portfolio.BalanceOperation o) {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return;
        BooleanSupplier session = host.session();
        host.dialog().setTitle("Удалить операцию?")
                .setMessage("Изменение " + signedQuantity(o.quantity) + " " + host.asset(o.coin).symbol
                        + " будет отменено. История покупок и вложенная сумма сохранятся.")
                .setNegativeButton("Отмена", null).setPositiveButton("Удалить", (d, w) -> {
                    if (session.getAsBoolean() && host.requireLedgerReady()) try {
                        host.checkBalances(host.purchases(), changedOperations(null, o.id));
                        host.deleteOperation(o.id);
                    } catch (IllegalArgumentException ex) {
                        host.toast(ex.getMessage());
                    }
                }).show();
    }

    /**
     * A fee ([fee]), the actual balance (a new non-fee operation: the difference is written after a
     * confirmation) or an existing adjustment.
     */
    void showBalanceOperation(Portfolio.BalanceOperation existing, String coinId, boolean fee) {
        if (!canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset definition = host.asset(coinId);
        boolean actualBalance = existing == null && !fee;
        LinearLayout box = box();
        box.addView(kit.assetRow(definition, 17, false, 0));
        EditText date = kit.input(box, "Дата, ДД-ММ-ГГГГ",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date),
                InputType.TYPE_CLASS_TEXT);
        box.addView(kit.styledButton("Выбрать дату", () -> pickDate(date), 0, false));
        String label = fee ? "Списать монет, " + definition.symbol : actualBalance
                ? "Фактический остаток, " + definition.symbol
                : "Изменение количества со знаком + или −, " + definition.symbol;
        String value = existing != null ? Double.toString(fee ? -existing.quantity : existing.quantity)
                : actualBalance ? Double.toString(currentQuantity(coinId)) : "";
        EditText amount = kit.input(box, label, value,
                DECIMAL | (!fee && !actualBalance ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
        EditText note = kit.input(box, "Комментарий", existing == null ? "" : existing.note, InputType.TYPE_CLASS_TEXT);
        TextView preview = preview(box);
        TextView error = error(box);
        Runnable updatePreview = () -> {
            try {
                double entered = number(amount);
                if (!Double.isFinite(entered)) throw new IllegalArgumentException();
                double current = currentQuantity(coinId);
                double delta = actualBalance ? Portfolio.quantityDifference(entered, current)
                        : fee ? -entered : entered;
                double after = existing == null ? current + delta : current - existing.quantity + delta;
                preview.setText("Сейчас: " + quantity(current) + " " + definition.symbol + "\nИзменение: "
                        + signedQuantity(delta) + "\nПосле операции: " + quantity(after));
            } catch (IllegalArgumentException ex) {
                preview.setText("Укажите количество монет.");
            }
        };
        amount.addTextChangedListener(watch(updatePreview));
        updatePreview.run();
        AlertDialog dialog = host.dialog()
                .setTitle(fee ? (existing == null ? "Списать комиссию" : "Изменить комиссию")
                        : actualBalance ? "Указать фактический остаток" : "Изменить корректировку")
                .setView(scroll(box)).setNegativeButton("Отмена", null)
                .setPositiveButton(actualBalance ? "Проверить разницу" : "Сохранить", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            if (!host.requireLedgerReady()) return;
            try {
                double entered = number(amount);
                if (!Double.isFinite(entered)) throw new IllegalArgumentException("Укажите конечное число монет.");
                if (fee && entered <= 0) throw new IllegalArgumentException("Комиссия должна быть больше нуля.");
                if (actualBalance && (entered < 0 || entered > Portfolio.MAX_INPUT))
                    throw new IllegalArgumentException("Фактический остаток должен быть от 0 до 10¹⁵ монет.");
                double before = currentQuantity(coinId);
                double delta = actualBalance ? Portfolio.quantityDifference(entered, before) : fee ? -entered : entered;
                if (actualBalance && delta == 0) throw new IllegalArgumentException(
                        "Остаток уже соответствует указанному. Корректировка не требуется.");
                Portfolio.BalanceOperation o = new Portfolio.BalanceOperation(existing == null ? newId() : existing.id,
                        coinId, fee ? "fee" : "adjustment", delta, date(date), note.getText().toString().trim());
                Portfolio.validate(o);
                host.checkBalances(host.purchases(), changedOperations(o, null));
                updatePreview.run();
                if (actualBalance) confirmAdjustment(o, before, entered, delta, dialog, error, session);
                else {
                    host.saveOperation(o);
                    dialog.dismiss();
                }
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException
                        ? "Укажите корректное количество монет." : ex.getMessage());
            }
        }));
        host.showForm(dialog);
    }

    /** The actual balance is written only after its difference is confirmed, and only if the balance is unchanged. */
    private void confirmAdjustment(Portfolio.BalanceOperation o, double before, double entered, double delta,
                                   AlertDialog form, TextView error, BooleanSupplier session) {
        String symbol = host.asset(o.coin).symbol;
        host.dialog().setTitle("Применить корректировку?")
                .setMessage("Текущий остаток: " + quantity(before) + " " + symbol + "\nФактический остаток: "
                        + quantity(entered) + "\nЗапишем изменение: " + signedQuantity(delta)
                        + "\nВложенная сумма останется прежней.")
                .setNegativeButton("Назад", null).setPositiveButton("Применить", (confirmation, which) -> {
                    if (!session.getAsBoolean() || !host.requireLedgerReady()) return;
                    try {
                        if (Double.compare(currentQuantity(o.coin), before) != 0)
                            throw new IllegalArgumentException("Остаток изменился. Проверьте разницу ещё раз.");
                        host.checkBalances(host.purchases(), changedOperations(o, null));
                        host.saveOperation(o);
                        form.dismiss();
                    } catch (IllegalArgumentException ex) {
                        error.setText(ex.getMessage());
                    }
                }).show();
    }

    /** A swap is one sale and one purchase sharing an id: it is shown and deleted as one. */
    void swapActions(String id) {
        BooleanSupplier session = host.session();
        host.dialog().setTitle("Обмен")
                .setMessage("Обмен хранится как продажа одной монеты и покупка другой на ту же сумму. Чтобы изменить его, удалите и запишите заново.")
                .setNegativeButton("Закрыть", null).setPositiveButton("Удалить обмен", (d, w) -> {
                    if (!session.getAsBoolean() || !host.requireLedgerReady()) return;
                    try {
                        List<Portfolio.Purchase> buys = changedPurchases(null, id);
                        List<Portfolio.BalanceOperation> ops = changedOperations(null, id);
                        host.checkBalances(buys, ops);
                        host.deleteSwap(id);
                    } catch (IllegalArgumentException ex) {
                        host.toast(ex.getMessage());
                    }
                }).show();
    }

    /** Swap A → B: a sale of A at the deal value and a purchase of B for the same value, saved together. */
    void showSwap(String coinId) {
        if (!canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset from = host.asset(coinId);
        Portfolio.Asset[] to = {null};
        LinearLayout box = box();
        kit.addText(box, "Отдаёте " + from.symbol, 19, kit.ink, false);
        EditText date = kit.input(box, "Дата, ДД-ММ-ГГГГ", Portfolio.displayDate(LocalDate.now().toString()),
                InputType.TYPE_CLASS_TEXT);
        EditText given = kit.input(box, "Отдано, " + from.symbol, "", DECIMAL);
        Button target = kit.styledButton("Выбрать монету, которую получаете", () -> {}, 0, false);
        box.addView(target);
        EditText received = kit.input(box, "Получено монет", "", DECIMAL);
        EditText value = kit.input(box, "Стоимость сделки, USD", "", DECIMAL);
        TextView preview = preview(box);
        TextView error = error(box);
        boolean[] valueEdited = {false}, filling = {false};
        Runnable update = () -> {
            try {
                double give = number(given);
                Double quote = host.quote(coinId);
                if (!valueEdited[0] && quote != null && Double.isFinite(give * quote)) {
                    filling[0] = true;
                    value.setText(String.format(Locale.ROOT, "%.2f", give * quote));
                    filling[0] = false;
                }
                double deal = number(value);
                Portfolio.Holding h = host.holding(coinId);
                double cost = h == null || !(h.quantity > 0) ? 0 : h.cost * Math.min(1, give / h.quantity);
                preview.setText("Остаток " + from.symbol + ": " + quantity(h == null ? 0 : h.quantity) + " → "
                        + quantity((h == null ? 0 : h.quantity) - give)
                        + "\nПрибыль по " + from.symbol + " при обмене: " + signedMoney(deal - cost)
                        + (to[0] == null ? "" : "\nСебестоимость " + to[0].symbol + ": " + money(deal)));
            } catch (IllegalArgumentException ex) {
                preview.setText("Укажите количества и стоимость сделки.");
            }
        };
        target.setOnClickListener(v -> host.chooseAsset(picked -> {
            to[0] = picked;
            target.setText("Получаете: " + picked.symbol);
            received.setHint("Получено, " + picked.symbol);
            update.run();
        }));
        given.addTextChangedListener(watch(update));
        received.addTextChangedListener(watch(update));
        // A value the form fills itself is not an edit, and re-running the preview from it would loop.
        value.addTextChangedListener(watch(() -> {
            if (filling[0]) return;
            valueEdited[0] = true;
            update.run();
        }));
        update.run();
        AlertDialog dialog = host.dialog().setTitle("Обмен " + from.symbol).setView(scroll(box))
                .setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            if (!host.requireLedgerReady()) return;
            try {
                if (to[0] == null) throw new IllegalArgumentException("Выберите монету, которую получаете.");
                if (to[0].id.equals(coinId)) throw new IllegalArgumentException("Выберите другую монету.");
                double give = number(given), get = number(received), deal = number(value);
                if (!(give > 0) || !(get > 0))
                    throw new IllegalArgumentException("Количества должны быть больше нуля.");
                if (!(deal >= 0)) throw new IllegalArgumentException("Укажите стоимость сделки.");
                String id = "swap_" + newId().replace("-", "");
                String when = date(date);
                Portfolio.BalanceOperation out = Portfolio.BalanceOperation.sale(id, coinId, give, deal / give, deal,
                        when, "на " + to[0].symbol);
                Portfolio.Purchase in = new Portfolio.Purchase(id, to[0].id, get, deal / get, when, deal);
                Portfolio.validate(out);
                Portfolio.validate(in);
                host.checkBalances(changedPurchases(in, null), changedOperations(out, null));
                host.saveSwap(in, out);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException ? "Проверьте числа." : ex.getMessage());
            }
        }));
        host.showForm(dialog);
    }

    /** Income: staking, earn, airdrop. The coins' value at receipt is their cost basis and is income. */
    void showIncome(Portfolio.BalanceOperation existing, String coinId) {
        if (!canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset definition = host.asset(coinId);
        LinearLayout box = box();
        box.addView(kit.assetRow(definition, 17, false, 0));
        Double quote = host.quote(coinId);
        EditText date = kit.input(box, "Дата, ДД-ММ-ГГГГ",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date),
                InputType.TYPE_CLASS_TEXT);
        EditText amount = kit.input(box, "Получено, " + definition.symbol,
                existing == null ? "" : Double.toString(existing.quantity), DECIMAL);
        EditText price = kit.input(box, "Цена за 1 " + definition.symbol + " в день начисления, USD",
                defaultPrice(existing, quote), DECIMAL);
        EditText note = kit.input(box, "Источник (стейкинг, Earn, аирдроп)", existing == null ? "" : existing.note,
                InputType.TYPE_CLASS_TEXT);
        TextView preview = preview(box);
        TextView error = error(box);
        Runnable update = () -> {
            try {
                preview.setText("Доход: " + money(number(amount) * number(price))
                        + "\nЭто же — себестоимость полученных монет.");
            } catch (IllegalArgumentException ex) {
                preview.setText("Укажите количество и цену.");
            }
        };
        amount.addTextChangedListener(watch(update));
        price.addTextChangedListener(watch(update));
        update.run();
        AlertDialog dialog = host.dialog()
                .setTitle(existing == null ? "Начисление " + definition.symbol : "Изменить начисление")
                .setView(scroll(box)).setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            if (!host.requireLedgerReady()) return;
            try {
                double q = number(amount), unit = number(price);
                String id = existing == null ? newId() : existing.id;
                Portfolio.BalanceOperation o = Portfolio.BalanceOperation.income(id, coinId, q, unit, q * unit,
                        date(date), note.getText().toString().trim());
                Portfolio.validate(o);
                host.checkBalances(host.purchases(), changedOperations(o, null));
                host.saveOperation(o);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException ? "Проверьте количество и цену." : ex.getMessage());
            }
        }));
        host.showForm(dialog);
    }

    /** Sale form: quantity, price, USD actually received (after the exchange fee), date and note. */
    void showSale(Portfolio.BalanceOperation existing, String coinId) {
        if (!canEdit()) return;
        BooleanSupplier session = host.session();
        Portfolio.Asset definition = host.asset(coinId);
        LinearLayout box = box();
        box.addView(kit.assetRow(definition, 17, false, 0));
        EditText date = kit.input(box, "Дата, ДД-ММ-ГГГГ",
                Portfolio.displayDate(existing == null ? LocalDate.now().toString() : existing.date),
                InputType.TYPE_CLASS_TEXT);
        box.addView(kit.styledButton("Выбрать дату", () -> pickDate(date), 0, false));
        Double quote = host.quote(coinId);
        EditText amount = kit.input(box, "Продано, " + definition.symbol,
                existing == null ? "" : Double.toString(existing.soldQuantity()), DECIMAL);
        EditText price = kit.input(box, "Цена за 1 " + definition.symbol + ", USD",
                defaultPrice(existing, quote), DECIMAL);
        EditText received = kit.input(box, "Получено на счёт, USD (после комиссии биржи)",
                existing == null ? "" : Double.toString(existing.proceeds), DECIMAL);
        EditText note = kit.input(box, "Комментарий", existing == null ? "" : existing.note, InputType.TYPE_CLASS_TEXT);
        TextView preview = preview(box);
        TextView error = error(box);
        boolean[] receivedEdited = {existing != null};
        boolean[] filling = {false};
        Runnable updatePreview = () -> {
            try {
                double sold = number(amount), unit = number(price);
                if (!receivedEdited[0] && Double.isFinite(sold * unit)) {
                    filling[0] = true;
                    received.setText(Formats.getRounded() ? String.format(Locale.ROOT, "%.0f", sold * unit)
                            : String.format(Locale.ROOT, "%.2f", sold * unit));
                    filling[0] = false;
                }
                double proceeds = number(received);
                Portfolio.Holding before = host.holding(coinId);
                double held = before == null ? 0 : before.quantity + (existing == null ? 0 : existing.soldQuantity());
                double basis = before == null ? 0 : before.cost;
                if (existing != null && held > 0) {
                    // Editing: approximate the basis before this sale.
                    double average = before.quantity > 0 ? before.cost / before.quantity : 0;
                    basis = before.cost + existing.soldQuantity() * average;
                }
                double cost = held > 0 ? basis * Math.min(1, sold / held) : 0;
                preview.setText("Остаток: " + quantity(held) + " → " + quantity(held - sold) + " " + definition.symbol
                        + "\nСебестоимость проданного: " + money(cost) + " (по средней цене)"
                        + "\nПрибыль по сделке: " + signedMoney(proceeds - cost));
            } catch (IllegalArgumentException ex) {
                preview.setText("Укажите количество, цену и полученную сумму.");
            }
        };
        amount.addTextChangedListener(watch(updatePreview));
        price.addTextChangedListener(watch(updatePreview));
        // A value the form fills itself is not an edit, and re-running the preview from it would loop.
        received.addTextChangedListener(watch(() -> {
            if (filling[0]) return;
            receivedEdited[0] = true;
            updatePreview.run();
        }));
        updatePreview.run();
        AlertDialog dialog = host.dialog()
                .setTitle(existing == null ? "Продажа " + definition.symbol : "Изменить продажу")
                .setView(scroll(box)).setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!session.getAsBoolean()) {
                dialog.dismiss();
                return;
            }
            if (!host.requireLedgerReady()) return;
            try {
                double sold = number(amount), unit = number(price), proceeds = number(received);
                if (!(sold > 0))
                    throw new IllegalArgumentException("Количество проданных монет должно быть больше нуля.");
                String id = existing == null ? newId() : existing.id;
                Portfolio.BalanceOperation o = Portfolio.BalanceOperation.sale(id, coinId, sold, unit, proceeds,
                        date(date), note.getText().toString().trim());
                Portfolio.validate(o);
                host.checkBalances(host.purchases(), changedOperations(o, null));
                host.saveOperation(o);
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                error.setText(ex instanceof NumberFormatException
                        ? "Проверьте числа: количество, цену и сумму." : ex.getMessage());
            }
        }));
        host.showForm(dialog);
    }
}
