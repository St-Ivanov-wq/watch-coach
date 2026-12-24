package bg.john.watch;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.*;
import java.util.ArrayList;

public class MainActivity extends Activity {
    WebView web;

    /** Functions the pages in assets/ can call. */
    class Bridge {
        @JavascriptInterface public String state() { return WatchService.state; }
        @JavascriptInterface public void cmd(String name, String json) { WatchService.cmd(name, json); }
        /** True if the permission is already given; otherwise Android asks for it. */
        @JavascriptInterface public boolean allow(final String what) {
            final String p = what.equals("location") ? Manifest.permission.ACCESS_FINE_LOCATION : "android.permission.ACTIVITY_RECOGNITION";
            if (what.equals("steps") && Build.VERSION.SDK_INT < 29) return true;
            if (checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) return true;
            runOnUiThread(new Runnable() { public void run() {
                requestPermissions(what.equals("location") ? new String[]{p, Manifest.permission.ACCESS_COARSE_LOCATION} : new String[]{p}, 2);
            } });
            return false;
        }
        @JavascriptInterface public void battery() {
            runOnUiThread(new Runnable() { public void run() {
                try { startActivity(new Intent("android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", Uri.parse("package:" + getPackageName()))); }
                catch (Exception e) { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
            } });
        }
        @JavascriptInterface public void openAlarm() {
            startActivity(new Intent(MainActivity.this, AlarmActivity.class));
        }
    }

    /** Local page with room left for the status bar, navigation bar and keyboard. */
    static WebView page(Activity a, Object bridge, String file) {
        WebView w = new WebView(a);
        w.setBackgroundColor(0xFF10161C);
        w.getSettings().setJavaScriptEnabled(true);
        w.addJavascriptInterface(bridge, "App");
        w.setWebChromeClient(new WebChromeClient());
        android.widget.FrameLayout f = new android.widget.FrameLayout(a);
        f.setBackgroundColor(0xFF10161C);
        f.addView(w);
        f.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets i) {
                v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(), i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
                return i.consumeSystemWindowInsets();
            }
        });
        a.setContentView(f);
        w.loadUrl("file:///android_asset/" + file);
        return w;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = page(this, new Bridge(), "index.html");
        ArrayList<String> need = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 31) { need.add("android.permission.BLUETOOTH_CONNECT"); need.add("android.permission.BLUETOOTH_SCAN"); }
        if (Build.VERSION.SDK_INT >= 33) need.add("android.permission.POST_NOTIFICATIONS");
        for (int i = need.size() - 1; i >= 0; i--)
            if (checkSelfPermission(need.get(i)) == PackageManager.PERMISSION_GRANTED) need.remove(i);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
    }

    @Override protected void onResume() { super.onResume(); web.onResume(); WatchService.start(this, "OPEN", 0); }
    @Override protected void onPause() { web.onPause(); super.onPause(); }
    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { if (c == 1) WatchService.cmd("connectIfOn", "{}"); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }
}
