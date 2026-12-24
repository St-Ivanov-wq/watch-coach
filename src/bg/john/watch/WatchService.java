package bg.john.watch;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.*;
import android.media.*;
import android.os.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

/** Runs every timer, so they continue with the screen off. All state is used on the main thread. */
public class WatchService extends Service implements Ble.Listener, LocationListener {
    static WatchService me;
    static volatile String state = "{}";
    static String problem = "";

    private final Handler h = new Handler(Looper.getMainLooper());
    private Store store;
    private Ble ble;
    private PowerManager.WakeLock busy, brief;
    private MediaPlayer player;
    private final ArrayDeque<String> log = new ArrayDeque<String>();
    private String weather = "";
    private byte[] weatherFrame;
    private long weatherAt;

    // Pomodoro
    private boolean pomoOn, pomoPaused;
    private String phase = "work";
    private int round;
    private long phaseEnd, pomoLeft;
    // Fake call
    private long callAt, callEnd;
    private String callName = "";
    // Pull-ups
    private boolean pull;
    private JSONArray sets = new JSONArray();
    private long restEnd;
    // Run
    private boolean run, runPaused;
    private Calc.Track track = new Calc.Track();
    private long runBase, runFrom, lastFix, splitTime;
    private int splits;
    // Ringing alarm
    private JSONObject ringing;
    private long ringEnd;

    static void start(Context c, String action, int id) {
        Intent i = new Intent(c, WatchService.class).setAction(action).putExtra("id", id);
        try { Context.class.getMethod("startForegroundService", Intent.class).invoke(c, i); }
        catch (Exception e) { problem = "Android blocked the background service. Open the app again."; }
    }

    static long up() { return SystemClock.elapsedRealtime(); }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        me = this;
        store = new Store(this);
        ble = new Ble(this, this);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        busy = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "watch:busy"); busy.setReferenceCounted(false);
        brief = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "watch:brief"); brief.setReferenceCounted(false);
        channel("link", "Connection", 2);
        channel("alerts", "Timers and reminders", 4);
        channel("alarm", "Alarms", 4);
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { reconnect(); }
        }, new IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED));
    }

    private void channel(String id, String name, int importance) {
        try {
            Class<?> k = Class.forName("android.app.NotificationChannel");
            Object ch = k.getConstructor(String.class, CharSequence.class, int.class).newInstance(id, name, importance);
            if (id.equals("alarm")) k.getMethod("setSound", android.net.Uri.class, AudioAttributes.class).invoke(ch, null, null);
            NotificationManager.class.getMethod("createNotificationChannel", k)
                    .invoke(getSystemService(NOTIFICATION_SERVICE), ch);
        } catch (Exception ignored) { }
    }

    private Notification.Builder note(String channel, String title, String text) {
        Notification.Builder b;
        try { b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(this, channel); }
        catch (Exception e) { b = new Notification.Builder(this); }
        return b.setSmallIcon(R.drawable.stat).setContentTitle(title).setContentText(text)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
    }

    private String shown = "";

    private void foreground() {
        String s = summary();
        shown = s;
        try { startForeground(1, note("link", "Watch Coach", s).setOngoing(true).setOnlyAlertOnce(true).build()); }
        catch (Exception e) { problem = "Android blocked the background service. Open the app again."; }
    }

    private String summary() {
        if (run) return "Running, " + km(track.meters) + " km";
        if (pull) return "Pull-ups, set " + (sets.length() + 1);
        if (pomoOn) return phase.equals("work") ? "Pomodoro: focus" : "Pomodoro: break";
        return "Watch: " + ble.status.toLowerCase(Locale.US);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        foreground();
        brief.acquire(30000);
        String a = i == null || i.getAction() == null ? "" : i.getAction();
        reconnect();
        try {
            if (a.equals("ALARM")) ring(i.getIntExtra("id", 0));
            else if (a.equals("WATER") && store.sec("water").optBoolean("on")) {
                alert("Drink water\n" + store.water() + " of " + store.sec("water").optInt("goal") + " glasses", 600000);
            } else if (a.equals("SYNC")) { syncTime(); fetchWeather(); }
        } catch (Exception e) { problem = "Error: " + e.getMessage(); }
        Wake.schedule(this, store);
        publish();
        return START_STICKY;
    }

    private void reconnect() {
        JSONObject w = store.sec("watch");
        if (w.optBoolean("on", true)) ble.connect(w.optString("addr").toUpperCase(Locale.US));
        publish();
    }

    // ---- Watch ----
    @Override public void onReady() {
        ble.send(Proto.switches(), 5000);
        syncTime();
        if (weatherFrame != null) ble.send(weatherFrame, 5000);
        if (System.currentTimeMillis() - weatherAt > 3600000) fetchWeather();
    }

    @Override public void onChange() { publish(); if (!summary().equals(shown)) foreground(); }

    @Override public void onFrame(byte[] d) {
        note("From watch: " + Proto.hex(d));
        int b = Proto.button(d);
        if (b == Proto.PLAY && pull) { if (restEnd > 0) restEnd = up(); else setDone(store.sec("pull").optInt("reps")); }
        else if (b == Proto.PLAY && run) pauseRun();
        else if (b == Proto.PLAY && pomoOn) pausePomo();
        else if (b == Proto.NEXT && pomoOn) nextPhase();
        publish();
    }

    private void note(String s) {
        Calendar c = Calendar.getInstance();
        log.addFirst(String.format(Locale.US, "%tT  %s", c, s));
        while (log.size() > 12) log.removeLast();
    }

    private void syncTime() { ble.send(Proto.time(Calendar.getInstance()), 0); }

    /** Text and buzz on the watch; also a phone notification when the watch is away. */
    private void alert(String text, long keepMs) {
        note("Alert: " + text.replace('\n', ' '));
        ble.send(Proto.message(text), keepMs);
        ble.send(Proto.vibrate(true), keepMs);
        if (!ble.ready) ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                .notify(2, note("alerts", "Watch Coach", text.replace('\n', ' ')).setAutoCancel(true).build());
    }

    // ---- Clock that drives all timers ----
    private boolean active() { return (pomoOn && !pomoPaused) || callAt > 0 || callEnd > 0 || pull || run || ringing != null; }

    private final Runnable tick = new Runnable() { public void run() { tick(); } };

    private void wakeUp() {
        h.removeCallbacks(tick);
        if (active()) { if (!busy.isHeld()) busy.acquire(); h.post(tick); }
        else { if (busy.isHeld()) busy.release(); publish(); }
    }

    private void tick() {
        long now = up();
        if (pomoOn && !pomoPaused && now >= phaseEnd) nextPhase();
        if (callAt > 0 && now >= callAt) {
            callAt = 0; callEnd = now + 25000;
            ble.send(Proto.call(true, callName), 5000);
        }
        if (callEnd > 0 && now >= callEnd) stopCall();
        if (pull && restEnd > 0 && now >= restEnd) {
            restEnd = 0;
            alert("GO! Set " + (sets.length() + 1) + "\n" + store.sec("pull").optInt("reps") + " pull-ups", 5000);
        }
        if (ringing != null) {
            ble.send(Proto.vibrate(true), 0);
            if (now >= ringEnd) stopRing();
        }
        if (!summary().equals(shown)) foreground();
        publish();
        h.removeCallbacks(tick);
        if (active()) h.postDelayed(tick, ringing != null ? 850 : 500);
        else if (busy.isHeld()) busy.release();
    }

    // ---- Pomodoro ----
    private void setPhase(String p, String text) {
        phase = p; pomoPaused = false;
        int min = store.sec("pomo").optInt(p, 5);
        phaseEnd = up() + min * 60000L;
        alert(text + "\n" + min + " min", 5000);
    }

    private void nextPhase() {
        int rounds = Math.max(1, store.sec("pomo").optInt("rounds", 4));
        if (phase.equals("work")) {
            round++;
            if (round % rounds == 0) setPhase("long", "Long break");
            else setPhase("short", "Break " + round + "/" + rounds);
        } else setPhase("work", "Focus");
    }

    private void pausePomo() {
        if (pomoPaused) phaseEnd = up() + pomoLeft; else pomoLeft = phaseEnd - up();
        pomoPaused = !pomoPaused;
        wakeUp();
    }

    // ---- Fake call ----
    private void stopCall() { callAt = 0; if (callEnd > 0) { callEnd = 0; ble.send(Proto.call(false, ""), 5000); } }

    // ---- Pull-ups ----
    private void setDone(int reps) {
        if (!pull) return;
        sets.put(Math.max(0, reps));
        JSONObject p = store.sec("pull");
        if (sets.length() >= p.optInt("sets", 5)) { finishPull(); return; }
        restEnd = up() + p.optInt("rest", 120) * 1000L;
        ble.send(Proto.message("Set " + sets.length() + ": " + reps + "\nRest " + Calc.clock(p.optInt("rest", 120))), 5000);
    }

    private void finishPull() {
        pull = false; restEnd = 0;
        int total = 0;
        for (int i = 0; i < sets.length(); i++) total += sets.optInt(i);
        try { if (total > 0) store.log("pull", new JSONObject().put("sets", sets).put("total", total)); } catch (JSONException ignored) { }
        alert("Workout done\n" + total + " pull-ups", 5000);
        sets = new JSONArray();
    }

    // ---- Running ----
    private static String km(double m) { return String.format(Locale.US, "%.2f", m / 1000); }
    private long runMs() { return runBase + (run && !runPaused ? up() - runFrom : 0); }
    private String pace() { return track.meters < 50 ? "-" : Calc.clock(Math.round(runMs() / track.meters)); }

    private void startRun() {
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) { problem = "Turn on Location to track a run"; return; }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this, Looper.getMainLooper());
        } catch (Exception e) { problem = "Allow Location to track a run"; return; }
        problem = "";
        track = new Calc.Track();
        run = true; runPaused = false; runBase = 0; runFrom = up(); splits = 0; splitTime = 0; lastFix = 0;
        alert("Run started", 5000);
    }

    private void pauseRun() {
        if (runPaused) runFrom = up(); else runBase = runMs();
        runPaused = !runPaused;
        track.gap();
        ble.send(Proto.message(runPaused ? "Run paused" : "Run resumed"), 5000);
    }

    private void stopRun(boolean save) {
        long ms = runMs();
        try { ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(this); } catch (Exception ignored) { }
        String pace = pace();
        run = false;
        if (save && track.meters >= 50) try {
            store.log("run", new JSONObject().put("m", Math.round(track.meters)).put("sec", ms / 1000).put("pace", pace));
        } catch (JSONException ignored) { }
        ble.send(Proto.message("Run done " + km(track.meters) + " km\n" + Calc.clock(ms / 1000) + "\n" + pace + " /km"), 5000);
    }

    @Override public void onLocationChanged(Location l) {
        if (!run) return;
        if (l.getAccuracy() <= 30) lastFix = up();
        if (runPaused) return;
        track.add(l.getLatitude(), l.getLongitude(), l.getAccuracy(), l.getElapsedRealtimeNanos() / 1000000);
        int split = Math.max(100, store.sec("run").optInt("split", 1000));
        if (track.meters >= (splits + 1) * (double) split) {
            splits = (int) (track.meters / split);
            long t = runMs(), lap = t - splitTime;
            splitTime = t;
            alert(km(splits * split) + " km\n" + Calc.clock(t / 1000) + "\nlap " + Calc.clock(lap / 1000), 5000);
        }
    }
    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }

    // ---- Alarm ----
    private void ring(int id) throws JSONException {
        JSONObject a = null;
        if (id == -1) a = new JSONObject().put("label", "Test alarm").put("task", "math").put("n", 2);
        for (int i = 0; i < store.alarms().length(); i++) {
            JSONObject x = store.alarms().getJSONObject(i);
            if (x.getInt("id") == id && x.optBoolean("on")) {
                a = x;
                if (x.optInt("days") == 0) { x.put("on", false); store.save(); }
            }
        }
        if (a == null) return;
        ringing = new JSONObject(a.toString());
        ringEnd = up() + 15 * 60000;
        String label = a.optString("label").isEmpty() ? "Alarm" : a.optString("label");
        ble.send(Proto.message(label), 60000);
        sound();
        PendingIntent full = PendingIntent.getActivity(this, 1,
                new Intent(this, AlarmActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(3, note("alarm", label, "Tap to do the task and stop it")
                .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true).setContentIntent(full).setFullScreenIntent(full, true).build());
        wakeUp();
    }

    private void sound() {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) < max / 2)
                am.setStreamVolume(AudioManager.STREAM_ALARM, max / 2, 0);
        } catch (Exception ignored) { }
        for (int type : new int[]{RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE}) try {
            if (player != null) player.release();
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            player.setDataSource(this, RingtoneManager.getActualDefaultRingtoneUri(this, type));
            player.setLooping(true);
            player.prepare(); player.start();
            break;
        } catch (Exception ignored) { }
        ((Vibrator) getSystemService(VIBRATOR_SERVICE)).vibrate(new long[]{0, 600, 500}, 0,
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
    }

    private void stopRing() {
        ringing = null;
        if (player != null) { player.release(); player = null; }
        ((Vibrator) getSystemService(VIBRATOR_SERVICE)).cancel();
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(3);
        ble.send(Proto.vibrate(false), 0);
    }

    // ---- Weather (Open-Meteo, no account needed) ----
    private static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000); c.setReadTimeout(10000);
        try {
            Scanner s = new Scanner(c.getInputStream(), "UTF-8").useDelimiter("\\A");
            return s.hasNext() ? s.next() : "";
        } finally { c.disconnect(); }
    }

    private void fetchWeather() {
        final JSONObject c = store.sec("city");
        final String name = c.optString("name");
        final String url = "https://api.open-meteo.com/v1/forecast?latitude=" + c.optDouble("lat") + "&longitude=" + c.optDouble("lon")
                + "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1";
        final boolean f = c.optBoolean("f", true);
        new Thread() { public void run() {
            try {
                JSONObject o = new JSONObject(get(url)), cur = o.getJSONObject("current"), day = o.getJSONObject("daily");
                final double t = cur.getDouble("temperature_2m"), hi = day.getJSONArray("temperature_2m_max").getDouble(0),
                        lo = day.getJSONArray("temperature_2m_min").getDouble(0);
                final int code = Proto.condition(cur.getInt("weather_code"));
                h.post(new Runnable() { public void run() {
                    String[] n = {"sunny", "partly cloudy", "overcast", "rain", "storm", "snow", "fog"};
                    weather = name + ": " + Math.round(t) + "°C, " + n[code] + " (" + Math.round(lo) + " to " + Math.round(hi) + "°C)";
                    weatherAt = System.currentTimeMillis();
                    weatherFrame = Proto.weather(Calendar.getInstance(), code, lo, hi, t, name, f);
                    ble.send(weatherFrame, 0);
                    publish();
                } });
            } catch (final Exception e) {
                h.post(new Runnable() { public void run() { note("Weather failed: " + e.getMessage()); publish(); } });
            }
        } }.start();
    }

    private void findCity(final String q) {
        new Thread() { public void run() {
            JSONObject r = null;
            try {
                r = new JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&name="
                        + URLEncoder.encode(q, "UTF-8"))).getJSONArray("results").getJSONObject(0);
            } catch (Exception ignored) { }
            final JSONObject c = r;
            h.post(new Runnable() { public void run() {
                try {
                    if (c == null) { problem = "Town not found, or no internet"; publish(); return; }
                    problem = "";
                    store.sec("city").put("name", c.getString("name")).put("lat", c.getDouble("latitude")).put("lon", c.getDouble("longitude"));
                    store.save(); fetchWeather(); publish();
                } catch (JSONException ignored) { }
            } });
        } }.start();
    }

    // ---- Commands from the screens ----
    static void cmd(final String name, final String json) {
        new Handler(Looper.getMainLooper()).post(new Runnable() { public void run() {
            if (me != null) try { me.handle(name, Store.parse(json)); } catch (Exception e) { problem = "Error: " + e.getMessage(); }
        } });
    }

    private void handle(String n, JSONObject o) throws JSONException {
        switch (n) {
            case "set": { // merge values into one settings section
                JSONObject s = store.sec(o.getString("sec")), v = o.getJSONObject("val");
                for (Iterator<String> it = v.keys(); it.hasNext(); ) { String k = it.next(); s.put(k, v.get(k)); }
                store.save(); Wake.schedule(this, store);
                break;
            }
            case "connect": store.sec("watch").put("on", true); store.save(); ble.disconnect(); reconnect(); break;
            case "connectIfOn": reconnect(); if (!ble.ready && store.sec("watch").optBoolean("on", true)) { ble.disconnect(); reconnect(); } break;
            case "disconnect": store.sec("watch").put("on", false); store.save(); ble.disconnect(); break;
            case "find": ble.send(Proto.vibrate(true), 0); break;
            case "message": ble.send(Proto.message(o.optString("text")), 0); break;
            case "time": syncTime(); break;
            case "weather": fetchWeather(); break;
            case "city": findCity(o.optString("q")); break;
            case "glass": store.water(store.water() + o.optInt("n", 1)); break;
            case "call":
                stopCall();
                callName = store.sec("call").optString("name", "Mom");
                callAt = up() + store.sec("call").optInt("delay") * 1000L + 1;
                break;
            case "callStop": stopCall(); break;
            case "pomoStart": pomoOn = true; round = 0; setPhase("work", "Focus"); break;
            case "pomoPause": if (pomoOn) pausePomo(); break;
            case "pomoSkip": if (pomoOn) nextPhase(); break;
            case "pomoStop": pomoOn = false; pomoPaused = false; break;
            case "pullStart":
                pull = true; sets = new JSONArray(); restEnd = 0;
                alert("Set 1\n" + store.sec("pull").optInt("reps") + " pull-ups", 5000);
                break;
            case "pullDone": setDone(o.optInt("reps")); break;
            case "pullSkip": if (restEnd > 0) restEnd = up(); break;
            case "pullFinish": if (pull) finishPull(); break;
            case "runStart": if (!run) { foreground(); startRun(); } break;
            case "runPause": if (run) pauseRun(); break;
            case "runStop": if (run) stopRun(true); break;
            case "unlog": store.unlog(o.getString("kind"), o.getLong("at")); break;
            case "alarmSave": {
                JSONArray a = store.alarms();
                if (!o.has("id")) o.put("id", (int) (System.currentTimeMillis() / 1000 % 1000000000L));
                boolean found = false;
                for (int i = 0; i < a.length(); i++) if (a.getJSONObject(i).getInt("id") == o.getInt("id")) { a.put(i, o); found = true; }
                if (!found) a.put(o);
                store.save(); Wake.schedule(this, store);
                break;
            }
            case "alarmDelete": {
                JSONArray b = new JSONArray();
                for (int i = 0; i < store.alarms().length(); i++)
                    if (store.alarms().getJSONObject(i).getInt("id") != o.getInt("id")) b.put(store.alarms().get(i));
                Wake.cancelAlarm(this, o.getInt("id"));
                store.cfg.put("alarms", b); store.save();
                break;
            }
            case "alarmTest": Wake.alarmAt(this, -1, System.currentTimeMillis() + 10000); break;
            case "alarmDone": stopRing(); break;
            case "clearProblem": problem = ""; break;
        }
        wakeUp();
        publish();
    }

    private void publish() {
        long now = up();
        try {
            JSONObject s = new JSONObject();
            s.put("status", ble.status).put("ready", ble.ready).put("battery", ble.battery).put("problem", problem)
                    .put("weather", weather).put("water", store.water()).put("cfg", store.cfg).put("hist", store.hist);
            s.put("call", callEnd > 0 ? "ringing" : callAt > 0 ? "in " + Calc.clock((callAt - now) / 1000 + 1) : "");
            if (pomoOn) s.put("pomo", new JSONObject().put("phase", phase).put("round", round).put("paused", pomoPaused)
                    .put("left", Calc.clock(((pomoPaused ? pomoLeft : phaseEnd - now) + 999) / 1000)));
            if (pull) s.put("pull", new JSONObject().put("sets", sets).put("rest", restEnd > 0 ? Calc.clock((restEnd - now + 999) / 1000) : ""));
            if (run) s.put("run", new JSONObject().put("km", km(track.meters)).put("time", Calc.clock(runMs() / 1000))
                    .put("pace", pace()).put("paused", runPaused).put("gps", lastFix > 0 && now - lastFix < 10000));
            if (ringing != null) s.put("ringing", ringing);
            s.put("log", new JSONArray(log));
            state = s.toString();
        } catch (JSONException ignored) { }
    }

    @Override public void onDestroy() { if (run) stopRun(true); stopRing(); ble.disconnect(); if (busy.isHeld()) busy.release(); me = null; super.onDestroy(); }
}
