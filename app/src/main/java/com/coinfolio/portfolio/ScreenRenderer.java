package com.coinfolio.portfolio;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.settings.Tone;
import com.google.firebase.auth.FirebaseUser;

/**
 * Draws the page the navigator points at: keeps the tab position, asks the frame for a fresh
 * column, adds the header and the page, the sync line, the translation and the page motion.
 * The pages themselves come from PageGraph; this decides which one and in what order.
 */
final class ScreenRenderer {
    private final MainActivity a;

    /** The ledger changed since the history inputs were last handed over. */
    boolean historicalInputsDirty = true;
    /** The next «Анализ портфеля» render composes its paragraphs one by one. */
    boolean insightsFresh;
    /** The column the page is being drawn into: the frame's column, or a footer for a while. */
    LinearLayout content;
    /** The sync line under the page, when the page shows one. */
    TextView cloudStatus;

    ScreenRenderer(MainActivity a) {
        this.a = a;
    }

    private void attachScreen(FirebaseUser user, View previous) {
        Navigator nav = a.nav;
        boolean mainTab = nav.mainTab();
        boolean history = nav.underPortfolio();
        String tab = mainTab ? nav.selectedSection : history ? "portfolio" : null;
        a.services.frame().attach(previous, a.look.palette, user != null && (mainTab || history), tab);
    }

    /** Keeps the scroll position of the tab on display before the screen is rebuilt. */
    void rememberTabPosition() {
        ScreenFrame frame = a.services.frame();
        a.tabs.remember(frame.composePage == null ? a.nav.renderedTab() : null, frame.rowsList, frame.scroll);
    }

    void render() {
        if (a.isFinishing() || a.isDestroyed()) return;
        Navigator nav = a.nav;
        PageGraph pages = a.pages;
        ServiceGraph services = a.services;
        a.motion.beforeReplace();
        services.chart().beforeRedraw();
        a.look.updatePalette();
        pages.homePage().beforeRender();
        rememberTabPosition();
        ScreenFrame frame = services.frame();
        services.quoteControls().forget();
        cloudStatus = null;
        pages.settingsPage().forget();
        pages.portfolioRows().forget();
        services.history().beforeRender();
        updateHistoryInputs();
        boolean samePage = nav.samePage();
        boolean pageMotion = !samePage && frame.screenRoot != null && a.auth.getCurrentUser() != null;
        if (pageMotion) a.motion.finishTheme();
        boolean mainTab = nav.mainTab();
        int[] position = mainTab ? a.tabs.saved(nav.selectedSection) : null;
        if (position == null && samePage && frame.scroll != null) {
            position = a.tabs.current(frame.rowsList, frame.scroll);
        }
        if (position == null) position = new int[3];
        nav.rendered();
        FirebaseUser user = a.auth.getCurrentUser();
        boolean keepExistingLayout = user == null || nav.roomy();
        View previous = frame.begin(a.look.palette, keepExistingLayout, user != null && a.nav.home());
        content = frame.content;
        attachScreen(user, previous);
        a.tabs.drawn(user != null && mainTab && ("settings".equals(nav.selectedSection) || a.services.sync().ready()));
        if (keepExistingLayout && !"analytics".equals(nav.selectedSection)) pages.header().addBrand(content);
        // A file picker can answer after recreation, before Firebase has delivered a full snapshot.
        a.handler.post(() -> a.services.files().resume());
        if (user == null) {
            pages.header().addPicture(content, "", "");
            services.loginHost().attach(content, a.look.palette);
            services.chart().forgetOutgoing();
            return;
        }
        addPage();
        services.history().afterRender();
        if (!"settings".equals(nav.selectedSection) && services.sync().needsStatus()) addSyncLine();
        pages.homePage().afterRender();
        I18n.translateTree(frame.screenRoot);
        // The list header is not attached yet.
        if (frame.rowsList != null || frame.composePage != null) I18n.translateTree(content);
        if (pageMotion) a.motion.navigate(frame.page(), content.getChildAt(0), nav.backwardMotion ? -7 : 9);
        nav.backwardMotion = false;
        services.chart().forgetOutgoing();
        // A Compose page keeps its own position.
        if (frame.composePage == null) a.tabs.restore(position, frame.rowsList, frame.scroll);
    }

    /** The page itself, with the back header of an inner page. */
    private void addPage() {
        Navigator nav = a.nav;
        PageGraph pages = a.pages;
        PageHeader header = pages.header();
        String section = nav.selectedSection;
        if (nav.assetHistoryCoin != null) {
            header.addBack(content, "История · " + a.records.asset(nav.assetHistoryCoin).symbol);
            pages.historyPage().render(content, nav.assetHistoryCoin);
        } else if (nav.selectedCoinId != null) {
            pages.coinPage().render(content, nav.selectedCoinId);
        } else if ("analytics".equals(section)) {
            pages.analyticsPage().render(content);
        } else if ("history".equals(section)) {
            header.addBack(content, "История портфеля");
            pages.historyPage().render(content, null);
        } else if ("today".equals(section)) {
            header.addBack(content, "Что произошло сегодня");
            renderToday();
        } else if ("insights".equals(section)) {
            header.addBack(content, "Анализ портфеля");
            renderInsights();
        } else if ("exchanges".equals(section)) {
            header.addBack(content, "Биржи");
            pages.exchanges().render(content);
        } else if ("other".equals(section)) {
            header.addBack(content, "Другие активы");
            pages.others().render(content);
        } else if ("purchases".equals(section)) {
            pages.purchasesPage().render(content);
        } else if ("settings".equals(section)) {
            pages.settingsPage().render(content);
        } else {
            pages.homePage().render(content);
        }
    }

    /** The sync line under the page, and a way to the account when the sync failed. */
    private void addSyncLine() {
        ViewKit kit = a.kit;
        cloudStatus = kit.text("", 12, a.look.MUTED, false);
        cloudStatus.setPadding(0, kit.dp(12), 0, kit.dp(4));
        content.addView(cloudStatus);
        updateCloudStatus();
        if (a.services.sync().failed())
            content.addView(kit.styledButton("Аккаунт и синхронизация", () -> a.go.navigate("settings"), 0, false));
    }

    private void renderToday() {
        ViewKit kit = a.kit;
        if (!a.services.sync().ready()) {
            kit.addText(content, "Загружаем портфель…", 14, a.look.MUTED, false);
            return;
        }
        PortfolioAnalytics.Snapshot data;
        try {
            data = a.records.analyticsSnapshot();
        } catch (IllegalArgumentException ex) {
            kit.addText(content, ex.getMessage(), 14, a.look.NEGATIVE, false);
            return;
        }
        if (!a.records.purchases.isEmpty() || !a.records.balanceOperations.isEmpty())
            a.services.history().requestAutomatic();
        a.pages.insights().renderToday(content, Insights.today(a.pages.homeSummary().coins(data)), data.rows.size());
    }

    private void renderInsights() {
        ViewKit kit = a.kit;
        if (!a.services.sync().ready()) {
            kit.addText(content, "Загружаем портфель…", 14, a.look.MUTED, false);
            return;
        }
        if (a.amounts.balancesHidden) {
            kit.addText(content, "Суммы скрыты. Откройте их, чтобы увидеть анализ.", 14, a.look.MUTED, false);
            return;
        }
        PortfolioAnalytics.Snapshot data;
        try {
            data = a.records.analyticsSnapshot();
        } catch (IllegalArgumentException ex) {
            kit.addText(content, ex.getMessage(), 14, a.look.NEGATIVE, false);
            return;
        }
        boolean compose = insightsFresh;
        insightsFresh = false;
        a.pages.insights().renderAnalysis(content, Insights.analyze(a.pages.homeSummary().facts(data)), compose);
    }

    /** Writes the sync state into the line under the page and into the settings list. */
    void updateCloudStatus() {
        if (cloudStatus == null && !a.pages.settingsPage().shown()) return;
        LedgerSync.Status status = a.services.sync().status(a.amounts.balancesHidden);
        String line = status.line;
        Tone tone = status.tone;
        if (cloudStatus != null) {
            cloudStatus.setText(line);
            int color = tone == Tone.NEGATIVE ? a.look.NEGATIVE : tone == Tone.ACCENT ? a.look.PURPLE
                    : tone == Tone.POSITIVE ? a.look.POSITIVE : a.look.MUTED;
            cloudStatus.setTextColor(color);
        }
        if (a.pages.settingsPage().shown()) a.models.settings().setCloudStatus(line, tone);
    }

    private void updateHistoryInputs() {
        if (historicalInputsDirty) {
            historicalInputsDirty = false;
            a.services.history().invalidate();
        }
    }
}
