package com.drivemate.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.ConnectivityManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;

/**
 * The opening screen and, on a new phone, the screens that show what {@link AutoDownloads} is fetching: location,
 * area found, downloading, paused, and a small card over the map while it carries on. They only show progress;
 * nothing here has to be tapped for the download to happen, and none of it appears while driving.
 */
final class SetupController {
    enum Stage { OPENING, LOCATION, FINDING, FOUND, DOWNLOADING, MAP }

    /** Not final so that the device test can hold the opening screen long enough to photograph it. */
    static long openingMs = 1200;
    private static final int NAVY = Color.rgb(10, 39, 59), CYAN = Color.rgb(7, 214, 235),
            SURFACE = Color.rgb(18, 57, 75), MUTED = Color.rgb(169, 196, 209), TRACK = Color.rgb(8, 32, 47);
    private static final String PREFS = "setup-screens", DONE = "setup_done";

    private final MainActivity a;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::tick;
    private FrameLayout layer;
    private Stage stage = Stage.OPENING;
    private String shown = "";
    private long openedAt;
    private boolean running;
    private Bar areaBar, routeBar, bannerBar;
    private TextView areaNote, routeNote, bannerText, bannerPercent;

    SetupController(MainActivity activity) { a = activity; }

    /** True if these screens take over asking for location, so the system box waits for the button. */
    boolean start(boolean showOpening) {
        if (AutoDownloads.off(a, AutoDownloads.ALL)) return false;
        layer = new FrameLayout(a);
        a.addContentView(layer, new ViewGroup.LayoutParams(-1, -1));
        layer.setElevation(dp(40));
        // The opening screen is timed from when it is first drawn: a slow start must not use it up unseen.
        openedAt = 0;
        layer.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                openedAt = SystemClock.elapsedRealtime();
                layer.getViewTreeObserver().removeOnPreDrawListener(this);
                return true;
            }
        });
        stage = showOpening ? Stage.OPENING : Stage.MAP;
        boolean asks = showOpening && !a.hasPreciseLocationPermission();
        resume();
        return asks;
    }

    void resume() {
        if (layer == null || running) return;
        running = true;
        tick();
    }

    void pause() {
        running = false;
        handler.removeCallbacks(tick);
    }

    Stage stage() { return stage; }

    /** Back leaves a full screen for the map; the download carries on. */
    boolean back() {
        if (layer == null || stage == Stage.MAP) return false;
        go(Stage.MAP);
        return true;
    }

    private void go(Stage next) {
        stage = next;
        if (running) { handler.removeCallbacks(tick); tick(); }
    }

    private boolean routesReady() { return CoreDownload.installed(new File(a.getFilesDir(), CoreRouter.FOLDER)); }

    private SharedPreferences prefs() { return a.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private boolean firstSetup() {
        return !prefs().getBoolean(DONE, false) && !routesReady() && !AutoDownloads.off(a, AutoDownloads.ROUTES);
    }

    private void tick() {
        handler.removeCallbacks(tick);
        if (layer == null) return;
        AutoDownloads.State s = AutoDownloads.state();
        boolean online = MapNetworkPolicy.downloadAllowedNow(a);
        boolean ready = routesReady();
        if (ready && !s.running) prefs().edit().putBoolean(DONE, true).apply();
        if (a.currentLocation != null && !ready)
            AutoDownloads.at(a, new GeoMath.Point(a.currentLocation.getLatitude(), a.currentLocation.getLongitude()));

        if (stage == Stage.OPENING && openedAt != 0 && SystemClock.elapsedRealtime() - openedAt >= openingMs)
            stage = !a.hasPreciseLocationPermission() ? Stage.LOCATION : firstSetup() ? Stage.FINDING : Stage.MAP;
        if (stage == Stage.LOCATION && a.hasPreciseLocationPermission()) stage = firstSetup() ? Stage.FINDING : Stage.MAP;
        if (stage == Stage.FINDING && ready) stage = Stage.MAP;
        if (stage == Stage.FINDING && s.areaKnown) stage = Stage.FOUND;
        if (stage == Stage.DOWNLOADING && ready && !s.running) stage = Stage.MAP;

        boolean paused = !ready && !s.running && (!online || s.failed);
        String key = stage + " " + paused + " " + online + " " + s.areaName + " " + s.problem;
        if (stage == Stage.MAP) key += " " + banner(s, paused, ready);
        if (!key.equals(shown)) {
            shown = key;
            build(s, paused, online, ready);
        }
        update(s, paused, ready);
        if (running) handler.postDelayed(tick, 500);
    }

    /** The card over the map: only while something is coming down, or a new phone is still waiting for it. */
    private boolean banner(AutoDownloads.State s, boolean paused, boolean ready) {
        if (a.active || a.routing) return false;
        return s.running && s.item != null || paused && !ready && !prefs().getBoolean(DONE, false)
                && a.hasPreciseLocationPermission() && !AutoDownloads.off(a, AutoDownloads.ROUTES);
    }

    private void build(AutoDownloads.State s, boolean paused, boolean online, boolean ready) {
        layer.removeAllViews();
        areaBar = routeBar = bannerBar = null;
        areaNote = routeNote = bannerText = bannerPercent = null;
        if (stage == Stage.MAP) {
            if (banner(s, paused, ready)) buildBanner();
            return;
        }
        LinearLayout column = new LinearLayout(a);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(28), dp(40), dp(28), dp(24));
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(NAVY);
        scroll.setClickable(true);
        scroll.setOnApplyWindowInsetsListener(SetupController::inset);
        scroll.addView(column, new ScrollView.LayoutParams(-1, -2));
        layer.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        if (stage == Stage.OPENING) {
            column.setGravity(Gravity.CENTER_HORIZONTAL);
            space(column);
            column.addView(logo(), size(150, 150, 0));
            TextView name = label("DriveMate", 40, Color.WHITE, true);
            name.setGravity(Gravity.CENTER);
            column.addView(name, row(14));
            TextView line = label("Maps that work without signal", 17, MUTED, false);
            line.setGravity(Gravity.CENTER);
            column.addView(line, row(10));
            space(column);
            Bar bar = new Bar(a);
            bar.sweep = true;
            column.addView(bar, row(0, 10));
            TextView opening = label("Opening your map…", 14, MUTED, false);
            opening.setGravity(Gravity.CENTER);
            column.addView(opening, row(18));
            return;
        }
        column.addView(logo(), size(56, 56, 0));
        boolean stopped = paused && (stage == Stage.FINDING || stage == Stage.DOWNLOADING);
        if (stopped) {
            heading(column, "Download paused", s.problem != null ? s.problem
                    : !online ? "You're roaming or offline. It will carry on by itself when your connection is back."
                    : "The download stopped. It will try again by itself in a minute.");
            items(column, s);
            space(column);
            if (MapNetworkPolicy.waitingForWifi(a) != null)
                column.addView(button("Use mobile data for map downloads", false, () -> {
                    MapNetworkPolicy.setWifiOnly(a, false);
                    shown = null;
                }), row(18, 56));
            column.addView(button("Carry on to the map", true, () -> go(Stage.MAP)), row(18, 56));
        } else if (stage == Stage.LOCATION) {
            space(column);
            column.addView(new Pin(a), size(180, 180, 0, Gravity.CENTER_HORIZONTAL));
            space(column);
            heading(column, "Where are you driving?",
                    "DriveMate uses your location to pick the right map and download it for you.");
            column.addView(button("Allow location", true, a::ensureLocationPermission), row(18, 56));
            column.addView(button("Not now", false, () -> go(Stage.MAP)), row(14, 56));
        } else if (stage == Stage.FINDING) {
            heading(column, "Finding where you are", "Your map starts downloading as soon as your location is known.");
            space(column);
            column.addView(button("Use the map while you wait", true, () -> go(Stage.MAP)), row(18, 56));
        } else if (stage == Stage.FOUND) {
            heading(column, s.areaName == null ? "Ready to download" : "You're in " + s.areaName,
                    "Here is what DriveMate will download for you.");
            // The drawing takes whatever height is spare, so Continue stays on screen on a small phone.
            View art = new MapArt(a);
            art.setMinimumHeight(dp(96));
            LinearLayout.LayoutParams spare = new LinearLayout.LayoutParams(-1, 0, 1);
            spare.topMargin = dp(18);
            column.addView(art, spare);
            LinearLayout card = card();
            if (s.areaName != null) card.addView(pair("Area map", mb(s.areaBytes), false), row(0));
            card.addView(pair("UK route files", mb(CoreDownload.DOWNLOAD_BYTES), false), row(8));
            long total = (s.areaName == null ? 0 : s.areaBytes - s.areaDone) + CoreDownload.DOWNLOAD_BYTES;
            card.addView(pair("Total", "about " + (total / 100_000_000L) / 10.0 + " GB", true), row(8));
            column.addView(card, row(18));
            column.addView(button("Continue", true, () -> go(Stage.DOWNLOADING)), row(18, 56));
        } else {
            heading(column, "Downloading your maps", "Keep DriveMate open. If it stops, it carries on where it left off.");
            items(column, s);
            ConnectivityManager cm = (ConnectivityManager) a.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && cm.isActiveNetworkMetered())
                column.addView(label("●  Using mobile data", 14, Color.rgb(255, 193, 7), false), row(18));
            space(column);
            column.addView(button("Use the map while it downloads", true, () -> go(Stage.MAP)), row(18, 56));
        }
    }

    private void items(LinearLayout column, AutoDownloads.State s) {
        if (s.areaName != null) {
            LinearLayout card = card();
            card.addView(pair(s.areaName, mb(s.areaBytes), true), row(0));
            areaBar = new Bar(a);
            card.addView(areaBar, row(12, 10));
            areaNote = label("", 14, MUTED, false);
            card.addView(areaNote, row(12));
            column.addView(card, row(18));
        }
        LinearLayout card = card();
        card.addView(pair("UK route files", mb(CoreDownload.DOWNLOAD_BYTES), true), row(0));
        routeBar = new Bar(a);
        card.addView(routeBar, row(12, 10));
        routeNote = label("", 14, MUTED, false);
        card.addView(routeNote, row(12));
        column.addView(card, row(14));
    }

    private void buildBanner() {
        LinearLayout card = card();
        card.setBackground(round(NAVY, 18));
        card.setElevation(dp(8));
        LinearLayout line = new LinearLayout(a);
        bannerText = label("", 15, Color.WHITE, true);
        bannerPercent = label("", 15, Color.WHITE, true);
        line.addView(bannerText, new LinearLayout.LayoutParams(0, -2, 1));
        line.addView(bannerPercent);
        card.addView(line, row(0));
        bannerBar = new Bar(a);
        card.addView(bannerBar, row(10, 8));
        card.setContentDescription("Download progress. Tap for details.");
        card.setOnClickListener(v -> go(Stage.DOWNLOADING));
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        at.leftMargin = at.rightMargin = dp(14);
        at.topMargin = dp(150);
        layer.addView(card, at);
    }

    /** Under the search box and the Fuel, Parking, Food row, whatever height they are on this phone. */
    private void placeBanner() {
        View card = layer.getChildAt(0), row = a.categoryRow;
        if (card == null || row == null || !row.isShown() || row.getHeight() == 0) return;
        int[] rowAt = new int[2], layerAt = new int[2];
        row.getLocationInWindow(rowAt);
        layer.getLocationInWindow(layerAt);
        FrameLayout.LayoutParams at = (FrameLayout.LayoutParams) card.getLayoutParams();
        int top = rowAt[1] + row.getHeight() - layerAt[1] + dp(8);
        if (at.topMargin != top) {
            at.topMargin = top;
            card.setLayoutParams(at);
        }
    }

    private void update(AutoDownloads.State s, boolean paused, boolean ready) {
        if (bannerBar != null) placeBanner();
        int area = percent(s.areaDone, s.areaBytes);
        int routes = ready ? 100 : percent(s.routesDone, s.routesBytes);
        if (areaBar != null) {
            areaBar.set(area);
            areaNote.setText(area >= 100 ? "Done" : paused ? "Paused at " + area + "% · nothing lost" : area + "%");
        }
        if (routeBar != null) {
            routeBar.set(routes);
            routeNote.setText(routes >= 100 ? "Done" : paused ? "Paused at " + routes + "% · nothing lost"
                    : routes == 0 ? "Waiting" : routes + "% · " + mb(s.routesDone) + " of " + mb(s.routesBytes));
        }
        if (bannerBar != null) {
            boolean onArea = AutoDownloads.ITEM_AREA.equals(s.item);
            int p = onArea ? area : routes;
            bannerBar.set(p);
            bannerText.setText(paused ? "Download paused" : "Downloading " + (onArea ? s.itemName : "UK route files"));
            bannerPercent.setText(p + "%");
        }
    }

    private static int percent(long done, long total) {
        return total <= 0 ? 0 : (int) Math.min(100, done * 100 / total);
    }

    private static String mb(long bytes) { return (bytes + 500_000) / 1_000_000 + " MB"; }

    private int dp(float v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    private static WindowInsets inset(View v, WindowInsets insets) {
        v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
        return insets;
    }

    private ImageView logo() {
        ImageView v = new ImageView(a);
        v.setImageResource(R.drawable.drivemate_mark);
        v.setImageTintList(ColorStateList.valueOf(CYAN));
        return v;
    }

    private TextView label(String text, int sp, int color, boolean bold) {
        TextView v = new TextView(a);
        v.setText(text);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }

    private void heading(LinearLayout column, String title, String sub) {
        TextView t = label(title, 30, Color.WHITE, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        column.addView(t, row(18));
        column.addView(label(sub, 17, MUTED, false), row(14));
    }

    private Button button(String text, boolean primary, Runnable action) {
        Button b = new Button(a);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setTextColor(primary ? NAVY : Color.WHITE);
        b.setStateListAnimator(null);
        GradientDrawable face = round(primary ? CYAN : NAVY, 28);
        if (!primary) face.setStroke(dp(2), Color.rgb(61, 100, 120));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), face, null));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private LinearLayout card() {
        LinearLayout v = new LinearLayout(a);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackground(round(SURFACE, 18));
        v.setPadding(dp(18), dp(16), dp(18), dp(16));
        return v;
    }

    private View pair(String left, String right, boolean bold) {
        LinearLayout line = new LinearLayout(a);
        line.addView(label(left, 16, Color.WHITE, bold), new LinearLayout.LayoutParams(0, -2, 1));
        line.addView(label(right, 16, bold ? Color.WHITE : MUTED, false));
        return line;
    }

    private LinearLayout.LayoutParams row(int top) { return row(top, -2); }

    private LinearLayout.LayoutParams row(int top, int height) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(height));
        p.topMargin = dp(top);
        return p;
    }

    private LinearLayout.LayoutParams size(int w, int h, int top) { return size(w, h, top, Gravity.NO_GRAVITY); }

    private LinearLayout.LayoutParams size(int w, int h, int top, int gravity) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(w), dp(h));
        p.topMargin = dp(top);
        if (gravity != Gravity.NO_GRAVITY) p.gravity = gravity;
        return p;
    }

    private void space(LinearLayout column) { column.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1)); }

    /** A rounded progress bar; {@code sweep} fills once over the opening screen. */
    private final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int percent;
        boolean sweep;

        Bar(Context c) { super(c); }

        void set(int p) {
            if (p == percent) return;
            percent = p;
            setContentDescription(p + " percent");
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float h = getHeight(), r = h / 2;
            float share = !sweep ? percent / 100f : openedAt == 0 ? 0
                    : Math.min(1f, (SystemClock.elapsedRealtime() - openedAt) / (float) openingMs);
            paint.setColor(TRACK);
            canvas.drawRoundRect(0, 0, getWidth(), h, r, r, paint);
            paint.setColor(CYAN);
            if (share > 0) canvas.drawRoundRect(0, 0, Math.max(h, getWidth() * share), h, r, r, paint);
            if (sweep && share < 1f) postInvalidateOnAnimation();
        }
    }

    private static final class Pin extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Pin(Context c) { super(c); }

        @Override protected void onDraw(Canvas canvas) {
            float u = getWidth() / 180f;
            canvas.scale(u, u);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(SURFACE);
            canvas.drawCircle(90, 90, 90, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(6);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(CYAN);
            Path pin = new Path();
            pin.moveTo(90, 129);
            pin.cubicTo(90, 129, 64, 101, 64, 78);
            pin.arcTo(new RectF(64, 52, 116, 104), 180, 180);
            pin.cubicTo(116, 101, 90, 129, 90, 129);
            canvas.drawPath(pin, paint);
            canvas.drawCircle(90, 78, 10, paint);
        }
    }

    /** A drawing of roads around a position dot. It is decoration, not a map of the area. */
    private static final class MapArt extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        MapArt(Context c) {
            super(c);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setClipToOutline(true);
            GradientDrawable back = new GradientDrawable();
            back.setColor(Color.rgb(14, 47, 68));
            back.setCornerRadius(20 * c.getResources().getDisplayMetrics().density);
            setBackground(back);
        }

        @Override protected void onDraw(Canvas canvas) {
            float u = getWidth() / 334f;
            canvas.translate(getWidth() / 2f - 195 * u, getHeight() / 2f - 420 * u);
            canvas.scale(u, u);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(4);
            paint.setColor(Color.rgb(46, 90, 114));
            float[][] lines = {{-20, 130, 150, 190, 260, 120, 420, 90}, {-20, 760, 120, 700, 300, 740, 420, 690},
                    {290, -20, 260, 120, 330, 300, 250, 470, 300, 740}, {40, 870, 120, 700, 60, 520, 90, 310}};
            for (float[] l : lines)
                for (int i = 0; i + 3 < l.length; i += 2) canvas.drawLine(l[i], l[i + 1], l[i + 2], l[i + 3], paint);
            paint.setStrokeWidth(9);
            paint.setColor(Color.rgb(92, 138, 160));
            Path main = new Path();
            main.moveTo(-20, 640);
            main.cubicTo(80, 560, 150, 520, 195, 420);
            main.cubicTo(240, 320, 300, 250, 420, 210);
            main.moveTo(-20, 300);
            main.cubicTo(90, 310, 190, 380, 250, 470);
            main.cubicTo(310, 560, 350, 600, 420, 620);
            main.moveTo(60, -20);
            main.cubicTo(90, 120, 180, 240, 195, 420);
            main.cubicTo(210, 600, 170, 700, 200, 870);
            canvas.drawPath(main, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(64, 7, 214, 235));
            canvas.drawCircle(195, 420, 26, paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(195, 420, 13, paint);
            paint.setColor(CYAN);
            canvas.drawCircle(195, 420, 9, paint);
        }
    }
}
