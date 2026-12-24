package bg.john.watch;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Settings and training history, saved as JSON. */
final class Store {
    private static final String DEFAULTS = "{\"watch\":{\"addr\":\"\",\"on\":true},"
            + "\"city\":{\"name\":\"Sofia\",\"lat\":42.6977,\"lon\":23.3219,\"f\":true},"
            + "\"pomo\":{\"work\":25,\"short\":5,\"long\":15,\"rounds\":4},"
            + "\"water\":{\"on\":false,\"every\":60,\"from\":9,\"to\":21,\"goal\":8},"
            + "\"call\":{\"name\":\"Mom\",\"delay\":10},"
            + "\"pull\":{\"sets\":5,\"reps\":6,\"rest\":120},"
            + "\"run\":{\"split\":1000},\"alarms\":[]}";
    private final SharedPreferences sp;
    final JSONObject cfg, hist;

    Store(Context c) {
        sp = c.getSharedPreferences("watch", 0);
        cfg = parse(sp.getString("cfg", "{}"));
        hist = parse(sp.getString("hist", "{}"));
        JSONObject def = parse(DEFAULTS);
        try {
            for (Iterator<String> it = def.keys(); it.hasNext(); ) {
                String k = it.next();
                if (!cfg.has(k)) cfg.put(k, def.get(k));
            }
            for (String k : new String[]{"pull", "run"}) if (!hist.has(k)) hist.put(k, new JSONArray());
        } catch (JSONException ignored) { }
    }

    static JSONObject parse(String s) {
        try { return new JSONObject(s); } catch (Exception e) { return new JSONObject(); }
    }

    JSONObject sec(String k) { JSONObject o = cfg.optJSONObject(k); return o == null ? new JSONObject() : o; }
    JSONArray alarms() { return cfg.optJSONArray("alarms"); }
    void save() { sp.edit().putString("cfg", cfg.toString()).putString("hist", hist.toString()).apply(); }

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()); }

    int water() { return today().equals(hist.optString("waterDay")) ? hist.optInt("water") : 0; }

    void water(int n) throws JSONException { hist.put("waterDay", today()); hist.put("water", Math.max(0, n)); save(); }

    void log(String kind, JSONObject o) throws JSONException {
        o.put("day", today()); o.put("at", System.currentTimeMillis());
        hist.getJSONArray(kind).put(o);
        save();
    }

    void unlog(String kind, long at) throws JSONException {
        JSONArray a = hist.getJSONArray(kind), b = new JSONArray();
        for (int i = 0; i < a.length(); i++) if (a.getJSONObject(i).optLong("at") != at) b.put(a.get(i));
        hist.put(kind, b); save();
    }
}
