package bg.john.watch;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.*;
import android.os.*;
import android.view.WindowManager;
import android.webkit.*;

/** Full-screen alarm that closes only when the chosen task is finished. */
public class AlarmActivity extends Activity implements SensorEventListener {
    private WebView web;
    private SensorManager sm;
    private volatile int count;
    private long last;

    class Bridge {
        @JavascriptInterface public String state() { return WatchService.state; }
        @JavascriptInterface public int count() { return count; }
        @JavascriptInterface public void done() {
            WatchService.cmd("alarmDone", "{}");
            runOnUiThread(new Runnable() { public void run() { finish(); } });
        }
        /** Starts counting shakes or steps. False if this phone cannot do it. */
        @JavascriptInterface public boolean sense(String task) {
            boolean steps = task.equals("steps");
            if (steps && Build.VERSION.SDK_INT >= 29
                    && checkSelfPermission("android.permission.ACTIVITY_RECOGNITION") != PackageManager.PERMISSION_GRANTED) return false;
            Sensor s = sm.getDefaultSensor(steps ? Sensor.TYPE_STEP_DETECTOR : Sensor.TYPE_ACCELEROMETER);
            return s != null && sm.registerListener(AlarmActivity.this, s, SensorManager.SENSOR_DELAY_GAME);
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        web = MainActivity.page(this, new Bridge(), "alarm.html");
    }

    @Override public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_STEP_DETECTOR) { count++; return; }
        double g = Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / 9.81;
        long now = SystemClock.elapsedRealtime();
        if (g > 2.2 && now - last > 300) { last = now; count++; }
    }
    @Override public void onAccuracyChanged(Sensor s, int a) { }
    @Override public void onBackPressed() { }
    @Override protected void onDestroy() { sm.unregisterListener(this); web.destroy(); super.onDestroy(); }
}
