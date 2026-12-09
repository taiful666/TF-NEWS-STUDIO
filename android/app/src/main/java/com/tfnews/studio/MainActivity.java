package com.tfnews.studio;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContentValues;
import android.content.MutableContextWrapper;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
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
import android.widget.Toast;

import androidx.webkit.WebViewAssetLoader;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.ByteArrayOutputStream;
import org.json.JSONObject;

public class MainActivity extends Activity {

    private static final String HOME = "https://appassets.androidplatform.net/assets/www/index.html";
    private static final int REQ_FILE = 11;
    private static final int REQ_MIC = 12;
    private static final int REQ_BROWSE = 13;

    /* The page lives in ONE WebView for the whole app process. While a video is being made the
       WebView is kept alive even when this screen is closed (back button, swiped away from recents):
       the export service keeps the process running, and opening the app again shows the same page. */
    private static WebView sWeb;
    private static MutableContextWrapper sCtx;
    static volatile MainActivity cur;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private WebView web;
    /* a dark "opening…" screen over the page while it loads, instead of a long blank white screen */
    private View splash;
    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest pendingPermission;

    private static File tmpFile;
    private static FileOutputStream tmpOut;
    private static String tmpName = "file";
    static String tmpMime = "application/octet-stream";
    static Uri lastUri;
    static Uri lastThumbUri;

    static boolean exportRunning() {
        return TFEncoder.busy() || TFWorkService.inst != null;
    }

    private static void ui(Runnable r) { MAIN.post(r); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        cur = this;
        app = getApplicationContext();
        final boolean reuse = sWeb != null;
        if (reuse) {
            // the page kept working (a video was being made) while this screen was closed: show it again
            sCtx.setBaseContext(this);
            try {
                android.view.ViewGroup p = (android.view.ViewGroup) sWeb.getParent();
                if (p != null) p.removeView(sWeb);
            } catch (Exception e) { }
            web = sWeb;
        } else {
            sCtx = new MutableContextWrapper(this);
            web = sWeb = new WebView(sCtx);
        }
        web.setBackgroundColor(0xFFFAF8F4);
        try {
            // keep the page alive while Gemini (or another app) is in front, so coming back is instant
            web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        } catch (Exception e) { }
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.addView(web, new android.widget.FrameLayout.LayoutParams(-1, -1));
        if (!reuse) {
            splash = makeSplash();
            root.addView(splash, new android.widget.FrameLayout.LayoutParams(-1, -1));
            root.postDelayed(this::hideSplash, 20000);   // never stay on it for ever
        }
        setContentView(root);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(getApplicationContext()))
                .build();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setTextZoom(100);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);

        if (!reuse) web.addJavascriptInterface(new Bridge(), "Android");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                // the page is drawn: let it paint once more, then fade the opening screen away
                view.postDelayed(MainActivity.this::hideSplash, 350);
            }

            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                // the phone closed the page in the background: rebuild it instead of crashing (work is saved in the app)
                try { TFEncoder.cancel(); } catch (Throwable e) { }
                try { TFWorkService s2 = TFWorkService.inst; if (s2 != null) s2.finish(false, "", ""); } catch (Throwable e) { }
                try {
                    if (sWeb != null) {
                        android.view.ViewGroup p = (android.view.ViewGroup) sWeb.getParent();
                        if (p != null) p.removeView(sWeb);
                        sWeb.destroy();
                    }
                } catch (Exception e) { }
                sWeb = null;
                web = null;
                if (cur == MainActivity.this) recreate();
                return true;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception e) {
                    toast("লিংক খোলা যায়নি");
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> {
                    boolean wantsMic = false;
                    for (String r : request.getResources()) {
                        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) wantsMic = true;
                    }
                    if (!wantsMic) {
                        request.deny();
                        return;
                    }
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                    } else {
                        pendingPermission = request;
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                    }
                });
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                ArrayList<String> types = new ArrayList<>();
                boolean any = false;
                String[] accept = params.getAcceptTypes();
                if (accept != null) {
                    for (String a : accept) {
                        if (a == null) continue;
                        for (String t : a.split(",")) {
                            t = t.trim();
                            if (t.isEmpty()) continue;
                            if (t.startsWith(".")) {
                                any = true;
                                continue;
                            }
                            types.add(t);
                        }
                    }
                }
                if (any || types.isEmpty()) {
                    i.setType("*/*");
                } else if (types.size() == 1) {
                    i.setType(types.get(0));
                } else {
                    i.setType("*/*");
                    i.putExtra(Intent.EXTRA_MIME_TYPES, types.toArray(new String[0]));
                }
                if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                }
                try {
                    startActivityForResult(Intent.createChooser(i, "ফাইল বেছে নিন"), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        if (!reuse && (savedInstanceState == null || web.restoreState(savedInstanceState) == null)) {
            web.loadUrl(HOME);
        }
        if (reuse) web.evaluateJavascript("window.tfAppBack && window.tfAppBack()", null);

        // auto-update: background check every 6 hours + a check now
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 14);
        }
        Updater.schedule(this);
        boolean fromNotif = getIntent() != null && getIntent().getBooleanExtra("doUpdate", false);
        web.postDelayed(() -> Updater.checkInApp(MainActivity.this, false, fromNotif), 2500);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.getBooleanExtra("doUpdate", false)) {
            Updater.checkInApp(this, false, true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        TFKeepService.stop(this);
        if (web != null) {
            try { web.onResume(); web.resumeTimers(); } catch (Throwable e) { }
        }
        Updater.resumePending(this);
        /* the app often stays open in the background; check for a new version when it comes back too */
        if (web != null) web.postDelayed(() -> Updater.checkOnResume(MainActivity.this), 3000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        // going to Gemini / another app: keep this app (and its page) alive, so coming back is instant
        if (!isFinishing() && !isChangingConfigurations() && !exportRunning()) TFKeepService.start(getApplicationContext());
    }

    private View makeSplash() {
        android.widget.LinearLayout l = new android.widget.LinearLayout(this);
        l.setOrientation(android.widget.LinearLayout.VERTICAL);
        l.setGravity(android.view.Gravity.CENTER);
        l.setBackgroundColor(0xFF0B0E1A);
        l.setClickable(true);
        android.widget.TextView t = new android.widget.TextView(this);
        t.setText("TF News Studio");
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(24);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        l.addView(t);
        android.widget.ProgressBar pb = new android.widget.ProgressBar(this);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = (int) (24 * getResources().getDisplayMetrics().density);
        l.addView(pb, lp);
        android.widget.TextView t2 = new android.widget.TextView(this);
        t2.setText("খোলা হচ্ছে… আপনার কাজ সেভ করা আছে");
        t2.setTextColor(0xFFB8BCC8);
        t2.setTextSize(15);
        android.widget.LinearLayout.LayoutParams lp2 = new android.widget.LinearLayout.LayoutParams(-2, -2);
        lp2.topMargin = lp.topMargin;
        l.addView(t2, lp2);
        return l;
    }

    private void hideSplash() {
        final View v = splash;
        if (v == null) return;
        splash = null;
        v.animate().alpha(0f).setDuration(200).withEndAction(() -> {
            try { ((android.view.ViewGroup) v.getParent()).removeView(v); } catch (Throwable e) { }
        }).start();
    }

    @Override
    protected void onDestroy() {
        if (cur == this) cur = null;
        if (sWeb != null && sWeb == web) {
            try {
                android.view.ViewGroup p = (android.view.ViewGroup) sWeb.getParent();
                if (p != null) p.removeView(sWeb);
            } catch (Exception e) { }
            if (exportRunning() || isChangingConfigurations() || !isFinishing()) {
                // a video is being made, or Android only closed the screen (the user did not leave the app):
                // keep the page running without a screen, so opening the app again is instant (no reload)
                try { sCtx.setBaseContext(getApplicationContext()); } catch (Exception e) { }
            } else {
                try { sWeb.destroy(); } catch (Exception e) { }
                sWeb = null;
                sCtx = null;
            }
        }
        web = null;
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_BROWSE) {
            if (web != null && resultCode == RESULT_OK && data != null && data.getStringExtra("basket") != null) {
                final String list = data.getStringExtra("basket");
                final boolean make = data.getBooleanExtra("make", false);
                web.evaluateJavascript("window.tfBasketBack && window.tfBasketBack(" + JSONObject.quote(list) + "," + make + ")", null);
            }
            return;
        }
        if (requestCode != REQ_FILE || fileCallback == null) return;
        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                result = new Uri[n];
                for (int k = 0; k < n; k++) result[k] = data.getClipData().getItemAt(k).getUri();
            } else if (data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
        }
        fileCallback.onReceiveValue(result);
        fileCallback = null;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC && pendingPermission != null) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                pendingPermission.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
            } else {
                pendingPermission.deny();
                toast("মাইক্রোফোনের অনুমতি দেওয়া হয়নি");
            }
            pendingPermission = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (web == null) { finish(); return; }
        web.evaluateJavascript("(window.tfBack && window.tfBack()) ? '1' : '0'", value -> {
            if (!"\"1\"".equals(value)) {
                // while a video is being made, leaving only hides the app: the work goes on
                if (exportRunning()) moveTaskToBack(true);
                else finish();
            }
        });
    }

    private static Context app;

    static void toast(final String m) {
        ui(() -> { try { Toast.makeText(app, m, Toast.LENGTH_LONG).show(); } catch (Exception e) { } });
    }

    private static void js(final String code) {
        ui(() -> { if (sWeb != null) sWeb.evaluateJavascript(code, null); });
    }

    /** Starts an activity from the current screen, or from the app when no screen is open. */
    private static void launch(Intent i) {
        MainActivity a = cur;
        if (a != null && !a.isFinishing()) a.startActivity(i);
        else { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); app.startActivity(i); }
    }

    private static Uri publishFile(File f, String name, String mime) throws Exception {
        Context ctx = app;
        boolean video = mime.startsWith("video/");
        boolean image = mime.startsWith("image/");
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH,
                (video ? Environment.DIRECTORY_MOVIES : image ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_DOWNLOADS) + "/TF News Studio");
        Uri collection = video
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : image
                ? MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri = ctx.getContentResolver().insert(collection, cv);
        if (uri == null) return null;
        try (OutputStream out = ctx.getContentResolver().openOutputStream(uri);
             InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        return uri;
    }

    private static class Bridge {
        /* background video export: foreground service + wake lock + progress notification */
        @JavascriptInterface
        public void workStart(final String title, final String text) {
            ui(() -> {
                try {
                    MainActivity a = cur;
                    if (a != null && android.os.Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 14);
                    }
                    Intent i = new Intent(app, TFWorkService.class);
                    i.setAction(TFWorkService.ACTION_START);
                    i.putExtra("title", title);
                    i.putExtra("text", text);
                    androidx.core.content.ContextCompat.startForegroundService(app, i);
                    if (sWeb != null) sWeb.resumeTimers();
                } catch (Throwable e) { }
            });
        }

        @JavascriptInterface
        public void workUpdate(int percent, String text) {
            try {
                TFWorkService s = TFWorkService.inst;
                if (s != null) s.progress(percent, text);
            } catch (Throwable e) { }
        }

        @JavascriptInterface
        public void workStop(boolean done, String title, String text) {
            try {
                TFWorkService s = TFWorkService.inst;
                if (s != null) s.finish(done, title, text);
            } catch (Throwable e) { }
        }

        /* ---------- the phone's own encoder (see TFEncoder) ---------- */
        @JavascriptInterface
        public String encStart(String name, int w, int h, int fps, int sampleRate, int channels, boolean audio) {
            return TFEncoder.start(app, name, w, h, fps, sampleRate, channels, audio);
        }

        @JavascriptInterface
        public void encAvcC(String b64) {
            try { TFEncoder.avcC(Base64.decode(b64, Base64.DEFAULT)); } catch (Throwable e) { }
        }

        /** many frames in one call: "pts,key,base64;pts,key,base64;…" */
        @JavascriptInterface
        public boolean encVideo(String batch) {
            boolean ok = true;
            try {
                for (String part : batch.split(";")) {
                    if (part.isEmpty()) continue;
                    int a = part.indexOf(','), b = part.indexOf(',', a + 1);
                    long pts = Long.parseLong(part.substring(0, a));
                    boolean key = part.charAt(a + 1) == '1';
                    ok &= TFEncoder.video(Base64.decode(part.substring(b + 1), Base64.DEFAULT), pts, key);
                }
            } catch (Throwable e) { return false; }
            return ok;
        }

        /** 16-bit PCM, channels interleaved, base64 */
        @JavascriptInterface
        public boolean encAudio(String b64) {
            try { return TFEncoder.audio(Base64.decode(b64, Base64.DEFAULT)); } catch (Throwable e) { return false; }
        }

        @JavascriptInterface
        public String encEnd() {
            try {
                Uri u = TFEncoder.finish(app);
                if (u == null) return "fail";
                lastUri = u;
                tmpMime = "video/mp4";
                TFWorkService.doneUri = u;
                return "ok";
            } catch (Throwable e) {
                return "fail: " + e.getMessage();
            }
        }

        @JavascriptInterface
        public void encCancel() {
            TFEncoder.cancel();
        }

        @JavascriptInterface
        public boolean screenOpen() {
            return cur != null;
        }

        @JavascriptInterface
        public boolean saveBegin(String name, String mime) {
            try {
                tmpName = name;
                tmpMime = mime;
                tmpFile = new File(app.getCacheDir(), "export.tmp");
                tmpOut = new FileOutputStream(tmpFile, false);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean saveChunk(String b64) {
            try {
                tmpOut.write(Base64.decode(b64, Base64.DEFAULT));
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public String saveEnd() {
            try {
                tmpOut.close();
                lastUri = publishFile(tmpFile, tmpName, tmpMime);
                tmpFile.delete();
                return lastUri != null ? "ok" : "fail";
            } catch (Exception e) {
                return "fail: " + e.getMessage();
            }
        }

        private void shareNow(final String caption, final String title) {
            ui(() -> {
                if (lastUri == null) return;
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType(tmpMime);
                i.putExtra(Intent.EXTRA_STREAM, lastUri);
                if (caption != null && caption.length() > 0) i.putExtra(Intent.EXTRA_TEXT, caption);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    launch(Intent.createChooser(i, title));
                } catch (Exception e) {
                    toast("শেয়ার করা যায়নি");
                }
            });
        }

        /* ---------- after the video is made: save copies, share to one app ---------- */

        /** Saves a picture (the thumbnail) to Pictures › TF News Studio. The finished video stays the one that
         *  "শেয়ার" sends: this never touches lastUri. Returns "ok" or "fail: …". */
        @JavascriptInterface
        public String saveImageB64(String name, String mime, String b64) {
            File f = null;
            try {
                byte[] data = Base64.decode(b64, Base64.DEFAULT);
                f = new File(app.getCacheDir(), "thumb.tmp");
                try (FileOutputStream o = new FileOutputStream(f, false)) { o.write(data); }
                Uri u = publishFile(f, name, mime == null || mime.isEmpty() ? "image/jpeg" : mime);
                if (u == null) return "fail";
                lastThumbUri = u;
                return "ok";
            } catch (Throwable e) {
                return "fail: " + e.getMessage();
            } finally {
                if (f != null) f.delete();
            }
        }

        /** true while a finished video can be shared / saved again */
        @JavascriptInterface
        public boolean hasLast() {
            return lastUri != null && tmpMime != null && tmpMime.startsWith("video/");
        }

        /** The video is already in Movies › TF News Studio; this puts one more copy in Download › TF News Studio
         *  (easy to find in the file manager / to send from a computer). Returns "ok" or "fail: …". */
        @JavascriptInterface
        public String saveVideoCopy() {
            if (!hasLast()) return "fail: ভিডিও পাওয়া যায়নি";
            try {
                String name = "TF-News-video.mp4";
                try (android.database.Cursor c = app.getContentResolver().query(lastUri,
                        new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
                    if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
                } catch (Throwable e) { }
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, tmpMime);
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/TF News Studio");
                Uri u = app.getContentResolver().insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), cv);
                if (u == null) return "fail";
                try (InputStream in = app.getContentResolver().openInputStream(lastUri);
                     OutputStream out = app.getContentResolver().openOutputStream(u)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                return "ok";
            } catch (Throwable e) {
                return "fail: " + e.getMessage();
            }
        }

        @JavascriptInterface
        public boolean hasApp(String pkg) {
            try { app.getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Throwable e) { return false; }
        }

        /** Sends the finished video (what="video") or the saved thumbnail (what="thumb") straight to one app.
         *  pkgs: app packages to try in order, comma separated; when none is installed the normal share list opens.
         *  The caption is copied by the page first (Facebook ignores text that comes with a share). */
        @JavascriptInterface
        public void shareTo(final String pkgs, final String what, final String subject, final String text) {
            ui(() -> {
                boolean thumb = "thumb".equals(what);
                Uri u = thumb ? lastThumbUri : lastUri;
                if (u == null) { toast(thumb ? "আগে থাম্বনেইল সেভ করুন" : "ভিডিও পাওয়া যায়নি"); return; }
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType(thumb ? "image/jpeg" : tmpMime);
                i.putExtra(Intent.EXTRA_STREAM, u);
                if (subject != null && subject.length() > 0) {
                    i.putExtra(Intent.EXTRA_SUBJECT, subject);
                    i.putExtra(Intent.EXTRA_TITLE, subject);
                }
                if (text != null && text.length() > 0) i.putExtra(Intent.EXTRA_TEXT, text);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (pkgs != null) {
                    for (String p : pkgs.split(",")) {
                        p = p.trim();
                        if (p.isEmpty() || !hasApp(p)) continue;
                        Intent t = new Intent(i);
                        t.setPackage(p);
                        try { launch(t); return; } catch (Exception e) { }
                    }
                }
                try { launch(Intent.createChooser(i, "শেয়ার করুন (ক্যাপশন কপি করা আছে)")); } catch (Exception e) { toast("শেয়ার করা যায়নি"); }
            });
        }

        @JavascriptInterface
        public void shareWithText(final String caption) {
            shareNow(caption, "শেয়ার করুন (ক্যাপশন কপি করা আছে)");
        }

        @JavascriptInterface
        public void share() {
            shareNow(null, "শেয়ার করুন");
        }

        /** opens the saved video in the phone's video player */
        @JavascriptInterface
        public void openLast() {
            ui(() -> {
                if (lastUri == null) return;
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(lastUri, tmpMime);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { launch(i); } catch (Exception e) { toast("ভিডিও খোলা যায়নি"); }
            });
        }

        @JavascriptInterface
        public void keepAwake(boolean on) {
            ui(() -> {
                MainActivity a = cur;
                if (a == null) return;
                if (on) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        @JavascriptInterface
        public void immersive(boolean on) {
            ui(() -> {
                MainActivity a = cur;
                if (a == null) return;
                View d = a.getWindow().getDecorView();
                if (on) {
                    d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
                } else {
                    d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
                }
            });
        }

        @JavascriptInterface
        public void openBrowser(final String url, final boolean adblock) {
            openBrowser2(url, adblock, "[]");
        }

        /** Opens a newspaper with the small "add story" bar; basket = stories already picked (JSON array). */
        @JavascriptInterface
        public void openBrowser2(final String url, final boolean adblock, final String basket) {
            ui(() -> {
                MainActivity a = cur;
                if (a == null) return;
                Intent i = new Intent(a, BrowserActivity.class);
                i.putExtra("url", url);
                i.putExtra("adblock", adblock);
                i.putExtra("basket", basket);
                a.startActivityForResult(i, REQ_BROWSE);
            });
        }

        /**
         * Any HTTPS request (POST/GET …) without the browser's CORS limits — used for the VoiceCraft voice API.
         * Result: window.tfReqCb(id, json) with {status, type, b64} (the body as base64) or {status:0, error}.
         */
        @JavascriptInterface
        public void httpReq(final String id, final String method, final String url, final String headersJson, final String body) {
            new Thread(() -> {
                JSONObject res = new JSONObject();
                HttpURLConnection c = null;
                try {
                    if (url == null || !url.startsWith("https://")) throw new Exception("only https");
                    String m = method == null || method.isEmpty() ? "GET" : method.toUpperCase();
                    JSONObject h = headersJson != null && !headersJson.isEmpty() ? new JSONObject(headersJson) : new JSONObject();
                    String u = url;
                    String firstHost = new URL(url).getHost();
                    for (int hop = 0; hop < 6; hop++) {
                        URL cu = new URL(u);
                        if (!"https".equals(cu.getProtocol())) throw new Exception("only https");
                        boolean sameHost = cu.getHost().equalsIgnoreCase(firstHost);
                        c = (HttpURLConnection) cu.openConnection();
                        c.setInstanceFollowRedirects(false);
                        c.setRequestMethod(m);
                        c.setConnectTimeout(20000);
                        c.setReadTimeout(180000);
                        c.setRequestProperty("User-Agent", "TFNewsStudio/" + Updater.currentName(app) + " (Android)");
                        java.util.Iterator<String> it = h.keys();
                        while (it.hasNext()) {
                            String k = it.next();
                            // the API key never goes to another server (a redirect to file storage)
                            if (!sameHost && "authorization".equalsIgnoreCase(k)) continue;
                            c.setRequestProperty(k, h.optString(k));
                        }
                        if (body != null && !body.isEmpty() && !"GET".equals(m)) {
                            byte[] b = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                            c.setDoOutput(true);
                            c.setFixedLengthStreamingMode(b.length);
                            try (OutputStream o = c.getOutputStream()) { o.write(b); }
                        }
                        int rc = c.getResponseCode();
                        String loc = c.getHeaderField("Location");
                        if (rc >= 300 && rc < 400 && loc != null) {
                            u = new URL(cu, loc).toString();
                            c.disconnect();
                            if (rc == 303 || "POST".equals(m) && (rc == 301 || rc == 302)) { m = "GET"; }
                            continue;
                        }
                        break;
                    }
                    int code = c.getResponseCode();
                    InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    if (in != null) {
                        byte[] buf = new byte[32768];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            bo.write(buf, 0, n);
                            if (bo.size() > 40 * 1024 * 1024) break;
                        }
                        in.close();
                    }
                    res.put("status", code);
                    String ct = c.getContentType();
                    res.put("type", ct == null ? "" : ct);
                    String ra = c.getHeaderField("Retry-After");
                    if (ra != null) res.put("retryAfter", ra);
                    res.put("b64", Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP));
                } catch (Exception e) {
                    try { res.put("status", 0); res.put("error", String.valueOf(e.getMessage())); } catch (Exception ignored) { }
                } finally {
                    if (c != null) c.disconnect();
                }
                js("window.tfReqCb && window.tfReqCb(" + JSONObject.quote(id) + "," + JSONObject.quote(res.toString()) + ")");
            }).start();
        }

        /* API keys kept encrypted on this phone (Android Keystore, AES-GCM) until the user deletes them */
        @JavascriptInterface
        public boolean secSet(String name, String value) {
            try {
                if (value == null || value.isEmpty()) return secDel(name);
                javax.crypto.Cipher ci = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
                ci.init(javax.crypto.Cipher.ENCRYPT_MODE, secKey());
                byte[] ct = ci.doFinal(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                String v = Base64.encodeToString(ci.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
                return app.getSharedPreferences("tf_secure", Context.MODE_PRIVATE).edit().putString(name, v).commit();
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public String secGet(String name) {
            try {
                String v = app.getSharedPreferences("tf_secure", Context.MODE_PRIVATE).getString(name, null);
                if (v == null) return "";
                String[] p = v.split(":");
                javax.crypto.Cipher ci = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
                ci.init(javax.crypto.Cipher.DECRYPT_MODE, secKey(), new javax.crypto.spec.GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
                return new String(ci.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), java.nio.charset.StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public boolean secDel(String name) {
            return app.getSharedPreferences("tf_secure", Context.MODE_PRIVATE).edit().remove(name).commit();
        }

        private static javax.crypto.SecretKey secKey() throws Exception {
            java.security.KeyStore ks = java.security.KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            final String alias = "tf_secret_v1";
            if (!ks.containsAlias(alias)) {
                javax.crypto.KeyGenerator kg = javax.crypto.KeyGenerator.getInstance(
                        android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
                kg.init(new android.security.keystore.KeyGenParameterSpec.Builder(alias,
                        android.security.keystore.KeyProperties.PURPOSE_ENCRYPT | android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build());
                return kg.generateKey();
            }
            return ((java.security.KeyStore.SecretKeyEntry) ks.getEntry(alias, null)).getSecretKey();
        }

        /** Async GET without CORS limits. Result: window.tfHttpCb(id, ok, data). b64=true returns base64 bytes. */
        @JavascriptInterface
        public void httpGet(final String id, final String url, final boolean b64) {
            httpGet2(id, url, b64, "");
        }

        /** Same as httpGet, but sends a Referer (many papers block photos that come without their own page as referer). */
        @JavascriptInterface
        public void httpGet2(final String id, final String url, final boolean b64, final String referer) {
            new Thread(() -> {
                String out;
                boolean ok = false;
                try {
                    String u = url;
                    HttpURLConnection c = null;
                    for (int hop = 0; hop < 6; hop++) {
                        c = (HttpURLConnection) new URL(u).openConnection();
                        c.setInstanceFollowRedirects(false);
                        c.setConnectTimeout(15000);
                        c.setReadTimeout(25000);
                        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36");
                        c.setRequestProperty("Accept-Language", "bn-BD,bn;q=0.9,en;q=0.8");
                        c.setRequestProperty("Accept", b64
                                ? "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
                                : "text/html,application/xhtml+xml,application/xml;q=0.9,application/json;q=0.9,*/*;q=0.8");
                        if (referer != null && referer.length() > 0) {
                            c.setRequestProperty("Referer", referer);
                        } else if (b64) {
                            try {
                                URL ru = new URL(u);
                                c.setRequestProperty("Referer", ru.getProtocol() + "://" + ru.getHost() + "/");
                            } catch (Exception ignored) {
                            }
                        }
                        int code = c.getResponseCode();
                        if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                            u = new URL(new URL(u), c.getHeaderField("Location")).toString();
                            c.disconnect();
                            continue;
                        }
                        break;
                    }
                    int code = c.getResponseCode();
                    InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    if (in != null) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            bo.write(buf, 0, n);
                            if (bo.size() > 12 * 1024 * 1024) break;
                        }
                        in.close();
                    }
                    ok = code < 400;
                    if (b64) {
                        String ct = c.getContentType();
                        out = (ct == null ? "" : ct) + "|" + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
                    } else {
                        out = bo.toString("UTF-8");
                    }
                    c.disconnect();
                } catch (Exception e) {
                    out = String.valueOf(e.getMessage());
                }
                js("window.tfHttpCb && window.tfHttpCb(" + JSONObject.quote(id) + "," + ok + "," + JSONObject.quote(out) + ")");
            }).start();
        }

        @JavascriptInterface
        public void checkUpdate() {
            MainActivity a = cur;
            if (a != null) Updater.checkInApp(a, true, false);
        }

        @JavascriptInterface
        public String appVersion() {
            return Updater.currentName(app);
        }

        @JavascriptInterface
        public boolean copyText(final String t) {
            final boolean[] ok = {false};
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            ui(() -> {
                try {
                    ClipboardManager cm = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("TF News", t));
                    ok[0] = true;
                } catch (Exception e) {
                    ok[0] = false;
                }
                done.countDown();
            });
            try { done.await(3, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { }
            return ok[0];
        }

        @JavascriptInterface
        public String readClipboard() {
            final String[] out = {""};
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            ui(() -> {
                try {
                    Context c0 = cur != null ? cur : app;
                    ClipboardManager cm = (ClipboardManager) c0.getSystemService(Context.CLIPBOARD_SERVICE);
                    ClipData c = cm.getPrimaryClip();
                    if (c != null && c.getItemCount() > 0) {
                        CharSequence x = c.getItemAt(0).coerceToText(c0);
                        out[0] = x == null ? "" : x.toString();
                    }
                } catch (Exception e) {
                    out[0] = "";
                }
                done.countDown();
            });
            try { done.await(3, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { }
            return out[0];
        }

        @JavascriptInterface
        public void openGemini() {
            ui(() -> {
                try {
                    Intent i = app.getPackageManager().getLaunchIntentForPackage("com.google.android.apps.bard");
                    if (i != null) {
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        launch(i);
                        return;
                    }
                } catch (Exception e) { }
                try {
                    launch(new Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com/app")));
                } catch (Exception e) {
                    MainActivity.toast("জেমিনি খোলা যায়নি");
                }
            });
        }

        @JavascriptInterface
        public void toast(String m) {
            MainActivity.toast(m);
        }
    }
}
