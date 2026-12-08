package com.coinfolio.portfolio;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.ButtonLook;
import com.coinfolio.portfolio.ui.kit.Heading;
import com.coinfolio.portfolio.ui.kit.HeadingColors;
import com.coinfolio.portfolio.ui.kit.KitCoinSignLook;
import com.coinfolio.portfolio.ui.kit.KitCoinSignView;
import com.coinfolio.portfolio.ui.kit.KitCoinSigns;
import com.coinfolio.portfolio.ui.kit.KitFieldFit;
import com.coinfolio.portfolio.ui.kit.KitFieldLook;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitFieldWords;
import com.coinfolio.portfolio.ui.kit.KitFormFieldLook;
import com.coinfolio.portfolio.ui.kit.KitFormFieldView;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.Headings;
import com.coinfolio.portfolio.ui.kit.IconButtons;
import com.coinfolio.portfolio.ui.kit.IconLook;
import com.coinfolio.portfolio.ui.kit.KitGlyphView;
import com.coinfolio.portfolio.ui.kit.KitIconButtonView;
import com.coinfolio.portfolio.ui.kit.KitLiveNote;
import com.coinfolio.portfolio.ui.kit.KitNote;
import com.coinfolio.portfolio.ui.kit.OptionColors;
import com.coinfolio.portfolio.ui.kit.OptionRow;
import com.coinfolio.portfolio.ui.kit.OptionsView;
import com.coinfolio.portfolio.ui.kit.PageButtonView;
import com.coinfolio.portfolio.ui.kit.Surfaces;

import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * The View building blocks every screen of the app uses: text in the Vogue type, buttons, cards,
 * fields and coin rows, coloured from the current palette. Moved out of MainActivity unchanged so
 * the screens can leave it one by one.
 */
final class ViewKit {
    // The two literal colours older code passes for "negative" and "positive"; they follow the palette.
    static final int LEGACY_NEGATIVE = 0xffc84d62;
    static final int LEGACY_POSITIVE = 0xff258665;

    private final Context context;
    private final AuroraMotion motion;
    private final CoinLogoLoader logos;
    private final BooleanSupplier amountsHidden;

    AuroraTheme.Palette palette;
    int ink, muted, accent, page, line, positive, negative;

    ViewKit(Context context, AuroraMotion motion, CoinLogoLoader logos, BooleanSupplier amountsHidden) {
        this.context = context;
        this.motion = motion;
        this.logos = logos;
        this.amountsHidden = amountsHidden;
    }

    /** Darker derived Light secondary text also clears 4.5:1 on raised input and table surfaces. */
    void setPalette(AuroraTheme.Palette p) {
        palette = p;
        ink = p.text;
        muted = p.dark ? p.muted : 0xff5f6880;
        accent = p.accent;
        page = p.background;
        line = p.border;
        positive = p.positiveText;
        negative = p.negativeText;
    }

    int dp(int n) {
        return Math.round(n * context.getResources().getDisplayMetrics().density);
    }

    GradientDrawable background(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(14));
        return d;
    }

    TextView text(String value, int size, int color, boolean bold) {
        TextView v = new LocalizedTextView(context);
        v.setText(value);
        v.setTextSize(size);
        v.setIncludeFontPadding(false);
        int resolved = resolved(color);
        v.setTextColor(shown(resolved));
        v.setTag(role(resolved));
        applyType(v, size, bold);
        return v;
    }

    /**
     * Gives [label], a [text] on screen, the colour [color] from now on, and the role of that colour: a dialog restyled
     * for a new theme (AccountDialogs.styleView) then gives it that role's colour, not the role of the colour it was
     * made with.
     */
    void recolorText(TextView label, int color) {
        label.setTextColor(color);
        label.setTag(role(resolved(color)));
    }

    /** Vogue typography: Cormorant Garamond for headings and large figures, Manrope for the interface. */
    void applyType(TextView v, float size, boolean bold) {
        if (size >= 20) {
            v.setFontFeatureSettings("lnum");
            v.setTypeface(VogueTheme.weighted(VogueTheme.display(context), bold ? 600 : 500));
            v.setTextSize(Math.round(size * 1.25f));
            v.setLetterSpacing(-0.01f);
        } else {
            v.setFontFeatureSettings(VogueTheme.TABULAR);
            v.setTypeface(VogueTheme.weighted(VogueTheme.body(context), bold ? 600 : 400));
        }
    }

    void addText(LinearLayout parent, String value, int size, int color, boolean bold) {
        TextView t = text(value, size, color, bold);
        t.setPadding(0, dp(5), 0, dp(5));
        parent.addView(t);
    }

    /** A note as [addText] adds one (not bold), drawn by Compose. */
    void addNote(LinearLayout parent, String value, int size, int color) {
        addNote(parent, value, size, color, false);
    }

    /** A note or title as [addText] adds one, semi-bold when [bold], drawn by Compose. */
    void addNote(LinearLayout parent, String value, int size, int color, boolean bold) {
        int resolved = resolved(color);
        View note = KitNote.view(context, value, size, shown(resolved), bold);
        // Its role, as a TextView's: a dialog restyled when the theme changes colours it by it (AccountDialogs).
        note.setTag(role(resolved));
        parent.addView(note, new LinearLayout.LayoutParams(-1, -2));
    }

    /** What a label in [resolved] colour is: the tag a restyled dialog colours it by. */
    private String role(int resolved) {
        return resolved == positive ? "aurora.positive" : resolved == negative ? "aurora.negative"
                : resolved == muted ? "aurora.muted" : resolved == accent ? "aurora.accent" : "aurora.text";
    }

    /** A line drawn by Compose whose text changes on screen, as a [text] (not bold) whose text was set again. */
    KitLiveNote liveNote(int size, int color) {
        return new KitLiveNote(context, size, shown(resolved(color)));
    }

    /** [color] as a text in it shows it: in this palette, a gain or a loss muted while the amounts are hidden. */
    int tone(int color) {
        return shown(resolved(color));
    }

    /** [color] in this palette: the gain and loss colours of the first version become the palette's own. */
    private int resolved(int color) {
        return color == LEGACY_NEGATIVE ? negative : color == LEGACY_POSITIVE ? positive : color;
    }

    /** A [resolved] colour as a text shows it: a gain or a loss is muted while the amounts are hidden. */
    private int shown(int resolved) {
        boolean signed = resolved == positive || resolved == negative;
        return amountsHidden.getAsBoolean() && signed ? muted : resolved;
    }

    /** Where the coins' logos come from, for a sign drawn by Compose (KitCoinSign). */
    CoinLogoLoader logos() {
        return logos;
    }

    /** How the sign of [asset] looks: its disc, its letter's colour and where its logo comes from (KitCoinSign). */
    KitCoinSignLook coinSign(Portfolio.Asset asset) {
        return new KitCoinSignLook(asset.id, asset.name, asset.glyph, palette.raised, accent, logos);
    }

    /** Gives [sign] the colours [coinSign] gives a sign now: after the theme changed under it. */
    void recolor(KitCoinSignView sign) {
        sign.recolor(palette.raised, accent);
    }

    /** The sign of [asset], [size] dp across: its logo, or its letter until the logo comes (KitCoinSign). */
    View coinIcon(Portfolio.Asset asset, int size) {
        View sign = KitCoinSigns.view(context, coinSign(asset), size);
        sign.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return sign;
    }

    LinearLayout assetRow(Portfolio.Asset asset, int size, boolean showId, int position) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        row.addView(coinIcon(asset, size >= 22 ? 44 : 36));
        TextView title = text((position > 0 ? position + ". " : "") + asset.name + " · " + asset.symbol
                + (showId ? "\nID: " + asset.id : ""), size, ink, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(12), 0, 0, 0);
        row.addView(title, lp);
        return row;
    }

    GradientDrawable lightSurface(int from, int to, int stroke, int radius) {
        return Surfaces.kitLightSurface(from, to, stroke, radius, context.getResources().getDisplayMetrics().density);
    }

    StateListDrawable interactiveSurface(int from, int to, int stroke) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},
                lightSurface(palette.raised, palette.raised, line, 16));
        states.addState(new int[]{android.R.attr.state_pressed},
                lightSurface(palette.raised, palette.raised, accent, 16));
        states.addState(new int[]{android.R.attr.state_focused}, lightSurface(from, to, accent, 16));
        states.addState(new int[]{}, lightSurface(from, to, stroke, 16));
        return states;
    }

    StateListDrawable primarySurface() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},
                lightSurface(palette.raised, palette.raised, line, 16));
        states.addState(new int[]{android.R.attr.state_pressed},
                lightSurface(palette.primaryPressed, palette.primaryPressed, 0, 14));
        states.addState(new int[]{android.R.attr.state_focused},
                lightSurface(palette.primaryStart, palette.primaryEnd, accent, 16));
        states.addState(new int[]{}, lightSurface(palette.primaryStart, palette.primaryEnd, 0, 16));
        return states;
    }

    /**
     * A button on a page, drawn by Compose ([PageButtonView]) as [styledButton] draws one from Views: [kind] 0
     * outlined, 1 filled primary, 2 gold. A screen reader says it by its [title]; setEnabled makes it usable or
     * not.
     */
    View pageButton(String title, Runnable action, int kind) {
        return pageButton(title, null, action, kind);
    }

    /** A page button a screen reader says by [description] instead of its title. */
    View pageButton(String title, String description, Runnable action, int kind) {
        return new PageButtonView(context, new ButtonLabel(title, description), pageButtonLook(kind), motion(),
                action);
    }

    /** The look of a page button of [kind] (as [pageButton]), with a surface of its own for its own states. */
    ButtonLook pageButtonLook(int kind) {
        StateListDrawable surface = kind == 1 ? primarySurface() : kind == 2
                ? interactiveSurface(palette.goldSoft, palette.goldSoft, 0)
                : interactiveSurface(palette.background, palette.background, line);
        return new ButtonLook(surface, kind == 1 ? palette.primaryText : ink, muted);
    }

    /** Whether the app's motion is on now: a held button shrinks only then. */
    BooleanSupplier motion() {
        return motion::enabled;
    }

    /** A button in a dialog, from Views: [kind] 0 outlined, 1 filled primary, 2 gold; [active] fills one outlined. */
    Button styledButton(String title, Runnable action, int kind, boolean active) {
        Button b = new Button(context);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(VogueTheme.weighted(VogueTheme.body(context), 600));
        b.setLetterSpacing(0.02f);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setBackgroundTintList(null);
        boolean filled = kind == 1 || active;
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{muted, filled ? palette.primaryText : ink}));
        b.setTag(filled ? "aurora.primary" : "aurora.button");
        b.setBackground(filled ? primarySurface() : kind == 2
                ? interactiveSurface(palette.goldSoft, palette.goldSoft, 0)
                : interactiveSurface(palette.background, palette.background, line));
        b.setElevation(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        b.setLayoutParams(lp);
        motion.press(b);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    LinearLayout card(LinearLayout parent) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.setBackground(lightSurface(palette.card, palette.card, line, 12));
        box.setElevation(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(12), 0, 0);
        parent.addView(box, lp);
        return box;
    }

    /** Icon button [name] in the accent: a screen reader says [description], a tap runs [action]. */
    View icon(String name, String description, Runnable action) {
        return IconButtons.iconButtonView(context, iconLook(name), description, motion::enabled, action);
    }

    /** How icon button [name] looks: in the accent, on the raised colour while held. */
    IconLook iconLook(String name) {
        return new IconLook(name, accent, palette.raised);
    }

    /** Gives [button] the colours [iconLook] gives an icon button now: after the theme changed under it. */
    void recolor(KitIconButtonView button) {
        button.recolor(accent, palette.raised);
    }

    /** A page's heading row ([Heading]) in the current palette. */
    View heading(Heading heading) {
        return Headings.headingView(context, heading, new HeadingColors(ink, accent, palette.raised), motion::enabled);
    }

    void addIcon(LinearLayout parent, String name, String description, Runnable action) {
        parent.addView(icon(name, description, action), new LinearLayout.LayoutParams(dp(48), dp(48)));
    }

    void divider(LinearLayout parent) {
        View rule = new View(context);
        rule.setBackgroundColor(line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
        lp.setMargins(0, dp(6), 0, dp(6));
        parent.addView(rule, lp);
    }

    /** A thin full-width rule. */
    void hairline(LinearLayout parent) {
        View rule = new View(context);
        rule.setBackgroundColor(line);
        parent.addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) * 3 / 4)));
    }

    /** Small spaced capitals above a section. */
    TextView overline(String value) {
        TextView label = text(I18n.tr(value).toUpperCase(new java.util.Locale("ru")), 10, muted, true);
        label.setLetterSpacing(0.16f);
        return label;
    }

    LinearLayout horizontal() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    void metric(LinearLayout parent, String label, String value, int color) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(5), dp(6), dp(5), dp(6));
        addText(column, label, 11, muted, false);
        addText(column, value, 15, color, true);
        parent.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
    }

    EditText input(LinearLayout box, String label, String value, int type) {
        addText(box, label, 13, muted, false);
        EditText field = new NumberField(context);
        field.setSingleLine();
        field.setInputType(type);
        field.setTextColor(ink);
        field.setHintTextColor(muted);
        field.setMinHeight(dp(52));
        field.setMinimumHeight(dp(52));
        field.setPadding(dp(12), dp(10), dp(12), dp(10));
        field.setBackground(interactiveSurface(palette.raised, palette.raised, line));
        field.setText(value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(3), 0, dp(10));
        box.addView(field, lp);
        return field;
    }

    /**
     * A form field's look ([KitFormFieldLook]) in the current palette: as input drew it, the label muted, the text
     * in ink and the hint muted, the cursor accent, the field raised with a line around it.
     */
    KitFormFieldLook formFieldLook() {
        return formFieldLook(KitFieldFit.FORM);
    }

    /**
     * The look of a form field sitting as [fit] says, in the current palette: as [formFieldLook], but a value in a
     * purchase form's row (KitFieldFit.ROW) has no surface of its own, as its EditText had none.
     */
    KitFormFieldLook formFieldLook(KitFieldFit fit) {
        Drawable surface = fit == KitFieldFit.ROW ? new ColorDrawable(Color.TRANSPARENT)
                : interactiveSurface(palette.raised, palette.raised, line);
        return new KitFormFieldLook(muted, new KitFieldLook(ink, muted, accent, surface, fit));
    }

    /**
     * A form field drawn by Compose ([KitFormFieldView]): [label] above it and, 3dp under, the field with what
     * [state] holds, asking for [keyboard]. Placed as input placed its EditText, across [box], 10dp above what
     * follows.
     */
    KitFormFieldView field(LinearLayout box, String label, KitFieldState state, KitFieldWords words,
            KitKeyboard keyboard) {
        KitFormFieldView field = new KitFormFieldView(context, label, state, words, formFieldLook(), keyboard);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        box.addView(field, lp);
        return field;
    }

    /**
     * A form field drawn by Compose ([KitFormFieldView]) without a label of its own, under one the form adds apart
     * (addText): placed as input placed its EditText under its label, 3dp under it, 10dp above what follows.
     */
    KitFormFieldView field(LinearLayout box, KitFieldState state, KitFieldWords words, KitKeyboard keyboard) {
        KitFormFieldView field = new KitFormFieldView(context, null, state, words, formFieldLook(), keyboard);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(3), 0, dp(10));
        box.addView(field, lp);
        return field;
    }

    /**
     * The value of a row in the purchase form drawn by Compose ([KitFormFieldView], KitFieldFit.ROW): what [state]
     * holds, asking for [keyboard], as the row's EditText showed it. The form places it.
     */
    KitFormFieldView rowField(KitFieldState state, KitFieldWords words, KitKeyboard keyboard) {
        return new KitFormFieldView(context, null, state, words, formFieldLook(KitFieldFit.ROW), keyboard);
    }

    /** The colours of a row of options ([OptionColors]) in the current palette. */
    OptionColors optionColors() {
        return new OptionColors(palette.raised, palette.accent, palette.primaryText, muted);
    }

    /**
     * A row of options ([OptionRow]) on a page or in a dialog, drawn by Compose in the current palette;
     * [onSelect] gets the index of a newly chosen option. A dialog takes the new palette into its rows when
     * it is restyled (AccountDialogs).
     */
    OptionsView options(String[] labels, int selected, String descriptionPrefix, IntConsumer onSelect) {
        OptionRow row = new OptionRow(Arrays.asList(labels), selected, descriptionPrefix);
        return new OptionsView(context, row, optionColors(), motion::enabled, onSelect);
    }

    /** A decorative icon that screen readers and touches pass over. */
    KitGlyphView glyph(String name, int color) {
        return new KitGlyphView(context, name, color);
    }

    /** The number typed in [field]: spaces dropped, a comma read as the decimal point. */
    static double number(EditText field) {
        return number(field.getText().toString());
    }

    /** The number [typed]: spaces dropped, a comma read as the decimal point. */
    static double number(String typed) {
        String raw = typed.trim().replace(" ", "").replace("\u00a0", "").replace("\u202f", "");
        if (raw.indexOf('.') >= 0 && raw.indexOf(',') >= 0) raw = raw.replace(",", "");
        return Double.parseDouble(raw.replace(',', '.'));
    }
}
