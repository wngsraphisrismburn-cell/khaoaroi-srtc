package th.ac.srtc.khaoaroi;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * หน้าจอเดียวของแอป: WebView ที่เปิดหน้าแอป (assets/www/index.html) ผ่านที่อยู่ https ภายในเครื่อง
 * แอปข้าวอร่อยและแอปร้านค้าใช้ไฟล์นี้ร่วมกัน ต่างกันแค่ไฟล์ในโฟลเดอร์ src/customer และ src/seller
 *
 * สิ่งที่หน้าเว็บเรียกใช้ได้ผ่าน window.SRTCAndroid
 *  - saveFile(name, base64, mime)  บันทึกใบสรุปออเดอร์ (.png) หรือไฟล์ปฏิทิน (.ics) ลงโฟลเดอร์ Download
 *  - openUrl(url)                  เปิดลิงก์ภายนอก (เช่น หน้าสมัครบัญชีบนเว็บไซต์) ด้วยเบราว์เซอร์
 *  - site()                        ที่อยู่เว็บไซต์ข้าวอร่อย (ตั้งใน res/values/strings.xml)
 *  - theme("dark" | "light")       เปลี่ยนสีแถบสถานะและแถบนำทางให้ตรงกับธีมของแอป
 *  - bar("#RRGGBB" | "")           สีพื้นหลังแถบสถานะของหน้าที่เปิดอยู่ (หน้าที่มีหัวสีม่วง) "" = กลับไปใช้สีตามธีม
 *  - sayState/say/hush/sayInstall  เสียงพูดของมิลิน (ดู Speaker.java)
 *  - appVersion/updateCheck/updateStart/updateCancel/updateAllow  อัปเดตแอปจากในแอป (ดู Updater.java)
 * ปุ่มย้อนกลับของเครื่อง: ถามหน้าเว็บก่อนผ่าน window.srtcBack() (เช่น ปิดกล่องคุยที่เปิดอยู่)
 *
 * กล้อง: หน้าสแกน QR ขอกล้องผ่าน getUserMedia แอปให้สิทธิ์เฉพาะหน้าของแอปเอง (ขอสิทธิ์ CAMERA จากผู้ใช้ก่อนครั้งแรก)
 */
public class MainActivity extends Activity {

    /** โดเมนที่ Android สงวนไว้สำหรับเปิดไฟล์ในแอปผ่าน https */
    static final String ASSET_HOST = "appassets.androidplatform.net";
    private static final int PICK_FILE = 7001;
    private static final int CAMERA_REQ = 7002;

    private FrameLayout root;
    private WebView web;
    /** พื้นหลังใต้แถบสถานะ (สูงเท่าแถบ) ให้หน้าเว็บกำหนดสีได้ */
    private View statusBg;
    private int barColor = 0;
    private boolean barSet = false;
    private ValueCallback<Uri[]> fileCallback;
    /** คำขอใช้กล้องจากหน้าเว็บที่รอผู้ใช้ตอบสิทธิ์ CAMERA */
    private PermissionRequest pendingCamera;
    private boolean lightTheme = false;
    private String appHost;
    private Speaker speaker;
    private Updater updater;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String start = getString(R.string.start_url);
        appHost = Uri.parse(start).getHost();
        lightTheme = getResources().getBoolean(R.bool.start_light);

        root = new FrameLayout(this);
        web = new WebView(this);
        root.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        statusBg = new View(this);
        root.addView(statusBg, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 0, Gravity.TOP));
        setContentView(root);
        edgeToEdge();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setUserAgentString(s.getUserAgentString() + " KhaoAroiApp/2.0");
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        speaker = new Speaker(this, this::js);
        updater = new Updater(this, this::js);
        // ตรวจหน้าเว็บด้วยเครื่องมือของ Chrome ได้เฉพาะไฟล์ที่สร้างไว้ทดสอบ (debug) เท่านั้น
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true);
        // ปุ่มเพิ่มลดเสียงของเครื่องปรับเสียงมิลินและเสียงในแอป
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        web.addJavascriptInterface(new Bridge(), "SRTCAndroid");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());

        if (state == null || web.restoreState(state) == null) {
            web.loadUrl(start);
        }
    }

    /* ---------- เต็มจอ: วาดใต้แถบสถานะ แล้วเว้นระยะเท่าความสูงของแถบเอง ---------- */
    private void edgeToEdge() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            w.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                fitBars(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            }
            fitBars(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        applyBars();
    }

    /** เว้นขอบให้แถบระบบ: ด้านบนเป็นแถบสีของ statusBg ส่วนหน้าเว็บเริ่มใต้แถบสถานะ */
    private void fitBars(int left, int top, int right, int bottom) {
        root.setPadding(left, 0, right, bottom);
        FrameLayout.LayoutParams wp = (FrameLayout.LayoutParams) web.getLayoutParams();
        if (wp.topMargin != top) {
            wp.topMargin = top;
            web.setLayoutParams(wp);
        }
        FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) statusBg.getLayoutParams();
        if (sp.height != top) {
            sp.height = top;
            statusBg.setLayoutParams(sp);
        }
    }

    /** สีพื้นหลังหลังแถบระบบ และสีไอคอนบนแถบ ให้ตรงกับธีมมืดหรือสว่างของแอป (แถบสถานะใช้สีที่หน้าเว็บขอ ถ้ามี) */
    private void applyBars() {
        // หน้าเว็บอาจเรียกมาหลังหน้าจอนี้ถูกปิดไปแล้ว (เช่น ผู้ใช้เปลี่ยนขนาดตัวอักษรของเครื่องแล้ว Android สร้างหน้าจอใหม่)
        if (web == null) return;
        int bg = getColor(lightTheme ? R.color.app_bg_light : R.color.app_bg);
        root.setBackgroundColor(bg);
        web.setBackgroundColor(bg);
        int top = barSet ? barColor : bg;
        statusBg.setBackgroundColor(top);
        boolean darkStatusIcons = barSet ? isLight(barColor) : lightTheme;
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                int value = (darkStatusIcons ? WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS : 0)
                        | (lightTheme ? WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0);
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(value, mask);
            }
        } else {
            View d = w.getDecorView();
            int f = d.getSystemUiVisibility();
            f = darkStatusIcons ? (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            f = lightTheme ? (f | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : (f & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            d.setSystemUiVisibility(f);
        }
    }

    /** สีสว่างพอที่ต้องใช้ไอคอนสีเข้มบนแถบสถานะหรือไม่ */
    private static boolean isLight(int c) {
        double y = 0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c);
        return y > 160;
    }

    /* ---------- สะพานให้หน้าเว็บเรียกใช้ ---------- */
    private class Bridge {
        @JavascriptInterface
        public boolean saveFile(String name, String base64, String mime) {
            return MainActivity.this.saveFile(name, base64, mime);
        }

        @JavascriptInterface
        public void openUrl(String url) {
            runOnUiThread(() -> openExternal(Uri.parse(url)));
        }

        @JavascriptInterface
        public String site() {
            return getString(R.string.site_url);
        }

        @JavascriptInterface
        public void theme(String t) {
            runOnUiThread(() -> {
                lightTheme = "light".equals(t);
                applyBars();
            });
        }

        @JavascriptInterface
        public void bar(String color) {
            runOnUiThread(() -> {
                int parsed = 0;
                boolean set = false;
                if (color != null && color.matches("#[0-9a-fA-F]{6}")) {
                    parsed = Color.parseColor(color);
                    set = true;
                }
                barSet = set;
                barColor = parsed;
                applyBars();
            });
        }

        @JavascriptInterface
        public String sayState() {
            return speaker.state();
        }

        @JavascriptInterface
        public boolean say(String id, String text, float rate, float pitch, float volume) {
            return speaker.say(id, text, rate, pitch, volume);
        }

        @JavascriptInterface
        public void hush() {
            speaker.hush();
        }

        @JavascriptInterface
        public void sayInstall() {
            runOnUiThread(() -> speaker.install());
        }

        @JavascriptInterface
        public String appVersion() {
            return updater.installed();
        }

        @JavascriptInterface
        public void updateCheck() {
            updater.check();
        }

        @JavascriptInterface
        public void updateStart() {
            updater.start();
        }

        @JavascriptInterface
        public void updateCancel() {
            updater.cancel();
        }

        @JavascriptInterface
        public void updateAllow() {
            runOnUiThread(() -> updater.allow());
        }
    }

    /** เรียกฟังก์ชันในหน้าเว็บของแอปเอง */
    private void js(String code) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(code, null);
        });
    }

    private boolean saveFile(String name, String base64, String mime) {
        try {
            byte[] data = Base64.decode(base64, Base64.DEFAULT);
            String safe = (name == null || name.trim().isEmpty() ? "khaoaroi-file" : name.trim())
                    .replaceAll("[\\\\/:*?\"<>|]", "_");
            String type = (mime == null || mime.isEmpty()) ? mimeOf(safe) : mime;
            String where;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, safe);
                v.put(MediaStore.MediaColumns.MIME_TYPE, type);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/KhaoAroi");
                ContentResolver cr = getContentResolver();
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return false;
                try (OutputStream out = cr.openOutputStream(uri)) {
                    if (out == null) return false;
                    out.write(data);
                }
                where = "Download/KhaoAroi";
            } else {
                File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if (dir == null) dir = getFilesDir();
                if (!dir.exists() && !dir.mkdirs()) return false;
                File f = new File(dir, safe);
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(data);
                }
                where = dir.getAbsolutePath();
            }
            final String msg = "บันทึก " + safe + " แล้ว (" + where + ")";
            runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void openExternal(Uri uri) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, uri);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "ไม่พบแอปที่เปิดลิงก์นี้ได้", Toast.LENGTH_SHORT).show();
        }
    }

    /* ---------- เปิดไฟล์ในแอปผ่าน https://appassets.androidplatform.net/ ---------- */
    private WebResourceResponse asset(Uri uri) {
        String path = uri.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) path = "/www/index.html";
        if (path.endsWith("/")) path = path + "index.html";
        String file = path.substring(1);
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-cache");
        try {
            InputStream in = getAssets().open(file);
            return new WebResourceResponse(mimeOf(file), "utf-8", 200, "OK", headers, in);
        } catch (IOException e) {
            // หน้าในแอปแบบ Angular (เช่น /www/shops) ไม่มีไฟล์จริง ให้เปิด index.html แล้วแอปจะไปหน้านั้นเอง
            String last = file.substring(file.lastIndexOf('/') + 1);
            if (file.startsWith("www/") && !last.contains(".")) {
                try {
                    return new WebResourceResponse("text/html", "utf-8", 200, "OK", headers,
                            getAssets().open("www/index.html"));
                } catch (IOException ignored) {
                    // ตกไปตอบ 404 ด้านล่าง
                }
            }
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers,
                    new ByteArrayInputStream(new byte[0]));
        }
    }

    private static String mimeOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html";
        if (n.endsWith(".js")) return "text/javascript";
        if (n.endsWith(".css")) return "text/css";
        if (n.endsWith(".json")) return "application/json";
        if (n.endsWith(".webmanifest")) return "application/manifest+json";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".woff2")) return "font/woff2";
        if (n.endsWith(".ics")) return "text/calendar";
        if (n.endsWith(".csv")) return "text/csv";
        if (n.endsWith(".pdf")) return "application/pdf";
        return "application/octet-stream";
    }

    private class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri u = request.getUrl();
            if (ASSET_HOST.equals(u.getHost())) return asset(u);
            return null;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri u = request.getUrl();
            String host = u.getHost();
            if (host != null && (host.equals(ASSET_HOST) || host.equals(appHost))) return false;
            openExternal(u);
            return true;
        }
    }

    /** หน้าเว็บของแอปเอง (ไฟล์ในเครื่อง หรือเว็บไซต์ที่ตั้งเป็น start_url) */
    private boolean ownOrigin(Uri origin) {
        String host = origin == null ? null : origin.getHost();
        return host != null && (host.equals(ASSET_HOST) || host.equals(appHost));
    }

    /* ---------- เลือกรูปสลิปจากเครื่อง + กล้องของตัวสแกน QR ---------- */
    private class Chrome extends WebChromeClient {
        @Override
        public void onPermissionRequest(PermissionRequest request) {
            runOnUiThread(() -> {
                boolean video = false;
                boolean other = false;
                for (String r : request.getResources()) {
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) video = true;
                    else other = true;
                }
                // ให้เฉพาะกล้อง และเฉพาะหน้าของแอปเอง (ไม่ให้ไมโครโฟนหรือหน้าเว็บอื่น)
                if (!video || other || !ownOrigin(request.getOrigin())) {
                    request.deny();
                    return;
                }
                if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    request.grant(new String[] { PermissionRequest.RESOURCE_VIDEO_CAPTURE });
                    return;
                }
                if (pendingCamera != null) pendingCamera.deny();
                pendingCamera = request;
                requestPermissions(new String[] { Manifest.permission.CAMERA }, CAMERA_REQ);
            });
        }

        @Override
        public void onPermissionRequestCanceled(PermissionRequest request) {
            if (pendingCamera == request) pendingCamera = null;
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            Intent pick = null;
            try {
                pick = params.createIntent();
            } catch (Exception ignored) {
                // ใช้ตัวเลือกไฟล์ทั่วไปแทน
            }
            if (pick == null) {
                pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.setType("image/*");
                pick.addCategory(Intent.CATEGORY_OPENABLE);
            }
            try {
                startActivityForResult(Intent.createChooser(pick, "เลือกรูปสลิป"), PICK_FILE);
                return true;
            } catch (ActivityNotFoundException e) {
                fileCallback = null;
                return false;
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == PICK_FILE) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            }
            fileCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == CAMERA_REQ) {
            PermissionRequest req = pendingCamera;
            pendingCamera = null;
            if (req != null) {
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    req.grant(new String[] { PermissionRequest.RESOURCE_VIDEO_CAPTURE });
                } else {
                    req.deny();
                }
            }
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    public void onBackPressed() {
        if (web == null) {
            super.onBackPressed();
            return;
        }
        web.evaluateJavascript("(function(){try{return !!(window.srtcBack&&window.srtcBack())}catch(e){return false}})()", used -> {
            if ("true".equals(used) || web == null) return;
            if (web.canGoBack()) web.goBack();
            else leave();
        });
    }

    private void leave() {
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        speaker.resume();
        updater.resume();
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        speaker.hush();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    @Override
    protected void onDestroy() {
        speaker.destroy();
        updater.close();
        if (web != null) {
            root.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
