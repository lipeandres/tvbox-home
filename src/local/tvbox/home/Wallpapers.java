package local.tvbox.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;

/** Bing "photo of the day" archive: last 8 images cached as files/yyyymmdd.jpg (+ .txt caption). */
class Wallpapers {
    static final int KEEP = 8;

    static File dir(Context c) { File d = new File(c.getFilesDir(), "bing"); d.mkdirs(); return d; }

    /** Newest first. */
    static List<File> list(Context c) {
        File[] fs = dir(c).listFiles((d, n) -> n.endsWith(".jpg"));
        List<File> out = new ArrayList<>();
        if (fs != null) out.addAll(Arrays.asList(fs));
        Collections.sort(out, (a, b) -> b.getName().compareTo(a.getName()));
        return out;
    }

    static String caption(File jpg) {
        try (BufferedReader r = new BufferedReader(new FileReader(new File(jpg.getPath() + ".txt")))) {
            return r.readLine();
        } catch (IOException e) { return ""; }
    }

    /** Blocking; call off the main thread. Returns true if the archive was reached. */
    static boolean fetch(Context c) {
        try {
            String json = readUrl("https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=" + KEEP + "&mkt=en-US");
            JSONArray imgs = new JSONObject(json).getJSONArray("images");
            File d = dir(c);
            for (int i = 0; i < imgs.length(); i++) {
                JSONObject o = imgs.getJSONObject(i);
                File jpg = new File(d, o.getString("startdate") + ".jpg");
                if (jpg.exists()) continue;
                File tmp = new File(d, "tmp.part");
                download("https://www.bing.com" + o.getString("url"), tmp);
                if (!tmp.renameTo(jpg)) continue;
                try (FileWriter w = new FileWriter(new File(jpg.getPath() + ".txt"))) { w.write(o.optString("copyright", "")); }
            }
            List<File> all = list(c);
            for (int i = KEEP; i < all.size(); i++) { all.get(i).delete(); new File(all.get(i).getPath() + ".txt").delete(); }
            return true;
        } catch (Exception e) { return false; }
    }

    /** Decode at most w x h, RGB_565 to keep memory low. */
    static Bitmap load(File f, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int s = 1;
        while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= h) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    private static String readUrl(String u) throws IOException {
        HttpURLConnection c = open(u);
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream b = new ByteArrayOutputStream()) {
            copy(in, b); return b.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    private static void download(String u, File to) throws IOException {
        HttpURLConnection c = open(u);
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) { copy(in, out); }
        finally { c.disconnect(); }
    }

    private static HttpURLConnection open(String u) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(10000); c.setReadTimeout(20000);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        return c;
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[16384]; int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
    }
}
