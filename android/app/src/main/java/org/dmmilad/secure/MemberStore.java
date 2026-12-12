package org.dmmilad.secure;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import org.json.JSONObject;

public class MemberStore {

    private static final String FILE = "member_secure";
    private static final String KEY = "member_json";

    private static SharedPreferences prefs(Context c) throws Exception {
        MasterKey masterKey = new MasterKey.Builder(c)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build();
        return EncryptedSharedPreferences.create(
                c,
                FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
    }

    // Saves the member sign-in info sent by the web page.
    public static void save(Context c, String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (o.optString("refreshToken", "").isEmpty()) return;
            prefs(c).edit().putString(KEY, json).apply();
        } catch (Exception e) {
            // ignore: nothing to save
        }
    }

    // Returns the saved member info, or null if there is none.
    public static JSONObject load(Context c) {
        try {
            String s = prefs(c).getString(KEY, null);
            return s == null ? null : new JSONObject(s);
        } catch (Exception e) {
            return null;
        }
    }

    // Removes the saved member info (on logout or admin login).
    public static void clear(Context c) {
        try {
            prefs(c).edit().clear().apply();
        } catch (Exception e) {
            // ignore
        }
    }
}
