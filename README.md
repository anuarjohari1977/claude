# USB-C Detector (Android)

Dark-green HUD app with three tabs: **DETECT**, **TERMINAL** and **BROWSER**.

- **TERMINAL** – a real terminal (Termux terminal engine, Apache 2.0): type straight into it, blinking
  cursor, colours, arrow keys, full-screen programs. Extra keys row: ESC, TAB, CTRL, ALT, arrows,
  HOME/END, PGUP/PGDN. Pinch or A−/A+ to change the text size.
  - **ANDROID SHELL** – the tablet's own shell and toolbox (`ls`, `ip`, `ping`, `top`…).
  - **LINUX** – Alpine Linux running under proot (no root). First tap unpacks it (~10 MB); then
    `apk add bash nano vim python3 git openssh …` installs real Linux tools.
  - **SERIAL** – console for the detected USB serial device (bundled
    [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android) drivers, MIT):
    pick device and baud, CONNECT, type. Enter sends CRLF/LF/CR; optional local ECHO and HEX view.
- **BROWSER** – web browser with a start page of router shortcuts. **ROUTER** opens the wired
  link's gateway; **ROUTE WIRED** forces the browser onto the USB/Ethernet link even when Wi-Fi
  is on.

The DETECT tab is described below.

Shows what is plugged into an Android tablet's USB-C port, in three groups:

- **Serial devices** – CDC-ACM boards (Arduino, ESP32, Raspberry Pi Pico, STM32…) and
  USB-serial chips (FTDI, CP210x, CH340/CH341, PL2303). Tap **Allow access** to read the
  device's serial number.
- **USB network adapters** – USB-C Ethernet adapters and docks (ASIX, Realtek RTL815x,
  Microchip LAN, CDC-ECM/NCM/EEM) and phones doing USB tethering (RNDIS/NCM).
- **Wired network links (Android)** – whether Android actually brought the adapter up:
  interface name (eth0…), IP address, gateway, DNS, link speed and internet status.

The list updates by itself when you plug or unplug something, and Android offers to open
the app whenever a USB device is connected. **Copy report** puts a text summary on the
clipboard.

No extra libraries, no internet access needed, no root.

## Get the APK

### Option A – GitHub (works from the tablet, no PC)
This project lives on the `usb-c-detector` branch. Builds are published as **pre-releases**
so they never replace the LEGALS app's latest release.
1. Create a new GitHub repository and upload every file in this folder (keep the folder
   structure, including `.github/workflows/build-apk.yml`).
2. GitHub Actions builds the app automatically (about 3–5 minutes).
3. Open the repository's **Releases** page on the tablet and download `USB-C-Detector.apk`.
   (It is also under **Actions → latest run → Artifacts** as a zip.)

### Option B – Android Studio on a PC
Open this folder in Android Studio, let it sync, then **Run** with the tablet connected,
or **Build → Build APK(s)**. Command line: `./gradlew assembleDebug`
→ `app/build/outputs/apk/debug/app-debug.apk`.

## Install on the tablet
Open the downloaded APK and allow **Install unknown apps** for your browser or file manager
when Android asks.

## Notes
- Some tablets need **OTG** switched on in Settings before USB devices show up.
- If an Ethernet adapter appears under *USB network adapters* but nothing appears under
  *Wired network links*, the tablet's system lacks a driver for that adapter's chip.
  CDC-NCM/ECM and ASIX/Realtek adapters are the most widely supported.
- `rndis0` / `ncm0` interfaces usually mean the tablet itself is sharing its connection
  over USB (USB tethering), not that an adapter is attached.

Requires Android 7.0 or newer.

## Third-party code
- `terminal-emulator/`, `terminal-view/` – from [termux-app](https://github.com/termux/termux-app), Apache 2.0.
- `usbserial/` – [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android), MIT.
- proot (from Termux packages, GPL-2.0) and the Alpine Linux mini root filesystem are downloaded at
  build time by `scripts/fetch-linux.sh`.
