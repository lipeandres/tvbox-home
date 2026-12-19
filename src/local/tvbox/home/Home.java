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
        "com.android.gallery3d", "com.example.hlauncher"};

    static class Item { String pkg; String label; Drawable art; boolean banner; }

    final Handler ui = new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    PackageManager pm;
    float dens;
    int cardW, cardH;
    long rotateMs = ROTATE_MS;

    ImageView bgBottom, bgTop;
    TextView captionView, hiddenBtn;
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

    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(rotate); }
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
        date.setPadding(dp(16), 0, 0, dp(6));
        head.addView(clock);
        head.addView(date);
        col.addView(head);

        col.addView(heading("Streaming"));
        gridStream = grid(); col.addView(gridStream);
        col.addView(heading("Utilities"));
        gridUtils = grid(); col.addView(gridUtils);

        hiddenBtn = new TextView(this);
        hiddenBtn.setTextColor(0x99FFFFFF); hiddenBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hiddenBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        hiddenBtn.setFocusable(true); hiddenBtn.setClickable(true);
        hiddenBtn.setOnClickListener(v -> showHidden());
        hiddenBtn.setOnFocusChangeListener((v, f) -> hiddenBtn.setTextColor(f ? Color.WHITE : 0x99FFFFFF));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, -2);
        hp.topMargin = dp(6);
        col.addView(hiddenBtn, hp);

        sv.addView(col, new FrameLayout.LayoutParams(-1, -2));
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));

        captionView = new TextView(this);
        captionView.setTextColor(0x99FFFFFF); captionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        captionView.setSingleLine(true); captionView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.START);
        cp.leftMargin = p; cp.rightMargin = p; cp.bottomMargin = dp(14);
        root.addView(captionView, cp);

        setContentView(root);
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
        ring.setStroke(dp(2), Color.WHITE); ring.setCornerRadius(dp(8));
        f.setOnFocusChangeListener((v, focus) -> {
            v.animate().scaleX(focus ? 1.1f : 1f).scaleY(focus ? 1.1f : 1f).setDuration(120).start();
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
        hiddenBtn.setText("Hidden apps (" + hidden.size() + ")");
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
            if (v == null) v = hiddenBtn;
            v.requestFocus();
        });
    }

    void menu(final Item it) {
        final boolean inStream = stream.contains(it.pkg);
        final List<String> list = inStream ? stream : utils;
        final String[] opts = {inStream ? "Move to Utilities" : "Move to Streaming",
            "Move earlier", "Move later", "Hide", "App info"};
        new AlertDialog.Builder(this).setTitle(it.label).setItems(opts, (d, which) -> {
            int i = list.indexOf(it.pkg);
            switch (which) {
                case 0: list.remove(it.pkg); (inStream ? utils : stream).add(it.pkg); break;
                case 1: if (i > 0) Collections.swap(list, i, i - 1); break;
                case 2: if (i < list.size() - 1) Collections.swap(list, i, i + 1); break;
                case 3: list.remove(it.pkg); hidden.add(it.pkg); break;
                case 4: startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + it.pkg))); return;
            }
            save(); fill(gridStream, stream); fill(gridUtils, utils);
            hiddenBtn.setText("Hidden apps (" + hidden.size() + ")");
            focus(it.pkg);
        }).show();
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
