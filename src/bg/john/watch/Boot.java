package bg.john.watch;
import android.content.*;
/** Restores alarms after a restart, update or clock change. */
public class Boot extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) { WatchService.start(c, "BOOT", 0); }
}
