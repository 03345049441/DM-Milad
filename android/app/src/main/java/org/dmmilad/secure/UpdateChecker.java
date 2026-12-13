package org.dmmilad.secure;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class UpdateChecker {

    public static final String BASE = "https://03345049441.github.io/DM-Milad/";
    public static final String AUTHORITY = "org.dmmilad.secure.fileprovider";

    public interface Listener {
        void onNewVersion(String apkUrl);
        void onNoUpdate();
    }

    public interface DownloadListener {
        void onProgress(int percent);
        void onDone(File apk);
        void onFail(String message);
    }

    // Version code of the app that is running now
    public static long installedCode(Activity act) throws Exception {
        PackageInfo pi = act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
        return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }

    // Reads version.json from the repository and compares it with the running app
    public static void check(Activity act, Listener l) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(BASE + "version.json?t=" + System.currentTimeMillis()).openConnection();
                c.setUseCaches(false);
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                String text = "";
                try (InputStream in = c.getInputStream()) {
                    text = readAll(in);
                }
                JSONObject o = new JSONObject(text);
                long remote = o.getLong("versionCode");
                long local = installedCode(act);
                if (remote > local) {
                    act.runOnUiThread(() -> l.onNewVersion(BASE + "DMMilad.apk"));
                } else {
                    act.runOnUiThread(l::onNoUpdate);
                }
            } catch (Exception e) {
                // No internet or no version file: the app keeps working normally
            }
        }).start();
    }

    // Downloads the new APK into the app's cache folder
    public static void download(Activity act, String apkUrl, DownloadListener l) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(apkUrl + "?t=" + System.currentTimeMillis()).openConnection();
                c.setUseCaches(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                int total = c.getContentLength();
                File out = new File(act.getCacheDir(), "update.apk");
                if (out.exists()) out.delete();
                try (InputStream in = c.getInputStream(); FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192];
                    long done = 0;
                    int last = -1;
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            int pct = (int) (done * 100 / total);
                            if (pct != last) {
                                last = pct;
                                act.runOnUiThread(() -> l.onProgress(pct));
                            }
                        }
                    }
                }
                act.runOnUiThread(() -> l.onDone(out));
            } catch (Exception e) {
                act.runOnUiThread(() -> l.onFail(String.valueOf(e.getMessage())));
            }
        }).start();
    }

    // Opens the Android installer. Returns false if the app first needs permission to install.
    public static boolean install(Activity act, File apk) {
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            Intent s = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + act.getPackageName()));
            act.startActivity(s);
            return false;
        }
        Uri uri = FileProvider.getUriForFile(act, AUTHORITY, apk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        act.startActivity(i);
        return true;
    }
}
