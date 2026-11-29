package vn.trolyqlda.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String id = intent == null ? null : intent.getStringExtra(Reminders.EXTRA_ID);
        if (id != null) {
            Reminders.fire(context, id);
        }
    }
}
