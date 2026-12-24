# Watch Coach

Android app that controls a TB39 smartwatch (HryFine type) directly over Bluetooth LE, without the manufacturer's app.

- Pomodoro timer, water reminders and fake calls on the watch
- Automatic time sync and weather (Open-Meteo)
- Pull-up sets with a rest timer, and GPS run tracking
- Alarm that stops only after a task: math, shaking, walking or typing

Set the Bluetooth address of your watch in the app under Setup.

`tools/watch.py` sends the same commands from a computer (`pip install bleak`).

## Build

On Ubuntu or Pop!_OS:

```
sudo apt install default-jdk aapt apksigner zipalign dalvik-exchange libandroid-23-java android-framework-res python3-pil
./build.sh
```

The first build creates `my.keystore`, the key that signs the app. Keep it private and backed up: Android only installs an update over the old version if both are signed with the same key.

Needs Android 8 or later.

Tests for the protocol and calculations are in `test/`.

## Credits

The watch protocol comes from [jsphu/polosmart-pbs163-ble](https://github.com/jsphu/polosmart-pbs163-ble) (MIT, see `THIRD_PARTY_LICENSE.txt`).
