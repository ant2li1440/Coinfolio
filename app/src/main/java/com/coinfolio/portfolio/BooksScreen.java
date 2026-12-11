package com.coinfolio.portfolio;

import android.app.Activity;

import com.coinfolio.portfolio.data.CloudRepository;
import com.coinfolio.portfolio.ui.kit.FormColumnView;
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
    }

    static final String ARCHIVE = "~archive";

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
    static String name(List<CloudRepository.Book> books, String id) {
        if (id == null) return I18n.t("Основной", "Main");
        for (CloudRepository.Book b : books) if (b.id.equals(id)) return b.name;
        return I18n.t("Портфель", "Portfolio");
    }

    private String name(String id) {
        return name(host.books(), id);
    }

    /** The list: the main portfolio, the others, the archive when it is not empty. */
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
        if (!archived.isEmpty()) {
            labels.add(I18n.t("Архив · ", "Archive · ") + archived.size());
            ids.add(ARCHIVE);
        }
        String active = host.activeBook();
        int checked = Math.max(0, ids.indexOf(active));
        KitDialog.Builder builder = host.question().setTitle("Портфели")
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (d, index) -> {
                    d.dismiss();
                    if (ARCHIVE.equals(ids.get(index))) showArchive(archived);
                    else if (index != checked) host.open(ids.get(index));
                })
                .setPositiveButton("Новый портфель", (d, w) -> edit(null));
        if (active != null) builder.setNeutralButton("Изменить текущий", (d, w) -> edit(active));
        builder.show();
    }

    /** A new portfolio when [id] is null, otherwise the name of an existing one and «В архив». */
    void edit(String id) {
        if (!host.requireRevealed() || host.repository() == null) return;
        KitFieldState name = new KitFieldState(id == null ? "" : name(id));
        List<FormPart> form = new ArrayList<>();
        form.add(KitForm.field("Название портфеля", name, NAME_WORDS, KitKeyboard.SENTENCES));
        if (id == null) form.add(KitForm.note(
                "Отдельный портфель со своими покупками, операциями и другими активами. "
                        + "Переключаться можно в шапке главного экрана.",
                12, FormTone.MUTED));
        BooleanSupplier session = host.session();
        KitDialog.Builder builder = host.question().setTitle(id == null ? "Новый портфель" : "Портфель")
                .setView(new FormColumnView(activity, form, kit.formLook(), kit.motion()))
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, w) -> {
                    if (!session.getAsBoolean()) return;
                    String book = id == null ? UUID.randomUUID().toString().replace("-", "") : id;
                    String title = name.getText();
                    CloudRepository repo = host.repository();
                    host.operation(done -> repo.upsertBook(book, title, error -> {
                        done.done(error);
                        if (error == null && id == null) host.post(() -> host.open(book));
                    }));
                });
        if (id != null) builder.setNeutralButton("В архив", (d, w) -> confirmArchive(id));
        builder.show();
    }

    /** «Удалить» moves a portfolio to the archive: an accidental tap loses nothing. */
    private void confirmArchive(String id) {
        if (!id.equals(host.activeBook())) return;
        BooleanSupplier session = host.session();
        host.question()
                .setTitle(I18n.t("Убрать портфель «", "Archive portfolio “") + name(id) + I18n.t("» в архив?", "”?"))
                .setMessage("Портфель исчезнет из списка, но все покупки и операции сохранятся. "
                        + "Вернуть его можно в «Портфели → Архив». Основной портфель не изменится.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("В архив", (d, w) -> {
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
        host.question().setTitle("Архив портфелей").setItems(names, (d, index) -> {
            CloudRepository.Book b = archived.get(index);
            host.question().setTitle(b.name)
                    .setItems(new String[]{"Восстановить", "Удалить навсегда"}, (dd, which) -> {
                        if (which == 0) restore(b);
                        else confirmDeleteForever(b);
                    }).setNegativeButton("Закрыть", null).show();
        }).setNegativeButton("Закрыть", null).show();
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
        host.question().setTitle(I18n.t("Удалить «", "Delete “") + b.name + I18n.t("» навсегда?", "” forever?"))
                .setMessage("Будут удалены все покупки, операции и другие активы этого портфеля — "
                        + "с телефона и из облака. Это нельзя отменить.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить навсегда", (d, w) -> {
                    CloudRepository repo = host.repository();
                    if (repo != null) repo.deleteBookForever(b.id, error -> host.post(() ->
                            host.toast(error != null ? error : I18n.t("Портфель удалён", "Portfolio deleted"))));
                }).show();
    }
}
