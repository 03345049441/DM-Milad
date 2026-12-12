package org.dmmilad.secure;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import org.json.JSONObject;

import java.util.concurrent.Executor;

public class FingerprintLogin {

    private static final String FILE = "fp_secure";
    private static final String KEY = "fp_json";

    public interface Callback {
        void ok();
        void fail(String reason);
    }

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

    public static boolean isOn(Context c) {
        try {
            return prefs(c).contains(KEY);
        } catch (Exception e) {
            return false;
        }
    }

    public static void save(Context c, String phone, String password) {
        try {
            JSONObject o = new JSONObject().put("phone", phone).put("password", password);
            prefs(c).edit().putString(KEY, o.toString()).apply();
        } catch (Exception e) {
            // nothing to do
        }
    }

    // Returns the saved {"phone":...,"password":...} text, or null.
    public static String load(Context c) {
        try {
            return prefs(c).getString(KEY, null);
        } catch (Exception e) {
            return null;
        }
    }

    public static void clear(Context c) {
        try {
            prefs(c).edit().clear().apply();
        } catch (Exception e) {
            // nothing to do
        }
    }

    // Shows the fingerprint (or phone PIN) prompt. Call on the UI thread.
    public static void verify(FragmentActivity act, String title, String subtitle, Callback cb) {
        BiometricManager bm = BiometricManager.from(act);
        int canAuth = (Build.VERSION.SDK_INT >= 30)
                ? bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                : bm.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            cb.fail("فون میں فنگر پرنٹ یا پن لگا ہوا نہیں ہے");
            return;
        }

        Executor exec = ContextCompat.getMainExecutor(act);
        BiometricPrompt prompt = new BiometricPrompt(act, exec, new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                cb.ok();
            }

            @Override
            public void onAuthenticationError(int errorCode, CharSequence errString) {
                cb.fail(String.valueOf(errString));
            }
        });

        BiometricPrompt.PromptInfo.Builder info = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle);
        if (Build.VERSION.SDK_INT >= 30) {
            info.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        } else {
            info.setDeviceCredentialAllowed(true);
        }
        prompt.authenticate(info.build());
    }
}
