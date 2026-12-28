package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;

import com.coinfolio.portfolio.data.CloudRepository;
import com.coinfolio.portfolio.data.ExchangeTradesKt;
import com.coinfolio.portfolio.data.Exchanges;
import com.coinfolio.portfolio.domain.CoinOfTicker;
import com.coinfolio.portfolio.ui.exchanges.BalanceLine;
import com.coinfolio.portfolio.ui.exchanges.ExchangeBlock;
import com.coinfolio.portfolio.ui.exchanges.ExchangePlace;
import com.coinfolio.portfolio.ui.exchanges.ExchangeView;
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors;
import com.coinfolio.portfolio.ui.exchanges.ExchangesPage;
import com.coinfolio.portfolio.ui.exchanges.Holdings;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.DialogForm;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormTint;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitColors;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;
import com.coinfolio.portfolio.ui.kit.PageAction;
import com.coinfolio.portfolio.ui.kit.PagePart;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The exchanges connected read-only, on two pages. «Биржи», in the settings, is where an exchange is connected and
 * disconnected: it shows no balance. The page of one exchange, opened from the home page, shows what that exchange
 * holds next to what the portfolio records, and no other exchange. What an exchange holds is part of the value of
 * the portfolio it is counted in (the one it was connected in), and of no figure of its result.
 * Compose draws the pages ([ExchangesPage]); the forms for connecting and disconnecting are dialogs.
 * The connect form is kept across a recreation (FormMemory) without its keys, which are never kept.
 */
final class ExchangesScreen {
    /** The connect form in FormMemory. */
    static final String KIND = "exchange";

    /** What the page needs from the activity that shows it. */
    interface Host {
        boolean amountsHidden();
        /** Quantities the portfolio records, by upper-case ticker; empty when they cannot be counted. */
        Map<String, Double> recordedByTicker();
        /** The coin each ticker of an exchange is, as the list of assets counts it; by default none is known. */
        default CoinOfTicker coins() {
            return ticker -> null;
        }
        /** Opens the page of [coin]; by default nothing is opened. */
        default void openAsset(String coin) {
        }
        /** A question (a title, a text and buttons) or a form, drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        /** Shows the form [dialog] as wide as the screen, above the keyboard (AccountDialogs.showForm). */
        void showForm(Dialog dialog);
        /** Where the open account's work runs: another account cancels it, and its answers never come. */
        kotlinx.coroutines.CoroutineScope sessionScope();
        /** «Биржи» or the page of an exchange is on display. */
        boolean showingExchanges();
        boolean showingHome();
        /** The open portfolio, which an exchange connected now is counted in: null, as by default, is the main one. */
        default String activeBook() {
            return null;
        }
        /** The account's portfolios besides the main one, for their names; by default there are none. */
        default List<CloudRepository.Book> books() {
            return java.util.Collections.emptyList();
        }
        void render();
        void requestRender();
        void post(Runnable action);
        /** The open form and what is typed in it, kept across a recreation; by default kept by nobody. */
        default FormMemory forms() {
            return new FormMemory();
        }
    }

    static final String PRIVATE_VALUE = "••••";
    /** Balances read longer ago than this are read anew when they are shown. */
    private static final long STALE_MILLIS = 5 * 60_000L;

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    private final Set<String> busy = new HashSet<>();
    private final Map<String, String> errors = new HashMap<>();
    private final ExchangesPage page;

    ExchangesScreen(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
        this.page = new ExchangesPage();
    }

    private String money(double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.money(value);
    }

    private String quantity(double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : Formats.quantity(value);
    }

    /**
     * The «Биржи» tab of «Биржи и кошельки»: what it says of the exchanges, then each exchange, whether it is
     * connected, and its one button, «Подключить …» or «Отключить». What an exchange holds is on its own page
     * ([exchangePart]).
     */
    PagePart part() {
        return page.part(blocks(""), true, colors(), kit.motion());
    }

    /**
     * The exchanges whose name has [query] in it (Found), as the tab has them, without what it says of them all; null
     * when no exchange has.
     */
    PagePart found(String query) {
        List<ExchangeBlock> blocks = blocks(query);
        return blocks.isEmpty() ? null : page.part(blocks, false, colors(), kit.motion());
    }

    /** A block for each exchange whose name has [query] in it: every exchange for an empty one. */
    private List<ExchangeBlock> blocks(String query) {
        List<ExchangeBlock> blocks = new ArrayList<>();
        for (String e : Exchanges.ALL) {
            String title = Exchanges.title(e);
            if (!Found.has(title, query)) continue;
            boolean connected = Exchanges.connected(activity, e);
            ButtonLabel label = connected
                    ? new ButtonLabel(text(R.string.disconnect), Texts.get(activity, R.string.disconnect_named, title))
                    : new ButtonLabel(Texts.get(activity, R.string.connect_exchange, title), null);
            Runnable tap = connected ? () -> confirmDisconnect(e) : () -> showConnect(e);
            blocks.add(new ExchangeBlock(title, connected, errors.get(e),
                    new PageAction(label, kit.pageButtonLook(0), true, tap), BrandLogos.exchange(e)));
        }
        return blocks;
    }

    /**
     * The page of [exchange] under its heading: what it holds, and nothing of the other exchanges. Over its balances,
     * where a long list of them hides nothing, the portfolio they are counted in and the button that counts them in
     * another: in the open one, when they are counted elsewhere, else in one chosen from the account's others
     * ([moveElsewhere]). An exchange not connected (it was disconnected while its page was open) offers to be
     * connected.
     */
    PagePart exchangePart(String exchange) {
        String error = errors.get(exchange);
        if (Exchanges.connected(activity, exchange)) {
            Holdings held = holdings(exchange, error, host.amountsHidden());
            String open = host.activeBook();
            // Connected before exchanges were counted in portfolios: the open one takes it, as on the home page.
            Exchanges.adopt(activity, open);
            if (Exchanges.countedIn(activity, exchange, open)) {
                ExchangePlace here = new ExchangePlace(
                        Texts.get(activity, R.string.exchange_in_book, bookName(open)), moveElsewhere(exchange, open));
                String means = Texts.get(activity, ExchangeTradesKt.readsTrades(exchange)
                        ? R.string.exchange_counted_history : R.string.exchange_counted_here, bookName(open));
                return page.exchangePart(new ExchangeView(error, null, held, means, here, touch()), colors(),
                        kit.motion());
            }
            String counted = knownBook(activity, host.books(), Exchanges.book(activity, exchange));
            String elsewhere = counted == null
                    ? Texts.get(activity, R.string.exchange_counted_in_another, bookName(open))
                    : Texts.get(activity, R.string.exchange_counted_elsewhere, counted, bookName(open));
            ButtonLabel label = new ButtonLabel(
                    Texts.get(activity, R.string.count_exchange_here, bookName(open)), null);
            PageAction move = new PageAction(label, kit.pageButtonLook(0), true, () -> {
                Exchanges.setBook(activity, exchange, open);
                host.render();
            });
            ExchangePlace place = new ExchangePlace(elsewhere, move);
            return page.exchangePart(new ExchangeView(error, null, held, null, place, touch()), colors(),
                    kit.motion());
        }
        ButtonLabel label = new ButtonLabel(
                Texts.get(activity, R.string.connect_exchange, Exchanges.title(exchange)), null);
        PageAction connect = new PageAction(label, kit.pageButtonLook(0), true, () -> showConnect(exchange));
        String footer = text(ExchangeTradesKt.readsTrades(exchange)
                ? R.string.exchanges_footer_history : R.string.exchanges_footer);
        ExchangeView view = new ExchangeView(error, connect, null, footer, null);
        return page.exchangePart(view, colors(), kit.motion());
    }

    /**
     * «Перенести в другой портфель» on the page of [exchange], counted in the open portfolio [open]: it lists the
     * account's other portfolios, the main one first and none from the archive, and counts the exchange in the one
     * chosen from then on. Null when there is no other portfolio.
     */
    private PageAction moveElsewhere(String exchange, String open) {
        List<String> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        if (open != null) {
            ids.add(null);
            names.add(bookName(null));
        }
        for (CloudRepository.Book book : host.books()) {
            if (book.archived || book.id.equals(open)) continue;
            ids.add(book.id);
            names.add(book.name);
        }
        if (ids.isEmpty()) return null;
        ButtonLabel label = new ButtonLabel(text(R.string.move_exchange), null);
        return new PageAction(label, kit.pageButtonLook(0), true, () -> host.question()
                .setTitle(Texts.get(activity, R.string.move_exchange_title, Exchanges.title(exchange)))
                .setItems(names.toArray(new String[0]), (dialog, index) -> {
                    Exchanges.setBook(activity, exchange, ids.get(index));
                    host.render();
                })
                .setNegativeButton(text(R.string.cancel), null).show());
    }

    /** The name of the portfolio [book]; the main one when it is null. */
    private String bookName(String book) {
        return BooksScreen.name(activity, host.books(), book);
    }

    /**
     * The name of the portfolio [book] among [books], the main one when it is null; null when it is none of them: it
     * was deleted on another device, or the portfolios are not loaded yet.
     */
    static String knownBook(Activity activity, List<CloudRepository.Book> books, String book) {
        if (book == null) return Texts.get(activity, R.string.main_portfolio);
        for (CloudRepository.Book known : books) if (known.id.equals(book)) return known.name;
        return null;
    }

    /**
     * What the home page's list of the exchanges says of [exchange] when it is counted in a portfolio that is not
     * the [open] one: «портфель «…»»; null when it is counted in the open one.
     */
    static String otherBookNote(Activity activity, List<CloudRepository.Book> books, String exchange, String open) {
        // Connected before exchanges were counted in portfolios: the open one takes it, as on the home page.
        Exchanges.adopt(activity, open);
        if (Exchanges.countedIn(activity, exchange, open)) return null;
        String name = knownBook(activity, books, Exchanges.book(activity, exchange));
        return name == null ? Texts.get(activity, R.string.exchange_of_another_book)
                : Texts.get(activity, R.string.exchange_of_book, name);
    }

    /** The colours of a balance that a tap opens. */
    private KitColors touch() {
        return KitColors.from(kit.palette);
    }

    private ExchangesColors colors() {
        return new ExchangesColors(kit.ink, kit.muted, kit.line, kit.positive,
                host.amountsHidden() ? kit.muted : kit.negative);
    }

    /**
     * What connected [exchange] shows: its last snapshot, refreshed first when there is none or it is
     * older than five minutes (unless a refresh is under way or the last one failed).
     */
    private Holdings holdings(String exchange, String error, boolean hidden) {
        Exchanges.Snapshot snap = Exchanges.last(activity, exchange);
        boolean loading = busy.contains(exchange);
        if (outdated(exchange)) {
            refresh(exchange);
            loading = true;
        }
        String total = null;
        String note = null;
        if (snap != null) {
            total = money(snap.getTotal());
            note = (loading ? text(R.string.refreshing_then) : "")
                    + Texts.get(activity, R.string.updated_at, clock(snap.getAt()))
                    + (snap.getUnpriced().isEmpty() ? ""
                    : Texts.get(activity, R.string.then_no_price, String.join(", ", snap.getUnpriced())));
            String earn = EarnNotes.said(activity, exchange, snap.getEarn());
            if (earn != null) note += "\n" + earn;
        } else if (loading) note = text(R.string.loading_balances);
        PageAction refresh = new PageAction(new ButtonLabel(text(R.string.refresh), null), kit.pageButtonLook(0),
                !loading, () -> refresh(exchange));
        List<BalanceLine> balances = new ArrayList<>();
        if (snap != null) {
            // Each balance next to what the open portfolio records of the same ticker: recorded too, it is counted
            // twice.
            Map<String, Double> recorded = host.recordedByTicker();
            CoinOfTicker coins = host.coins();
            for (Exchanges.Balance b : snap.getBalances()) {
                Double mine = recorded.get(b.getAsset().toUpperCase(java.util.Locale.ROOT));
                String detail = mine == null ? text(R.string.not_recorded)
                        : Texts.get(activity, R.string.recorded_quantity, quantity(mine));
                String value = hidden ? PRIVATE_VALUE
                        : b.getValue() == null ? text(R.string.no_price) : money(b.getValue());
                // A balance of a coin the app knows opens that coin's page, where its price history is.
                String coin = coins.of(b.getAsset());
                Runnable open = coin == null ? null : () -> host.openAsset(coin);
                String spoken = b.getAsset() + ": "
                        + (hidden ? PRIVATE_VALUE : quantity(b.getQuantity()) + ", " + value + ", " + detail)
                        + (open == null ? "" : ". " + text(R.string.open_asset_said));
                balances.add(new BalanceLine(b.getAsset(), quantity(b.getQuantity()), value, hidden ? "" : detail,
                        spoken, open));
            }
        }
        return new Holdings(total, note, refresh, balances);
    }

    /**
     * The balances of [exchange] are to be read anew: there are none or they are older than five minutes, no reading
     * is under way and the last one did not fail (a failure is tried again by «Обновить»).
     */
    private boolean outdated(String exchange) {
        if (busy.contains(exchange) || errors.get(exchange) != null) return false;
        Exchanges.Snapshot snap = Exchanges.last(activity, exchange);
        return snap == null || System.currentTimeMillis() - snap.getAt() > STALE_MILLIS;
    }

    /**
     * Reads anew the balances of each connected exchange that are [outdated], as the page of an exchange does when it
     * opens: for the home page's list of the exchanges, which is drawn again as each answer comes.
     */
    void refreshStale() {
        for (String exchange : Exchanges.ALL) {
            if (Exchanges.connected(activity, exchange) && outdated(exchange)) refresh(exchange);
        }
    }

    /**
     * As [refreshStale], for the exchanges counted in the open portfolio alone: the home page's coins show what
     * these hold, and are drawn again as each answer comes.
     */
    void refreshCounted() {
        for (String exchange : Exchanges.ALL) {
            if (Exchanges.countedIn(activity, exchange, host.activeBook()) && outdated(exchange)) refresh(exchange);
        }
    }

    static String clock(long at) {
        return new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(new java.util.Date(at));
    }

    void refresh(String exchange) {
        if (!busy.add(exchange)) return;
        errors.remove(exchange);
        AppContainer.of(activity).getExchanges().refreshIn(host.sessionScope(), exchange, message -> {
            if (message != null) errors.put(exchange, message);
            if (host.showingExchanges() || host.showingHome()) host.requestRender();
        }, () -> busy.remove(exchange));
        if (host.showingExchanges()) host.post(host::render);
    }

    private void confirmDisconnect(String exchange) {
        host.question().setTitle(Texts.get(activity, R.string.disconnect_exchange, Exchanges.title(exchange)))
                .setMessage(text(R.string.disconnect_exchange_message))
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.disconnect), (d, w) -> {
                    Exchanges.disconnect(activity, exchange);
                    AppContainer.of(activity).getRewards().forget(exchange);
                    errors.remove(exchange);
                    host.render();
                }).show();
    }

    /**
     * The form connecting [exchange]. It is kept across a recreation only as the form of that exchange: the keys typed
     * in it are secrets and are never kept, so it opens again with them to be pasted anew, and says so.
     */
    private void showConnect(String exchange) {
        Bundle args = new Bundle();
        args.putString("exchange", exchange);
        FormMemory.Form kept = host.forms().open(KIND, args);
        boolean okx = Exchanges.OKX.equals(exchange);
        boolean coinbase = Exchanges.COINBASE.equals(exchange);
        boolean kraken = Exchanges.KRAKEN.equals(exchange);
        List<FormPart> form = new ArrayList<>();
        int steps = okx ? R.string.okx_key_steps : Exchanges.BYBIT.equals(exchange) ? R.string.bybit_key_steps
                : coinbase ? R.string.coinbase_key_steps
                : kraken ? R.string.kraken_key_steps : R.string.binance_key_steps;
        form.add(KitForm.note(text(steps), 13, FormTone.INK));
        form.add(KitForm.note(text(R.string.read_only_key_only), 12, FormTone.MUTED));
        KitFieldState key = new KitFieldState("");
        // Coinbase calls its two parts the key's ID (an ECDSA key's name) and its secret.
        form.add(KitForm.field(coinbase ? "API Key ID" : "API Key", key, FormParts.NO_WORDS,
                KitKeyboard.VISIBLE_PASSWORD));
        KitFieldState secret = new KitFieldState("");
        // Kraken calls the secret its private key.
        String secretLabel = coinbase ? "API Key Secret" : kraken ? "Private Key" : "Secret Key";
        form.add(KitForm.field(secretLabel, secret, FormParts.NO_WORDS,
                KitKeyboard.PASSWORD));
        KitFieldState pass = okx ? new KitFieldState("") : null;
        if (pass != null) form.add(KitForm.field("Passphrase", pass, FormParts.NO_WORDS, KitKeyboard.PASSWORD));
        // What is wrong in the loss colour; the key being checked, muted.
        FormTint tint = new FormTint(FormTone.NEGATIVE);
        KitLineText status = new KitLineText();
        form.add(KitForm.line(status, 12, tint, false));
        if (kept.reopened()) {
            tint.setTone(FormTone.MUTED);
            status.setText(text(R.string.keys_not_kept));
        }
        KitDialog dialog = host.question()
                .setTitle(Texts.get(activity, R.string.connect_exchange, Exchanges.title(exchange)))
                .setForm(new DialogForm(activity, form, kit.formLook()))
                .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.connect), null)
                .create();
        // The form belongs to the account open now: its check is cancelled, and the form closed, by another one.
        kotlinx.coroutines.CoroutineScope session = host.sessionScope();
        // «Подключить» checks the key, and is unusable until the exchange answers: one check at a time.
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            Exchanges.Credentials credentials = new Exchanges.Credentials(key.getText().trim(),
                    secret.getText().trim(), pass == null ? "" : pass.getText());
            dialog.setButtonUsable(DialogInterface.BUTTON_POSITIVE, false);
            tint.setTone(FormTone.MUTED);
            status.setText(text(R.string.checking_key));
            boolean[] answered = {false};
            AppContainer.of(activity).getExchanges().connectIn(session, exchange, credentials,
                    message -> {
                        answered[0] = true;
                        if (message == null) {
                            // Connected in this portfolio: this is the one its balances are counted in.
                            Exchanges.setBook(activity, exchange, host.activeBook());
                            AppContainer.of(activity).getRewards().forget(exchange);
                            dialog.dismiss();
                            errors.remove(exchange);
                            host.render();
                            return;
                        }
                        dialog.setButtonUsable(DialogInterface.BUTTON_POSITIVE, true);
                        tint.setTone(FormTone.NEGATIVE);
                        status.setText(message);
                    }, () -> {
                        if (!answered[0]) dialog.dismiss();
                    });
        });
        ScreenGuard.secret(dialog);
        host.showForm(dialog);
        kept.shown(dialog);
    }

    /** Opens the connect form kept before a recreation (FormMemory) again: for its exchange, if still not connected. */
    void reopen(Bundle args) {
        String exchange = args.getString("exchange");
        if (Arrays.asList(Exchanges.ALL).contains(exchange) && !Exchanges.connected(activity, exchange))
            showConnect(exchange);
    }

    private String text(int id) {
        return Texts.get(activity, id);
    }
}
