#!/usr/bin/env python3
"""
Zero-typing Wireless Debugging helper for Pixel 10 on macOS.
Generates a crisp QR code PNG using macOS CoreImage and opens it in Preview,
auto-discovers the phone over adb mDNS, pairs it, and connects it automatically.
"""

import argparse
import os
import secrets
import struct
import subprocess
import sys
import time
import zlib


QR_PNG_PATH = "/tmp/dnd-haptics-adb-qr.png"


def run_adb(*args: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["adb", *args],
        capture_output=True,
        text=True,
    )


def connected_devices() -> list[str]:
    res = run_adb("devices")
    devices = []
    for line in res.stdout.splitlines()[1:]:
        parts = line.split()
        if len(parts) >= 2 and parts[1] == "device":
            devices.append(parts[0])
    return devices


def discover_mdns(service_substr: str) -> list[tuple[str, str]]:
    res = run_adb("mdns", "services")
    matches = []
    for line in res.stdout.splitlines():
        if service_substr in line:
            parts = line.split()
            if len(parts) >= 3:
                matches.append((parts[0], parts[-1]))
    return matches


def _png_chunk(chunk_type: bytes, data: bytes) -> bytes:
    chunk = chunk_type + data
    return struct.pack(">I", len(data)) + chunk + struct.pack(">I", zlib.crc32(chunk) & 0xFFFFFFFF)


def generate_qr_png(payload: str, out_path: str) -> None:
    """Render a crisp nearest-neighbor black-on-white QR PNG with quiet zone."""
    jxa = f"""
ObjC.import("CoreImage");
ObjC.import("AppKit");
const str = $.NSString.alloc.initWithUTF8String({payload!r});
const data = str.dataUsingEncoding($.NSUTF8StringEncoding);
const filter = $.CIFilter.filterWithName("CIQRCodeGenerator");
filter.setValueForKey(data, "inputMessage");
filter.setValueForKey("M", "inputCorrectionLevel");
const ciImage = filter.outputImage;
const srcW = Math.round(ciImage.extent.size.width);
const srcH = Math.round(ciImage.extent.size.height);
const srcRep = $.NSBitmapImageRep.alloc.initWithCIImage(ciImage);
const rows = [];
for (let y = 0; y < srcH; y++) {{
  let row = "";
  for (let x = 0; x < srcW; x++) {{
    row += srcRep.colorAtXY(x, y).redComponent < 0.5 ? "1" : "0";
  }}
  rows.push(row);
}}
rows.join("\\n");
"""
    res = subprocess.run(
        ["osascript", "-l", "JavaScript", "-e", jxa],
        capture_output=True,
        text=True,
        check=True,
    )
    matrix = [line.strip() for line in res.stdout.splitlines() if line.strip()]
    quiet = 4
    scale = 16
    src_h = len(matrix)
    src_w = len(matrix[0])
    out_w = (src_w + quiet * 2) * scale
    out_h = (src_h + quiet * 2) * scale

    white_row = b"\x00" + (b"\xff" * out_w)
    raw = bytearray()
    for _ in range(quiet * scale):
        raw.extend(white_row)
    for row in matrix:
        pixels = bytearray(b"\xff" * (quiet * scale))
        for ch in row:
            pixels.extend((b"\x00" if ch == "1" else b"\xff") * scale)
        pixels.extend(b"\xff" * (quiet * scale))
        scanline = b"\x00" + bytes(pixels)
        for _ in range(scale):
            raw.extend(scanline)
    for _ in range(quiet * scale):
        raw.extend(white_row)

    ihdr = struct.pack(">IIBBBBB", out_w, out_h, 8, 0, 0, 0, 0)  # 8-bit grayscale
    png = (
        b"\x89PNG\r\n\x1a\n"
        + _png_chunk(b"IHDR", ihdr)
        + _png_chunk(b"IDAT", zlib.compress(bytes(raw), 9))
        + _png_chunk(b"IEND", b"")
    )
    with open(out_path, "wb") as f:
        f.write(png)


def wait_for_connect(timeout_sec: int = 30) -> bool:
    deadline = time.time() + timeout_sec
    tried: set[str] = set()
    while time.time() < deadline:
        devs = connected_devices()
        if devs:
            print(f"Connected: {', '.join(devs)}")
            return True
        for _, addr in discover_mdns("_adb-tls-connect._tcp"):
            if addr not in tried:
                print(f"Connecting to {addr}...")
                run_adb("connect", addr)
                tried.add(addr)
        time.sleep(0.5)
    return bool(connected_devices())


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Auto-pair and connect a Pixel over Wireless Debugging without typing IPs or ports."
    )
    parser.add_argument(
        "--code",
        action="store_true",
        help="Use 6-digit pairing code mode instead of QR code (still auto-discovers IP and port).",
    )
    parser.add_argument(
        "--timeout",
        type=int,
        default=120,
        help="Seconds to wait for pairing broadcast (default: 120).",
    )
    args = parser.parse_args()

    run_adb("start-server")

    existing = connected_devices()
    if existing:
        print(f"Already connected via ADB: {', '.join(existing)}")
        return 0

    # If the phone was paired previously, reconnect immediately via mDNS.
    connect_services = discover_mdns("_adb-tls-connect._tcp")
    for _, addr in connect_services:
        print(f"Found paired wireless device at {addr}, attempting reconnect...")
        res = run_adb("connect", addr)
        if connected_devices():
            print(res.stdout.strip())
            return 0

    if args.code:
        print("On your Pixel 10:")
        print("  Settings > System > Developer options > Wireless debugging > Pair device with pairing code")
        print("Waiting for phone broadcast on Wi-Fi...")
        deadline = time.time() + args.timeout
        target_addr = None
        while time.time() < deadline:
            found = discover_mdns("_adb-tls-pairing._tcp")
            if found:
                target_addr = found[0][1]
                break
            time.sleep(0.5)
        if not target_addr:
            print("Timed out waiting for Wireless debugging broadcast. Make sure Mac and Pixel are on the same Wi-Fi.")
            return 1
        print(f"Found phone at {target_addr}.")
        code = input("Enter the 6-digit pairing code shown on your Pixel: ").strip()
        pair_res = run_adb("pair", target_addr, code)
        print(pair_res.stdout.strip())
        if pair_res.returncode != 0 or "Successfully paired" not in pair_res.stdout:
            if pair_res.stderr.strip():
                print(pair_res.stderr.strip(), file=sys.stderr)
            return 1
    else:
        service_name = f"studio-{secrets.token_hex(4)}"
        password = secrets.token_hex(6)
        payload = f"WIFI:T:ADB;S:{service_name};P:{password};;"

        generate_qr_png(payload, QR_PNG_PATH)
        subprocess.run(["open", QR_PNG_PATH], check=False)

        print("A crisp QR code image has opened in Preview.")
        print("On your Pixel 10:")
        print("  Settings > System > Developer options > Wireless debugging > Pair device with QR code")
        print("Point your phone at the QR code window. Waiting for scan... (Ctrl+C to cancel)")

        try:
            deadline = time.time() + args.timeout
            target_addr = None
            while time.time() < deadline:
                found = discover_mdns("_adb-tls-pairing._tcp")
                for name, addr in found:
                    if name == service_name:
                        target_addr = addr
                        break
                if target_addr:
                    break
                time.sleep(0.5)

            if not target_addr:
                print("Timed out waiting for QR scan. Make sure Mac and Pixel are on the same Wi-Fi.")
                return 1

            print(f"Phone detected at {target_addr}. Pairing...")
            time.sleep(0.4)
            pair_res = run_adb("pair", target_addr, password)
            print(pair_res.stdout.strip())
            if pair_res.returncode != 0 or "Successfully paired" not in pair_res.stdout:
                if pair_res.stderr.strip():
                    print(pair_res.stderr.strip(), file=sys.stderr)
                return 1
        finally:
            if os.path.exists(QR_PNG_PATH):
                os.remove(QR_PNG_PATH)

    print("Waiting for wireless ADB connection...")
    if wait_for_connect():
        print("\nReady! Next run:")
        print("  ./scripts/preflight.sh")
        print("  ./scripts/install.sh")
        return 0

    print("Paired, but automatic connect timed out. Run `adb devices` or retry `./scripts/wireless-connect.sh`.")
    return 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        print("\nCanceled.")
        sys.exit(130)
