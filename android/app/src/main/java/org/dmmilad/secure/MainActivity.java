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
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import java.util.concurrent.Executor;

public class MainActivity extends FragmentActivity {

    private static final String APP_URL = "https://03345049441.github.io/DM-Milad/";
    private static final int FILE_REQ = 1001;
    private static final long LOCK_AFTER_MS = 5L * 60L * 1000L; // 5 minutes away = lock

    private WebView web;
    private ValueCallback<Uri[]> filePathCallback;

    private boolean locked = true;      // locked when the app first opens
    private boolean promptShowing = false;
    private long stoppedAt = 0;

    // Called from the web page
    public class Bridge {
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
        // Secure by default: login screen and members cannot take screenshots.
        applySecure(true);

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        web.setWebViewClient(new WebViewClient());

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

        // Ask for notification permission (Android 13 and above)
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2001);
        }

        // Daily fund reminder (safe to call every time; it keeps the existing schedule)
        ReminderWorker.schedule(this);

        web.loadUrl(APP_URL);
    }

    @Override
    protected void onStop() {
        super.onStop();
        stoppedAt = SystemClock.elapsedRealtime();
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Away for 5 minutes or more: lock again
        if (stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt >= LOCK_AFTER_MS) {
            locked = true;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (locked) showLock();
    }

    private void showLock() {
        if (promptShowing) return;
        if (web != null) web.setVisibility(View.INVISIBLE);

        BiometricManager bm = BiometricManager.from(this);
        int canAuth = (Build.VERSION.SDK_INT >= 30)
                ? bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                : bm.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL);

        // Phone has no PIN, pattern or fingerprint: lock cannot work, so open the app
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            locked = false;
            if (web != null) web.setVisibility(View.VISIBLE);
            return;
        }

        promptShowing = true;
        Executor exec = ContextCompat.getMainExecutor(this);
        BiometricPrompt prompt = new BiometricPrompt(this, exec, new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                promptShowing = false;
                locked = false;
                stoppedAt = 0;
                if (web != null) web.setVisibility(View.VISIBLE);
            }

            @Override
            public void onAuthenticationError(int errorCode, CharSequence errString) {
                promptShowing = false;
                if (errorCode == BiometricPrompt.ERROR_USER_CANCELED
                        || errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                        || errorCode == BiometricPrompt.ERROR_CANCELED) {
                    // User gave up: close the app
                    finish();
                } else {
                    Toast.makeText(MainActivity.this, errString, Toast.LENGTH_SHORT).show();
                }
            }
        });

        BiometricPrompt.PromptInfo.Builder info = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("DM Milad")
                .setSubtitle("ایپ کھولنے کے لیے تصدیق کریں");
        if (Build.VERSION.SDK_INT >= 30) {
            info.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        } else {
            info.setDeviceCredentialAllowed(true);
        }
        prompt.authenticate(info.build());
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

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
