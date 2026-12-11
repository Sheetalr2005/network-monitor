# Network Telemetry Monitoring & Analysis System (Multi-Device Local Hub)

A local-network, multi-device network and system telemetry platform built with **Java 17 / Spring Boot 4.2**, a **Windows OSHI Java collector**, a **zero-install iPhone Safari mobile connection page** served directly by Spring Boot, and a live **HTML/CSS/JS dashboard** with QR pairing.

Everything runs on your own local Wi-Fi network—**no cloud servers, no App Store, no Flutter/Xcode, and no fabricated metrics**.

---

## Architecture

```text
  ┌───────────────────────────┐        ┌───────────────────────────┐
  │        MacBook 1          │        │        MacBook 2          │
  │  Spring Boot Hub (:8081)  │◄───────│  mac-agent Collector      │
  │  + Local macOS Collector  │  LAN   │  (CPU, RAM, netstat/      │
  │  + Central Web Dashboard  │  HTTP  │   nettop, ping)           │
  └─────────────┬─────────────┘        └───────────────────────────┘
                │
                │  Same Local Wi-Fi (X-Agent-Token Auth)
        ┌───────┴────────────────────────┬─────────────────────────┐
        ▼                                ▼                         ▼
┌───────────────────┐          ┌───────────────────┐     ┌───────────────────┐
│  Windows Laptop   │          │   iPhone 1        │     │   iPhone 2        │
│  OSHI Collector   │          │   iPhone Safari   │     │   iPhone Safari   │
│  (CPU, RAM, NIC   │          │   (/mobile.html)  │     │   (/mobile.html)  │
│   throughput,ping)│          │   Scan QR ->      │     │   Scan QR ->      │
└───────────────────┘          │   tap CONNECT     │     │   tap CONNECT     │
                               └───────────────────┘     └───────────────────┘
```

### Key Design Principles
- **Thread-Safe Multi-Device Registry**: `ConcurrentHashMap<String, DeviceState>` keeps every device's latest snapshot, `lastSeen`, connection state, and 60-sample rolling history completely isolated.
- **Zero-Install iPhone Safari Flow (`/mobile.html`)**: Scanning the dashboard QR code with the built-in iPhone Camera opens `http://<MACBOOK1_LAN_IP>:8081/mobile.html#token=<TOKEN>` directly in Safari. No app install or Xcode required.
- **Explicit Consent on Phones**: Safari transmits **zero** telemetry until the user explicitly taps **CONNECT**. Tapping **DISCONNECT** stops polling immediately and notifies `POST /api/devices/{id}/disconnect`.
- **Shared-Token Auth Without Committed Secrets**: `POST /api/devices/register`, `POST /api/telemetry`, and `POST /api/devices/{id}/disconnect` require `X-Agent-Token`. Leave `TELEMETRY_AGENT_TOKEN` unset to auto-generate a random pairing token on startup, or set your own via environment variable. The QR code passes the token in the `#token=` URL fragment (never in HTTP GET query logs) and clears it from the browser address bar immediately on load.
- **No Fabricated Metrics**: Unavailable metrics (such as CPU, RAM, battery, and interface byte counters in iPhone Safari) remain `null` in JSON and display `N/A` in the dashboard.
- **macOS Download Throughput Fix**: On Macs where Socket Filter / VPN Network Extensions freeze `netstat -ibn -I en0` `Ibytes`, `MacOsTelemetryCollectorService` automatically falls back to `nettop -P -L 1 -n -t external -J bytes_in,bytes_out` per-process byte deltas.

---

## Requirements

- **MacBook 1 (Hub)**: macOS with **Java 17+** (e.g. Amazon Corretto 17 or OpenJDK 17/21)
- **MacBook 2**: macOS with **Java 17+**
- **Windows Laptop**: Windows 10/11 with **Java 17+**
- **iPhones (up to 2, or more)**: Built-in **Camera** + **Safari** on iOS (zero installation)
- **Network**: All devices connected to the **same local Wi-Fi network** (with client/AP isolation disabled)

---

## 1. Starting the Central Backend (MacBook 1)

```bash
cd ~/Documents/network-monitor

# Ensure Java 17+ is active
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export PATH="$JAVA_HOME/bin:$PATH"

# Optional: set a deterministic shared token for easy copy-paste across laptops
export TELEMETRY_AGENT_TOKEN="student-demo-token-2026"

# Start on 0.0.0.0:8081 (override port with SERVER_PORT if needed)
./mvnw spring-boot:run
```

If you omit `TELEMETRY_AGENT_TOKEN`, the backend generates a secure random token on startup, logs it in the console, and embeds it in the dashboard's pairing QR code.

### Finding MacBook 1's LAN IP Address
```bash
ipconfig getifaddr en0
```
Or view it in the dashboard's **Backend LAN Address** field at `http://localhost:8081`.

---

## 2. iPhone Safari Setup (No App Installation)

1. Confirm the iPhone is connected to the **exact same Wi-Fi network** as MacBook 1.
2. Open the dashboard on MacBook 1 (`http://localhost:8081`) and view the **Local Wi-Fi Pairing & Discovery** QR code.
3. Open the built-in **Camera** app on your iPhone and point it at the QR code on the dashboard.
4. Tap the yellow Safari banner (`Open in Safari`).
   - This opens `http://<MACBOOK1_LAN_IP>:8081/mobile.html` directly with the pairing token preloaded securely from the URL fragment (`#token=...`), and clears the fragment from the URL bar.
   - *(Manual fallback)*: Open Safari and navigate to `http://<MACBOOK1_LAN_IP>:8081/mobile.html` (or `/mobile` or `/connect`), enter a phone name (e.g., `iPhone-1`), and paste the pairing token shown on the dashboard.
5. Tap **CONNECT**.
   - Safari registers the iPhone via `POST /api/devices/register` (`platform: "IOS"`) and sends telemetry every **10 seconds** while the Safari tab stays active in the foreground.
6. Tap **DISCONNECT** at any time to stop telemetry polling immediately and mark the iPhone `OFFLINE` on the dashboard.

> **Note for Two iPhones**: Repeat steps 3–5 on the second iPhone. Each browser generates and persists its own unique `IPHONE-XXXXXX` device ID in `localStorage` and lets you give each phone a distinct name (`iPhone 1`, `iPhone 2`).

---

## 3. Starting MacBook 2 Collector

On MacBook 2 (same Wi-Fi):

```bash
git clone https://github.com/Sheetalr2005/network-monitor.git
cd network-monitor
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export PATH="$JAVA_HOME/bin:$PATH"

./mvnw spring-boot:run -Dspring-boot.run.arguments="--spring.main.web-application-type=none --telemetry.source.mode=mac-agent --telemetry.agent.server-url=http://<MACBOOK1_LAN_IP>:8081 --telemetry.agent.token=<TOKEN> --telemetry.macbook.device-id=MACBOOK-02 --telemetry.macbook.device-name=MacBook-2"
```

---

## 4. Building & Running the Windows Collector

The standalone Windows collector lives in `windows-collector/` and uses **OSHI** (no macOS shell commands).

### Build the Fat JAR
```bash
cd ~/Documents/network-monitor
./mvnw -f windows-collector/pom.xml clean package
```
Output: `windows-collector/target/windows-telemetry-collector.jar`

### Run on Windows Laptop (PowerShell)
```powershell
java -jar windows-telemetry-collector.jar `
  --server-url=http://<MACBOOK1_LAN_IP>:8081 `
  --token=<TOKEN> `
  --device-id=WINDOWS-LAPTOP-01 `
  --device-name=Windows-Laptop
```
Helper scripts `windows-collector/run-windows-collector.ps1`, `run-windows-collector.bat`, and `collector.properties.example` are also included.

---

## 5. Platform Metric Limitations

| Metric | macOS | Windows | iPhone Safari (`/mobile.html`) |
|---|---|---|---|
| CPU Usage (%) | Yes (`OperatingSystemMXBean`) | Yes (OSHI `CentralProcessor`) | **N/A** (Restricted by iOS browser) |
| RAM Usage (%) | Yes (`sysctl` + `vm_stat`) | Yes (OSHI `GlobalMemory`) | **N/A** (Restricted by iOS browser) |
| Upload / Download (Mbps) | Yes (`netstat` + `nettop` fallback) | Yes (OSHI `NetworkIF` deltas) | **N/A** (Not exposed by Safari) |
| Packet Loss (%) | Yes (`ping`) | Yes (`ping -n`) | **N/A** (Raw ICMP unavailable in browser) |
| Battery (%) & Charging | N/A | N/A | Feature-detected via `navigator.getBattery()` (typically **N/A** on iOS Safari) |
| Browser / Screen / Locale | N/A | N/A | Yes (Browser name/version, viewport, screen, DPR, touch points, language, timezone) |
| Network Connectivity | Yes (`ifconfig`) | Yes (OSHI `NetworkIF`) | `navigator.onLine` + feature-detected `navigator.connection` (shows `UNKNOWN` when unsupported) |
| Backend Latency (ms) | Local / Agent | Agent HTTP RTT | Yes (measured API round-trip latency in ms + ok/failed counters) |

> **Safari Foreground Requirement**: The mobile Safari page (`/mobile.html`) **must remain open and active in the foreground** for live 10-second browser telemetry. iOS Safari suspends background JavaScript when the tab is switched away or the phone is locked; after ~35 seconds without a heartbeat, the dashboard marks the session `OFFLINE` (`Backgrounded / heartbeat paused`). Returning to the Safari tab automatically sends an immediate heartbeat and resumes live monitoring. Pressing **DISCONNECT** explicitly stops all timers and marks the device `Disconnected by user`.

---

## 6. REST API Reference

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `GET` | `/api/health` | Public | Backend status, `loadedDevices`, `onlineDevices`, `offlineDevices`, `activeAlerts` |
| `GET` | `/api/pairing/info` | Public | Host LAN IP, port, `baseUrl`, `mobilePageUrl`, `mobileConnectUrl`, `agentToken` |
| `GET` | `/api/pairing/qr` | Public | PNG QR code encoding `http://<lanIp>:<port>/mobile.html#token=<token>` |
| `POST` | `/api/devices/register` | `X-Agent-Token` | Registers or reconnects a device without clearing history |
| `POST` | `/api/devices/{id}/disconnect` | `X-Agent-Token` | Explicitly disconnects a device and marks it `OFFLINE` |
| `POST` | `/api/telemetry` | `X-Agent-Token` | Ingests a validated telemetry snapshot for a single device |
| `GET` | `/api/devices` | Public | Lists all registered/active devices and their latest snapshots |
| `GET` | `/api/devices/{id}` | Public | Returns the latest snapshot for a specific device |
| `GET` | `/api/devices/{id}/history?limit=60` | Public | Returns chronological rolling history (up to 60) for `{id}` |
| `GET` | `/api/history?limit=60` | Public | Legacy endpoint returning primary MacBook (or `?deviceId=...`) history |
| `GET` | `/api/alerts?deviceId=...` | Public | Returns device-specific threshold alerts (`deviceId`, `platform`, `metric`, `severity`) |
| `GET` | `/api/statistics` | Public | Aggregated fleet statistics |

---

## 7. Local Wi-Fi & Firewall Troubleshooting

- **macOS Firewall (`System Settings > Network > Firewall`)**: Allow incoming connections for `java` on port `8081` so laptops and iPhones on the same Wi-Fi can connect.
- **Wi-Fi Client Isolation / Guest Wi-Fi**: Campus, hotel, or corporate guest Wi-Fi networks often enable **AP/Client Isolation**, blocking device-to-device traffic. Use a home router or a **personal mobile hotspot** if phones cannot load `http://<MACBOOK1_LAN_IP>:8081/mobile.html`.

---

## 8. Running Tests

```bash
# Backend + macOS collector + QR decode + /mobile.html integration tests
./mvnw clean test

# Mobile Safari JS & dashboard chart tests
node --test src/test/js/mobile.test.mjs src/test/js/charts.test.mjs

# Windows OSHI collector tests & shaded JAR build
./mvnw -f windows-collector/pom.xml clean package
```

---

## 9. Four-Device Live Demo Procedure

1. **Start MacBook 1 (Hub)**: Run `export TELEMETRY_AGENT_TOKEN="demo-2026"` and `./mvnw spring-boot:run`, then open `http://localhost:8081`.
2. **Start MacBook 2**: Run the `mac-agent` command pointing to MacBook 1's LAN IP and `demo-2026`.
3. **Start Windows Laptop**: Run `windows-telemetry-collector.jar` pointing to the same URL and token.
4. **Connect iPhone 1 & iPhone 2 in Safari**: Scan the dashboard QR code with each iPhone's Camera, tap **Open in Safari**, optionally set the phone name, and tap **CONNECT**.
5. **Demonstrate Isolation & Disconnect**: Inspect each device's card and independent 60-sample history/charts, trigger high CPU on one laptop to show device-scoped alerts, and tap **DISCONNECT** in iPhone Safari to stop updates immediately and see the device marked `OFFLINE`.
