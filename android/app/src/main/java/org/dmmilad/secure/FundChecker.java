package org.dmmilad.secure;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;

public class FundChecker {

    // Returns true if this month's fund is still pending for the saved member.
    // Throws an exception when there is no internet, so the worker can retry later.
    public static boolean isPending(JSONObject member) throws Exception {
        String apiKey = member.getString("apiKey");
        String projectId = member.getString("projectId");
        String docId = member.getString("docId");
        String phone = member.getString("phone");
        String refreshToken = member.getString("refreshToken");

        String idToken = exchangeToken(apiKey, refreshToken);
        String base = "https://firestore.googleapis.com/v1/projects/" + projectId
                + "/databases/(default)/documents";

        // Member's own record: role and monthly-fund switch
        JSONObject user = getJson(base + "/users/" + docId, idToken);
        JSONObject uf = user.optJSONObject("fields");
        String role = str(uf, "role");
        if ("abroad".equals(role)) return false;
        if (!bool(uf, "monthlyFund", true)) return false;

        Calendar cal = Calendar.getInstance();
        int year = cal.get(Calendar.YEAR);
        int month = cal.get(Calendar.MONTH) + 1;

        // Chosen Rabi-ul-Awal month for this year (0 = not set)
        JSONObject settings = getJson(base + "/settings/rabi_" + year, idToken);
        int rabi = num(settings.optJSONObject("fields"), "month");

        // Fund records for this member (old records may use "phone" instead of "memberPhone")
        Set<Integer> months = new HashSet<>();
        boolean yearly = false;
        for (String field : new String[]{"memberPhone", "phone"}) {
            JSONArray rows = runQuery(base, idToken, field, phone);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                JSONObject doc = row.optJSONObject("document");
                if (doc == null) continue;
                JSONObject f = doc.optJSONObject("fields");
                if (num(f, "fundYear") != year) continue;
                months.addAll(months(f));
                if (isYearly(f)) yearly = true;
            }
        }

        boolean paid = (month == rabi) ? yearly : months.contains(month);
        return !paid;
    }

    private static boolean isYearly(JSONObject f) {
        String text = (str(f, "purposeEn") + " " + str(f, "purposeUr") + " " + str(f, "purpose")).toLowerCase();
        return text.contains("yearly") || text.contains("سالانہ");
    }

    // ---- Firestore field helpers (REST format) ----

    private static String str(JSONObject f, String name) {
        if (f == null) return "";
        JSONObject v = f.optJSONObject(name);
        return v == null ? "" : v.optString("stringValue", "");
    }

    private static int num(JSONObject f, String name) {
        if (f == null) return 0;
        JSONObject v = f.optJSONObject(name);
        if (v == null) return 0;
        try {
            if (v.has("integerValue")) return Integer.parseInt(v.getString("integerValue"));
            if (v.has("stringValue")) return Integer.parseInt(v.getString("stringValue").trim());
        } catch (Exception e) {
            return 0;
        }
        return 0;
    }

    private static boolean bool(JSONObject f, String name, boolean def) {
        if (f == null) return def;
        JSONObject v = f.optJSONObject(name);
        if (v == null || !v.has("booleanValue")) return def;
        return v.optBoolean("booleanValue", def);
    }

    private static Set<Integer> months(JSONObject f) {
        Set<Integer> out = new HashSet<>();
        if (f == null) return out;
        JSONObject v = f.optJSONObject("fundMonths");
        if (v == null) return out;
        JSONObject arr = v.optJSONObject("arrayValue");
        if (arr == null) return out;
        JSONArray vals = arr.optJSONArray("values");
        if (vals == null) return out;
        for (int i = 0; i < vals.length(); i++) {
            JSONObject x = vals.optJSONObject(i);
            if (x == null) continue;
            try {
                if (x.has("integerValue")) out.add(Integer.parseInt(x.getString("integerValue")));
                else if (x.has("stringValue")) out.add(Integer.parseInt(x.getString("stringValue").trim()));
            } catch (Exception e) {
                // skip bad value
            }
        }
        return out;
    }

    // ---- Network helpers ----

    private static String exchangeToken(String apiKey, String refreshToken) throws Exception {
        String body = "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(refreshToken, "UTF-8");
        String text = request("POST", "https://securetoken.googleapis.com/v1/token?key=" + apiKey,
                null, "application/x-www-form-urlencoded", body);
        JSONObject r = new JSONObject(text);
        if (!r.has("id_token")) throw new Exception("token refresh failed");
        return r.getString("id_token");
    }

    private static JSONObject getJson(String url, String token) throws Exception {
        String text = request("GET", url, token, null, null);
        try {
            return new JSONObject(text);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static JSONArray runQuery(String base, String token, String field, String phone) throws Exception {
        JSONObject fieldPath = new JSONObject().put("fieldPath", field);
        JSONObject value = new JSONObject().put("stringValue", phone);
        JSONObject fieldFilter = new JSONObject()
                .put("field", fieldPath)
                .put("op", "EQUAL")
                .put("value", value);
        JSONObject where = new JSONObject().put("fieldFilter", fieldFilter);
        JSONObject from = new JSONObject().put("collectionId", "funds");
        JSONObject structured = new JSONObject()
                .put("from", new JSONArray().put(from))
                .put("where", where);
        JSONObject body = new JSONObject().put("structuredQuery", structured);

        String text = request("POST", base + ":runQuery", token, "application/json", body.toString());
        try {
            return new JSONArray(text);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static String request(String method, String url, String token, String contentType, String body)
            throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", contentType);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        StringBuilder sb = new StringBuilder();
        if (in != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
        }
        return sb.toString();
    }
}
