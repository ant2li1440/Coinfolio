package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import androidx.lifecycle.LifecycleOwner;

import com.coinfolio.portfolio.data.BackupJson;
import com.coinfolio.portfolio.data.FileCheck;
import com.coinfolio.portfolio.data.SealedBackup;
import com.coinfolio.portfolio.data.XlsxExport;
import com.coinfolio.portfolio.domain.Deal;
import com.coinfolio.portfolio.domain.DisplayLedger;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.asset.AssetViewModel;

import java.io.File;
import java.text.DateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import kotlinx.coroutines.CoroutineDispatcher;
import kotlinx.coroutines.Dispatchers;

/**
 * Copies of the portfolio: the JSON backup (export, import, local versions, a chosen folder) and
 * the Excel workbook. The activity starts the system file pickers and brings their answers back
 * to [writeExport], [writeExcel] and [readImport]; the import is written to the cloud only after
 * the merged ledger keeps every coin's balance. A trades file is read by [trades]. BackupFlowTest pins the files and
 * the import.
 */
final class BackupActions {
    /** What the copies need from the activity. */
    interface Host extends BackupPassword.Host {
        /** Says why when amounts are hidden. */
        boolean requireRevealed();
        /** Says why while the ledger is loading. */
        boolean requireLedgerReady();
        /** The ledger is loaded and saved without errors. */
        boolean exportReady();
        /** True while the account that started an action is still the signed-in one. */
        BooleanSupplier session();
        boolean amountsHidden();
        /** The open portfolio's name; null for the main one. */
        String bookName();
        List<Portfolio.Purchase> purchases();
        List<Portfolio.BalanceOperation> operations();
        Collection<Portfolio.Asset> customAssets();
        List<Portfolio.OtherAsset> otherAssets();
        /** Throws IllegalArgumentException when the ledger cannot be valued. */
        PortfolioAnalytics.Snapshot snapshot();
        Portfolio.Asset asset(String coin);
        Double quote(String coin);
        /** Throws when the candidate records would deepen a coin's deficit. */
        void checkBalances(List<Portfolio.Purchase> purchases, List<Portfolio.BalanceOperation> operations);
        void importPortfolio(List<Portfolio.Purchase> purchases, List<Portfolio.Asset> assets,
                             List<Portfolio.BalanceOperation> operations);
        /** The device's local versions; null without an account. */
        LocalBackups backups();
        /** Opens the system file picker [intent]; its answer comes back as [kind]. */
        void requestFile(int kind, Intent intent);
        /** Opens the system file picker [intent] for [detail] (a gains report's year and method) as [kind]. */
        default void requestFile(int kind, Intent intent, String detail) {
            requestFile(kind, intent);
        }
        /** Opens the system folder picker for automatic copies. */
        void requestFolder(Intent intent);
        /** A settings list whose rows run only for the account that opened it. */
        void showActions(String title, String message, String[] labels, Runnable[] actions);
        void toast(String message);
        /** [message], or a neutral one while amounts are hidden. */
        String privateMessage(String message);
        /** The display currency and its day rates; USD alone unless the app says otherwise. */
        default DisplayLedger.Display display() {
            return new DisplayLedger.Display("USD", null, LocalDate.now(), day -> null);
        }
    }

    /** What an export's request says when the copy is to be under a password (its detail). */
    static final String SEALED = "sealed";
    static final int EXPORT = 11, IMPORT = 12, EXCEL = 15, TRADES = 16, GAINS_CSV = 17, GAINS_XLSX = 18;

    private final Activity activity;
    private final Host host;
    /** Where the local versions are read. */
    private final CoroutineDispatcher disk;
    /** «Импорт сделок (CSV)». */
    final TradeFileActions trades;
    /** «Отчёт о прибыли для налогов». */
    final GainsActions gains;
    private final BackupPassword password;

    BackupActions(Activity activity, Host host) {
        this(activity, host, Dispatchers.getIO());
    }

    /** Tests hold [disk] to answer when they choose. */
    BackupActions(Activity activity, Host host, CoroutineDispatcher disk) {
        this.activity = activity;
        this.host = host;
        this.disk = disk;
        trades = new TradeFileActions(activity, host);
        gains = new GainsActions(activity, host);
        password = new BackupPassword(activity, host);
    }

    private AppContainer app() {
        return AppContainer.of(activity);
    }

    private String text(int id, Object... args) {
        return Texts.get(activity, id, args);
    }

    /** The texts [ids], in order: a sheet's column names. */
    private List<String> texts(int... ids) {
        List<String> said = new ArrayList<>();
        for (int id : ids) said.add(text(id));
        return said;
    }

    /** «Резервная копия» in the settings. */
    void showSettings() {
        LocalBackups backups = host.backups();
        String folderAction = text(backups != null && backups.hasFolder() ? R.string.disconnect_folder
                : R.string.choose_backup_folder);
        host.showActions(text(R.string.backup), backups == null ? null : backups.error(),
                new String[]{text(R.string.local_versions), text(R.string.export_sealed), text(R.string.export_json),
                        text(R.string.import_json), text(R.string.export_excel), text(R.string.import_trades),
                        folderAction},
                new Runnable[]{this::showLocalVersions, this::exportSealed, this::exportJson, this::importJson,
                        this::exportExcel, trades::choose, this::chooseFolder});
    }

    /**
     * «Экспорт» on the purchases page: Excel to look at, JSON to import later, without a password or under one, the
     * gains report for taxes.
     */
    void chooseExport() {
        host.question().setTitle(text(R.string.export)).setItems(new String[]{text(R.string.export_excel_about),
                        text(R.string.export_sealed_about), text(R.string.export_json_about),
                        text(R.string.export_gains_about)},
                (d, index) -> {
                    if (index == 0) exportExcel();
                    else if (index == 1) exportSealed();
                    else if (index == 2) exportJson();
                    else gains.choose();
                }).setNegativeButton(text(R.string.cancel), null).show();
    }

    private void showLocalVersions() {
        LocalBackups store = host.backups();
        if (!host.requireRevealed() || !host.requireLedgerReady() || store == null) return;
        BooleanSupplier session = host.session();
        // Read in the account's own work: a list read for an account no longer open never comes.
        Background.load(host.sessionScope(), disk, store::versions, versions -> {
            if (host.amountsHidden()) return;
            if (versions.length == 0) {
                host.toast(text(R.string.no_local_backups));
                return;
            }
            String[] dates = new String[versions.length];
            DateFormat format = DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, Texts.locale());
            for (int i = 0; i < versions.length; i++) dates[i] = format.format(new Date(versions[i].lastModified()));
            host.question().setTitle(text(R.string.restore_local_backup))
                    .setItems(dates, (dialog, index) -> {
                        if (!session.getAsBoolean() || !host.requireRevealed()) return;
                        readImport(Uri.fromFile(versions[index]), store);
                    }).setNegativeButton(text(R.string.cancel), null).show();
        });
    }

    void chooseFolder() {
        LocalBackups backups = host.backups();
        if (backups == null) return;
        if (backups.hasFolder()) {
            backups.setFolder(null);
            host.toast(text(R.string.folder_copying_off));
            return;
        }
        BooleanSupplier session = host.session();
        password.choose(new BackupPassword.Words(text(R.string.copy_json_to_folder_question),
                text(R.string.copy_json_to_folder_message), text(R.string.choose_folder)), true, key -> {
            if (!session.getAsBoolean()) return;
            // Kept before the folder is known: the app may be closed while the system asks for it.
            backups.keepKey(LocalBackups.FOLDER, key);
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            host.requestFolder(intent);
        });
    }

    /** «Экспорт JSON»: warns that the file holds real amounts, then asks where to save it. */
    void exportJson() {
        if (!host.exportReady()) {
            host.toast(text(R.string.wait_before_export));
            return;
        }
        BooleanSupplier session = host.session();
        host.question().setTitle(text(R.string.export_real_data_question))
                .setMessage(text(R.string.export_real_data_message))
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.do_export), (d, w) -> {
                    if (!session.getAsBoolean() || !host.exportReady()) return;
                    host.requestFile(EXPORT, jsonFile("coinfolio-v3-"));
                }).show();
    }

    /** «Копия под паролем»: asks for a new password, then where to save the copy. */
    void exportSealed() {
        LocalBackups backups = host.backups();
        if (!host.exportReady() || backups == null) {
            host.toast(text(R.string.wait_before_export));
            return;
        }
        BooleanSupplier session = host.session();
        password.choose(new BackupPassword.Words(text(R.string.export_sealed), text(R.string.export_sealed_message),
                text(R.string.do_export)), false, key -> {
            if (!session.getAsBoolean() || !host.exportReady()) return;
            backups.keepKey(LocalBackups.EXPORT, key);
            host.requestFile(EXPORT, jsonFile("coinfolio-protected-"), SEALED);
        });
    }

    /** Asks the system where to save a JSON file, named [name] and today's date. */
    private static Intent jsonFile(String name) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, name + LocalDate.now() + ".json");
        return i;
    }

    /** «Импорт JSON»: asks for the file; [readImport] reads it. */
    void importJson() {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"});
        host.requestFile(IMPORT, i);
    }

    /** «Экспорт в Excel»: asks where to save the workbook; [writeExcel] writes it. */
    void exportExcel() {
        if (!host.exportReady()) {
            host.toast(text(R.string.wait_before_export));
            return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        String name = host.bookName();
        String book = name == null ? "" : "-" + name.replaceAll("[^\\p{L}\\p{N}]+", "_");
        i.putExtra(Intent.EXTRA_TITLE, "Coinfolio" + book + "-" + LocalDate.now() + ".xlsx");
        host.requestFile(EXCEL, i);
    }

    private static List<Object> row(Object... cells) {
        return Arrays.asList(cells);
    }

    private static XlsxExport.Money usd(Double value) {
        return value == null ? null : new XlsxExport.Money(value);
    }

    /**
     * A purchase as the sheet has it: in USD and its kind, then in the currency it was paid in — the code, the price
     * and the amount in it and USD for one unit of it (a purchase in USD: USD, the same price and amount, 1).
     */
    private List<Object> purchaseRow(Portfolio.Purchase p, Portfolio.Asset a) {
        Deal deal = p.deal;
        return row(LocalDate.parse(p.date), a.name, a.symbol, p.quantity, usd(p.price), usd(p.invested),
                text(p.id.startsWith("swap_") ? R.string.sheet_swap : R.string.sheet_purchase),
                deal == null ? "USD" : deal.currency, usd(deal == null ? p.price : deal.price),
                usd(deal == null ? p.invested : deal.amount), deal == null ? 1.0 : deal.usdRate);
    }

    /**
     * Workbook: positions, purchases, operations, other assets — real amounts in USD; a purchase also in the currency
     * it was paid in.
     */
    void writeExcel(Uri uri) {
        BooleanSupplier session = host.session();
        PortfolioAnalytics.Snapshot data;
        try {
            data = host.snapshot();
        } catch (IllegalArgumentException ex) {
            host.toast(ex.getMessage());
            return;
        }
        List<XlsxExport.Sheet> sheets = new ArrayList<>();
        List<List<Object>> rows = new ArrayList<>();
        for (PortfolioAnalytics.Row r : PortfolioAnalytics.sorted(data, PortfolioAnalytics.SORT_SHARE)) {
            Portfolio.Asset a = host.asset(r.coin);
            Portfolio.Holding h = r.holding;
            rows.add(row(a.name, a.symbol, h == null ? null : h.quantity, usd(host.quote(r.coin)),
                    h == null ? null : usd(h.cost), usd(r.value), usd(r.profit),
                    r.profitPercent == null ? null : Math.round(r.profitPercent * 100) / 100.0,
                    h == null ? null : usd(h.realized), h != null && h.quantity == 0 ? text(R.string.sheet_sold) : ""));
        }
        sheets.add(new XlsxExport.Sheet(text(R.string.sheet_positions),
                texts(R.string.coin, R.string.ticker, R.string.quantity, R.string.price_usd,
                        R.string.sheet_invested_usd, R.string.sheet_value_usd, R.string.sheet_profit_usd,
                        R.string.sheet_return_percent, R.string.sheet_realised_usd, R.string.sheet_status),
                new ArrayList<>(rows), Arrays.asList(22, 10, 16, 14, 16, 16, 16, 14, 16, 10)));
        rows.clear();
        List<Portfolio.Purchase> buys = new ArrayList<>(host.purchases());
        buys.sort((x, y) -> x.date.compareTo(y.date));
        for (Portfolio.Purchase p : buys) rows.add(purchaseRow(p, host.asset(p.coin)));
        sheets.add(new XlsxExport.Sheet(text(R.string.purchases),
                texts(R.string.date, R.string.coin, R.string.ticker, R.string.quantity, R.string.price_usd,
                        R.string.sheet_invested_usd, R.string.sheet_kind, R.string.sheet_deal_currency,
                        R.string.sheet_deal_price, R.string.sheet_deal_amount, R.string.sheet_deal_rate),
                new ArrayList<>(rows), Arrays.asList(12, 22, 10, 16, 14, 16, 10, 12, 18, 18, 14)));
        rows.clear();
        List<Portfolio.BalanceOperation> ops = new ArrayList<>(host.operations());
        ops.sort((x, y) -> x.date.compareTo(y.date));
        for (Portfolio.BalanceOperation o : ops) {
            Portfolio.Asset a = host.asset(o.coin);
            String type = Texts.get(activity, AssetViewModel.title(o));
            rows.add(row(LocalDate.parse(o.date), type, a.name, a.symbol, o.quantity,
                    o.isPriced() ? usd(o.price) : null, o.isPriced() ? usd(o.proceeds) : null, o.note));
        }
        sheets.add(new XlsxExport.Sheet(text(R.string.operations),
                texts(R.string.date, R.string.sheet_type, R.string.coin, R.string.ticker, R.string.quantity,
                        R.string.price_usd, R.string.sheet_amount_usd, R.string.sheet_note),
                new ArrayList<>(rows), Arrays.asList(12, 14, 22, 10, 16, 14, 16, 30)));
        rows.clear();
        for (Portfolio.OtherAsset o : host.otherAssets())
            rows.add(row(o.name, usd(o.value), o.currency, usd(Formats.toUsd(o.value, o.currency))));
        if (!rows.isEmpty()) sheets.add(new XlsxExport.Sheet(text(R.string.other_assets),
                texts(R.string.sheet_name, R.string.value, R.string.sheet_currency, R.string.sheet_value_usd),
                new ArrayList<>(rows), Arrays.asList(26, 16, 10, 16)));
        app().getFiles().writeXlsxIn((LifecycleOwner) activity, uri, new ArrayList<>(sheets), error -> {
            if (!session.getAsBoolean()) return;
            host.toast(text(error == null ? R.string.excel_saved : R.string.backup_write_failed));
        });
    }

    /**
     * The JSON copy of the ledger on screen: purchases, the user's own coins and the operations; under the password
     * just chosen when [detail] says so (SEALED). Without its key nothing is written, least of all a copy without it.
     */
    void writeExport(Uri uri, String detail) {
        BooleanSupplier session = host.session();
        SealedBackup.Key key = null;
        if (SEALED.equals(detail)) {
            LocalBackups backups = host.backups();
            key = backups == null ? null : backups.key(LocalBackups.EXPORT);
            if (key == null) {
                host.toast(text(R.string.backup_password_gone));
                return;
            }
            backups.keepKey(LocalBackups.EXPORT, null);
        }
        int saved = key == null ? R.string.json_backup_saved : R.string.sealed_backup_saved;
        BackupJson backup = new BackupJson(new ArrayList<>(host.purchases()), new ArrayList<>(host.customAssets()),
                new ArrayList<>(host.operations()));
        String savedAt = Instant.now().toString();
        app().getFiles().writeJsonIn((LifecycleOwner) activity, uri, backup, savedAt, session, key, error -> {
            if (!session.getAsBoolean()) return;
            host.toast(text(error == null ? saved : R.string.backup_write_failed));
        });
    }

    /**
     * The ledger of [host] with the imported records added or replacing those with the same id must keep every
     * balance; a JSON copy and a trades file alike.
     */
    static void checkMerged(Host host, List<Portfolio.Purchase> imported,
                            List<Portfolio.BalanceOperation> importedOperations) {
        Map<String, Portfolio.Purchase> merged = new LinkedHashMap<>();
        for (Portfolio.Purchase p : host.purchases()) merged.put(p.id, p);
        for (Portfolio.Purchase p : imported) merged.put(p.id, p);
        Map<String, Portfolio.BalanceOperation> mergedOperations = new LinkedHashMap<>();
        for (Portfolio.BalanceOperation o : host.operations()) mergedOperations.put(o.id, o);
        for (Portfolio.BalanceOperation o : importedOperations) mergedOperations.put(o.id, o);
        host.checkBalances(new ArrayList<>(merged.values()), new ArrayList<>(mergedOperations.values()));
    }

    /**
     * Reads a JSON copy and, after a question, writes it to the cloud. [internal] is the local
     * versions store a file came from, which checks it was written by this app; null for files
     * the user picked. For one under a password, the password is asked first.
     */
    void readImport(Uri uri, LocalBackups internal) {
        readImport(uri, internal, null, null);
    }

    /** Reads the copy with the password [typed] in the open form, whose [answer] is told what is wrong, or null. */
    private void readImport(Uri uri, LocalBackups internal, String typed,
                            BackupPassword.Answer answer) {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return;
        BooleanSupplier session = host.session();
        FileCheck check = internal == null ? null : () -> internal.verify(new File(uri.getPath()));
        // Read in the account's own work: a copy read for an account no longer open is neither offered nor reported.
        app().getFiles().readJsonIn(host.sessionScope(), uri, check, typed, (decoded, e) -> {
            if (e instanceof SealedBackup.PasswordNeeded) {
                password.ask((said, told) -> readImport(uri, internal, said, told));
                return;
            }
            boolean wrong = e instanceof SealedBackup.WrongPassword;
            if (answer != null) answer.told(wrong ? e.getMessage() : null);
            if (wrong) return;
            if (e != null) {
                host.toast(host.privateMessage(text(R.string.import_failed,
                        e.getMessage() == null ? text(R.string.check_json_file) : e.getMessage())));
                return;
            }
            List<Portfolio.Purchase> imported = decoded.purchases;
            List<Portfolio.Asset> importedAssets = decoded.assets;
            List<Portfolio.BalanceOperation> importedOperations = decoded.operations;
            if (!host.requireRevealed() || !host.requireLedgerReady()) return;
            try {
                checkMerged(host, imported, importedOperations);
            } catch (IllegalArgumentException ex) {
                host.toast(host.privateMessage(text(R.string.import_failed, ex.getMessage())));
                return;
            }
            host.question().setTitle(text(R.string.import_portfolio_question))
                    .setMessage(text(R.string.import_portfolio_message, imported.size(), importedOperations.size()))
                    .setNegativeButton(text(R.string.cancel), null)
                    .setPositiveButton(text(R.string.do_import), (d, w) -> {
                        if (!session.getAsBoolean() || !host.requireRevealed() || !host.requireLedgerReady()) return;
                        try {
                            checkMerged(host, imported, importedOperations);
                            host.importPortfolio(imported, importedAssets, importedOperations);
                        } catch (IllegalArgumentException ex) {
                            host.toast(host.privateMessage(text(R.string.import_failed, ex.getMessage())));
                        }
                    }).show();
        });
    }
}
