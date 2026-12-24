"""Control a TB39 "Smartwatch" (HryFine type) over Bluetooth LE.

Setup:  pip install bleak
Usage:
  python watch.py info
  python watch.py vibrate 3
  python watch.py message "Hello from my laptop"
  python watch.py call "John" 5

Protocol from github.com/jsphu/polosmart-pbs163-ble (MIT).
Close HryFine and nRF Connect first: the watch accepts one connection.
"""
import argparse
import asyncio

ADDRESS = "AA:BB:CC:DD:EE:FF"  # your watch, or use --address
RX = "6e400002-b5a3-f393-e0a9-e50e24dcca9f"  # laptop -> watch
TX = "6e400003-b5a3-f393-e0a9-e50e24dcca9f"  # watch -> laptop
BATTERY = "00002a19-0000-1000-8000-00805f9b34fb"

VIBRATE, CALL, MESSAGE = 0x0B, 0x11, 0x12
TEXT_ONLY = 11  # message type without an app icon


def frame(sub, payload, category=0x02):
    """DF | length(2) | checksum | category | 01 | sub | payload length(2) | payload"""
    head = bytes([0xDF]) + (len(payload) + 5).to_bytes(2, "big")
    body = bytes([category, 0x01, sub]) + len(payload).to_bytes(2, "big") + payload
    return head + bytes([sum(head + body) & 0xFF]) + body


def encode(text, limit=196):
    """UTF-8 without zero bytes, cut without splitting a character."""
    raw = text.replace("\0", "").encode("utf-8")[:limit]
    return raw.decode("utf-8", "ignore").encode("utf-8")


async def send(client, sub, payload):
    data = frame(sub, payload)
    print("->", data.hex(" "))
    await client.write_gatt_char(RX, data, response=False)


async def vibrate(client, seconds):
    try:
        for _ in range(max(1, round(seconds / 0.85))):
            await send(client, VIBRATE, b"\x01")
            await asyncio.sleep(0.85)
    finally:
        await send(client, VIBRATE, b"\x00")


async def call(client, name, seconds):
    try:
        await send(client, CALL, b"\x01\x00" + encode(name))
        await asyncio.sleep(seconds)
    finally:
        await send(client, CALL, b"\x00\x00")


async def info(client):
    print("Battery:", (await client.read_gatt_char(BATTERY))[0], "%")
    for service in client.services:
        print(service.uuid)
        for ch in service.characteristics:
            print("   ", ch.uuid, ",".join(ch.properties))
            # Read only the standard Device Information text fields
            if service.uuid.startswith("0000180a") and "read" in ch.properties:
                try:
                    print("       =", bytes(await client.read_gatt_char(ch)))
                except Exception as e:
                    print("       could not read:", e)


async def main(args):
    from bleak import BleakClient, BleakScanner

    print("Searching for the watch...")
    device = await BleakScanner.find_device_by_address(args.address, timeout=15)
    if device is None:
        raise SystemExit("Watch not found. Close HryFine/nRF Connect and wake the watch.")
    async with BleakClient(device) as client:
        await client.start_notify(TX, lambda _, d: print("<-", bytes(d).hex(" ")))
        if args.cmd == "info":
            await info(client)
        elif args.cmd == "vibrate":
            await vibrate(client, args.seconds)
        elif args.cmd == "message":
            await send(client, MESSAGE, bytes([TEXT_ONLY, 0, 0]) + encode(args.text))
        elif args.cmd == "call":
            await call(client, args.name, args.seconds)
        await asyncio.sleep(1)  # time for the watch to answer


def parse():
    p = argparse.ArgumentParser()
    p.add_argument("--address", default=ADDRESS)
    s = p.add_subparsers(dest="cmd", required=True)
    s.add_parser("info")
    v = s.add_parser("vibrate")
    v.add_argument("seconds", type=float, nargs="?", default=2)
    m = s.add_parser("message")
    m.add_argument("text")
    c = s.add_parser("call")
    c.add_argument("name")
    c.add_argument("seconds", type=float, nargs="?", default=5)
    return p.parse_args()


if __name__ == "__main__":
    asyncio.run(main(parse()))
