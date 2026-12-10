package com.coinfolio.portfolio;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.DatePicker;
import android.widget.ListView;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.compose.ui.platform.ComposeView;
import androidx.lifecycle.ViewTreeLifecycleOwner;
import androidx.lifecycle.ViewTreeViewModelStoreOwner;
import androidx.savedstate.ViewTreeSavedStateRegistryOwner;

import com.coinfolio.portfolio.ui.kit.KitCoinSignView;
import com.coinfolio.portfolio.ui.kit.KitDialogLook;
import com.coinfolio.portfolio.ui.kit.KitFormFieldView;
import com.coinfolio.portfolio.ui.kit.KitGlyphView;
import com.coinfolio.portfolio.ui.kit.KitIconButtonView;
import com.coinfolio.portfolio.ui.kit.KitFormLineView;
import com.coinfolio.portfolio.ui.kit.KitNote;
import com.coinfolio.portfolio.ui.kit.OptionsView;
import com.coinfolio.portfolio.ui.kit.PageButtonView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The dialogs of the open account: built translated, styled in the current theme, and kept in one
 * list, so they are restyled when the theme changes and closed together when the account changes
 * or the amounts are hidden.
 */
final class AccountDialogs {
    private final Context context;
    private final ViewKit kit;
    private final AuroraMotion motion;
    private final BooleanSupplier amountsHidden;
    /** Every dialog built or shown here that may still be on screen. */
    final List<Dialog> accountDialogs = new ArrayList<>();

    AccountDialogs(Context context, ViewKit kit, AuroraMotion motion, BooleanSupplier amountsHidden) {
        this.context = context;
        this.kit = kit;
        this.motion = motion;
        this.amountsHidden = amountsHidden;
    }

    /** A builder whose texts are translated and whose dialog is kept and styled here. */
    AlertDialog.Builder builder() {
        return new AlertDialog.Builder(context) {
            @Override public AlertDialog.Builder setTitle(CharSequence title) {
                return super.setTitle(I18n.tr(title));
            }
            @Override public AlertDialog.Builder setMessage(CharSequence message) {
                return super.setMessage(I18n.tr(message));
            }
            @Override public AlertDialog.Builder setPositiveButton(CharSequence label,
                    DialogInterface.OnClickListener listener) {
                return super.setPositiveButton(I18n.tr(label), listener);
            }
            @Override public AlertDialog.Builder setNegativeButton(CharSequence label,
                    DialogInterface.OnClickListener listener) {
                return super.setNegativeButton(I18n.tr(label), listener);
            }
            @Override public AlertDialog.Builder setNeutralButton(CharSequence label,
                    DialogInterface.OnClickListener listener) {
                return super.setNeutralButton(I18n.tr(label), listener);
            }
            @Override
            public AlertDialog.Builder setItems(CharSequence[] items, DialogInterface.OnClickListener listener) {
                return super.setItems(I18n.tr(items), listener);
            }
            @Override public AlertDialog.Builder setSingleChoiceItems(CharSequence[] items, int checked,
                    DialogInterface.OnClickListener listener) {
                return super.setSingleChoiceItems(I18n.tr(items), checked, listener);
            }
            @Override public AlertDialog.Builder setMultiChoiceItems(CharSequence[] items, boolean[] checked,
                    DialogInterface.OnMultiChoiceClickListener listener) {
                return super.setMultiChoiceItems(I18n.tr(items), checked, listener);
            }
            @Override public AlertDialog.Builder setView(View view) {
                I18n.translateTree(view);
                return super.setView(view);
            }
            @Override public AlertDialog create() {
                accountDialogs.removeIf(dialog -> !dialog.isShowing());
                AlertDialog dialog = super.create();
                accountDialogs.add(dialog);
                return dialog;
            }
            @Override public AlertDialog show() {
                AlertDialog dialog = create();
                AccountDialogs.this.show(dialog);
                return dialog;
            }
        };
    }

    /**
     * A builder of a question, a message, a list of choices or a form (a title, a text, a list or a view, and buttons)
     * drawn by Compose (KitDialog), whose texts are translated and whose dialog is kept and styled here, as [builder]'s.
     */
    KitDialog.Builder question() {
        return new KitDialog.Builder(context, motion::enabled) {
            @Override public KitDialog.Builder setTitle(CharSequence title) {
                return super.setTitle(I18n.tr(title));
            }
            @Override public KitDialog.Builder setMessage(CharSequence message) {
                return super.setMessage(I18n.tr(message));
            }
            @Override public KitDialog.Builder setPositiveButton(CharSequence label,
                    DialogInterface.OnClickListener listener) {
                return super.setPositiveButton(I18n.tr(label), listener);
            }
            @Override public KitDialog.Builder setNegativeButton(CharSequence label,
                    DialogInterface.OnClickListener listener) {
                return super.setNegativeButton(I18n.tr(label), listener);
            }
            @Override public KitDialog.Builder setNeutralButton(CharSequence label,
                    DialogInterface.OnClickListener listener) {
                return super.setNeutralButton(I18n.tr(label), listener);
            }
            @Override
            public KitDialog.Builder setItems(CharSequence[] items, DialogInterface.OnClickListener listener) {
                return super.setItems(I18n.tr(items), listener);
            }
            @Override public KitDialog.Builder setSingleChoiceItems(CharSequence[] items, int checked,
                    DialogInterface.OnClickListener listener) {
                return super.setSingleChoiceItems(I18n.tr(items), checked, listener);
            }
            @Override public KitDialog.Builder setView(View view) {
                I18n.translateTree(view);
                return super.setView(view);
            }
            @Override public KitDialog create() {
                accountDialogs.removeIf(dialog -> !dialog.isShowing());
                KitDialog dialog = super.create();
                accountDialogs.add(dialog);
                return dialog;
            }
            @Override public KitDialog show() {
                KitDialog dialog = create();
                AccountDialogs.this.show(dialog);
                return dialog;
            }
        };
    }

    /** Shows [dialog] with the app's motion and theme, and keeps it. */
    void show(Dialog dialog) {
        motion.configure(dialog.getWindow());
        ownViewTree(dialog);
        dialog.show();
        accountDialogs.removeIf(previous -> !previous.isShowing());
        if (!accountDialogs.contains(dialog)) accountDialogs.add(dialog);
        style(dialog);
        if (dialog instanceof AlertDialog) colourRows(((AlertDialog) dialog).getListView());
    }

    /**
     * The rows of a list of choices are made as the list is laid out, after the dialog was styled, and again as it
     * scrolls: before each frame, a row not in the colours of the theme takes them, as the other labels did.
     */
    private void colourRows(ListView list) {
        if (list == null) return;
        list.getViewTreeObserver().addOnPreDrawListener(() -> {
            for (int i = 0; i < list.getChildCount(); i++) {
                if (!(list.getChildAt(i) instanceof TextView)) continue;
                TextView row = (TextView) list.getChildAt(i);
                int colour = labelColor(row.getTag(), row.getCurrentTextColor());
                if (row.getCurrentTextColor() != colour) row.setTextColor(colour);
            }
            return true;
        });
    }

    /** A form: full screen, and the keyboard shrinks it instead of covering the fields. */
    void showForm(Dialog dialog) {
        show(dialog);
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    /**
     * Compose views in [dialog] (the icons of a form) live by the activity, as on its pages: a platform
     * dialog does not give its window the owners Compose needs, and composing without them fails.
     */
    private void ownViewTree(Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null || !(context instanceof ComponentActivity)) return;
        ComponentActivity owner = (ComponentActivity) context;
        View decor = window.getDecorView();
        ViewTreeLifecycleOwner.set(decor, owner);
        ViewTreeViewModelStoreOwner.set(decor, owner);
        ViewTreeSavedStateRegistryOwner.set(decor, owner);
    }

    /** The theme changed: the dialogs on screen take the new colours. */
    void restyle() {
        for (Dialog dialog : new ArrayList<>(accountDialogs)) if (dialog.isShowing()) style(dialog);
    }

    void dismissAll() {
        for (Dialog dialog : accountDialogs) dialog.dismiss();
        accountDialogs.clear();
    }

    boolean anyShowing() {
        return accountDialogs.stream().anyMatch(Dialog::isShowing);
    }

    private void style(Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null) return;
        AuroraTheme.Palette palette = kit.palette;
        I18n.translateTree(window.getDecorView());
        window.setBackgroundDrawable(new ColorDrawable(palette.card));
        window.setStatusBarColor(kit.page);
        window.setNavigationBarColor(palette.card);
        int lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        int flags = window.getDecorView().getSystemUiVisibility();
        window.getDecorView().setSystemUiVisibility(palette.dark ? flags & ~lightFlags : flags | lightFlags);
        styleView(window.getDecorView());
        // Its title and message in ink, its buttons in the accent (muted while one cannot be used), as AlertDialog's.
        if (dialog instanceof KitDialog) {
            KitDialog drawn = (KitDialog) dialog;
            // Its form comes into the window as Compose lays the dialog out, after this: it takes the theme here.
            if (drawn.getFormView() != null) styleView(drawn.getFormView());
            drawn.restyle(new KitDialogLook(kit.ink, kit.accent, kit.muted));
        }
        if (!(dialog instanceof AlertDialog)) return;
        AlertDialog alert = (AlertDialog) dialog;
        for (int id : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            Button button = alert.getButton(id);
            if (button == null) continue;
            motion.press(button);
            // Muted while it cannot be used, as «Подключить» while the exchange checks the key.
            button.setTextColor(kit.buttonText(kit.accent));
            button.setMinHeight(kit.dp(48));
            button.setMinimumHeight(kit.dp(48));
        }
    }

    /**
     * Colours each view by its role tag; a date picker keeps the platform's own, and a row of options, a form field,
     * a coin's sign, an icon button and a button of the dialog draw themselves in the colours they are given.
     */
    private void styleView(View view) {
        if (view instanceof DatePicker) return;
        if (view instanceof OptionsView) {
            ((OptionsView) view).setColors(kit.optionColors());
            return;
        }
        if (view instanceof KitFormFieldView) {
            KitFormFieldView field = (KitFormFieldView) view;
            field.restyle(kit.formFieldLook(field.getFit()));
            return;
        }
        if (view instanceof KitCoinSignView) {
            kit.recolor((KitCoinSignView) view);
            return;
        }
        if (view instanceof KitIconButtonView) {
            kit.recolor((KitIconButtonView) view);
            return;
        }
        if (view instanceof PageButtonView) {
            Object role = view.getTag();
            boolean primary = "aurora.primary".equals(role);
            if (primary || "aurora.button".equals(role)) ((PageButtonView) view).restyle(kit.dialogButtonLook(primary));
            return;
        }
        AuroraTheme.Palette palette = kit.palette;
        Object role = view.getTag();
        if ("aurora.purchasePage".equals(role)) view.setBackgroundColor(kit.page);
        if ("aurora.purchaseRow".equals(role)) {
            view.setBackground(kit.lightSurface(palette.card, palette.card, kit.line, 12));
        }
        if ("aurora.raisedRow".equals(role)) view.setBackground(kit.background(palette.raised));
        if ("aurora.purchaseGlyph".equals(role) && view instanceof KitGlyphView) {
            ((KitGlyphView) view).setColor(kit.accent);
        }
        if (view instanceof Button) {
            // A switch, or one of the dialog's own buttons (style gives those the accent colour after).
            ((Button) view).setTextColor(kit.ink);
        } else if (view instanceof TextView) {
            TextView label = (TextView) view;
            label.setTextColor(labelColor(role, label.getCurrentTextColor()));
        } else if (view instanceof ComposeView || view instanceof KitFormLineView) {
            // A note, or a line of a form, drawn by Compose: its colour follows its role, as a TextView's.
            KitNote.recolor(view, labelColor(role, 0));
        }
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view;
            for (int i = 0; i < parent.getChildCount(); i++) styleView(parent.getChildAt(i));
        }
    }

    /**
     * The new colour of a label (a TextView, or a note drawn by Compose) whose colour was [old]: gains and losses
     * keep their colour (muted while amounts are hidden); other labels follow the role.
     */
    private int labelColor(Object role, int old) {
        boolean hidden = amountsHidden.getAsBoolean();
        if ("aurora.negative".equals(role) || old == 0xffc84d62) return hidden ? kit.muted : kit.negative;
        if ("aurora.positive".equals(role) || old == 0xff258665) return hidden ? kit.muted : kit.positive;
        if ("aurora.muted".equals(role)) return kit.muted;
        if ("aurora.accent".equals(role)) return kit.accent;
        return kit.ink;
    }
}
