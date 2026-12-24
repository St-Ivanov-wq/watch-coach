package bg.john.watch;

import android.app.*;
import android.content.*;
import org.json.*;

/** Receives scheduled events and passes them to the service. */
public class Wake extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) { WatchService.start(c, i.getAction(), i.getIntExtra("id", 0)); }

    private static PendingIntent pi(Context c, String action, int id) {
        return PendingIntent.getBroadcast(c, id, new Intent(c, Wake.class).setAction(action).putExtra("id", id),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void alarmAt(Context c, int id, long when) {
        PendingIntent show = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.setAlarmClock(new AlarmManager.AlarmClockInfo(when, show), pi(c, "ALARM", id));
    }

    static void cancelAlarm(Context c, int id) {
        ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE)).cancel(pi(c, "ALARM", id));
    }

    /** Sets the next time for every alarm, the water reminder and the clock/weather refresh. */
    static void schedule(Context c, Store s) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        long now = System.currentTimeMillis();
        try {
            for (int i = 0; i < s.alarms().length(); i++) {
                JSONObject a = s.alarms().getJSONObject(i);
                long t = a.optBoolean("on") ? Calc.nextAlarm(now, a.getInt("h"), a.getInt("m"), a.optInt("days")) : -1;
                if (t > 0) alarmAt(c, a.getInt("id"), t); else cancelAlarm(c, a.getInt("id"));
            }
            JSONObject w = s.sec("water");
            PendingIntent wp = pi(c, "WATER", 0), sp = pi(c, "SYNC", 0);
            if (w.optBoolean("on")) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    Calc.nextWater(now, w.optInt("every", 60), w.optInt("from", 9), w.optInt("to", 21)), wp);
            else am.cancel(wp);
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, now + 3 * 3600000L, sp);
        } catch (JSONException ignored) {
        } catch (SecurityException e) { // exact alarms not allowed
            WatchService.problem = "Allow Alarms & reminders for this app in Android settings";
        }
    }
}
