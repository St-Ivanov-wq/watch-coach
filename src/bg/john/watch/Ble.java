package bg.john.watch;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.UUID;

/** Keeps the connection to the watch alive and writes frames one at a time. */
final class Ble extends BluetoothGattCallback {
    interface Listener { void onReady(); void onFrame(byte[] d); void onChange(); }

    private static final String TAIL = "-b5a3-f393-e0a9-e50e24dcca9f";
    private static final UUID SERVICE = UUID.fromString("6e400001" + TAIL), RX = UUID.fromString("6e400002" + TAIL),
            TX = UUID.fromString("6e400003" + TAIL);
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final UUID BAT_S = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID BAT_C = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");

    private static final class Item { byte[] data; long expires; }

    private final Context ctx;
    private final Listener listener;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Item> queue = new ArrayDeque<Item>();
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic rx;
    private String address;
    private boolean wanted, writing, scanning;
    private int attempts;
    String status = "Not connected";
    boolean ready;
    int battery = -1;

    Ble(Context c, Listener l) { ctx = c; listener = l; }

    void connect(String addr) {
        if (wanted && addr.equals(address) && (gatt != null || scanning)) return;
        drop();
        address = addr; wanted = true; attempts = 0;
        open();
    }

    void disconnect() { wanted = false; queue.clear(); drop(); say("Disconnected"); }

    /** keepMs: how long the frame may wait for a connection. */
    void send(byte[] data, long keepMs) {
        if (!ready && keepMs <= 0) return;
        Item i = new Item();
        i.data = data; i.expires = SystemClock.elapsedRealtime() + Math.max(keepMs, 5000);
        queue.add(i);
        pump();
    }

    private void say(String s) { status = s; listener.onChange(); }

    private void drop() {
        h.removeCallbacksAndMessages(null);
        stopScan();
        ready = false; writing = false; rx = null;
        if (gatt != null) { try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) { } gatt = null; }
    }

    private final Runnable open = new Runnable() { public void run() { open(); } };
    private final Runnable timeout = new Runnable() { public void run() { retry("Watch not answering"); } };

    private void open() {
        if (!wanted) return;
        try {
            BluetoothAdapter a = ((BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter();
            if (a == null || !a.isEnabled()) { say("Bluetooth is off"); h.postDelayed(open, 15000); return; }
            if (!BluetoothAdapter.checkBluetoothAddress(address)) { say("Set the watch address in Setup"); return; }
            attempts++;
            if (attempts == 3 && scan(a)) return;
            boolean patient = attempts > 4; // let Android wait for the watch in the background
            say(patient ? "Waiting for the watch" : "Connecting");
            gatt = a.getRemoteDevice(address).connectGatt(ctx, patient, this, BluetoothDevice.TRANSPORT_LE);
            if (!patient) h.postDelayed(timeout, 15000);
        } catch (SecurityException e) {
            say("Allow the Nearby devices permission");
        }
    }

    private final ScanCallback scanCb = new ScanCallback() {
        @Override public void onScanResult(int type, final ScanResult r) {
            h.post(new Runnable() { public void run() {
                if (scanning && r.getDevice().getAddress().equals(address)) { stopScan(); h.removeCallbacks(open); open(); }
            } });
        }
    };

    private boolean scan(BluetoothAdapter a) {
        try {
            BluetoothLeScanner s = a.getBluetoothLeScanner();
            if (s == null) return false;
            s.startScan(scanCb);
            scanning = true;
            say("Searching for the watch");
            h.postDelayed(new Runnable() { public void run() { if (scanning) { stopScan(); open(); } } }, 12000);
            return true;
        } catch (Exception e) { return false; }
    }

    private void stopScan() {
        if (!scanning) return;
        scanning = false;
        try {
            BluetoothLeScanner s = ((BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter().getBluetoothLeScanner();
            if (s != null) s.stopScan(scanCb);
        } catch (Exception ignored) { }
    }

    private void retry(String why) {
        drop();
        if (!wanted) return;
        say(why + ", retrying");
        h.postDelayed(open, Math.min(3000L * Math.max(1, attempts), 20000));
    }

    @Override public void onConnectionStateChange(final BluetoothGatt g, final int st, final int state) {
        h.post(new Runnable() { public void run() {
            if (g != gatt) return;
            if (state == BluetoothProfile.STATE_CONNECTED) {
                h.removeCallbacks(timeout);
                h.postDelayed(timeout, 15000);
                say("Connected, preparing");
                if (!g.requestMtu(256)) g.discoverServices();
            } else retry("Connection lost");
        } });
    }

    @Override public void onMtuChanged(final BluetoothGatt g, int mtu, int st) {
        h.post(new Runnable() { public void run() { if (g == gatt && !ready) g.discoverServices(); } });
    }

    @Override public void onServicesDiscovered(final BluetoothGatt g, int st) {
        h.post(new Runnable() { public void run() {
            if (g != gatt || rx != null) return;
            BluetoothGattService s = g.getService(SERVICE);
            if (s == null || s.getCharacteristic(RX) == null || s.getCharacteristic(TX) == null) {
                retry("Watch service not found"); return;
            }
            rx = s.getCharacteristic(RX);
            BluetoothGattCharacteristic tx = s.getCharacteristic(TX);
            g.setCharacteristicNotification(tx, true);
            BluetoothGattDescriptor d = tx.getDescriptor(CCCD);
            if (d != null) d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            if (d == null || !g.writeDescriptor(d)) readBattery();
        } });
    }

    @Override public void onDescriptorWrite(final BluetoothGatt g, BluetoothGattDescriptor d, int st) {
        h.post(new Runnable() { public void run() { if (g == gatt && !ready) readBattery(); } });
    }

    private void readBattery() {
        BluetoothGattService s = gatt.getService(BAT_S);
        BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(BAT_C);
        if (c == null || !gatt.readCharacteristic(c)) start();
    }

    @Override public void onCharacteristicRead(final BluetoothGatt g, final BluetoothGattCharacteristic c, final int st) {
        final byte[] v = c.getValue();
        h.post(new Runnable() { public void run() {
            if (g != gatt) return;
            if (st == 0 && v != null && v.length > 0) battery = v[0] & 0xFF;
            if (!ready) start();
        } });
    }

    private void start() {
        h.removeCallbacks(timeout);
        ready = true; attempts = 0;
        say("Connected");
        listener.onReady();
        pump();
    }

    private final Runnable writeStuck = new Runnable() { public void run() { writing = false; pump(); } };

    private void pump() {
        if (!ready || writing) return;
        Item i;
        do { i = queue.poll(); } while (i != null && i.expires < SystemClock.elapsedRealtime());
        if (i == null) return;
        rx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        rx.setValue(i.data);
        writing = true;
        if (!gatt.writeCharacteristic(rx)) queue.addFirst(i);
        h.postDelayed(writeStuck, 1000);
    }

    @Override public void onCharacteristicWrite(final BluetoothGatt g, BluetoothGattCharacteristic c, int st) {
        h.post(new Runnable() { public void run() {
            if (g != gatt) return;
            h.removeCallbacks(writeStuck);
            h.postDelayed(writeStuck, 60); // small gap so the watch can keep up
        } });
    }

    @Override public void onCharacteristicChanged(final BluetoothGatt g, BluetoothGattCharacteristic c) {
        final byte[] v = c.getValue() == null ? new byte[0] : c.getValue().clone();
        h.post(new Runnable() { public void run() { if (g == gatt) listener.onFrame(v); } });
    }
}
