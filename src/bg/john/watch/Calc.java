package bg.john.watch;

import java.util.Calendar;
import java.util.Locale;

/** Pure calculations, kept free of Android classes so they can be tested. */
final class Calc {
    /** Next time an alarm rings. days: bit 0 = Monday ... bit 6 = Sunday; 0 = once. */
    static long nextAlarm(long now, int hour, int minute, int days) {
        for (int i = 0; i <= 7; i++) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(now);
            c.add(Calendar.DAY_OF_MONTH, i);
            c.set(Calendar.HOUR_OF_DAY, hour); c.set(Calendar.MINUTE, minute);
            c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
            int bit = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7;
            if (c.getTimeInMillis() > now && (days == 0 || (days >> bit & 1) == 1)) return c.getTimeInMillis();
        }
        return -1;
    }

    /** Next water reminder inside the from-to hours of a day. */
    static long nextWater(long now, int every, int from, int to) {
        every = Math.max(10, every);
        if (to <= from) to = 24;
        for (int day = 0; day < 2; day++) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(now);
            c.add(Calendar.DAY_OF_MONTH, day);
            c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
            c.set(Calendar.HOUR_OF_DAY, from);
            for (int m = from * 60; m <= to * 60; m += every) {
                if (c.getTimeInMillis() > now) return c.getTimeInMillis();
                c.add(Calendar.MINUTE, every);
            }
        }
        return now + 86400000L;
    }

    static String clock(long sec) {
        sec = Math.max(0, sec);
        return sec >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60)
                : String.format(Locale.US, "%d:%02d", sec / 60, sec % 60);
    }

    /** GPS distance with filtering of bad fixes and standing-still drift. */
    static final class Track {
        double meters;
        private double lat, lon;
        private long time;
        private boolean has;

        void gap() { has = false; }

        void add(double la, double lo, double accuracy, long ms) {
            if (accuracy > 30) return;
            if (!has) { set(la, lo, ms); return; }
            double d = distance(lat, lon, la, lo);
            double dt = (ms - time) / 1000.0;
            if (dt <= 0 || d < Math.max(12, accuracy)) return;
            if (d / dt > 12) { if (dt > 10) set(la, lo, ms); return; } // GPS jump
            meters += d;
            set(la, lo, ms);
        }

        private void set(double la, double lo, long ms) { lat = la; lon = lo; time = ms; has = true; }

        static double distance(double a, double b, double c, double d) {
            double p = Math.toRadians(c - a), l = Math.toRadians(d - b);
            double h = Math.pow(Math.sin(p / 2), 2)
                    + Math.cos(Math.toRadians(a)) * Math.cos(Math.toRadians(c)) * Math.pow(Math.sin(l / 2), 2);
            return 12742000 * Math.asin(Math.sqrt(h));
        }
    }
}
