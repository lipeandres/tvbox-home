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

    /** Apps that refuse to run with USB debugging on: it is off while they are open, back on afterwards. */
    static final String[] NO_ADB_APPS = {"com.directv.dtvlatam"};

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
    ImageView accountIcon;
    TextView usbBtn, updBtn, fixBtn;
    Updater.Release pending;   // newer release found, or null
    boolean updating;
    String moving;   // package currently being moved (move mode), or null
    GridLayout gridStream, gridUtils, gridHidden;
    TextView hiddenBtn, headingHidden;
    boolean hiddenOpen;   // Hidden section visible
    List<String> stream = new ArrayList<>(), utils = new ArrayList<>(), hidden = new ArrayList<>();
    Map<String, Item> items = new HashMap<>();

    List<File> pics = new ArrayList<>();
    int picIdx = -1;
    boolean fetching;

    final Runnable rotate = new Runnable() {
        @Override public void run() { nextPicture(); ui.postDelayed(this, rotateMs); }
    };

    /** Delayed, so a momentary return here while the app is starting does not turn debugging on under it. */
    final Runnable restoreAdb = () -> {
        if (!prefs.getBoolean("adb_restore", false)) return;
        prefs.edit().remove("adb_restore").apply();
        try { setAdb(true); } catch (SecurityException e) { /* grant removed */ }
        refreshUsb();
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
        if (hiddenOpen) toggleHidden();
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
        showAvatar();
        // Not while debugging is waiting to be restored after DGO: both would flip the switch.
        if (Avatar.due(prefs) && !prefs.getBoolean("adb_restore", false)) updateAvatar(false);
        refreshUsb(); refreshUpdate(); refreshDefault();
        if (System.currentTimeMillis() - prefs.getLong("upd_checked", 0) > 6 * 3600 * 1000L) checkUpdate(false);
        pics = Wallpapers.list(this);
        if (picIdx < 0) nextPicture();
        ui.removeCallbacks(rotate);
        ui.postDelayed(rotate, rotateMs);
        ui.removeCallbacks(restoreAdb);
        ui.postDelayed(restoreAdb, 1500);
        long last = prefs.getLong("fetched", 0);
        if (pics.isEmpty() || System.currentTimeMillis() - last > REFETCH_MS) fetchPictures();
    }

    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(rotate); ui.removeCallbacks(restoreAdb); endMove(); }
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
        View account = iconButton(res("ic_account"), () -> openSettings(Settings.ACTION_SYNC_SETTINGS), () -> updateAvatar(true));
        accountIcon = (ImageView) ((FrameLayout) account).getChildAt(0);
        settingsBtn = iconButton(res("ic_settings"), () -> openSettings(Settings.ACTION_SETTINGS), this::launcherMenu);
        head.addView(account);
        head.addView(settingsBtn);
        col.addView(head, new LinearLayout.LayoutParams(-1, -2));

        col.addView(heading("Streaming"));
        gridStream = grid(); col.addView(gridStream);
        col.addView(heading("Utilities"));
        gridUtils = grid(); col.addView(gridUtils);
        headingHidden = heading("Hidden"); headingHidden.setVisibility(View.GONE); col.addView(headingHidden);
        gridHidden = grid(); gridHidden.setVisibility(View.GONE); col.addView(gridHidden);

        sv.addView(col, new FrameLayout.LayoutParams(-1, -2));
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));

        captionView = new TextView(this);
        captionView.setTextColor(0x99FFFFFF); captionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        captionView.setSingleLine(true); captionView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.START);
        cp.leftMargin = p + dp(180); cp.rightMargin = p + dp(420); cp.bottomMargin = dp(14);
        root.addView(captionView, cp);

        // Bottom-right: USB debugging switch and self-update.
        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        fixBtn = pill(() -> HomeFixer.makeDefault(this, this::refreshDefault));
        usbBtn = pill(this::toggleUsb);
        updBtn = pill(this::updateClicked);
        pills.addView(fixBtn); pills.addView(usbBtn); pills.addView(updBtn);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        pl.rightMargin = dp(24); pl.bottomMargin = dp(8);
        root.addView(pills, pl);
        hiddenBtn = pill(this::toggleHidden);
        FrameLayout.LayoutParams hbl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        hbl.leftMargin = p - dp(10); hbl.bottomMargin = dp(8);
        root.addView(hiddenBtn, hbl);
        settingsBtn.setId(View.generateViewId());
        hiddenBtn.setNextFocusUpId(settingsBtn.getId());
        fixBtn.setNextFocusUpId(settingsBtn.getId()); usbBtn.setNextFocusUpId(settingsBtn.getId()); updBtn.setNextFocusUpId(settingsBtn.getId());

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

    void showAvatar() {
        Bitmap photo = Avatar.circle(this, dp(44));
        if (photo == null) return;
        accountIcon.setPadding(0, 0, 0, 0);
        accountIcon.setImageBitmap(photo);
    }

    /** byHand (long-press on the account button) says how it went. */
    void updateAvatar(final boolean byHand) {
        if (byHand) Toast.makeText(this, "Updating account photo\u2026", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final boolean ok = Avatar.refresh(getApplicationContext());
            ui.post(() -> {
                showAvatar();
                refreshUsb();
                if (byHand) Toast.makeText(this, ok ? "Account photo updated" : "Could not get the account photo",
                    Toast.LENGTH_SHORT).show();
            });
        }).start();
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

    TextView pill(final Runnable click) {
        final TextView t = new TextView(this);
        t.setTextColor(Color.WHITE); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setGravity(Gravity.CENTER); t.setSingleLine(true);
        t.setPadding(dp(14), dp(6), dp(14), dp(6));
        t.setFocusable(true); t.setClickable(true);
        final GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(dp(16)); ring.setStroke(dp(2), Color.WHITE);
        t.setOnFocusChangeListener((v, focus) -> {
            v.animate().scaleX(focus ? 1.1f : 1f).scaleY(focus ? 1.1f : 1f).setDuration(120).start();
            v.setForeground(focus ? ring : null);
        });
        t.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(10);
        t.setLayoutParams(lp);
        return t;
    }

    void setPill(TextView t, String text, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color); bg.setCornerRadius(dp(16));
        t.setBackground(bg); t.setText(text);
    }

    void refreshDefault() {
        boolean def = HomeFixer.isDefault(this);
        if (def) HomeFixer.setWanted(this, true);
        setPill(fixBtn, "Not default: fix", 0xCCB3402F);
        fixBtn.setVisibility(def ? View.GONE : View.VISIBLE);
        refreshUsb();
    }

    // ------------------------------------------------------- USB debugging

    boolean usbOn() { return Settings.Global.getInt(getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1; }

    void refreshUsb() {
        boolean on = usbOn();
        setPill(usbBtn, on ? "USB debug: ON" : "USB debug: OFF", on ? 0xCC00838F : 0x99333D47);
    }

    /** Needs WRITE_SECURE_SETTINGS. */
    void setAdb(boolean on) {
        Settings.Global.putInt(getContentResolver(), Settings.Global.ADB_ENABLED, on ? 1 : 0);
        try { Settings.Global.putInt(getContentResolver(), "adb_wifi_enabled", on ? 1 : 0); } catch (Exception e) { /* optional */ }
    }

    void toggleUsb() {
        boolean to = !usbOn();
        prefs.edit().remove("adb_restore").apply();   // a manual choice wins
        try {
            setAdb(to);
            Toast.makeText(this, "USB debugging " + (to ? "ON (DGO will not run)" : "OFF"), Toast.LENGTH_SHORT).show();
        } catch (SecurityException e) {
            Toast.makeText(this, "One-time setup from a computer: adb shell pm grant " + getPackageName()
                + " android.permission.WRITE_SECURE_SETTINGS", Toast.LENGTH_LONG).show();
            openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
        }
        refreshUsb();
    }

    // ------------------------------------------------------------ update

    void refreshUpdate() {
        String v = "v" + Updater.currentName(this);
        if (updating) setPill(updBtn, "Updating\u2026", 0x99333D47);
        else if (pending != null) setPill(updBtn, "Update \u2192 " + pending.name, 0xCC1B6FA8);
        else setPill(updBtn, "Update (" + v + ")", 0x99333D47);
    }

    void checkUpdate(final boolean userAsked) {
        if (updating) return;
        new Thread(() -> {
            final Updater.Release r = Updater.latest();
            ui.post(() -> {
                if (r != null) prefs.edit().putLong("upd_checked", System.currentTimeMillis()).apply();
                pending = (r != null && r.code > Updater.current(this)) ? r : null;
                refreshUpdate();
                if (!userAsked) return;
                if (r == null) Toast.makeText(this, "Cannot reach GitHub", Toast.LENGTH_SHORT).show();
                else if (pending == null) Toast.makeText(this, "Up to date (" + r.name + ")", Toast.LENGTH_SHORT).show();
                else confirmUpdate();
            });
        }).start();
    }

    void updateClicked() {
        if (pending != null) confirmUpdate(); else checkUpdate(true);
    }

    void confirmUpdate() {
        final Updater.Release r = pending;
        new AlertDialog.Builder(this).setTitle("Install " + r.name + "?")
            .setMessage("Current: v" + Updater.currentName(this))
            .setPositiveButton("Install", (d, w) -> startInstall(r))
            .setNegativeButton("Cancel", null).show();
    }

    void startInstall(final Updater.Release r) {
        if (!pm.canRequestPackageInstalls()) {
            Toast.makeText(this, "Allow installs for Home, go back, then press Update again", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        updating = true; refreshUpdate();
        Toast.makeText(this, "Downloading " + r.name + "\u2026", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String err = null;
            try { Updater.install(this, r); } catch (Exception e) { err = String.valueOf(e.getMessage()); }
            final String fe = err;
            ui.post(() -> {
                updating = false; refreshUpdate();
                if (fe != null) Toast.makeText(this, "Update failed: " + fe, Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    void openSettings(String action) {
        try { startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { Toast.makeText(this, "Cannot open settings", Toast.LENGTH_SHORT).show(); }
    }

    /** Long-press on the gear. */
    void launcherMenu() {
        final boolean def = HomeFixer.isDefault(this);
        final String[] opts = {def ? "Switch to Google TV home" : "Make this the default home"};
        new AlertDialog.Builder(this).setTitle("Home").setItems(opts, (d, w) -> {
            if (!def) { HomeFixer.makeDefault(this, this::refreshDefault); return; }
            HomeFixer.setWanted(this, false);
            Toast.makeText(this, "Choose Enable, then Accept, then press Home. To come back, open Custom Home in the app list.",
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
        final Intent start = i;
        if (!Arrays.asList(NO_ADB_APPS).contains(pkg) || !usbOn()) { start(start); return; }
        try {
            setAdb(false);
            prefs.edit().putBoolean("adb_restore", true).apply();
            refreshUsb();
        } catch (SecurityException e) { /* no grant: open it anyway */ }
        ui.postDelayed(() -> start(start), 300);
    }

    void start(Intent i) {
        try { startActivity(i); }
        catch (Exception e) {
            Toast.makeText(this, "Cannot open app", Toast.LENGTH_SHORT).show();
            restoreAdb.run();
        }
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
            if (ban == null) {   // bundled banner for apps that only ship an icon (res/drawable/banner_<pkg with _>)
                int rid = res("banner_" + it.pkg.replace('.', '_'));
                if (rid != 0) ban = getResources().getDrawable(rid, null);
            }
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
            else if (sd.contains(pkg)) insertByDefault(pkg, sd);
            else utils.add(pkg);
        }
        save();
        fillAll();
        if (focusPkg != null) focus(focusPkg);
    }

    void fill(GridLayout g, List<String> pkgs) {
        g.removeAllViews();
        for (String p : pkgs) g.addView(card(items.get(p)));
    }

    /** A new default streaming app goes after the last present app that precedes it in the default order. */
    void insertByDefault(String pkg, List<String> sd) {
        int mine = sd.indexOf(pkg), at = 0;
        for (int i = 0; i < stream.size(); i++) {
            int d = sd.indexOf(stream.get(i));
            if (d >= 0 && d < mine) at = i + 1;
        }
        stream.add(at, pkg);
    }

    void fillAll() {
        fill(gridStream, stream);
        fill(gridUtils, utils);
        if (hiddenOpen) {
            fill(gridHidden, hidden);
            for (int i = 0; i < gridHidden.getChildCount(); i++) gridHidden.getChildAt(i).setAlpha(0.7f);
        }
        setPill(hiddenBtn, "Hidden apps (" + hidden.size() + ")", hiddenOpen ? 0xCC1B6FA8 : 0x99333D47);
    }

    void toggleHidden() {
        hiddenOpen = !hiddenOpen;
        int vis = hiddenOpen ? View.VISIBLE : View.GONE;
        headingHidden.setVisibility(vis); gridHidden.setVisibility(vis);
        if (!hiddenOpen) gridHidden.removeAllViews();
        fillAll();
        if (hiddenOpen) {
            if (hidden.isEmpty()) Toast.makeText(this, "No hidden apps", Toast.LENGTH_SHORT).show();
            else focus(hidden.get(0));
        }
    }

    void focus(final String pkg) {
        ui.post(() -> {
            View v = gridStream.findViewWithTag(pkg);
            if (v == null) v = gridUtils.findViewWithTag(pkg);
            if (v == null) v = gridHidden.findViewWithTag(pkg);
            if (v == null) v = settingsBtn;
            v.requestFocus();
        });
    }

    void menu(final Item it) {
        if (hidden.contains(it.pkg)) {
            new AlertDialog.Builder(this).setTitle(it.label).setItems(new String[]{"Unhide", "App info"}, (d, which) -> {
                if (which == 0) { hidden.remove(it.pkg); utils.add(it.pkg); save(); fillAll(); focus(it.pkg); }
                else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + it.pkg)));
            }).show();
            return;
        }
        final String[] opts = {"Move", "Hide", "App info"};
        new AlertDialog.Builder(this).setTitle(it.label).setItems(opts, (d, which) -> {
            switch (which) {
                case 0: startMove(it); return;
                case 1: stream.remove(it.pkg); utils.remove(it.pkg); hidden.add(it.pkg);
                        save(); fillAll();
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
        fillAll();
        focus(moving);
    }

    void endMove() {
        if (moving == null) return;
        String m = moving;
        moving = null;
        hintView.setVisibility(View.GONE);
        save(); fillAll();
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
        save(); fillAll();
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
