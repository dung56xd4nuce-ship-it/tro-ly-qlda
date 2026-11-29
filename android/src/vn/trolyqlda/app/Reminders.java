package vn.trolyqlda.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONObject;

import java.util.Map;

/** Stores pending reminders and turns them into alarms and notifications. */
final class Reminders {
    static final String CHANNEL = "nhacviec";
    static final String EXTRA_ID = "task_id";
    private static final String PREFS = "reminders";

    private Reminders() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static PendingIntent alarmIntent(Context c, String id) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setAction("vn.trolyqlda.app.REMIND." + id);
        i.putExtra(EXTRA_ID, id);
        return PendingIntent.getBroadcast(c, id.hashCode(), i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context c, String id, long when, String title, String body) {
        try {
            JSONObject o = new JSONObject();
            o.put("when", when);
            o.put("title", title == null ? "" : title);
            o.put("body", body == null ? "" : body);
            prefs(c).edit().putString(id, o.toString()).apply();
        } catch (Exception e) {
            return;
        }
        arm(c, id, when);
    }

    private static void arm(Context c, String id, long when) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        PendingIntent pi = alarmIntent(c, id);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
        }
    }

    static void cancel(Context c, String id) {
        prefs(c).edit().remove(id).apply();
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) {
            am.cancel(alarmIntent(c, id));
        }
    }

    /** Re-arms everything after a reboot or an app update, when the system has dropped the alarms. */
    static void rearmAll(Context c) {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            try {
                JSONObject o = new JSONObject(String.valueOf(e.getValue()));
                long when = o.getLong("when");
                // a reminder missed while the phone was off still fires, shortly after boot
                arm(c, e.getKey(), when > now ? when : now + 5000);
            } catch (Exception ignored) {
                // skip a damaged entry
            }
        }
    }

    static void fire(Context c, String id) {
        String raw = prefs(c).getString(id, null);
        if (raw == null) {
            return;
        }
        prefs(c).edit().remove(id).apply();
        String title = "";
        String body = "";
        try {
            JSONObject o = new JSONObject(raw);
            title = o.optString("title", "");
            body = o.optString("body", "");
        } catch (Exception ignored) {
            // show a bare reminder
        }
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        ensureChannel(c, nm);
        Intent open = new Intent(c, MainActivity.class);
        open.setAction("vn.trolyqlda.app.OPEN." + id);
        open.putExtra(EXTRA_ID, id);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, id.hashCode(), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title.length() > 0 ? title : "Nhắc việc")
                .setContentText(body.length() > 0 ? body : "Đến giờ rồi")
                .setStyle(new Notification.BigTextStyle().bigText(body.length() > 0 ? body : "Đến giờ rồi"))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(tap);
        try {
            nm.notify(id.hashCode(), b.build());
        } catch (SecurityException ignored) {
            // notifications are turned off for the app
        }
    }

    static void ensureChannel(Context c, NotificationManager nm) {
        if (nm.getNotificationChannel(CHANNEL) != null) {
            return;
        }
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Nhắc việc", NotificationManager.IMPORTANCE_HIGH);
        ch.enableVibration(true);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
    }
}
