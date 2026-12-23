package th.ac.srtc.khaoaroi;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * อัปเดตแอปจากในแอป: อ่าน version.json ของรุ่นล่าสุด ดาวน์โหลดไฟล์ .apk ตรวจความถูกต้อง แล้วให้ Android ติดตั้งทับ
 *
 * ความปลอดภัย: ที่อยู่ไฟล์มาจาก version.json ในหน้า Releases ของโครงการเท่านั้น (หน้าเว็บสั่งที่อยู่อื่นไม่ได้)
 * และติดตั้งเฉพาะไฟล์ที่ sha256 ตรง ชื่อแพ็กเกจเดียวกัน รุ่นใหม่กว่า และเซ็นด้วยกุญแจดอกเดียวกับแอปที่ใช้อยู่
 *
 * แจ้งกลับหน้าเว็บด้วย window.__srtcUpdate(type, data):
 * info | progress | permission | verify | closing | confirm | cancelled | error | resume
 */
final class Updater {

    private static final int MAX_JSON = 64 * 1024;
    private static final long MAX_APK = 200L * 1024 * 1024;

    private final Activity app;
    private final Speaker.Js js;
    private final String action;
    private volatile JSONObject info;
    private volatile boolean busy;
    private volatile boolean stop;
    private BroadcastReceiver receiver;

    Updater(Activity app, Speaker.Js js) {
        this.app = app;
        this.js = js;
        this.action = app.getPackageName() + ".INSTALL_STATUS";
        // ลบไฟล์ติดตั้งที่ค้างจากรอบก่อน (อัปเดตเสร็จแล้ว)
        new Thread(() -> {
            File f = file();
            if (f.exists() && !busy) f.delete();
        }).start();
    }

    private File file() {
        return new File(app.getCacheDir(), "update.apk");
    }

    private void send(String type, String data) {
        js.call("window.__srtcUpdate&&__srtcUpdate(" + JSONObject.quote(type) + "," + JSONObject.quote(data == null ? "" : data) + ")");
    }

    /** รุ่นที่ติดตั้งอยู่ {"code":10,"name":"2.7.0"} */
    String installed() {
        try {
            PackageInfo p = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
            return new JSONObject().put("code", codeOf(p)).put("name", p.versionName).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    private static long codeOf(PackageInfo p) {
        return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
    }

    void check() {
        new Thread(() -> {
            try {
                String feed = app.getString(R.string.update_feed);
                JSONObject j = new JSONObject(text(feed));
                String apk = j.getString("apk");
                if (!apk.startsWith(app.getString(R.string.update_source)) || apk.contains("..")) throw new IOException("source");
                if (!j.getString("sha256").matches("[0-9a-f]{64}") || j.getLong("versionCode") <= 0) throw new IOException("format");
                info = j;
                send("info", j.toString());
                // Android บางรุ่นปิดแอปทันทีที่ผู้ใช้เปิดสิทธิ์ติดตั้ง: เปิดแอปกลับมาแล้วทำต่อให้เลย
                if (wanted() && app.getPackageManager().canRequestPackageInstalls()) {
                    want(false);
                    send("resume", "yes");
                }
            } catch (Exception e) {
                send("error", "check");
            }
        }).start();
    }

    /** ดาวน์โหลดแล้วติดตั้ง (ครั้งแรก Android จะขอให้เปิดสิทธิ์ "ติดตั้งแอปที่ไม่รู้จัก" ให้แอปนี้) */
    void start() {
        if (busy) return;
        JSONObject j = info;
        if (j == null) {
            send("error", "check");
            return;
        }
        if (!app.getPackageManager().canRequestPackageInstalls()) {
            send("permission", "");
            return;
        }
        busy = true;
        stop = false;
        new Thread(() -> {
            File f = file();
            try {
                download(j.getString("apk"), j.getString("sha256"), f);
                send("verify", "");
                verify(f, j.getLong("versionCode"));
                install(f);
            } catch (Cancelled e) {
                f.delete();
                send("cancelled", "");
            } catch (Exception e) {
                f.delete();
                String m = e.getMessage();
                send("error", "checksum".equals(m) || "signature".equals(m) || "space".equals(m) ? m : "download");
            } finally {
                busy = false;
            }
        }).start();
    }

    void cancel() {
        stop = true;
    }

    /** เปิดหน้าตั้งค่าให้สิทธิ์ติดตั้งของแอปนี้โดยตรง */
    void allow() {
        want(true);
        app.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.getPackageName())));
    }

    /** กลับเข้าแอป: ถ้าเพิ่งไปเปิดสิทธิ์มา บอกหน้าเว็บให้ทำต่อ (ถ้าแอปเพิ่งถูกเปิดใหม่ check() จะเป็นคนบอก) */
    void resume() {
        if (info == null || !wanted()) return;
        want(false);
        send("resume", app.getPackageManager().canRequestPackageInstalls() ? "yes" : "no");
    }

    private SharedPreferences prefs() {
        return app.getSharedPreferences("updater", Context.MODE_PRIVATE);
    }

    /** ผู้ใช้กดไปเปิดสิทธิ์เพื่ออัปเดต (จำไว้ 10 นาที) */
    private boolean wanted() {
        long t = System.currentTimeMillis() - prefs().getLong("asked", 0);
        return t >= 0 && t < 10 * 60_000L;
    }

    private void want(boolean yes) {
        if (yes) prefs().edit().putLong("asked", System.currentTimeMillis()).apply();
        else prefs().edit().remove("asked").apply();
    }

    /* ---------- ดาวน์โหลด ---------- */

    private static final class Cancelled extends IOException {
        Cancelled() {
            super("cancelled");
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        // ตามลิงก์ต่อเองทีละขั้น ให้แน่ใจว่าเป็น https ตลอดทาง
        for (int i = 0; i < 6; i++) {
            URL u = new URL(url);
            if (!"https".equals(u.getProtocol())) throw new IOException("https");
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "srtcFood-updater");
            c.setRequestProperty("Cache-Control", "no-cache");
            // ไม่ใช้การเชื่อมต่อเดิมซ้ำ: เปลี่ยนเครือข่ายแล้วการเชื่อมต่อเก่าจะค้างจนหมดเวลา
            c.setRequestProperty("Connection", "close");
            int s = c.getResponseCode();
            if (s >= 300 && s < 400 && c.getHeaderField("Location") != null) {
                url = new URL(u, c.getHeaderField("Location")).toString();
                c.disconnect();
                continue;
            }
            if (s != 200) {
                c.disconnect();
                throw new IOException("http " + s);
            }
            return c;
        }
        throw new IOException("redirects");
    }

    private static String text(String url) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
                if (out.size() > MAX_JSON) throw new IOException("size");
            }
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private void download(String url, String sha256, File to) throws Exception {
        HttpURLConnection c = open(url);
        try {
            long size = c.getContentLengthLong();
            if (size > MAX_APK) throw new IOException("size");
            if (size > 0 && app.getCacheDir().getUsableSpace() < size * 5 / 2) throw new IOException("space");
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long got = 0;
            int shown = -1;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) {
                byte[] b = new byte[64 * 1024];
                int n;
                while ((n = in.read(b)) > 0) {
                    if (stop) throw new Cancelled();
                    out.write(b, 0, n);
                    md.update(b, 0, n);
                    got += n;
                    if (got > MAX_APK) throw new IOException("size");
                    int pct = size > 0 ? (int) (got * 100 / size) : 0;
                    if (pct != shown) {
                        shown = pct;
                        send("progress", String.valueOf(pct));
                    }
                }
            }
            StringBuilder hex = new StringBuilder();
            for (byte x : md.digest()) hex.append(String.format("%02x", x));
            if (!hex.toString().equals(sha256)) throw new IOException("checksum");
        } finally {
            c.disconnect();
        }
    }

    /* ---------- ตรวจและติดตั้ง ---------- */

    @SuppressWarnings("deprecation")
    private static Set<Signature> signers(PackageInfo p) {
        Signature[] s = Build.VERSION.SDK_INT >= 28
                ? (p.signingInfo == null ? null : p.signingInfo.getApkContentsSigners())
                : p.signatures;
        return s == null ? new HashSet<>() : new HashSet<>(Arrays.asList(s));
    }

    @SuppressWarnings("deprecation")
    private void verify(File f, long code) throws Exception {
        PackageManager pm = app.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo mine = pm.getPackageInfo(app.getPackageName(), flags);
        PackageInfo next = pm.getPackageArchiveInfo(f.getPath(), flags);
        if (next == null || !app.getPackageName().equals(next.packageName) || codeOf(next) != code || codeOf(next) <= codeOf(mine)) {
            throw new IOException("checksum");
        }
        Set<Signature> a = signers(mine);
        // บางเครื่องไม่คืนลายเซ็นของไฟล์ที่ยังไม่ติดตั้ง: ปล่อยให้ตัวติดตั้งของ Android ตรวจ (ลายเซ็นไม่ตรงจะติดตั้งทับไม่ได้อยู่แล้ว)
        Set<Signature> b = signers(next);
        if (!b.isEmpty() && !a.equals(b)) throw new IOException("signature");
    }

    private void install(File f) throws Exception {
        PackageInstaller pi = app.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(app.getPackageName());
        p.setSize(f.length());
        // Android 12 ขึ้นไป: แอปที่อัปเดตตัวเองติดตั้งได้เลยโดยไม่มีหน้าต่างถามซ้ำ (ผู้ใช้กดอัปเดตในแอปแล้ว)
        boolean quiet = Build.VERSION.SDK_INT >= 31 && !app.getResources().getBoolean(R.bool.update_ask);
        if (Build.VERSION.SDK_INT >= 31) {
            p.setRequireUserAction(quiet ? PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED
                    : PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        }
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (OutputStream out = s.openWrite("srtcfood", 0, f.length()); InputStream in = new FileInputStream(f)) {
                byte[] b = new byte[128 * 1024];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
                s.fsync(out);
            }
            if (stop) {
                s.abandon();
                throw new Cancelled();
            }
            listen();
            if (quiet) {
                // แอปจะถูกปิดทันทีที่ติดตั้ง บอกผู้ใช้ก่อนให้อ่านทัน จะได้ไม่นึกว่าแอปเด้ง
                send("closing", "");
                Thread.sleep(3200);
            }
            Intent i = new Intent(action).setPackage(app.getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(app, id, i, flags).getIntentSender());
        }
    }

    private void listen() {
        if (receiver != null) return;
        receiver = new BroadcastReceiver() {
            @Override
            @SuppressWarnings("deprecation")
            public void onReceive(Context c, Intent i) {
                int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (ask != null) {
                        send("confirm", "");
                        app.startActivity(ask);
                    }
                } else if (st == PackageInstaller.STATUS_FAILURE_ABORTED) {
                    send("cancelled", "");
                } else if (st != PackageInstaller.STATUS_SUCCESS) {
                    send("error", st == PackageInstaller.STATUS_FAILURE_STORAGE ? "space"
                            : st == PackageInstaller.STATUS_FAILURE_CONFLICT ? "signature" : "install");
                }
            }
        };
        IntentFilter f = new IntentFilter(action);
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
        else app.registerReceiver(receiver, f);
    }

    void close() {
        stop = true;
        if (receiver != null) {
            app.unregisterReceiver(receiver);
            receiver = null;
        }
    }
}
