package com.coinfolio.portfolio;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;

import com.coinfolio.portfolio.data.CloudRepository;
import com.coinfolio.portfolio.ui.kit.DialogForm;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The «Портфели» dialogs: the list to switch between portfolios, a new one or a new name, the
 * archive and deleting for good. Switching itself stays with the activity: it reloads the ledger
 * like a change of account.
 */
final class BooksScreen {
    /** What the dialogs need from the activity that shows them. */
    interface Host {
        List<CloudRepository.Book> books();
        /** The open portfolio's id; null for the main one. */
        String activeBook();
        /** Null while no account is signed in. */
        CloudRepository repository();
        /** Says why when amounts are hidden. */
        boolean requireRevealed();
        /** True while the account that opened a dialog is still the signed-in one. */
        BooleanSupplier session();
        /** Switches the whole app to the portfolio [id]; null is the main one. */
        void open(String id);
        /** Runs a cloud write with the pending-writes counter and its error message. */
        void operation(Consumer<CloudRepository.Completion> action);
        /** A question (a title, a text and buttons) or a form, drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        void toast(String message);
        void post(Runnable action);
        /** Where the form is kept across a recreation (FormMemory); by default nowhere: a memory no one saves. */
        default FormMemory forms() {
            return new FormMemory();
        }
        /** «Итого по всем портфелям» (BooksTotalDialog); by default nothing. */
        default void showTotal() {
        }
    }

    static final String ARCHIVE = "~archive";
    /** The row of the total of all portfolios, shown when there is more than one. */
    static final String TOTAL = "~total";
    /** The form of a portfolio's name in FormMemory. */
    static final String KIND = "portfolio";

    /** The name field has no hint and no name of its own for a screen reader, as its EditText had none. */
    private static final KitFieldWords NAME_WORDS = new KitFieldWords("", "");

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;

    BooksScreen(Activity activity, ViewKit kit, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
    }

    /** The portfolio's name; the main one when [id] is null. */
    static String name(Context context, List<CloudRepository.Book> books, String id) {
        if (id == null) return Texts.get(context, R.string.main_portfolio);
        for (CloudRepository.Book b : books) if (b.id.equals(id)) return b.name;
        return Texts.get(context, R.string.portfolio);
    }

    private String name(String id) {
        return name(activity, host.books(), id);
    }

    private String text(int id) {
        return Texts.get(activity, id);
    }

    /** The list: the main portfolio, the others, the archive when it is not empty, the total of several. */
    void showList() {
        if (host.repository() == null) return;
        List<String> labels = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        labels.add(name(null));
        ids.add(null);
        List<CloudRepository.Book> archived = new ArrayList<>();
        for (CloudRepository.Book b : host.books()) {
            if (b.archived) {
                archived.add(b);
                continue;
            }
            labels.add(b.name);
            ids.add(b.id);
        }
        boolean several = labels.size() > 1;
        if (!archived.isEmpty()) {
            labels.add(Texts.get(activity, R.string.archive_count, archived.size()));
            ids.add(ARCHIVE);
        }
        if (several) {
            labels.add(text(R.string.books_total));
            ids.add(TOTAL);
        }
        String active = host.activeBook();
        int checked = Math.max(0, ids.indexOf(active));
        KitDialog.Builder builder = host.question().setTitle(text(R.string.portfolios))
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (d, index) -> {
                    d.dismiss();
                    if (ARCHIVE.equals(ids.get(index))) showArchive(archived);
                    else if (TOTAL.equals(ids.get(index))) {
                        if (host.requireRevealed()) host.showTotal();
                    }
                    else if (index != checked) host.open(ids.get(index));
                })
                .setPositiveButton(text(R.string.new_portfolio), (d, w) -> edit(null));
        if (active != null) builder.setNeutralButton(text(R.string.edit_current), (d, w) -> edit(active));
        builder.show();
    }

    /** A new portfolio when [id] is null, otherwise the name of an existing one and «В архив». */
    void edit(String id) {
        if (!host.requireRevealed() || host.repository() == null) return;
        Bundle args = new Bundle();
        if (id != null) args.putString("book", id);
        FormMemory.Form kept = host.forms().open(KIND, args);
        KitFieldState name = kept.field("name", id == null ? "" : name(id));
        List<FormPart> form = new ArrayList<>();
        form.add(KitForm.field(text(R.string.portfolio_name), name, NAME_WORDS, KitKeyboard.SENTENCES));
        if (id == null) form.add(KitForm.note(text(R.string.new_portfolio_about), 12, FormTone.MUTED));
        BooleanSupplier session = host.session();
        int heading = id == null ? R.string.new_portfolio : R.string.portfolio;
        KitDialog.Builder builder = host.question().setTitle(text(heading))
                .setForm(new DialogForm(activity, form, kit.formLook()))
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.save), (d, w) -> {
                    if (!session.getAsBoolean()) return;
                    String book = id == null ? UUID.randomUUID().toString().replace("-", "") : id;
                    String title = name.getText();
                    CloudRepository repo = host.repository();
                    host.operation(done -> repo.upsertBook(book, title, error -> {
                        done.done(error);
                        if (error == null && id == null) host.post(() -> host.open(book));
                    }));
                });
        if (id != null) builder.setNeutralButton(text(R.string.to_archive), (d, w) -> confirmArchive(id));
        kept.shown(builder.show());
    }

    /**
     * Opens the form kept before a recreation (FormMemory) again: a new portfolio's, or the open one's name (a
     * portfolio deleted since, on another device, is no longer open).
     */
    void reopen(Bundle args) {
        String id = args.getString("book");
        if (id == null || id.equals(host.activeBook())) edit(id);
    }

    /** «Удалить» moves a portfolio to the archive: an accidental tap loses nothing. */
    private void confirmArchive(String id) {
        if (!id.equals(host.activeBook())) return;
        BooleanSupplier session = host.session();
        host.question()
                .setTitle(Texts.get(activity, R.string.archive_portfolio_question, name(id)))
                .setMessage(text(R.string.archive_portfolio_message))
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.to_archive), (d, w) -> {
                    if (!session.getAsBoolean()) return;
                    CloudRepository repo = host.repository();
                    host.open(null);
                    repo.archiveBook(id, true, error -> host.post(() -> {
                        if (error != null) host.toast(error);
                    }));
                }).show();
    }

    private void showArchive(List<CloudRepository.Book> archived) {
        String[] names = new String[archived.size()];
        for (int i = 0; i < names.length; i++) names[i] = archived.get(i).name;
        host.question().setTitle(text(R.string.portfolio_archive)).setItems(names, (d, index) -> {
            CloudRepository.Book b = archived.get(index);
            String[] choices = {text(R.string.restore), text(R.string.delete_forever)};
            host.question().setTitle(b.name)
                    .setItems(choices, (dd, which) -> {
                        if (which == 0) restore(b);
                        else confirmDeleteForever(b);
                    }).setNegativeButton(text(R.string.close), null).show();
        }).setNegativeButton(text(R.string.close), null).show();
    }

    private void restore(CloudRepository.Book b) {
        CloudRepository repo = host.repository();
        if (repo == null) return;
        repo.archiveBook(b.id, false, error -> host.post(() -> {
            if (error != null) host.toast(error);
            else host.open(b.id);
        }));
    }

    private void confirmDeleteForever(CloudRepository.Book b) {
        host.question().setTitle(Texts.get(activity, R.string.delete_portfolio_question, b.name))
                .setMessage(text(R.string.delete_portfolio_message))
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.delete_forever), (d, w) -> {
                    CloudRepository repo = host.repository();
                    if (repo != null) repo.deleteBookForever(b.id, error -> host.post(() -> {
                        if (error == null) AppContainer.of(activity).getOwnStakes().forget(b.id);
                        host.toast(error != null ? error : text(R.string.portfolio_deleted));
                    }));
                }).show();
    }
}
