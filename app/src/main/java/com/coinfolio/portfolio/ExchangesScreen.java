package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.lifecycle.LifecycleOwner;

import com.coinfolio.portfolio.data.Exchanges;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The «Биржи» page: Binance and OKX connected read-only, their balances next to what the
 * portfolio records, and the connect / refresh / disconnect actions. Never part of the total.
 */
final class ExchangesScreen {
    /** What the page needs from the activity that shows it. */
    interface Host {
        boolean amountsHidden();
        /** Quantities the portfolio records, by upper-case ticker; empty when they cannot be counted. */
        Map<String, Double> recordedByTicker();
        AlertDialog.Builder dialog();
        void showForm(AlertDialog dialog);
        /** Changes when the account changes; answers for an older account are dropped. */
        long generation();
        boolean showingExchanges();
        boolean showingHome();
        void render();
        void requestRender();
        void post(Runnable action);
    }

    static final String PRIVATE_VALUE = "••••";

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    private final Set<String> busy = new HashSet<>();
    private final Map<String, String> errors = new HashMap<>();

    ExchangesScreen(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    private String money(double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.money(value);
    }

    private String quantity(double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.quantity(value);
    }

    void render(LinearLayout content) {
        boolean hidden = host.amountsHidden();
        kit.addText(content, "Подключение только для чтения: Coinfolio видит балансы, "
                + "но не может торговать, переводить или выводить средства. "
                + "Ключи хранятся зашифрованными только на этом телефоне — не в облаке и не в резервной копии.",
                13, kit.muted, false);
        for (String e : Exchanges.ALL) {
            LinearLayout block = new LinearLayout(activity);
            block.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
            bp.topMargin = kit.dp(18);
            content.addView(block, bp);
            kit.hairline(block);
            LinearLayout head = kit.horizontal();
            head.setPadding(0, kit.dp(12), 0, 0);
            head.addView(kit.text(Exchanges.title(e), 24, kit.ink, false), new LinearLayout.LayoutParams(0, -2, 1));
            boolean on = Exchanges.connected(activity, e);
            TextView state = kit.overline(on ? "Подключена · только чтение" : "Не подключена");
            if (on) state.setTextColor(kit.positive);
            head.addView(state);
            block.addView(head);
            String error = errors.get(e);
            if (error != null) kit.addText(block, error, 12, kit.negative, false);
            if (!on) {
                block.addView(kit.styledButton("Подключить " + Exchanges.title(e), () -> showConnect(e), 0, false));
                continue;
            }
            Exchanges.Snapshot snap = Exchanges.last(activity, e);
            boolean loading = busy.contains(e);
            boolean stale = snap != null && System.currentTimeMillis() - snap.getAt() > 5 * 60_000L;
            if ((snap == null || stale) && !loading && error == null) {
                refresh(e);
                loading = true;
            }
            if (snap != null) {
                TextView total = kit.text(money(snap.getTotal()), 30, kit.ink, false);
                total.setPadding(0, kit.dp(6), 0, 0);
                block.addView(total);
                kit.addText(block, (loading ? I18n.t("Обновляем… · ", "Refreshing… · ") : "")
                        + I18n.t("обновлено ", "updated ") + clock(snap.getAt())
                        + (snap.getUnpriced().isEmpty() ? ""
                        : I18n.t(" · без цены: ", " · no price: ") + String.join(", ", snap.getUnpriced())),
                        12, kit.muted, false);
            } else if (loading) kit.addText(block, "Загружаем балансы…", 13, kit.muted, false);
            LinearLayout actions = kit.horizontal();
            Button refresh = kit.styledButton("Обновить", () -> refresh(e), 0, false);
            refresh.setEnabled(!loading);
            Button off = kit.styledButton("Отключить", () -> confirmDisconnect(e), 0, false);
            LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1);
            half.rightMargin = kit.dp(8);
            actions.addView(refresh, half);
            actions.addView(off, new LinearLayout.LayoutParams(0, -2, 1));
            block.addView(actions);
            if (snap == null) continue;
            // Each balance next to what the portfolio records for the same ticker, for a quick check.
            Map<String, Double> recorded = host.recordedByTicker();
            for (Exchanges.Balance b : snap.getBalances()) {
                Double mine = recorded.get(b.getAsset().toUpperCase(java.util.Locale.ROOT));
                String detail = mine == null ? I18n.t("нет в портфеле", "not in portfolio")
                        : I18n.t("в портфеле ", "in portfolio ") + quantity(mine);
                String value = hidden ? PRIVATE_VALUE
                        : b.getValue() == null ? I18n.t("нет цены", "no price") : money(b.getValue());
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(0, kit.dp(9), 0, kit.dp(9));
                LinearLayout left = new LinearLayout(activity);
                left.setOrientation(LinearLayout.VERTICAL);
                left.addView(kit.text(b.getAsset(), 14, kit.ink, true));
                left.addView(kit.text(quantity(b.getQuantity()), 12, kit.muted, false));
                row.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
                LinearLayout right = new LinearLayout(activity);
                right.setOrientation(LinearLayout.VERTICAL);
                right.setGravity(Gravity.END);
                TextView v = kit.text(value, 14, kit.ink, true);
                v.setGravity(Gravity.END);
                right.addView(v);
                TextView d = kit.text(hidden ? "" : detail, 12, kit.muted, false);
                d.setGravity(Gravity.END);
                right.addView(d);
                row.addView(right);
                row.setFocusable(true);
                row.setContentDescription(b.getAsset() + ": "
                        + (hidden ? PRIVATE_VALUE : quantity(b.getQuantity()) + ", " + value + ", " + detail));
                block.addView(row);
                kit.hairline(block);
            }
        }
        kit.addText(content, "Балансы бирж показаны для сверки и не прибавляются к стоимости портфеля: "
                + "купленные там монеты уже учитываются вашими покупками.", 12, kit.muted, false);
    }

    static String clock(long at) {
        return new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(new java.util.Date(at));
    }

    void refresh(String exchange) {
        if (!busy.add(exchange)) return;
        errors.remove(exchange);
        long generation = host.generation();
        AppContainer.of(activity).getExchanges().refreshIn((LifecycleOwner) activity, exchange, message -> {
            busy.remove(exchange);
            if (generation != host.generation()) return;
            if (message != null) errors.put(exchange, message);
            if (host.showingExchanges() || host.showingHome()) host.requestRender();
        });
        if (host.showingExchanges()) host.post(host::render);
    }

    private void confirmDisconnect(String exchange) {
        host.dialog().setTitle(I18n.t("Отключить ", "Disconnect ") + Exchanges.title(exchange) + "?")
                .setMessage("Ключ будет удалён с телефона. "
                        + "Сам ключ на бирже останется — его можно удалить в настройках API биржи.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Отключить", (d, w) -> {
                    Exchanges.disconnect(activity, exchange);
                    errors.remove(exchange);
                    host.render();
                }).show();
    }

    private void showConnect(String exchange) {
        boolean okx = Exchanges.OKX.equals(exchange);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(kit.dp(20), kit.dp(8), kit.dp(20), kit.dp(8));
        kit.addText(box, okx
                ? "На OKX: Профиль → API → Создать ключ API. Разрешения: только «Чтение». "
                        + "Задайте фразу-пароль (passphrase) и сохраните ключ."
                : "На Binance: Профиль → Управление API → Создать API (системный ключ). "
                        + "Оставьте включённым только «Включить чтение» (Enable Reading).", 13, kit.ink, false);
        kit.addText(box, "Ключ с правом торговли или вывода Coinfolio не примет.", 12, kit.muted, false);
        EditText key = kit.input(box, "API Key", "", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        EditText secret = kit.input(box, "Secret Key", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText pass = okx ? kit.input(box, "Passphrase", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD) : null;
        TextView status = kit.text("", 12, kit.negative, false);
        box.addView(status);
        ScrollView container = new ScrollView(activity);
        container.addView(box);
        AlertDialog dialog = host.dialog().setTitle(I18n.t("Подключить ", "Connect ") + Exchanges.title(exchange))
                .setView(container).setNegativeButton("Отмена", null).setPositiveButton("Подключить", null).create();
        long generation = host.generation();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Exchanges.Credentials credentials = new Exchanges.Credentials(key.getText().toString().trim(),
                    secret.getText().toString().trim(), pass == null ? "" : pass.getText().toString());
            v.setEnabled(false);
            status.setTextColor(kit.muted);
            status.setText("Проверяем ключ…");
            AppContainer.of(activity).getExchanges().connectIn((LifecycleOwner) activity, exchange, credentials,
                    message -> {
                        if (generation != host.generation()) {
                            dialog.dismiss();
                            return;
                        }
                        if (message == null) {
                            dialog.dismiss();
                            errors.remove(exchange);
                            host.render();
                            return;
                        }
                        v.setEnabled(true);
                        status.setTextColor(kit.negative);
                        status.setText(message);
                    });
        }));
        host.showForm(dialog);
    }
}
