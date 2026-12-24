package bg.john.watch;

import java.nio.charset.Charset;
import java.util.Calendar;

/** Frames for HryFine-type watches. Based on github.com/jsphu/polosmart-pbs163-ble (MIT). */
final class Proto {
    static final Charset UTF8 = Charset.forName("UTF-8");
    static final int NONE = 0, PLAY = 1, PREV = 2, NEXT = 3;

    static byte[] frame(int category, int sub, byte[] p) {
        byte[] f = new byte[9 + p.length];
        int len = p.length + 5;
        f[0] = (byte) 0xDF; f[1] = (byte) (len >> 8); f[2] = (byte) len;
        f[4] = (byte) category; f[5] = 1; f[6] = (byte) sub;
        f[7] = (byte) (p.length >> 8); f[8] = (byte) p.length;
        System.arraycopy(p, 0, f, 9, p.length);
        int sum = 0;
        for (byte b : f) sum += b & 0xFF;
        f[3] = (byte) sum;
        return f;
    }

    /** UTF-8 cut at a character boundary, with zero bytes removed. */
    static byte[] text(String s, int max) {
        s = s.replace("\0", "");
        StringBuilder out = new StringBuilder();
        int used = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            int n = ch.getBytes(UTF8).length;
            if (used + n > max) break;
            if (n < 4) { out.append(ch); used += n; } // the watch font has no emoji
            i += Character.charCount(cp);
        }
        return out.toString().getBytes(UTF8);
    }

    private static byte[] join(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    static byte[] vibrate(boolean on) { return frame(2, 0x0B, new byte[]{(byte) (on ? 1 : 0)}); }
    static byte[] message(String s) { return frame(2, 0x12, join(new byte[]{11, 0, 0}, text(s, 120))); }
    static byte[] call(boolean on, String name) {
        return frame(2, 0x11, join(new byte[]{(byte) (on ? 1 : 0), 0}, text(name, 64)));
    }
    static byte[] switches() {
        byte[] p = new byte[12];
        java.util.Arrays.fill(p, (byte) 1);
        return frame(2, 0x0C, p);
    }

    static byte[] time(Calendar c) {
        long v = ((long) (c.get(Calendar.YEAR) - 2000) << 26) | ((long) (c.get(Calendar.MONTH) + 1) << 22)
                | (c.get(Calendar.DAY_OF_MONTH) << 17) | (c.get(Calendar.HOUR_OF_DAY) << 12)
                | (c.get(Calendar.MINUTE) << 6) | c.get(Calendar.SECOND);
        return frame(2, 0x01, new byte[]{(byte) (v >> 24), (byte) (v >> 16), (byte) (v >> 8), (byte) v});
    }

    static int temp(double celsius, boolean fahrenheit) {
        return (int) Math.round(fahrenheit ? celsius * 9 / 5 + 32 : celsius);
    }

    static byte[] weather(Calendar c, int code, double min, double max, double now, String city, boolean f) {
        int y = c.get(Calendar.YEAR);
        return frame(2, 0x1D, join(new byte[]{(byte) (y >> 8), (byte) y, (byte) (c.get(Calendar.MONTH) + 1),
                (byte) c.get(Calendar.DAY_OF_MONTH), 0, (byte) code, (byte) temp(min, f), (byte) temp(max, f),
                (byte) temp(now, f)}, text(city, 50)));
    }

    /** WMO weather code to: 0 sun, 1 cloudy, 2 overcast, 3 rain, 4 storm, 5 snow, 6 fog. */
    static int condition(int wmo) {
        if (wmo <= 1) return 0;
        if (wmo == 2) return 1;
        if (wmo == 3) return 2;
        if (wmo == 45 || wmo == 48) return 6;
        if (wmo >= 95) return 4;
        if ((wmo >= 71 && wmo <= 77) || wmo == 85 || wmo == 86) return 5;
        return 3;
    }

    /** Music button in a frame sent by the watch; button numbers differ between models. */
    static int button(byte[] d) {
        if (d.length < 7 || (d[0] & 0xFF) != 0xDF || d[4] != 0x0C) return NONE;
        switch (d[6]) {
            case 0x01: case 0x02: case 0x0A: case 0x0B: return PLAY;
            case 0x03: case 0x0C: return PREV;
            case 0x04: case 0x0D: return NEXT;
            default: return NONE;
        }
    }

    static String hex(byte[] d) {
        StringBuilder s = new StringBuilder();
        for (byte b : d) s.append(String.format("%02X ", b & 0xFF));
        return s.toString().trim();
    }
}
