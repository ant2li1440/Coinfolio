package com.coinfolio.portfolio;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The «Что произошло сегодня» page and the «Анализ портфеля» page. They only draw: the figures
 * come ready from Insights, calculated by the activity from the portfolio snapshot.
 */
final class InsightsScreen {
    /** What the pages need from the activity that shows them. */
    interface Host {
        boolean amountsHidden();
        String assetName(String coin);
        void openAsset(String coin);
    }

    static final String PRIVATE_VALUE = "••••";

    private final Activity activity;
    private final ViewKit kit;
    private final AuroraMotion motion;
    private final Host host;

    InsightsScreen(Activity activity, ViewKit kit, AuroraMotion motion, Host host) {
        this.activity = activity;
        this.kit = kit;
        this.motion = motion;
        this.host = host;
    }

    private String signedMoney(Double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedMoney(value);
    }

    private String signedPercent(Double value) {
        return host.amountsHidden() ? PRIVATE_VALUE : value == null ? "—" : Formats.signedPercent(value);
    }

    /**
     * The day's change and the coins that moved it; [today] is null until yesterday's prices are
     * known. [coinCount] is how many coins the portfolio holds, to say how many lack a price.
     */
    void renderToday(LinearLayout content, Insights.Today today, int coinCount) {
        if (today == null) {
            kit.addText(content, "Ждём вчерашние котировки. Потяните главный экран вниз, чтобы обновить цены.",
                    14, kit.muted, false);
            return;
        }
        int color = today.getChange() < 0 ? kit.negative : kit.positive;
        content.addView(kit.overline("Изменение за 24 часа"));
        content.addView(kit.text(signedMoney(today.getChange()), 38, color, false));
        if (today.getPercent() != null)
            kit.addText(content, signedPercent(today.getPercent()) + " к стоимости сутки назад", 13, kit.muted, false);
        kit.addText(content, Insights.todayStory(today), 14, kit.ink, false);
        content.addView(new View(activity), new LinearLayout.LayoutParams(-1, kit.dp(14)));
        kit.hairline(content);
        int index = 0;
        for (Insights.Coin c : today.getMovers()) {
            double pc = c.getChangeTodayPercent() == null ? 0 : c.getChangeTodayPercent();
            String coin = c.getId();
            String name = host.assetName(coin);
            String amount = signedMoney(c.getChangeToday());
            kit.ledgerRow(content, c.getSymbol(), name, amount, "цена " + signedPercent(pc),
                    c.getChangeToday() < 0 ? kit.negative : kit.positive, () -> host.openAsset(coin))
                    .setContentDescription(name + ": " + amount + ", цена " + signedPercent(pc) + ". Открыть монету");
            index++;
        }
        int missing = coinCount - index;
        kit.addText(content, "Считается движение цены на монеты, которые у вас есть сейчас: "
                + "покупки и продажи за сутки не выдаются за рост или падение."
                + (missing > 0 ? " Без вчерашней цены: " + missing + " "
                + Formats.plural(missing, "монета", "монеты", "монет") + "." : ""), 12, kit.muted, false);
    }

    /** The risk score with its scale, then the report's paragraphs; [animate] the first time it opens. */
    void renderAnalysis(LinearLayout content, Insights.Report report, boolean animate) {
        content.addView(kit.overline("Составлено по вашим данным"));
        LinearLayout gauge = new LinearLayout(activity);
        gauge.setOrientation(LinearLayout.VERTICAL);
        gauge.setPadding(0, kit.dp(10), 0, kit.dp(6));
        gauge.addView(kit.text(report.getScore() + " / 100", 34, kit.ink, false));
        kit.addText(gauge, "Профиль риска: " + report.getLevel(), 13, kit.muted, false);
        RiskScaleView scale = new RiskScaleView(activity, kit, report.getScore());
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, kit.dp(18));
        sp.topMargin = kit.dp(8);
        gauge.addView(scale, sp);
        LinearLayout ends = kit.horizontal();
        ends.addView(kit.text("консервативный", 11, kit.muted, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView high = kit.text("агрессивный", 11, kit.muted, false);
        high.setGravity(Gravity.END);
        ends.addView(high, new LinearLayout.LayoutParams(0, -2, 1));
        gauge.addView(ends);
        content.addView(gauge);
        kit.hairline(content);
        int index = 0;
        for (Insights.Paragraph p : report.getParagraphs()) {
            LinearLayout block = new LinearLayout(activity);
            block.setOrientation(LinearLayout.VERTICAL);
            block.setPadding(0, kit.dp(14), 0, kit.dp(2));
            if (!p.getTitle().isEmpty()) {
                LinearLayout head = kit.horizontal();
                View mark = new View(activity);
                int tone = p.getTone() < 0 ? kit.negative : p.getTone() > 0 ? kit.positive : kit.palette.gold;
                mark.setBackgroundColor(tone);
                LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(kit.dp(14), Math.max(1, kit.dp(1)));
                mp.rightMargin = kit.dp(10);
                mp.gravity = Gravity.CENTER_VERTICAL;
                head.addView(mark, mp);
                head.addView(kit.text(p.getTitle(), 20, kit.ink, false), new LinearLayout.LayoutParams(0, -2, 1));
                block.addView(head);
            }
            boolean note = p.getTitle().isEmpty();
            TextView body = kit.text(p.getText(), note ? 12 : 14, note ? kit.muted : kit.ink, false);
            body.setLineSpacing(kit.dp(3), 1f);
            body.setPadding(0, kit.dp(4), 0, 0);
            block.addView(body);
            content.addView(block);
            if (animate) motion.sequence(block, index);
            index++;
        }
    }

    /** A thin three-zone scale with a marker at the risk score. */
    static final class RiskScaleView extends View {
        private final ViewKit kit;
        private final int score;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        RiskScaleView(Activity activity, ViewKit kit, int score) {
            super(activity);
            this.kit = kit;
            this.score = score;
            setContentDescription("Риск " + score + " из 100");
        }

        @Override protected void onDraw(Canvas canvas) {
            float h = getHeight(), w = getWidth(), y = h / 2f, t = Math.max(2f, kit.dp(3));
            int[] zones = {kit.positive, kit.palette.gold, kit.negative};
            for (int i = 0; i < 3; i++) {
                paint.setColor(zones[i]);
                paint.setAlpha(kit.palette.dark ? 110 : 90);
                float from = w * (i == 0 ? 0 : i == 1 ? .3f : .6f) + (i == 0 ? 0 : kit.dp(2));
                float to = w * (i == 0 ? .3f : i == 1 ? .6f : 1f);
                canvas.drawRoundRect(from, y - t / 2, to, y + t / 2, t / 2, t / 2, paint);
            }
            float x = Math.max(kit.dp(5), Math.min(w - kit.dp(5), w * score / 100f));
            paint.setAlpha(255);
            paint.setColor(kit.ink);
            canvas.drawCircle(x, y, kit.dp(5), paint);
            paint.setColor(kit.page);
            canvas.drawCircle(x, y, kit.dp(2), paint);
        }
    }
}
