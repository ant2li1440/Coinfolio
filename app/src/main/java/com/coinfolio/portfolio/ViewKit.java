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
import com.coinfolio.portfolio.ui.kit.KitPages;
import com.coinfolio.portfolio.ui.kit.Headings;
import com.coinfolio.portfolio.ui.kit.IconButtons;
import com.coinfolio.portfolio.ui.kit.IconLook;
import com.coinfolio.portfolio.ui.kit.KitGlyphView;
import com.coinfolio.portfolio.ui.kit.KitIconButtonView;
import com.coinfolio.portfolio.ui.kit.KitNote;
import com.coinfolio.portfolio.ui.kit.KitFormLineView;
import com.coinfolio.portfolio.ui.kit.OptionColors;
import com.coinfolio.portfolio.ui.kit.OptionRow;
import com.coinfolio.portfolio.ui.kit.Options;
import com.coinfolio.portfolio.ui.kit.OptionsView;
import com.coinfolio.portfolio.ui.kit.PageButtonView;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.kit.Surfaces;
import com.coinfolio.portfolio.ui.portfolio.InnerBrand;
import com.coinfolio.portfolio.ui.portfolio.InnerBrandView;
import com.coinfolio.portfolio.ui.portfolio.InnerBrands;
import com.coinfolio.portfolio.ui.portfolio.SwitchPlaced;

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
     * A line of a dialog or form that changes as it is used ([KitFormLineView]), saying nothing yet: [size] sp in
     * [color], semi-bold when [bold], drawn by Compose as a TextView of the dialog was. Its role, as a
     * TextView's, is the one a dialog restyled when the theme changes colours it by (AccountDialogs).
     */
    KitFormLineView formLine(int size, int color, boolean bold) {
        int resolved = resolved(color);
        KitFormLineView line = new KitFormLineView(context, size, shown(resolved), bold);
        line.setTag(role(resolved));
        return line;
    }

    /**
     * A text of a form that says [value] (its heading, a coin's name, a label), drawn by Compose as a TextView of the
     * form was: a [formLine] that keeps saying it.
     */
    KitFormLineView formText(String value, int size, int color, boolean bold) {
        KitFormLineView text = formLine(size, color, bold);
        text.setText(value);
        return text;
    }

    /** Gives [line] the colour [color] from now on, and the role of that colour (as [recolorText] a text). */
    void recolorLine(KitFormLineView line, int color) {
        KitNote.recolor(line, color);
        line.setTag(role(resolved(color)));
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

    /** A note (not bold) with 5dp above and below, drawn by Compose ([KitNote]). */
    void addNote(LinearLayout parent, String value, int size, int color) {
        addNote(parent, value, size, color, false);
    }

    /** A note (not bold) with 5dp above and below, as a part of a page drawn as one Compose view. */
    PagePart notePart(String value, int size, int color) {
        return KitNote.part(value, size, shown(resolved(color)));
    }

    /**
     * A note or title in a column of Views, drawn by Compose ([KitNote]) as a TextView with 5dp above and below drew
     * it: [size] sp in [color], semi-bold when [bold].
     */
    void addNote(LinearLayout parent, String value, int size, int color, boolean bold) {
        int resolved = resolved(color);
        View note = KitNote.view(context, value, size, shown(resolved), bold);
        // Its role, as a TextView's: a dialog restyled when the theme changes colours it by it (AccountDialogs).
        note.setTag(role(resolved));
        parent.addView(note, new LinearLayout.LayoutParams(-1, -2));
    }

    /** What a label in [resolved] colour is: the tag a restyled dialog colours it by. */
    /**
     * A note of a dialog or form (not bold, below 20sp), drawn by Compose ([KitNote.formView]) as a TextView with 5dp
     * above and below drew it: [size] sized as the TextView sized it, and only as wide as its text needs while the
     * dialog finds how wide to be.
     */
    void addFormNote(LinearLayout parent, String value, int size, int color) {
        int resolved = resolved(color);
        View note = KitNote.formView(context, value, size, shown(resolved));
        // Its role, as a TextView's: a dialog restyled when the theme changes colours it by it (AccountDialogs).
        note.setTag(role(resolved));
        parent.addView(note, new LinearLayout.LayoutParams(-1, -2));
    }

    private String role(int resolved) {
        return resolved == positive ? "aurora.positive" : resolved == negative ? "aurora.negative"
                : resolved == muted ? "aurora.muted" : resolved == accent ? "aurora.accent" : "aurora.text";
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

    /**
     * A row that names [asset] in a dialog or a form (a coin search result, the coin's preview, the coin of a trade
     * form): its sign, and «name · symbol» in [size] sp beside it, with «ID: …» under them when [showId]. The name is
     * drawn by Compose ([formText]).
     */
    LinearLayout assetRow(Portfolio.Asset asset, int size, boolean showId) {
        return assetRow(asset, size, formText(assetTitle(asset, showId), size, ink, true));
    }

    /**
     * The same row in the coin picker's spinner, its name still a TextView: a spinner measures its rows before they
     * are on any window, and Compose cannot draw a text there.
     */
    LinearLayout spinnerRow(Portfolio.Asset asset, int size, boolean showId) {
        return assetRow(asset, size, text(assetTitle(asset, showId), size, ink, true));
    }

    private LinearLayout assetRow(Portfolio.Asset asset, int size, View title) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        row.addView(coinIcon(asset, size >= 22 ? 44 : 36));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(12), 0, 0, 0);
        row.addView(title, lp);
        return row;
    }

    private static String assetTitle(Portfolio.Asset asset, boolean showId) {
        return asset.name + " · " + asset.symbol + (showId ? "\nID: " + asset.id : "");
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
     * A button on a page, drawn by Compose ([PageButtonView]) as the platform Button drew it: [kind] 0 outlined,
     * 1 filled primary, 2 gold. A screen reader says it by its [title]; setEnabled makes it usable or not.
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

    /**
     * A button in a dialog or a form, drawn by Compose ([PageButtonView]) as an outlined page button sized as the
     * Button was: as wide as its place (while the dialog finds how wide to be, as wide as its title needs), its title
     * as a TextView sizes it, at least 48dp high, 4dp above and below. A dialog of the app gives it the dialog's look
     * ([dialogButtonLook], AccountDialogs.styleView). A tap runs [action] (setAction changes it); setTitle changes
     * what it says, setEnabled whether it can be used.
     */
    PageButtonView dialogButton(String title, Runnable action) {
        return dialogButton(title, action, false);
    }

    /** A button in a dialog or a form, as [dialogButton]; the filled primary one when [primary]. */
    PageButtonView dialogButton(String title, Runnable action, boolean primary) {
        ButtonLook look = pageButtonLook(primary ? 1 : 0);
        PageButtonView button = new PageButtonView(context, new ButtonLabel(title, null), sizedAsView(look), motion(),
                action);
        // Its role, so the open dialog gives it the theme's look (AccountDialogs.styleView).
        button.setTag(primary ? "aurora.primary" : "aurora.button");
        return button;
    }

    /**
     * The look of a button in a dialog: the primary one as on a page, the others on the card's colour, edged in the
     * line colour; each muted while it cannot be used.
     */
    ButtonLook dialogButtonLook(boolean primary) {
        return sizedAsView(primary ? pageButtonLook(1)
                : new ButtonLook(interactiveSurface(palette.card, palette.card, line), ink, muted));
    }

    /** [look] for a dialog's button: sized as the Button sized itself there (ButtonLook.viewSized). */
    private static ButtonLook sizedAsView(ButtonLook look) {
        return new ButtonLook(look.getSurface(), look.getText(), look.getMuted(), true);
    }

    /** A button's title colour: [color], muted while the button cannot be used. */
    ColorStateList buttonText(int color) {
        return new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{muted, color});
    }

    /** A card's surface: the card colour, edged in the line colour, its corners 12dp round (HistoryPanel.card). */
    GradientDrawable cardSurface() {
        return lightSurface(palette.card, palette.card, line, 12);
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

    /** The heading as a part of a page drawn as one Compose view. */
    PagePart headingPart(Heading heading) {
        return Headings.headingPart(heading, new HeadingColors(ink, accent, palette.raised), motion::enabled);
    }

    /** The «Coinfolio» row of an inner page or the signed-out page, in the logo's ink and the icons' accent. */
    InnerBrandView brand(InnerBrand brand) {
        return new InnerBrandView(context, brand, new HeadingColors(ink, accent, palette.raised), motion::enabled);
    }

    /** The «Coinfolio» row as a part of a page drawn as one Compose view; [placed] hears where its theme switch is. */
    PagePart brandPart(InnerBrand brand, SwitchPlaced placed) {
        return InnerBrands.brandPart(brand, new HeadingColors(ink, accent, palette.raised), motion::enabled, placed);
    }

    void addIcon(LinearLayout parent, String name, String description, Runnable action) {
        parent.addView(icon(name, description, action), new LinearLayout.LayoutParams(dp(48), dp(48)));
    }

    LinearLayout horizontal() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    /**
     * A form field's look ([KitFormFieldLook]) in the current palette: as the forms drew their EditTexts, the label
     * muted, the text in ink and the hint muted, the cursor accent, the field raised with a line around it.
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
     * [state] holds, asking for [keyboard]. Placed as the forms placed their EditTexts, across [box], 10dp above
     * what follows.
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
     * A form field as a part of a page drawn by Compose: [label] above it and, 3dp under, the field with what [state]
     * holds, asking for [keyboard], 10dp above what follows, as [field] placed it in a column of Views.
     */
    PagePart fieldPart(String label, KitFieldState state, KitFieldWords words, KitKeyboard keyboard) {
        return KitPages.spaced(KitPages.formFieldPart(label, state, words, formFieldLook(), keyboard), 0, 10);
    }

    /**
     * A form field drawn by Compose ([KitFormFieldView]) without a label of its own, under one the form adds apart
     * (addFormNote): placed as the forms placed an EditText under its label, 3dp under it, 10dp above what follows.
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

    /** A row of options ([OptionRow]) as a part of a page drawn as one Compose view, as [options] draws it. */
    PagePart optionsPart(String[] labels, int selected, String descriptionPrefix, IntConsumer onSelect) {
        OptionRow row = new OptionRow(Arrays.asList(labels), selected, descriptionPrefix);
        return Options.optionsPart(row, optionColors(), motion::enabled, onSelect);
    }

    /** A decorative icon that screen readers and touches pass over. */
    KitGlyphView glyph(String name, int color) {
        return new KitGlyphView(context, name, color);
    }

    /** The number [typed]: spaces dropped, a comma read as the decimal point. */
    static double number(String typed) {
        String raw = typed.trim().replace(" ", "").replace("\u00a0", "").replace("\u202f", "");
        if (raw.indexOf('.') >= 0 && raw.indexOf(',') >= 0) raw = raw.replace(",", "");
        return Double.parseDouble(raw.replace(',', '.'));
    }
}
