package com.coinfolio.portfolio;

import androidx.compose.foundation.ScrollState;

import com.coinfolio.portfolio.data.Exchanges;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;
import com.coinfolio.portfolio.ui.kit.ButtonLabel;
import com.coinfolio.portfolio.ui.kit.PageAction;
import com.coinfolio.portfolio.ui.kit.PagePart;
import com.coinfolio.portfolio.ui.kit.RevealsTop;
import com.coinfolio.portfolio.ui.nav.PageRoute;
import com.coinfolio.portfolio.ui.settings.Tone;
import com.coinfolio.portfolio.ui.sync.SyncLine;
import com.google.firebase.auth.FirebaseUser;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the page the navigator points at: keeps the tab position, asks the frame for a fresh
 * column, adds the header and the page, the sync line and the page motion.
 * The pages themselves come from PageGraph; this decides which one and in what order.
 */
final class ScreenRenderer {
    private final MainActivity a;

    /** The ledger changed since the history inputs were last handed over. */
    boolean historicalInputsDirty = true;
    /** The next «Анализ портфеля» render composes its paragraphs one by one. */
    boolean insightsFresh;
    /** A screen has been drawn (the splash waits for the first). */
    boolean drawn;
    /** The sync line under the page, when the page shows one. */
    SyncLine cloudStatus;

    ScreenRenderer(MainActivity a) {
        this.a = a;
    }

    private void attachScreen(FirebaseUser user) {
        Navigator nav = a.nav;
        boolean mainTab = nav.mainTab();
        String tab = mainTab ? nav.selectedSection : nav.underPortfolio() ? "portfolio"
                : nav.underSettings() ? "settings" : null;
        a.services.frame().attach(a.look.palette, user != null && tab != null, tab);
    }

    /** Keeps the scroll position of the tab on display before the screen is rebuilt. */
    void rememberTabPosition() {
        ScreenFrame frame = a.services.frame();
        String tab = a.nav.renderedTab();
        if (frame.column != null) a.tabs.remember(tab, frame.columnScroll());
        else if (frame.rowsList != null) a.tabs.remember(tab, frame.rowsList);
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
        pages.connections().beforeRender();
        rememberTabPosition();
        ScreenFrame frame = services.frame();
        services.quoteControls().forget();
        cloudStatus = null;
        pages.settingsPage().forget();
        pages.portfolioRows().forget();
        services.history().beforeRender();
        updateHistoryInputs();
        boolean samePage = nav.samePage();
        boolean pageMotion = !samePage && frame.screens > 0 && a.auth.getCurrentUser() != null;
        if (pageMotion) a.motion.finishTheme();
        boolean mainTab = nav.mainTab();
        int[] saved = nav.returns() ? a.tabs.saved(nav.selectedSection) : null;
        int[] position = saved;
        // A page drawn as one Compose view keeps its scroll when drawn again, unless the tab was left somewhere else
        // than it is now (it was loading, too short to be scrolled there): it goes back there.
        ScrollState scrolled = frame.columnScroll();
        boolean keepScroll = samePage && (saved == null || scrolled != null && scrolled.getValue() == saved[2]);
        if (position == null && samePage && frame.rowsList != null) position = a.tabs.current(frame.rowsList);
        if (position == null) position = new int[3];
        nav.rendered();
        // Told only while the user agrees to send statistics of use; the same page drawn again is told once.
        a.services.usage().screen(a.auth.getCurrentUser() == null ? "sign_in" : nav.screenName());
        // Android has to know before a back gesture whether the app takes it: it does while it has somewhere to go.
        a.backs.update();
        FirebaseUser user = a.auth.getCurrentUser();
        boolean keepExistingLayout = user == null || nav.roomy();
        frame.begin(a.look.palette, keepExistingLayout, user != null && a.nav.home(),
                user == null ? PageRoute.SIGN_IN : nav.route());
        drawn = true;
        attachScreen(user);
        a.tabs.drawn(user != null && (nav.nftList() || nav.showing("unlocks")
                || mainTab && ("settings".equals(nav.selectedSection) || a.services.sync().ready())));
        // Every page, the sign-in page too, is drawn by Compose; it gathers its parts here.
        List<PagePart> parts = new ArrayList<>();
        if (keepExistingLayout && !"analytics".equals(nav.selectedSection)) pages.header().addBrand(parts);
        // A file picker can answer after recreation, before Firebase has delivered a full snapshot.
        a.timers.post(() -> a.services.files().resume());
        if (user == null) {
            pages.header().addPicture(parts);
            parts.add(services.loginHost().part(a.look.palette));
            // The sign-in page starts at its top each time it is drawn, as its new scroll of Views did.
            frame.showColumn(parts, false, 0);
            return;
        }
        // Someone has signed in on this phone: the cards before the first sign-in are not for it.
        services.onboarding().finish();
        addPage(parts);
        services.history().afterRender();
        if (!"settings".equals(nav.selectedSection) && services.sync().needsStatus()) addSyncLine(parts);
        // «Покупки» is a list of its own, with the page's parts at its top; so is a long portfolio's home page.
        if ("purchases".equals(nav.selectedSection)) pages.purchasesPage().show(parts, frame.padding());
        else if (frame.rowsList != null) frame.showRowsTop(parts);
        else frame.showColumn(parts, keepScroll, TabMemory.columnTop(position));
        pages.homePage().afterRender();
        pages.connections().afterRender("exchanges".equals(nav.selectedSection));
        int offset = nav.backwardMotion ? -7 : 9;
        RevealsTop top = frame.composeTop();
        if (pageMotion && top != null) a.motion.navigateCompose(frame.page(), top, offset);
        nav.backwardMotion = false;
        // A Compose page keeps its own position; a list is put where the tab was.
        if (frame.rowsList != null) a.tabs.restore(position, frame.rowsList);
    }

    /** The page drawn by Compose: its heading and what is under it, as [parts]. */
    private void addPage(List<PagePart> parts) {
        PageGraph pages = a.pages;
        PageHeader header = pages.header();
        Navigator nav = a.nav;
        String section = nav.selectedSection;
        if (nav.assetHistoryCoin != null) {
            header.addBack(parts, text(R.string.history_of, a.records.asset(nav.assetHistoryCoin).symbol));
            PagePart history = pages.historyPage().part(nav.assetHistoryCoin);
            if (history != null) parts.add(history);
        } else if (nav.selectedCoinId != null) {
            pages.coinPage().addTo(parts, nav.selectedCoinId);
            a.services.frame().showFoot(pages.coinPage().actions(nav.selectedCoinId));
        } else if ("history".equals(section)) {
            header.addBack(parts, text(R.string.portfolio_history));
            parts.add(pages.historyPage().part(null));
        } else if ("settings".equals(section)) {
            pages.settingsPage().addTo(parts);
        } else if ("analytics".equals(section)) {
            pages.analyticsPage().addTo(parts);
        } else if ("purchases".equals(section)) {
            pages.purchasesPage().addTo(parts);
        } else if ("today".equals(section)) {
            header.addBack(parts, text(R.string.what_happened_today));
            parts.add(today());
        } else if ("insights".equals(section)) {
            header.addBack(parts, text(R.string.portfolio_analysis));
            parts.add(insights());
        } else if (nav.exchange() != null) {
            header.addBack(parts, Exchanges.title(nav.exchange()));
            parts.add(pages.exchanges().exchangePart(nav.exchange()));
        } else if (nav.wallet() != null) {
            String title = pages.wallets().getPages().title(nav.wallet());
            PagePart wallet = pages.wallets().page(nav.wallet());
            header.addBack(parts, title == null ? text(R.string.connections_title) : title);
            if (wallet != null) parts.add(wallet);
        } else if (nav.connecting() != null) {
            header.addBack(parts, text(R.string.connect_wallet));
            parts.add(pages.wallets().getPages().connection(nav.connecting()));
        } else if ("exchanges".equals(section)) {
            header.addBack(parts, text(R.string.connections_title));
            pages.connections().addTo(parts);
        } else if ("staking".equals(section)) {
            header.addBack(parts, text(R.string.staking));
            // What the exchanges hold may have been read long ago: the page is drawn again as each answers.
            if (a.services.sync().ready()) pages.exchanges().refreshCounted();
            parts.add(pages.staking().part());
        } else if ("rewards".equals(section)) {
            header.addBack(parts, text(R.string.rewards_title));
            parts.add(pages.staking().getRewards().part());
        } else if ("nfts".equals(section)) {
            header.addBack(parts, text(R.string.nfts));
            pages.nfts().addGallery(parts);
        } else if ("nfts_apart".equals(section)) {
            header.addBack(parts, text(R.string.nfts_apart_title));
            pages.nfts().addApart(parts);
        } else if ("nft".equals(section)) {
            header.addBack(parts, text(R.string.nfts));
            parts.add(pages.nfts().item());
        } else if ("unlocks".equals(section)) {
            header.addBack(parts, text(R.string.unlocks));
            parts.add(pages.unlocks().part());
        } else if ("unlock".equals(section)) {
            header.addBack(parts, text(R.string.unlocks));
            parts.add(pages.unlocks().coin());
        } else if (SectionsScreen.PAGE.equals(section)) {
            header.addBack(parts, text(R.string.sections));
            parts.add(pages.sections().part());
        } else if ("security".equals(section)) {
            header.addBack(parts, text(R.string.security));
            parts.add(pages.security().part());
        } else if ("other".equals(section)) {
            header.addBack(parts, text(R.string.other_assets));
            PagePart others = pages.others().part();
            if (others != null) parts.add(others);
        } else {
            pages.homePage().addTo(parts);
        }
    }

    /** The sync line under the page (in [parts] of a page drawn as one Compose view), and a way to the account when
     * the sync failed. */
    private void addSyncLine(List<PagePart> parts) {
        ViewKit kit = a.kit;
        PageAction account = a.services.sync().failed()
                ? new PageAction(new ButtonLabel(text(R.string.account_and_sync), null), kit.pageButtonLook(0), true,
                        () -> a.go.navigate("settings"))
                : null;
        // The button is cut at its edges as the column cut its View (the home page's column with its picture did not).
        boolean cut = !a.nav.home() || a.pages.homePage().cutsParts();
        cloudStatus = new SyncLine(account, kit.motion(), cut);
        // Told before it is on the page: Compose would show it only from the next frame, a line shorter until then.
        updateCloudStatus();
        parts.add(cloudStatus.getPart());
    }

    private PagePart today() {
        InsightsScreen insights = a.pages.insights();
        if (!a.services.sync().ready()) return insights.loading();
        PortfolioAnalytics.Snapshot data;
        try {
            data = a.records.shownSnapshot();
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
            data = a.records.shownSnapshot();
        } catch (IllegalArgumentException ex) {
            return insights.failed(ex.getMessage());
        }
        boolean compose = insightsFresh;
        insightsFresh = false;
        return insights.analysis(Insights.analyze(a, a.pages.homeSummary().facts(data)), compose);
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

    /** The app's text [id] in the language it shows ([Texts]), with [args] in its places. */
    private String text(int id, Object... args) {
        return Texts.get(a, id, args);
    }
}
