package com.coinfolio.portfolio;

import android.view.View;
import android.widget.LinearLayout;

import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.PageAction;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.kit.RevealsTop;
import com.coinfolio.portfolio.ui.settings.Tone;
import com.coinfolio.portfolio.ui.sync.SyncLine;
import com.google.firebase.auth.FirebaseUser;

import java.util.ArrayList;
import java.util.List;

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
    SyncLine cloudStatus;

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
        String tab = a.nav.renderedTab();
        if (frame.column != null) a.tabs.remember(tab, frame.columnScroll());
        else if (frame.composePage == null) a.tabs.remember(tab, frame.rowsList, frame.scroll);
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
        // A page drawn as one Compose view gathers its parts here; the others are drawn as Views in the column.
        List<PagePart> parts = user != null && oneView(nav) ? new ArrayList<>() : null;
        if (keepExistingLayout && !"analytics".equals(nav.selectedSection)) {
            if (parts != null) pages.header().addBrand(parts);
            else pages.header().addBrand(content);
        }
        // A file picker can answer after recreation, before Firebase has delivered a full snapshot.
        a.timers.post(() -> a.services.files().resume());
        if (user == null) {
            pages.header().addPicture(content);
            services.loginHost().attach(content, a.look.palette);
            return;
        }
        if (parts != null) addPage(parts);
        else addPage();
        services.history().afterRender();
        if (!"settings".equals(nav.selectedSection) && services.sync().needsStatus()) addSyncLine(parts);
        // «Покупки» is a list of its own, with the page's parts at its top.
        boolean list = "purchases".equals(nav.selectedSection);
        if (parts != null && list) pages.purchasesPage().show(parts, frame.padding());
        else if (parts != null) frame.showColumn(parts, samePage, position[2]);
        pages.homePage().afterRender();
        I18n.translateTree(frame.screenRoot);
        // The list header is not attached yet.
        if (frame.rowsList != null || frame.composePage != null) I18n.translateTree(content);
        int offset = nav.backwardMotion ? -7 : 9;
        RevealsTop top = frame.composeTop();
        if (pageMotion && top != null) a.motion.navigateCompose(frame.page(), top, offset);
        else if (pageMotion) a.motion.navigate(frame.page(), content.getChildAt(0), offset);
        nav.backwardMotion = false;
        // A Compose page keeps its own position.
        if (frame.composePage == null) a.tabs.restore(position, frame.rowsList, frame.scroll);
    }

    /** The page itself: a coin's page, or the home page. */
    private void addPage() {
        Navigator nav = a.nav;
        PageGraph pages = a.pages;
        if (nav.selectedCoinId != null) {
            pages.coinPage().render(content, nav.selectedCoinId);
        } else {
            pages.homePage().render(content);
        }
    }

    /**
     * The pages drawn as one Compose view: a coin's history, «История портфеля», «Что произошло сегодня», «Анализ
     * портфеля», «Биржи», «Другие активы», «Настройки», «Аналитика», and «Покупки» (its parts at the top of its list).
     */
    private static boolean oneView(Navigator nav) {
        if (nav.assetHistoryCoin != null) return true;
        if (nav.selectedCoinId != null) return false;
        String section = nav.selectedSection;
        return "history".equals(section) || "today".equals(section) || "insights".equals(section)
                || "exchanges".equals(section) || "other".equals(section) || "settings".equals(section)
                || "analytics".equals(section) || "purchases".equals(section);
    }

    /** A page drawn as one Compose view: its heading and what is under it, as [parts]. */
    private void addPage(List<PagePart> parts) {
        PageGraph pages = a.pages;
        PageHeader header = pages.header();
        Navigator nav = a.nav;
        String section = nav.selectedSection;
        if (nav.assetHistoryCoin != null) {
            header.addBack(parts, "История · " + a.records.asset(nav.assetHistoryCoin).symbol);
            PagePart history = pages.historyPage().part(nav.assetHistoryCoin);
            if (history != null) parts.add(history);
        } else if ("history".equals(section)) {
            header.addBack(parts, "История портфеля");
            parts.add(pages.historyPage().part(null));
        } else if ("settings".equals(section)) {
            pages.settingsPage().addTo(parts);
        } else if ("analytics".equals(section)) {
            pages.analyticsPage().addTo(parts);
        } else if ("purchases".equals(section)) {
            pages.purchasesPage().addTo(parts);
        } else if ("today".equals(section)) {
            header.addBack(parts, "Что произошло сегодня");
            parts.add(today());
        } else if ("insights".equals(section)) {
            header.addBack(parts, "Анализ портфеля");
            parts.add(insights());
        } else if ("exchanges".equals(section)) {
            header.addBack(parts, "Биржи");
            parts.add(pages.exchanges().part());
        } else {
            header.addBack(parts, "Другие активы");
            PagePart others = pages.others().part();
            if (others != null) parts.add(others);
        }
    }

    /** The sync line under the page (in [parts] of a page drawn as one Compose view), and a way to the account when
     * the sync failed. */
    private void addSyncLine(List<PagePart> parts) {
        ViewKit kit = a.kit;
        PageAction account = a.services.sync().failed()
                ? new PageAction(new ButtonLabel("Аккаунт и синхронизация", null), kit.pageButtonLook(0), true,
                        () -> a.go.navigate("settings"))
                : null;
        // The button is cut at its edges as the column cut its View (the home page's column does not cut).
        cloudStatus = new SyncLine(a, account, kit.motion(), content.getClipChildren());
        // Told before it is on the page: Compose would show it only from the next frame, a line shorter until then.
        updateCloudStatus();
        if (parts != null) parts.add(cloudStatus.getPart());
        else content.addView(cloudStatus.getView());
    }

    private PagePart today() {
        InsightsScreen insights = a.pages.insights();
        if (!a.services.sync().ready()) return insights.loading();
        PortfolioAnalytics.Snapshot data;
        try {
            data = a.records.analyticsSnapshot();
        } catch (IllegalArgumentException ex) {
            return insights.failed(ex.getMessage());
        }
        if (!a.records.purchases.isEmpty() || !a.records.balanceOperations.isEmpty())
            a.services.history().requestAutomatic();
        return insights.today(Insights.today(a.pages.homeSummary().coins(data)), data.rows.size());
    }

    private PagePart insights() {
        InsightsScreen insights = a.pages.insights();
        if (!a.services.sync().ready()) return insights.loading();
        if (a.amounts.balancesHidden) return insights.hidden();
        PortfolioAnalytics.Snapshot data;
        try {
            data = a.records.analyticsSnapshot();
        } catch (IllegalArgumentException ex) {
            return insights.failed(ex.getMessage());
        }
        boolean compose = insightsFresh;
        insightsFresh = false;
        return insights.analysis(Insights.analyze(a.pages.homeSummary().facts(data)), compose);
    }

    /** Writes the sync state into the line under the page and into the settings list. */
    void updateCloudStatus() {
        if (cloudStatus == null && !a.pages.settingsPage().shown()) return;
        LedgerSync.Status status = a.services.sync().status(a.amounts.balancesHidden);
        String line = status.line;
        Tone tone = status.tone;
        if (cloudStatus != null) {
            int color = tone == Tone.NEGATIVE ? a.look.NEGATIVE : tone == Tone.ACCENT ? a.look.PURPLE
                    : tone == Tone.POSITIVE ? a.look.POSITIVE : a.look.MUTED;
            cloudStatus.show(line, color);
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
