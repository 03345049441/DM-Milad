package org.dmmilad.secure;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONObject;

import java.util.Calendar;
import java.util.concurrent.TimeUnit;

public class ReminderWorker extends Worker {

    private static final String WORK_NAME = "milad_fund_reminder";
    private static final String CHANNEL_ID = "fund_reminder";
    private static final String PREFS = "reminder_state";
    private static final String KEY_NOTIFIED = "notified_ym";

    public ReminderWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    // Call once from MainActivity. Runs every day, first run at the next 10:00.
    public static void schedule(Context c) {
        Calendar now = Calendar.getInstance();
        Calendar next = Calendar.getInstance();
        next.set(Calendar.HOUR_OF_DAY, 10);
        next.set(Calendar.MINUTE, 0);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (!next.after(now)) next.add(Calendar.DAY_OF_MONTH, 1);
        long delay = next.getTimeInMillis() - now.getTimeInMillis();

        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(ReminderWorker.class, 1, TimeUnit.DAYS)
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setConstraints(constraints)
                .build();

        WorkManager.getInstance(c).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context c = getApplicationContext();

        JSONObject member = MemberStore.load(c);
        if (member == null) return Result.success();

        // Only 5th and 6th of the month (6th is a second chance if there was no internet on the 5th)
        Calendar cal = Calendar.getInstance();
        int day = cal.get(Calendar.DAY_OF_MONTH);
        if (day != 5 && day != 6) return Result.success();

        // Only one reminder per month
        String ym = cal.get(Calendar.YEAR) + "-" + (cal.get(Calendar.MONTH) + 1);
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (ym.equals(sp.getString(KEY_NOTIFIED, ""))) return Result.success();

        try {
            boolean pending = FundChecker.isPending(member);
            if (pending && showNotification(c)) {
                sp.edit().putString(KEY_NOTIFIED, ym).apply();
            }
            return Result.success();
        } catch (Exception e) {
            // No internet or server problem: try again later
            return Result.retry();
        }
    }

    // Returns true if the notification was shown.
    private static boolean showNotification(Context c) {
        if (!NotificationManagerCompat.from(c).areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }

        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "فنڈ کی یاد دہانی", NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(ch);
        }

        Intent intent = new Intent(c, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                c, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(c, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("DM Milad")
                .setContentText("اس مہینے کا فنڈ جمع کرنا ہے")
                .setContentIntent(pi)
                .setAutoCancel(true);

        nm.notify(1001, builder.build());
        return true;
    }
}
