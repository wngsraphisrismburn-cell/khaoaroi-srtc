package th.ac.srtc.khaoaroi;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * เสียงพูดของมิลิน: ใช้เครื่องอ่านข้อความ (TextToSpeech) ที่มีในมือถืออยู่แล้ว เลือกเสียงผู้หญิงไทยก่อน
 * WebView ไม่มีคำสั่งพูดของเบราว์เซอร์ หน้าเว็บจึงเรียกผ่าน SRTCAndroid.say
 * แจ้งกลับหน้าเว็บด้วย window.__srtcSay(type, id, a, b): start | range | done | error | state
 */
final class Speaker implements TextToSpeech.OnInitListener {

    interface Js {
        void call(String code);
    }

    private static final Locale THAI = new Locale("th", "TH");
    private static final String GOOGLE = "com.google.android.tts";

    private final Activity app;
    private final Js js;
    private TextToSpeech tts;
    /** loading | ready | nothai | none */
    private volatile String state = "";
    /** เครื่องอ่านที่ยังไม่ได้ลอง (เครื่องหลักของมือถืออาจไม่มีภาษาไทย แต่อีกตัวมี) */
    private List<String> others;
    /** หน้าจอถูกปิดแล้ว ห้ามเปิดเครื่องอ่านใหม่ */
    private boolean dead;

    Speaker(Activity app, Js js) {
        this.app = app;
        this.js = js;
    }

    /** สถานะเสียงไทย เริ่มเตรียมเครื่องอ่านเมื่อถูกถามครั้งแรก */
    String state() {
        if (state.isEmpty()) {
            state = "loading";
            app.runOnUiThread(() -> open(null));
        }
        return state;
    }

    private void open(String engine) {
        close();
        if (dead) return;
        try {
            tts = engine == null ? new TextToSpeech(app, this) : new TextToSpeech(app, this, engine);
        } catch (RuntimeException e) {
            finish("none");
        }
    }

    @Override
    public void onInit(int status) {
        app.runOnUiThread(() -> {
            if (tts == null) return;
            if (status == TextToSpeech.SUCCESS && useThai()) {
                finish("ready");
                return;
            }
            if (others == null) {
                others = new ArrayList<>();
                try {
                    String main = tts.getDefaultEngine();
                    for (TextToSpeech.EngineInfo e : tts.getEngines()) {
                        if (e.name.equals(main)) continue;
                        if (GOOGLE.equals(e.name)) others.add(0, e.name);
                        else others.add(e.name);
                    }
                } catch (RuntimeException ignored) {
                    // ไม่มีรายชื่อเครื่องอ่านให้ลองต่อ
                }
            }
            if (!others.isEmpty()) open(others.remove(0));
            else finish(status == TextToSpeech.SUCCESS ? "nothai" : "none");
        });
    }

    /** ให้เครื่องอ่านโหลดเสียงไทยไว้ก่อน (เขียนลงไฟล์ ไม่มีเสียงออก) ประโยคแรกจะได้ไม่ต้องรอนาน */
    private void warm() {
        try {
            tts.synthesizeToFile("สวัสดีค่ะ", new Bundle(), new File(app.getCacheDir(), "voice-warm.wav"), "warm");
        } catch (RuntimeException ignored) {
            // เตรียมล่วงหน้าไม่ได้ ก็พูดได้ตามปกติ
        }
    }

    private void finish(String s) {
        if ("ready".equals(s)) warm();
        state = s;
        others = null;
        js.call("window.__srtcSay&&__srtcSay('state','',0,0)");
    }

    /** ตั้งเสียงไทย คืน false เมื่อเครื่องอ่านนี้พูดไทยไม่ได้หรือยังไม่ได้ดาวน์โหลดเสียง */
    private boolean useThai() {
        try {
            if (tts.isLanguageAvailable(THAI) < TextToSpeech.LANG_AVAILABLE) return false;
            tts.setLanguage(THAI);
            Voice best = null;
            int top = Integer.MIN_VALUE;
            Set<Voice> all = tts.getVoices();
            if (all != null) {
                for (Voice v : all) {
                    if (v == null || v.getLocale() == null || !"th".equals(v.getLocale().getLanguage().replace("tha", "th"))) continue;
                    if (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                    int s = score(v);
                    if (s > top) {
                        top = s;
                        best = v;
                    }
                }
            }
            if (best != null) tts.setVoice(best);
            tts.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            tts.setOnUtteranceProgressListener(new Progress());
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** เสียงผู้หญิงก่อน เสียงที่อยู่ในเครื่องก่อน (ไม่ต้องใช้เน็ตและไม่ส่งข้อความออกไป) */
    private static int score(Voice v) {
        String n = v.getName().toLowerCase(Locale.ROOT);
        int s = v.getQuality() / 100;
        if (n.contains("female") || n.contains("smtf") || n.contains("-mol-")) s += 20;
        else if (n.contains("male") || n.contains("smtm")) s -= 20;
        if (!v.isNetworkConnectionRequired()) s += 12;
        return s;
    }

    boolean say(String id, String text, float rate, float pitch, float volume) {
        TextToSpeech t = tts;
        if (t == null || !"ready".equals(state) || text == null || text.isEmpty()) return false;
        try {
            t.setSpeechRate(clamp(rate, 0.4f, 2f));
            t.setPitch(clamp(pitch, 0.5f, 2f));
            Bundle b = new Bundle();
            b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, clamp(volume, 0f, 1f));
            return t.speak(text, TextToSpeech.QUEUE_ADD, b, id) == TextToSpeech.SUCCESS;
        } catch (RuntimeException e) {
            return false;
        }
    }

    void hush() {
        try {
            if (tts != null) tts.stop();
        } catch (RuntimeException ignored) {
            // หยุดไปแล้ว
        }
    }

    /** เปิดหน้าดาวน์โหลดเสียงภาษาไทยของเครื่อง */
    void install() {
        Intent data = new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA);
        Intent settings = new Intent("com.android.settings.TTS_SETTINGS");
        Intent store = new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + GOOGLE));
        for (Intent i : "none".equals(state) ? new Intent[] { store, settings } : new Intent[] { data, settings, store }) {
            try {
                app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                // กลับมาที่แอปแล้วลองตรวจเสียงใหม่
                state = "";
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {
                // ลองหน้าถัดไป
            }
        }
    }

    /** กลับเข้าแอป: ถ้าเพิ่งไปติดตั้งเสียงมา ให้ตรวจใหม่ */
    void resume() {
        if (tts != null && state.isEmpty()) state();
    }

    void destroy() {
        dead = true;
        close();
    }

    private void close() {
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (RuntimeException ignored) {
                // ปิดไปแล้ว
            }
            tts = null;
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Float.isNaN(v) ? 1f : Math.max(lo, Math.min(hi, v));
    }

    private void send(String type, String id, int a, int b) {
        String safe = id == null ? "" : id.replaceAll("[^a-zA-Z0-9_-]", "");
        js.call("window.__srtcSay&&__srtcSay('" + type + "','" + safe + "'," + a + "," + b + ")");
    }

    private final class Progress extends UtteranceProgressListener {
        @Override
        public void onStart(String id) {
            send("start", id, 0, 0);
        }

        @Override
        public void onRangeStart(String id, int start, int end, int frame) {
            send("range", id, start, end);
        }

        @Override
        public void onDone(String id) {
            send("done", id, 0, 0);
        }

        @Override
        public void onStop(String id, boolean interrupted) {
            send("done", id, 0, 0);
        }

        @Override
        @Deprecated
        public void onError(String id) {
            send("error", id, 0, 0);
        }

        @Override
        public void onError(String id, int code) {
            send("error", id, code, 0);
        }
    }
}
