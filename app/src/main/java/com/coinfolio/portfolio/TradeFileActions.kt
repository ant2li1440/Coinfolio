package com.coinfolio.portfolio

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.BackupFiles
import com.coinfolio.portfolio.data.imports.Columns
import com.coinfolio.portfolio.data.imports.FileChoices
import com.coinfolio.portfolio.data.imports.ImportPlan
import com.coinfolio.portfolio.data.imports.Ledger
import com.coinfolio.portfolio.data.imports.TradeFile
import com.coinfolio.portfolio.data.imports.TradeFileReader
import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import java.time.ZoneId
import java.util.function.BooleanSupplier
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * «Импорт сделок (CSV)»: asks for a trades file, reads it into what it would add to the open ledger
 * (TradeFileReader), asking first which columns hold what the app does not know (TradeColumnQuestions), what the
 * file leaves unclear (TradeFileQuestions) and which coins its tickers are, the user's or found in CoinGecko
 * (TradeCoinQuestions), and reading it again with the answers, says what it adds (TradePreview) and, after a
 * question, writes it to the cloud as a JSON copy is imported: only while the merged ledger keeps every coin's
 * balance. What it adds is said with «Колонки», what the columns were read as, for the user to correct
 * (TradeColumnReview); the file is read again with the correction. The columns a file is imported with are kept for
 * the next file named the same, which is read with them (ColumnMemory). Nothing is written before the user agrees,
 * and a file read for an account no longer open is neither offered nor reported. TradeFileFlowTest pins it.
 */
internal class TradeFileActions(private val activity: Activity, private val host: BackupActions.Host) {
    private val app: AppContainer get() = AppContainer.of(activity)

    /** Opens the system picker for a trades file; the file chosen comes back to [read]. */
    fun choose() {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, MIME_TYPES)
        host.requestFile(BackupActions.TRADES, intent)
    }

    /**
     * Reads [uri] in the open account's work, finding the USD prices its trades need, then says what it would add to
     * the ledger as it is now; what the file leaves unclear is asked first. A file read for an account no longer open
     * is dropped.
     */
    fun read(uri: Uri) {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return
        val reading = Reading(host.session(), own(), ledger())
        val files = app.files
        host.toast(text(R.string.trades_reading))
        reading.readWith(FileChoices()) {
            files.readText(uri, BackupFiles.TRADES_LIMIT, R.string.trades_file_over_10mb)
        }
    }

    /** The coins the user keeps: their own and the app's they have records of. */
    private fun own(): List<Portfolio.Asset> {
        val coins = LinkedHashMap<String, Portfolio.Asset>()
        for (asset in host.customAssets()) coins[asset.id] = asset
        val held = host.purchases().map { it.coin } + host.operations().map { it.coin }
        for (coin in held) if (coin !in coins) coins[coin] = host.asset(coin)
        return coins.values.toList()
    }

    /** What the ledger has: the ids of its records and of the user's own coins. */
    private fun ledger() = Ledger(
        host.purchases().mapTo(HashSet()) { it.id },
        host.operations().mapTo(HashSet()) { it.id },
        host.customAssets().mapTo(HashSet()) { it.id },
    )

    /** A trades file read for the account open at the time ([session]), whose user keeps [own] and has [ledger]. */
    private inner class Reading(
        private val session: BooleanSupplier,
        private val own: List<Portfolio.Asset>,
        private val ledger: Ledger,
    ) {
        /** The user's own time zone, whose days the trades get. */
        private val zone = ZoneId.systemDefault()
        private val reader =
            TradeFileReader(app.importPrices, zone, text(R.string.trades_sale_note), app.tradeColumns::recall)
        private val questions = TradeFileQuestions(activity, zone) { host.question() }
        private val columns = TradeColumnQuestions(activity) { host.question() }
        private val columnReview = TradeColumnReview(activity, columns) { host.question() }
        private val coins = TradeCoinQuestions(activity, own.associate { it.id to it.name }, ::find) {
            host.question()
        }

        /**
         * In the open account's work, reads the text [source] gives with what the user said ([choices]), then says
         * what it came to; dropped when the account is no longer open by then.
         */
        fun readWith(choices: FileChoices, source: suspend () -> String) {
            host.sessionScope().launch {
                var reason: String? = null
                var read: String? = null
                val file = try {
                    source().let { content ->
                        read = content
                        reader.read(content, own, ledger, choices)
                    }
                } catch (failure: IOException) {
                    reason = failure.message
                    null
                } catch (failure: SecurityException) {
                    reason = failure.message
                    null
                }
                if (!isActive || !session.asBoolean) return@launch
                val content = read
                if (file == null || content == null) {
                    refused(reason ?: text(R.string.trades_check_file))
                } else {
                    show(file, content, choices)
                }
            }
        }

        /**
         * Says what [file], read from [content] with [choices], came to: asks what it leaves unclear and reads it
         * again with the answer, says why it was not read or that it adds nothing, or asks whether to add what it adds.
         */
        private fun show(file: TradeFile, content: String, choices: FileChoices) {
            if (!host.requireRevealed() || !host.requireLedgerReady()) return
            val preview = TradePreview(activity)
            val unasked = (file as? TradeFile.Planned)?.let { coins.unasked(it, choices) }.orEmpty()
            when {
                file is TradeFile.NoColumns -> askColumns(file, content, choices)
                file is TradeFile.Unclear -> questions.ask(file, choices) { said -> readAgain(said, content) }
                unasked.isNotEmpty() -> coins.ask(unasked, choices) { said ->
                    // Only trades left out: the file as read already says so, and nothing is asked again.
                    if (said.coins == choices.coins) show(file, content, said) else readAgain(said, content)
                }
                file !is TradeFile.Planned -> told(text(R.string.trades_not_read), preview.problem(file).orEmpty())
                preview.addsNothing(file) -> told(preview.title(file), preview.message(file)) {
                    review(file, content, choices)
                }
                keepsBalances(file.plan) -> ask(file, preview, session) { review(file, content, choices) }
            }
        }

        /**
         * Shows what the columns of [file], read from [content] with [choices], were read as; reads it again with the
         * columns the user corrects, or says it again as it was on «Назад».
         */
        private fun review(file: TradeFile.Planned, content: String, choices: FileChoices) {
            columnReview.show(file.table, file.columns, { said -> readAgain(choices.copy(columns = said), content) }) {
                show(file, content, choices)
            }
        }

        /**
         * Asks which row of [file] names its columns, when it names none the app knows, then which columns hold what
         * its rows still miss; reads [content] again with the answers, added to [choices].
         */
        private fun askColumns(file: TradeFile.NoColumns, content: String, choices: FileChoices) {
            val unread = { lacking: TradeFile.NoColumns ->
                told(text(R.string.trades_not_read), TradePreview(activity).problem(lacking).orEmpty())
            }
            val named = { given: Columns ->
                columns.ask(file.table, given, choices, { said -> readAgain(said, content) }) { said ->
                    unread(TradeFile.NoColumns(file.table, said))
                }
            }
            val found = file.columns
            if (found == null) columns.askNames(file.table, named) { unread(file) } else named(found)
        }

        /**
         * Searches CoinGecko for the coins of [term], in the open account's work; [done] gets them, or null and why
         * the search failed, unless the account is no longer open by then.
         */
        private fun find(term: String, done: (List<Portfolio.Asset>?, String?) -> Unit) {
            host.toast(text(R.string.trades_coin_searching, term))
            app.coinSearch.searchIn(host.sessionScope(), term) { found, problem ->
                if (session.asBoolean) done(found, problem)
            }
        }

        /** Reads [content] again, with what the user said ([said]). */
        private fun readAgain(said: FileChoices, content: String) {
            host.toast(text(R.string.trades_reading))
            readWith(said) { content }
        }
    }

    /**
     * Asks whether to add what [file] adds; on yes, writes it, if the ledger still keeps every balance with it.
     * «Колонки» gives [columns] the turn.
     */
    private fun ask(file: TradeFile.Planned, preview: TradePreview, session: BooleanSupplier, columns: () -> Unit) {
        val plan = file.plan
        host.question().setTitle(preview.title(file)).setMessage(preview.message(file))
            .setNeutralButton(text(R.string.trades_columns)) { _, _ -> columns() }
            .setNegativeButton(text(R.string.cancel), null)
            .setPositiveButton(text(R.string.do_import)) { _, _ ->
                val open = session.asBoolean && host.requireRevealed() && host.requireLedgerReady()
                if (open && keepsBalances(plan)) {
                    host.importPortfolio(plan.purchases, plan.assets, plan.operations)
                    app.tradeColumns.keep(file.table, file.columns)
                }
            }.show()
    }

    /** Whether the ledger with [plan]'s records keeps every coin's balance; says why not when it does not. */
    private fun keepsBalances(plan: ImportPlan): Boolean = try {
        BackupActions.checkMerged(host, plan.purchases, plan.operations)
        true
    } catch (refusal: IllegalArgumentException) {
        refused(refusal.message)
        false
    }

    /**
     * A message with nothing to choose: [title] and [message], and a button that closes it; with [columns], also
     * «Колонки», which gives it the turn.
     */
    private fun told(title: String, message: String, columns: (() -> Unit)? = null) {
        val told = host.question().setTitle(title).setMessage(message)
        if (columns != null) told.setNeutralButton(text(R.string.trades_columns)) { _, _ -> columns() }
        told.setPositiveButton(text(R.string.close), null).show()
    }

    /** The import is not made, for [reason]; neutral while amounts are hidden. */
    private fun refused(reason: String?) {
        host.toast(host.privateMessage(text(R.string.import_failed, reason ?: text(R.string.trades_check_file))))
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(activity, id, *args)

    private companion object {
        /** What exchanges call a CSV file; some pickers grey out a file whose type is not asked for. */
        val MIME_TYPES = arrayOf(
            "text/csv",
            "text/comma-separated-values",
            "text/tab-separated-values",
            "text/plain",
            "application/csv",
            "application/vnd.ms-excel",
            "application/octet-stream",
        )
    }
}
