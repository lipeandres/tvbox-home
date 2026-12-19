package local.tvbox.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

public class Home extends Activity {
    static final int COLS = 6;
    static final long ROTATE_MS = 5 * 60 * 1000L;
    static final long REFETCH_MS = 12 * 3600 * 1000L;

    static final String[] STREAM_DEFAULT = {
        "com.netflix.mediaclient", "com.xuper.netxxus", "com.directv.dtvlatam",
        "com.apple.atve.androidtv.appletv", "com.wbd.stream", "com.crunchyroll.crunchyroid",
        "com.amazon.amazonvideo.livingroom", "com.google.android.youtube.tv",
        "org.smarttube.beta", "org.smarttube.stable", "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv"};
    static final String[] HIDDEN_DEFAULT = {
        "local.tvbox.home", "local.tvbox.netflix", "com.google.android.tvlauncher", "com.xhsx.launcherstart",
        "com.charon.rocketfly", "com.liajt.appstore", "com.liajt.setkey", "com.rockchip.wfd",
        "com.android.gallery3d", "com.example.hlauncher", "com.fel.devopts"};

    static class Item { String pkg; String label; Drawable art; boolean banner; }

    final Handler ui = new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    PackageManager pm;
    float dens;
    int cardW, cardH;
    long rotateMs = ROTATE_MS;

    ImageView bgBottom, bgTop;
    TextView captionView, hintView;
    View settingsBtn;
    String moving;   // package currently being moved (move mode), or null
    GridLayout gridStream, gridUtils;
    List<String> stream = new ArrayList<>(), utils = new ArrayList<>(), hidden = new ArrayList<>();
    Map<String, Item> items = new HashMap<>();

    List<File> pics = new ArrayList<>();
    int picIdx = -1;
    boolean fetching;

    final Runnable rotate = new Runnable() {
        @Override public void run() { nextPicture(); ui.postDelayed(this, rotateMs); }
    };

    final BroadcastReceiver pkgChange = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refresh(null); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        pm = getPackageManager();
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        dens = dm.density;
        float widthDp = dm.widthPixels / dens;
        float padDp = 48, marginDp = 6;
        cardW = dp((widthDp - 2 * padDp - COLS * 2 * marginDp) / COLS);
        cardH = cardW * 9 / 16;
        readExtras(getIntent());
        buildUi(padDp);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addDataScheme("package");
        registerReceiver(pkgChange, f);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        readExtras(i);
        // Home pressed while already home: go back to the top.
        ScrollView sv = (ScrollView) findViewById(1);
        if (sv != null) sv.smoothScrollTo(0, 0);
    }

    void readExtras(Intent i) {   // test hook: am start ... --el rotate_ms 15000
        long r = i == null ? 0 : i.getLongExtra("rotate_ms", 0);
        if (r > 0) { rotateMs = r; ui.removeCallbacks(rotate); ui.postDelayed(rotate, rotateMs); }
    }

    @Override protected void onResume() {
        super.onResume();
        refresh(null);
        pics = Wallpapers.list(this);
        if (picIdx < 0) nextPicture();
        ui.removeCallbacks(rotate);
        ui.postDelayed(rotate, rotateMs);
        long last = prefs.getLong("fetched", 0);
        if (pics.isEmpty() || System.currentTimeMillis() - last > REFETCH_MS) fetchPictures();
    }

    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(rotate); endMove(); }
    @Override protected void onDestroy() { super.onDestroy(); unregisterReceiver(pkgChange); }
    @Override public void onBackPressed() { /* we are home: ignore */ }

    // ---------------------------------------------------------------- UI

    int dp(float v) { return Math.round(v * dens); }

    void buildUi(float padDp) {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B1620);

        bgBottom = new ImageView(this); bgBottom.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bgTop = new ImageView(this); bgTop.setScaleType(ImageView.ScaleType.CENTER_CROP); bgTop.setAlpha(0f);
        root.addView(bgBottom, new FrameLayout.LayoutParams(-1, -1));
        root.addView(bgTop, new FrameLayout.LayoutParams(-1, -1));

        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xAA000000, 0x55000000, 0xDD000000}));
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        ScrollView sv = new ScrollView(this);
        sv.setId(1);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = dp(padDp);
        col.setPadding(p, dp(14), p, dp(44));

        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm a"); clock.setFormat24Hour("HH:mm");
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28); clock.setTextColor(Color.WHITE);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM"); date.setFormat24Hour("EEEE, d MMMM");
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14); date.setTextColor(0xCCFFFFFF);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.BOTTOM);
        head.setClipChildren(false);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        date.setPadding(dp(16), 0, 0, dp(6));
        head.addView(clock);
        head.addView(date);
        View spacer = new View(this);
        head.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        View account = iconButton(res("ic_account"), () -> openSettings(Settings.ACTION_SYNC_SETTINGS), null);
        settingsBtn = iconButton(res("ic_settings"), () -> openSettings(Settings.ACTION_SETTINGS), this::launcherMenu);
        head.addView(account);
        head.addView(settingsBtn);
        col.addView(head, new LinearLayout.LayoutParams(-1, -2));

        col.addView(heading("Streaming"));
        gridStream = grid(); col.addView(gridStream);
        col.addView(heading("Utilities"));
        gridUtils = grid(); col.addView(gridUtils);

        sv.addView(col, new FrameLayout.LayoutParams(-1, -2));
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));

        captionView = new TextView(this);
        captionView.setTextColor(0x99FFFFFF); captionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        captionView.setSingleLine(true); captionView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.START);
        cp.leftMargin = p; cp.rightMargin = p; cp.bottomMargin = dp(14);
        root.addView(captionView, cp);

        hintView = new TextView(this);
        hintView.setTextColor(Color.WHITE); hintView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hintView.setPadding(dp(18), dp(8), dp(18), dp(8));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0xEE1B6FA8); pill.setCornerRadius(dp(20));
        hintView.setBackground(pill);
        hintView.setVisibility(View.GONE);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hl.topMargin = dp(10);
        root.addView(hintView, hl);

        setContentView(root);
    }

    int res(String name) { return getResources().getIdentifier(name, "drawable", getPackageName()); }

    View iconButton(int res, final Runnable click, final Runnable longClick) {
        FrameLayout f = new FrameLayout(this);
        f.setFocusable(true); f.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL); bg.setColor(0x66000000);
        f.setBackground(bg);
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        int pad = dp(10);
        iv.setPadding(pad, pad, pad, pad);
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        final GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL); ring.setStroke(dp(2), Color.WHITE);
        f.setOnFocusChangeListener((v, focus) -> {
            v.animate().scaleX(focus ? 1.15f : 1f).scaleY(focus ? 1.15f : 1f).setDuration(120).start();
            v.setForeground(focus ? ring : null);
        });
        f.setOnClickListener(v -> click.run());
        if (longClick != null) f.setOnLongClickListener(v -> { longClick.run(); return true; });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(44), dp(44));
        lp.leftMargin = dp(12);
        f.setLayoutParams(lp);
        return f;
    }

    void openSettings(String action) {
        try { startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { Toast.makeText(this, "Cannot open settings", Toast.LENGTH_SHORT).show(); }
    }

    /** Long-press on the gear. */
    void launcherMenu() {
        boolean googleOn;
        try { googleOn = pm.getApplicationInfo("com.google.android.tvlauncher", 0).enabled; }
        catch (Exception e) { googleOn = false; }
        final boolean gOn = googleOn;
        final String[] opts = {gOn ? "Google TV home is the default (Mac: tvbox-home-switch custom)" : "Switch to Google TV home",
            "Show hidden apps (" + hidden.size() + ")"};
        new AlertDialog.Builder(this).setTitle("Home").setItems(opts, (d, w) -> {
            if (w == 1) { showHidden(); return; }
            if (gOn) return;
            Toast.makeText(this, "Choose Enable, then Accept, then press Home. To open this launcher again, use Custom Home in the app list.",
                Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:com.google.android.tvlauncher")));
        }).show();
    }

    TextView heading(String s) {
        TextView t = new TextView(this);
        t.setText(s.toUpperCase());
        t.setTextColor(Color.WHITE); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTypeface(Typeface.DEFAULT_BOLD); t.setLetterSpacing(0.12f);
        t.setPadding(dp(8), dp(12), 0, dp(2));
        return t;
    }

    GridLayout grid() {
        GridLayout g = new GridLayout(this);
        g.setColumnCount(COLS);
        return g;
    }

    View card(final Item it) {
        FrameLayout f = new FrameLayout(this);
        f.setTag(it.pkg);
        f.setFocusable(true); f.setClickable(true); f.setLongClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1E2630); bg.setCornerRadius(dp(8));
        f.setBackground(bg);
        f.setClipToOutline(true);

        ImageView iv = new ImageView(this);
        iv.setImageDrawable(it.art);
        if (it.banner) {
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else {
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(-1, cardH * 6 / 10, Gravity.TOP);
            ip.topMargin = dp(8);
            f.addView(iv, ip);
            TextView t = new TextView(this);
            t.setText(it.label); t.setTextColor(Color.WHITE); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            t.setGravity(Gravity.CENTER); t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding(dp(6), 0, dp(6), dp(6));
            f.addView(t, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        }

        final GradientDrawable ring = new GradientDrawable();
        final boolean mv = it.pkg.equals(moving);
        ring.setStroke(dp(mv ? 4 : 2), mv ? 0xFF3FA7D6 : Color.WHITE); ring.setCornerRadius(dp(8));
        final float zoom = mv ? 1.18f : 1.1f;
        f.setOnFocusChangeListener((v, focus) -> {
            v.animate().scaleX(focus ? zoom : 1f).scaleY(focus ? zoom : 1f).setDuration(120).start();
            v.setForeground(focus ? ring : null);
            v.setElevation(focus ? dp(8) : 0);
        });
        f.setOnClickListener(v -> launch(it.pkg));
        f.setOnLongClickListener(v -> { menu(it); return true; });

        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = cardW; lp.height = cardH;
        lp.setMargins(dp(6), dp(6), dp(6), dp(6));
        f.setLayoutParams(lp);
        return f;
    }

    // ------------------------------------------------------------- apps

    void launch(String pkg) {
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) { Toast.makeText(this, "Cannot open " + pkg, Toast.LENGTH_SHORT).show(); return; }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); } catch (Exception e) { Toast.makeText(this, "Cannot open app", Toast.LENGTH_SHORT).show(); }
    }

    List<String> read(String key) {
        String s = prefs.getString(key, "");
        return s.isEmpty() ? new ArrayList<String>() : new ArrayList<>(Arrays.asList(s.split(",")));
    }

    void save() {
        prefs.edit().putString("stream", join(stream)).putString("utils", join(utils))
            .putString("hidden", join(hidden)).apply();
    }

    static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append(','); sb.append(s); }
        return sb.toString();
    }

    void refresh(String focusPkg) {
        // Installed launchable apps; leanback activity wins so the banner is used.
        Map<String, ResolveInfo> found = new LinkedHashMap<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                if (!found.containsKey(ri.activityInfo.packageName)) found.put(ri.activityInfo.packageName, ri);
            }
        }
        items.clear();
        for (Map.Entry<String, ResolveInfo> e : found.entrySet()) {
            ResolveInfo ri = e.getValue();
            Item it = new Item();
            it.pkg = e.getKey();
            it.label = String.valueOf(ri.loadLabel(pm));
            Drawable ban = ri.activityInfo.loadBanner(pm);
            if (ban == null) ban = ri.activityInfo.applicationInfo.loadBanner(pm);
            it.banner = ban != null;
            it.art = ban != null ? ban : ri.loadIcon(pm);
            items.put(it.pkg, it);
        }

        stream = read("stream"); utils = read("utils"); hidden = read("hidden");
        stream.retainAll(items.keySet()); utils.retainAll(items.keySet()); hidden.retainAll(items.keySet());
        List<String> hd = Arrays.asList(HIDDEN_DEFAULT), sd = Arrays.asList(STREAM_DEFAULT);
        if (!prefs.getBoolean("migrated_v2", false)) {   // v2 hides com.fel.devopts for existing layouts
            for (String pkg : HIDDEN_DEFAULT) {
                if (stream.remove(pkg) | utils.remove(pkg)) hidden.add(pkg);
            }
            prefs.edit().putBoolean("migrated_v2", true).apply();
        }
        for (String pkg : items.keySet()) {
            if (stream.contains(pkg) || utils.contains(pkg) || hidden.contains(pkg)) continue;
            if (hd.contains(pkg)) hidden.add(pkg);
            else if (sd.contains(pkg)) stream.add(pkg);
            else utils.add(pkg);
        }
        // New streaming apps keep the default order.
        Collections.sort(stream, (a, b) -> {
            int x = sd.indexOf(a), y = sd.indexOf(b);
            if (x < 0 || y < 0) return 0;
            return x - y;
        });
        save();
        fill(gridStream, stream);
        fill(gridUtils, utils);
        if (focusPkg != null) focus(focusPkg);
    }

    void fill(GridLayout g, List<String> pkgs) {
        g.removeAllViews();
        for (String p : pkgs) g.addView(card(items.get(p)));
    }

    void focus(final String pkg) {
        ui.post(() -> {
            View v = gridStream.findViewWithTag(pkg);
            if (v == null) v = gridUtils.findViewWithTag(pkg);
            if (v == null) v = settingsBtn;
            v.requestFocus();
        });
    }

    void menu(final Item it) {
        final String[] opts = {"Move", "Hide", "App info"};
        new AlertDialog.Builder(this).setTitle(it.label).setItems(opts, (d, which) -> {
            switch (which) {
                case 0: startMove(it); return;
                case 1: stream.remove(it.pkg); utils.remove(it.pkg); hidden.add(it.pkg);
                        save(); fill(gridStream, stream); fill(gridUtils, utils);
                        settingsBtn.requestFocus(); return;
                case 2: startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + it.pkg)));
            }
        }).show();
    }

    // ---------------------------------------------------------- move mode

    void startMove(Item it) {
        moving = it.pkg;
        hintView.setText("Moving " + it.label + "   \u2190 \u2191 \u2193 \u2192 move   OK to finish");
        hintView.setVisibility(View.VISIBLE);
        fill(gridStream, stream); fill(gridUtils, utils);
        focus(moving);
    }

    void endMove() {
        if (moving == null) return;
        String m = moving;
        moving = null;
        hintView.setVisibility(View.GONE);
        save(); fill(gridStream, stream); fill(gridUtils, utils);
        focus(m);
    }

    /** One D-pad step of move mode. */
    void moveStep(int key) {
        boolean inS = stream.contains(moving);
        List<String> l = inS ? stream : utils;
        int i = l.indexOf(moving), n = l.size(), col = i % COLS;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (i > 0) { l.remove(i); l.add(i - 1, moving); }
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (i < n - 1) { l.remove(i); l.add(i + 1, moving); }
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (i >= COLS) { l.remove(i); l.add(i - COLS, moving); }
                else if (!inS) {          // top row of Utilities -> last row of Streaming
                    utils.remove(i);
                    int last = stream.isEmpty() ? 0 : ((stream.size() - 1) / COLS) * COLS;
                    stream.add(Math.min(stream.size(), last + col), moving);
                }
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if ((n - 1) / COLS > i / COLS) {   // a row exists below (maybe shorter)
                    l.remove(i); l.add(Math.min(i + COLS, n - 1), moving);
                } else if (inS) {                 // last row of Streaming -> first row of Utilities
                    stream.remove(i);
                    utils.add(Math.min(utils.size(), col), moving);
                }
                break;
        }
        save(); fill(gridStream, stream); fill(gridUtils, utils);
        focus(moving);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (moving != null) {
            int k = e.getKeyCode();
            boolean dpad = k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT
                || k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN;
            boolean done = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                || k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE;
            if (dpad || done) {
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                    if (dpad) moveStep(k); else endMove();
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    void showHidden() {
        if (hidden.isEmpty()) { Toast.makeText(this, "No hidden apps", Toast.LENGTH_SHORT).show(); return; }
        final String[] pk = hidden.toArray(new String[0]);
        String[] names = new String[pk.length];
        for (int i = 0; i < pk.length; i++) names[i] = items.get(pk[i]).label + "  (" + pk[i] + ")";
        new AlertDialog.Builder(this).setTitle("Show app (adds to Utilities)")
            .setItems(names, (d, w) -> {
                hidden.remove(pk[w]); utils.add(pk[w]); save(); refresh(pk[w]);
            }).show();
    }

    // ------------------------------------------------------- wallpapers

    void fetchPictures() {
        if (fetching) return;
        fetching = true;
        new Thread(() -> {
            final boolean ok = Wallpapers.fetch(this);
            ui.post(() -> {
                fetching = false;
                if (ok) prefs.edit().putLong("fetched", System.currentTimeMillis()).apply();
                pics = Wallpapers.list(this);
                if (!pics.isEmpty() && bgBottom.getDrawable() == null) { picIdx = -1; nextPicture(); }
            });
        }).start();
    }

    void nextPicture() {
        if (pics.isEmpty()) return;
        picIdx = (picIdx + 1) % pics.size();
        final File f = pics.get(picIdx);
        final DisplayMetrics dm = getResources().getDisplayMetrics();
        new Thread(() -> {
            final Bitmap bm = Wallpapers.load(f, Math.min(dm.widthPixels, 1920), Math.min(dm.heightPixels, 1080));
            final String cap = Wallpapers.caption(f);
            ui.post(() -> crossfade(bm, cap));
        }).start();
    }

    void crossfade(final Bitmap bm, String caption) {
        if (bm == null) return;
        captionView.setText(caption);
        if (bgBottom.getDrawable() == null) { bgBottom.setImageBitmap(bm); return; }
        bgTop.animate().cancel();
        bgTop.setImageBitmap(bm);
        bgTop.setAlpha(0f);
        bgTop.animate().alpha(1f).setDuration(1500).withEndAction(() -> {
            bgBottom.setImageBitmap(bm);
            bgTop.setAlpha(0f);
        }).start();
    }
}
