package org.dmmilad.secure;

import android.Manifest;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.content.SharedPreferences;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebResourceRequest;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.view.Gravity;
import android.view.View;
import android.graphics.Color;

import java.io.File;

import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

public class MainActivity extends FragmentActivity {

    private static final String APP_URL = "https://03345049441.github.io/DM-Milad/";
    private static final int FILE_REQ = 1001;

    private static final String SESSION_PREFS = "session_prefs";
    private static final long LOGOUT_AFTER_MS = 5L * 60L * 1000L; // 5 minutes away = logout
    private static boolean processAlive = false;   // false when the app process has just started

    private WebView web;
    private ValueCallback<Uri[]> filePathCallback;
    private boolean logoutOnLoad = false;
    private View updateOverlay;   // shown when a newer version is published

    private SharedPreferences session() {
        return getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE);
    }

    // Runs the web page's logout (used for 5-minute and app-closed logout)
    private void webLogout() {
        js("window.autoLogout && window.autoLogout()");
    }

    // Methods the web page can call: AndroidBridge.xxx(...)
    public class Bridge {

        // Opens the phone's print screen for a table (choose "Save as PDF")
        @JavascriptInterface
        public void printHtml(final String jobName, final String html) {
            runOnUiThread(() -> {
                final WebView pw = new WebView(MainActivity.this);
                final boolean[] printStarted = {false};
                pw.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String url) {
                        if (printStarted[0]) return;
                        printStarted[0] = true;
                        // wait a moment so fonts can load; a Handler is used because this page is not on screen
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                            android.print.PrintManager pm = (android.print.PrintManager) getSystemService(Context.PRINT_SERVICE);
                            pm.print(jobName, view.createPrintDocumentAdapter(jobName), new android.print.PrintAttributes.Builder()
                                    .setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4)
                                    .setMinMargins(new android.print.PrintAttributes.Margins(394, 394, 394, 394))
                                    .build());
                        }, 1500);
                    }
                });
                printWebHolder = pw;
                pw.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
            });
        }

        @JavascriptInterface
        public void printHtmlLandscape(final String jobName, final String html) {
            runOnUiThread(() -> {
                final WebView pw = new WebView(MainActivity.this);
                final boolean[] printStarted = {false};
                pw.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String url) {
                        if (printStarted[0]) return;
                        printStarted[0] = true;
                        // wait a moment so fonts can load; a Handler is used because this page is not on screen
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                            android.print.PrintManager pm = (android.print.PrintManager) getSystemService(Context.PRINT_SERVICE);
                            pm.print(jobName, view.createPrintDocumentAdapter(jobName), new android.print.PrintAttributes.Builder()
                                    .setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4.asLandscape())
                                    .setMinMargins(new android.print.PrintAttributes.Margins(394, 394, 394, 394))
                                    .build());
                        }, 1500);
                    }
                });
                printWebHolder = pw;
                pw.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
            });
        }

        // Saves a JPG image sent by the web page into Pictures/Milad (shows in the Gallery)
        @JavascriptInterface
        public void saveImage(final String name, final String base64) {
            new Thread(() -> {
                try {
                    byte[] data = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
                    final String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
                    if (Build.VERSION.SDK_INT >= 29) {
                        android.content.ContentValues v = new android.content.ContentValues();
                        v.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, safe);
                        v.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                        v.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Milad");
                        Uri uri = getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                        if (uri == null) throw new Exception("no uri");
                        try (java.io.OutputStream os = getContentResolver().openOutputStream(uri)) {
                            os.write(data);
                        }
                    } else {
                        java.io.File dir = new java.io.File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Milad");
                        dir.mkdirs();
                        java.io.File f = new java.io.File(dir, safe);
                        try (java.io.FileOutputStream os = new java.io.FileOutputStream(f)) {
                            os.write(data);
                        }
                        android.media.MediaScannerConnection.scanFile(MainActivity.this, new String[]{f.getAbsolutePath()}, new String[]{"image/jpeg"}, null);
                    }
                    // saved silently: the page shows its own notice
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this,
                            "تصویر محفوظ نہیں ہو سکی", Toast.LENGTH_LONG).show());
                }
            }).start();
        }

        // Saves a file (CSV, backup) sent by the web page into the phone's Downloads folder
        @JavascriptInterface
        public void saveFile(final String name, final String mime, final String base64) {
            new Thread(() -> {
                try {
                    byte[] data = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
                    final String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
                    if (Build.VERSION.SDK_INT >= 29) {
                        android.content.ContentValues v = new android.content.ContentValues();
                        v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, safe);
                        v.put(android.provider.MediaStore.Downloads.MIME_TYPE, mime);
                        v.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                        Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                        if (uri == null) throw new Exception("no uri");
                        try (java.io.OutputStream os = getContentResolver().openOutputStream(uri)) {
                            os.write(data);
                        }
                    } else {
                        java.io.File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                        java.io.File f = new java.io.File(dir, safe);
                        try (java.io.FileOutputStream os = new java.io.FileOutputStream(f)) {
                            os.write(data);
                        }
                    }
                    runOnUiThread(() -> Toast.makeText(MainActivity.this,
                            "فائل Downloads میں محفوظ ہو گئی: " + safe, Toast.LENGTH_LONG).show());
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this,
                            "فائل محفوظ نہیں ہو سکی", Toast.LENGTH_LONG).show());
                }
            }).start();
        }

        // The web page reports whether a section window is open (used by the back button)
        @JavascriptInterface
        public void setBackState(boolean open) {
            sectionOpen = open;
        }

        @JavascriptInterface
        public void setSecure(final boolean on) {
            runOnUiThread(() -> applySecure(on));
        }

        @JavascriptInterface
        public void saveMember(String json) {
            MemberStore.save(MainActivity.this, json);
        }

        @JavascriptInterface
        public void clearMember() {
            MemberStore.clear(MainActivity.this);
        }

        // Is fingerprint login switched on for this phone?
        @JavascriptInterface
        public boolean fpIsOn() {
            return FingerprintLogin.isOn(MainActivity.this);
        }

        // After a manual login: confirm fingerprint, then save the login for next time
        @JavascriptInterface
        public void fpEnable(final String phone, final String password) {
            runOnUiThread(() -> FingerprintLogin.verify(MainActivity.this,
                    "فنگر پرنٹ لاگ ان",
                    "سوئچ آن کرنے کے لیے تصدیق کریں",
                    new FingerprintLogin.Callback() {
                        @Override
                        public void ok() {
                            FingerprintLogin.save(MainActivity.this, phone, password);
                            js("window.onFpEnabled(true)");
                        }

                        @Override
                        public void fail(String reason) {
                            js("window.onFpEnabled(false)");
                        }
                    }));
        }

        // On the login screen: ask for the fingerprint and log in with the saved login
        @JavascriptInterface
        public void fpLogin() {
            runOnUiThread(() -> {
                final String saved = FingerprintLogin.load(MainActivity.this);
                if (saved == null) {
                    js("window.onFpLoginFail()");
                    return;
                }
                FingerprintLogin.verify(MainActivity.this,
                        "لاگ ان",
                        "فنگر پرنٹ کی تصدیق کریں",
                        new FingerprintLogin.Callback() {
                            @Override
                            public void ok() {
                                js("window.onFpLogin(" + saved + ")");
                            }

                            @Override
                            public void fail(String reason) {
                                js("window.onFpLoginFail()");
                            }
                        });
            });
        }

        @JavascriptInterface
        public void fpClear() {
            FingerprintLogin.clear(MainActivity.this);
        }
    }

    // Runs a small JavaScript line in the web page (on the UI thread)
    private void js(final String code) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(code, null);
        });
    }

    private void applySecure(boolean on) {
        if (on) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Secure by default: no screenshots or screen recording
        applySecure(true);

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        // Always load the latest web app from the server (no stale cached index.html after an update)
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        web.setWebViewClient(new WebViewClient() {
            // WhatsApp and other app links open in their own app, not inside this screen
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                // Only this app's own page stays inside the app (it alone may use the native bridge).
                // Any other website or link opens in the phone's browser instead.
                if (url.startsWith(APP_URL) || url.startsWith("about:") || url.startsWith("blob:") || url.startsWith("data:")) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "واٹس ایپ انسٹال نہیں ہے", Toast.LENGTH_LONG).show();
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (logoutOnLoad) {
                    logoutOnLoad = false;
                    view.postDelayed(MainActivity.this::webLogout, 2000);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), FILE_REQ);
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
                return true;
            }
        });

        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            if (url == null || url.startsWith("blob:")) {
                Toast.makeText(this, "یہ فائل ابھی ڈاؤنلوڈ نہیں ہو سکتی", Toast.LENGTH_LONG).show();
                return;
            }
            try {
                String name = URLUtil.guessFileName(url, contentDisposition, mimeType);
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                r.setMimeType(mimeType);
                r.addRequestHeader("User-Agent", userAgent);
                r.setTitle(name);
                r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
                Toast.makeText(this, "ڈاؤنلوڈ شروع ہو گیا", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "ڈاؤنلوڈ میں مسئلہ", Toast.LENGTH_SHORT).show();
            }
        });

        boolean closedBefore = session().getBoolean("force_logout", false);
        session().edit().remove("force_logout").apply();
        logoutOnLoad = !processAlive || closedBefore;
        processAlive = true;

        // Notification permission (Android 13 and above)
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2001);
        }

        // Daily fund reminder (keeps the existing schedule if already set)
        ReminderWorker.schedule(this);

        web.loadUrl(APP_URL);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (updateOverlay == null) {
            UpdateChecker.check(this, new UpdateChecker.Listener() {
                @Override
                public void onNewVersion(String apkUrl) {
                    showUpdateOverlay(apkUrl);
                }

                @Override
                public void onNoUpdate() {
                }
            });
        }
    }

    // Full-screen update screen: no other button works until the update is installed
    private void showUpdateOverlay(final String apkUrl) {
        if (updateOverlay != null) return;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.WHITE);
        box.setClickable(true);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        TextView msg = new TextView(this);
        msg.setText("ایپ کا نیا ورژن آ گیا ہے، اسے اپڈیٹ کریں");
        msg.setTextSize(18);
        msg.setTextColor(Color.BLACK);
        msg.setGravity(Gravity.CENTER);
        box.addView(msg);

        final Button btn = new Button(this);
        btn.setText("اپڈیٹ");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = pad;
        box.addView(btn, lp);

        btn.setOnClickListener(v -> {
            btn.setEnabled(false);
            btn.setText("ڈاؤنلوڈ ہو رہی ہے...");
            UpdateChecker.download(MainActivity.this, apkUrl, new UpdateChecker.DownloadListener() {
                @Override
                public void onProgress(int percent) {
                    btn.setText("ڈاؤنلوڈ ہو رہی ہے... " + percent + "%");
                }

                @Override
                public void onDone(File apk) {
                    btn.setEnabled(true);
                    boolean started = UpdateChecker.install(MainActivity.this, apk);
                    btn.setText(started ? "اپڈیٹ کریں" : "اجازت دے کر دوبارہ اپڈیٹ دبائیں");
                }

                @Override
                public void onFail(String message) {
                    btn.setEnabled(true);
                    btn.setText("دوبارہ کوشش کریں");
                    Toast.makeText(MainActivity.this, "ڈاؤنلوڈ میں مسئلہ: " + message, Toast.LENGTH_LONG).show();
                }
            });
        });

        updateOverlay = box;
        addContentView(box, new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
    }

    @Override
    protected void onStop() {
        super.onStop();
        session().edit().putLong("stopped_at", System.currentTimeMillis()).apply();
    }

    @Override
    protected void onStart() {
        super.onStart();
        long stoppedAt = session().getLong("stopped_at", 0);
        session().edit().putLong("stopped_at", 0).apply();
        long away = stoppedAt > 0 ? System.currentTimeMillis() - stoppedAt : 0;
        if (stoppedAt > 0 && away >= LOGOUT_AFTER_MS) {
            webLogout();
        } else if (stoppedAt > 0 && away >= 30000 && web != null) {
            // Came back from the background: load the latest web app (picks up new updates without closing the app)
            web.loadUrl(APP_URL);
        }
    }

    @Override
    protected void onDestroy() {
        // Closed from the recent apps list or with the back button: log out next time
        if (!isChangingConfigurations()) {
            session().edit().putBoolean("force_logout", true).apply();
        }
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_REQ && filePathCallback != null) {
            Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    private long lastBackAt = 0;
    private volatile boolean sectionOpen = false;   // reported by the web page
    private WebView printWebHolder;   // keeps the print page alive while the print screen is open

    @Override
    public void onBackPressed() {
        if (updateOverlay != null) return; // update is required: back does nothing
        if (sectionOpen) {
            // A section is open: the web page goes one step back (no waiting)
            js("window.nativeBack && window.nativeBack()");
            return;
        }
        // Main page: a second back within 2 seconds closes the app
        long now = System.currentTimeMillis();
        if (now - lastBackAt < 2000) {
            finish();
        } else {
            lastBackAt = now;
            Toast.makeText(this, "ایپ بند کرنے کے لیے دوبارہ دبائیں", Toast.LENGTH_SHORT).show();
        }
    }
}
