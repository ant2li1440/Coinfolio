package com.coinfolio.portfolio;

import android.app.Dialog;
import android.os.Bundle;

import com.coinfolio.portfolio.ui.kit.KitFieldState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * The form on screen and what is typed in it, kept across a recreation of the activity (the phone turned, the
 * system's language or type size changed) and the death of its process: which form it is (its kind, and what it was
 * opened for) and the text of each of its fields. A form kept so opens again with what was typed once its account's
 * portfolio has loaded again ([reopen]). The keys are part of the saved state of installed apps and must not change.
 */
public final class FormMemory {
    /** Where the open form is kept in the activity's saved state. */
    static final String KEY = "openForm";
    private static final String KIND = "kind";
    private static final String ARGS = "args";
    private static final String FIELDS = "fields";
    private static final String FLAGS = "flags";
    private static final String WORDS = "words";

    /** The forms opened that may still be on screen, the last opened last. */
    private final List<Form> open = new ArrayList<>();
    /** The form kept before a recreation that has not opened again: null when none waits. */
    private Bundle waiting;
    /** The form opening again now ([reopen]): the first form of its kind to open takes what was typed in it. */
    private Bundle reopening;

    /** A form as it opens: what it is, and its fields and flags, which it makes here so that they are kept. */
    static final class Form {
        final String kind;
        final Bundle args;
        /** What was typed in the form before the recreation: null for a form opened anew. */
        private final Bundle before;
        private final Map<String, KitFieldState> fields = new LinkedHashMap<>();
        private final Map<String, boolean[]> flags = new LinkedHashMap<>();
        private final Map<String, String[]> words = new LinkedHashMap<>();
        private Dialog dialog;

        private Form(String kind, Bundle args, Bundle before) {
            this.kind = kind;
            this.args = args;
            this.before = before;
        }

        /** Whether the form opens again with what was typed before a recreation. */
        boolean reopened() {
            return before != null;
        }

        /** The field [name] holding [initial], or what was typed in it before the recreation. */
        KitFieldState field(String name, String initial) {
            Bundle typed = before == null ? null : before.getBundle(FIELDS);
            KitFieldState state = new KitFieldState(typed == null ? initial : typed.getString(name, initial));
            fields.put(name, state);
            return state;
        }

        /**
         * The flag [name] of the form (whether a field follows the others, say), [initial] or as it was before the
         * recreation: the form sets it in the array, which is kept as it is when the form is.
         */
        boolean[] flag(String name, boolean initial) {
            Bundle set = before == null ? null : before.getBundle(FLAGS);
            boolean[] flag = {set == null ? initial : set.getBoolean(name, initial)};
            flags.put(name, flag);
            return flag;
        }

        /**
         * The [size] words [name] of the form (what it chose: a coin's id, ticker, name and sign, say), none or as they
         * were before the recreation: the form sets them in the array, which is kept as it is when the form is.
         */
        String[] words(String name, int size) {
            Bundle chosen = before == null ? null : before.getBundle(WORDS);
            String[] was = chosen == null ? null : chosen.getStringArray(name);
            String[] kept = was != null && was.length == size ? was : new String[size];
            words.put(name, kept);
            return kept;
        }

        /** The form is on screen in [dialog]: it is kept while the dialog is. */
        void shown(Dialog dialog) {
            this.dialog = dialog;
        }

        private boolean showing() {
            return dialog != null && dialog.isShowing();
        }

        private Bundle saved() {
            Bundle typed = new Bundle();
            for (Map.Entry<String, KitFieldState> f : fields.entrySet()) {
                typed.putString(f.getKey(), f.getValue().getText());
            }
            Bundle set = new Bundle();
            for (Map.Entry<String, boolean[]> f : flags.entrySet()) set.putBoolean(f.getKey(), f.getValue()[0]);
            Bundle chosen = new Bundle();
            for (Map.Entry<String, String[]> w : words.entrySet()) chosen.putStringArray(w.getKey(), w.getValue());
            Bundle form = new Bundle();
            form.putString(KIND, kind);
            form.putBundle(ARGS, args);
            form.putBundle(FIELDS, typed);
            form.putBundle(FLAGS, set);
            form.putBundle(WORDS, chosen);
            return form;
        }
    }

    /**
     * The form [kind] opening for [args] (what opens it again: the ids of what it edits, the coin): its fields and
     * flags start from what was typed when it opens again ([reopen]), and are kept from the moment it is shown.
     */
    Form open(String kind, Bundle args) {
        Bundle before = reopening != null && kind.equals(reopening.getString(KIND)) ? reopening : null;
        reopening = null;
        Form form = new Form(kind, args, before);
        open.removeIf(f -> f.dialog != null && !f.dialog.isShowing());
        open.add(form);
        return form;
    }

    /** Keeps the form on screen (the last opened, if several are) in [state]; none if no form is on screen. */
    void save(Bundle state) {
        for (int i = open.size() - 1; i >= 0; i--) {
            if (!open.get(i).showing()) continue;
            state.putBundle(KEY, open.get(i).saved());
            return;
        }
    }

    /** Takes the form [save] kept in [state] (null on a fresh start), to open again once its account is open. */
    void restore(Bundle state) {
        waiting = state == null ? null : state.getBundle(KEY);
    }

    /** Whether a form kept before a recreation waits to open again. */
    boolean waiting() {
        return waiting != null;
    }

    /** The form kept before the recreation does not open again: another account opened, or none. */
    void forget() {
        waiting = null;
    }

    /**
     * Opens the form kept before the recreation again, once: [opener] is told its kind and what it was opened for,
     * and opens it; the form of that kind it opens starts from what was typed.
     */
    void reopen(BiConsumer<String, Bundle> opener) {
        Bundle form = waiting;
        waiting = null;
        if (form == null) return;
        reopening = form;
        try {
            Bundle args = form.getBundle(ARGS);
            opener.accept(form.getString(KIND), args == null ? new Bundle() : args);
        } finally {
            reopening = null;
        }
    }
}
