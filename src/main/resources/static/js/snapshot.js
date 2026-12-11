import { createLabelWithTooltip } from "./tooltips.js";

/**
 * Resolves a precise, user-facing connection state explanation without falling back
 * to a generic OFFLINE label when connectionState gives better context.
 */
export function describeDeviceConnectionState(device) {
    if (!device || typeof device !== "object") {
        return "Unavailable";
    }
    const cs = String(device.connectionState || "").toUpperCase();
    const isBrowser = isPhoneDevice(device);
    const browserLabel = device.browserName
        ? device.browserName
        : (String(device.platform || "").toUpperCase().startsWith("I") ? "Safari" : "Browser");

    if (cs === "STALE_BACKGROUNDED" || cs === "BACKGROUNDED") {
        return isBrowser ? `${browserLabel} backgrounded — heartbeat paused` : "Heartbeat paused";
    }
    if (cs === "DISCONNECTED") {
        return "Disconnected by user";
    }
    if (device.stale === true || String(device.deviceStatus || "").toUpperCase() === "OFFLINE") {
        return isBrowser ? `Offline — ${browserLabel} session timed out` : "Offline — collector stopped reporting";
    }
    if (String(device.deviceStatus || "").toUpperCase() === "DEGRADED") {
        return "Connected (degraded packet loss)";
    }
    if (String(device.deviceStatus || "").toUpperCase() === "MAINTENANCE") {
        return "Maintenance mode";
    }
    return "Connected (live telemetry)";
}

export function isPhoneDevice(device) {
    if (!device || typeof device !== "object") {
        return false;
    }
    const p = String(device.platform || "").toUpperCase();
    const dt = String(device.deviceType || "").toUpperCase();
    const ni = String(device.networkInterface || "").toUpperCase();
    return p === "IOS"
        || p === "IPADOS"
        || p === "ANDROID"
        || dt === "PHONE"
        || dt === "TABLET"
        || dt === "DESKTOP_BROWSER"
        || dt === "BROWSER"
        || ni === "SAFARI_WEB"
        || ni === "CHROME_WEB"
        || ni === "FIREFOX_WEB"
        || ni === "EDGE_WEB"
        || ni === "BROWSER_WEB"
        || Boolean(device.browserName);
}

/**
 * Builds structured, device-aware snapshot sections directly from the selected
 * device's TelemetryRecord. Never fabricates missing values or converts null to zero.
 */
export function buildSnapshotModel(device, { nowMs = Date.now() } = {}) {
    if (!device || typeof device !== "object") {
        return { banner: null, sections: [] };
    }

    const isStale = device.stale === true || String(device.deviceStatus || "").toUpperCase() === "OFFLINE";
    const isPhone = isPhoneDevice(device);
    const connectionLabel = describeDeviceConnectionState(device);
    const lastUpdatedIso = device.lastSuccessfulHeartbeat || device.lastSeen || device.timestamp || null;
    const relativeAge = formatRelativeDuration(lastUpdatedIso, nowMs);
    const staleReason = connectionLabel;

    const banner = {
        tone: isStale ? "stale" : "live",
        freshnessLabel: isStale ? "LAST-KNOWN (STALE)" : "LIVE",
        title: connectionLabel,
        subtitle: lastUpdatedIso
            ? `Last updated ${formatIsoReadable(lastUpdatedIso)} (${relativeAge})`
            : "No heartbeat timestamp recorded"
    };

    const sections = isPhone
        ? buildPhoneSections(device, { isStale, staleReason, connectionLabel, lastUpdatedIso, relativeAge })
        : buildHostSections(device, { isStale, staleReason, connectionLabel, lastUpdatedIso, relativeAge });

    return { banner, sections };
}

function buildPhoneSections(device, ctx) {
    const { isStale, staleReason, connectionLabel, lastUpdatedIso, relativeAge } = ctx;
    const staticFreshness = isStale ? "Last-known" : "Live";
    const liveFreshness = isStale ? "Stale" : "Live";

    const connApiSupported = device.connectionApiSupported === true;
    const batApiSupported = device.batteryApiSupported === true;
    const browserLabel = device.browserName || (String(device.platform || "").toUpperCase().startsWith("I") ? "Safari" : "this browser");
    const platformShort = formatPlatformShort(device.platform);
    const runtimeLabel = [platformShort, browserLabel].filter(Boolean).join(" ");
    const netApiReason = device.connectionReason || `Network Information API unsupported in ${browserLabel}`;
    const isAppleBrowser = String(device.platform || "").toUpperCase().startsWith("I") || browserLabel === "Safari";
    const defaultBatReason = (!isAppleBrowser && device.secureContext === false)
        ? "Blocked on insecure HTTP (open via HTTPS to enable Battery API)"
        : `Battery Status API unsupported in ${browserLabel}`;
    const deviceMemReason = (!isAppleBrowser && device.secureContext === false)
        ? "Blocked on insecure HTTP (requires HTTPS)"
        : `navigator.deviceMemory unavailable in ${browserLabel}`;

    return [
        {
            title: "1. Device Overview",
            items: [
                item("Device Name", device.deviceName || "Unknown", null, staticFreshness, null),
                item("Device ID", device.deviceId || "N/A", null, staticFreshness, null),
                item("Platform", `${device.platform || "OTHER"} (Browser telemetry)`, null, staticFreshness, null),
                item("Device Type", device.deviceType || "BROWSER", null, staticFreshness, null),
                item("Client IP Address", device.ipAddress, "Not reported by backend", staticFreshness, "ipAddress"),
                item("Device Status", device.deviceStatus || "UNKNOWN", null, liveFreshness, "deviceStatus"),
                item("Connection State", connectionLabel, null, liveFreshness, "connectionState"),
                item("Last Updated", lastUpdatedIso ? formatIsoReadable(lastUpdatedIso) : null, "No heartbeat received", staticFreshness, "lastSeen")
            ]
        },
        {
            title: "2. Browser & Operating System",
            items: [
                item("OS Version", parseOsOnly(device.osVersion) || device.osVersion, "Not exposed by browser", staticFreshness, "osVersion"),
                item("Browser Version", formatBrowserVersion(device), "Not detectable from User-Agent", staticFreshness, "browserInfo"),
                item("Browser User Agent", device.userAgent, "User-Agent not captured", staticFreshness, "userAgent", true),
                item(
                    "Security Context",
                    device.secureContext === true
                        ? "HTTPS (Secure Context)"
                        : (device.secureContext === false ? "HTTP (Insecure — Battery/RAM hints blocked)" : null),
                    "Not reported by browser",
                    staticFreshness,
                    "secureContext"
                ),
                item("Language", formatLanguages(device), "Browser language unavailable", staticFreshness, "language"),
                item("Timezone", device.timezone, "Timezone unavailable", staticFreshness, "timezone")
            ]
        },
        {
            title: "3. Network Diagnostics",
            items: [
                item(
                    "Backend Response Latency",
                    !isStale && isNum(device.backendLatencyMs) ? `${device.backendLatencyMs.toFixed(1)} ms` : null,
                    isStale ? `Unavailable (${staleReason})` : "Awaiting first telemetry round-trip",
                    liveFreshness,
                    "backendLatency"
                ),
                item(
                    "Controlled LAN Probe",
                    !isStale && (isNum(device.probeDownloadMbps) || isNum(device.probeUploadMbps))
                        ? `${isNum(device.probeDownloadMbps) ? `${device.probeDownloadMbps.toFixed(2)} Mbps ↓` : "--"} / ${isNum(device.probeUploadMbps) ? `${device.probeUploadMbps.toFixed(2)} Mbps ↑` : "--"}${device.probeMeasuredAt ? ` (${formatTimeShort(device.probeMeasuredAt)})` : ""}`
                        : null,
                    "Not run yet (explicit manual probe, distinct from system traffic)",
                    staticFreshness,
                    "probeSpeedTest"
                ),
                item(
                    "Connection Type",
                    connApiSupported ? (device.connectionType || "UNKNOWN") : "UNKNOWN",
                    connApiSupported ? null : netApiReason,
                    staticFreshness,
                    "connectionType"
                ),
                item(
                    "Effective Connection Type",
                    connApiSupported ? device.effectiveConnectionType : null,
                    connApiSupported ? "Not reported by browser" : netApiReason,
                    staticFreshness,
                    "effectiveConnectionType"
                ),
                item(
                    "Downlink Estimate",
                    !isStale && connApiSupported && isNum(device.downlinkMbps) ? `${device.downlinkMbps.toFixed(2)} Mbps (browser est.)` : null,
                    connApiSupported ? (isStale ? staleReason : "Not reported") : netApiReason,
                    liveFreshness,
                    "downlinkMbps"
                ),
                item(
                    "Downlink Max Estimate",
                    !isStale && connApiSupported && isNum(device.downlinkMaxMbps) ? `${device.downlinkMaxMbps.toFixed(2)} Mbps` : null,
                    connApiSupported ? "Not exposed for current interface" : netApiReason,
                    staticFreshness,
                    "downlinkMaxMbps"
                ),
                item(
                    "Browser-Reported RTT",
                    !isStale && connApiSupported && isNum(device.rttMs) ? `${device.rttMs.toFixed(0)} ms (est.)` : null,
                    connApiSupported ? (isStale ? staleReason : "Not reported") : netApiReason,
                    liveFreshness,
                    "rttMs"
                ),
                item(
                    "Data Saver Mode",
                    typeof device.saveData === "boolean" ? (device.saveData ? "On" : "Off") : null,
                    connApiSupported ? "Not reported" : netApiReason,
                    staticFreshness,
                    "saveData"
                ),
                item("Network Interface Label", device.networkInterface || "BROWSER_WEB", null, staticFreshness, "networkInterface"),
                item("Backend-Observed Client IP", device.ipAddress, "Not recorded", staticFreshness, "ipAddress")
            ]
        },
        {
            title: "4. Screen & Hardware Capabilities",
            items: [
                item(
                    "Device Memory (Hint)",
                    isNum(device.deviceMemoryGb) ? `~${device.deviceMemoryGb} GB RAM tier` : null,
                    deviceMemReason,
                    staticFreshness,
                    "deviceMemory"
                ),
                item(
                    "Logical CPU Cores",
                    typeof device.hardwareConcurrency === "number" ? `${device.hardwareConcurrency} cores` : null,
                    "navigator.hardwareConcurrency unavailable",
                    staticFreshness,
                    "hardwareConcurrency"
                ),
                item(
                    "Screen Resolution",
                    isNum(device.screenWidth) && isNum(device.screenHeight) ? `${device.screenWidth} × ${device.screenHeight} px` : null,
                    "Screen metrics not captured",
                    staticFreshness,
                    "screenResolution"
                ),
                item(
                    "Available Screen",
                    isNum(device.availableScreenWidth) && isNum(device.availableScreenHeight) ? `${device.availableScreenWidth} × ${device.availableScreenHeight} px` : null,
                    "Available screen metrics not captured",
                    staticFreshness,
                    "availableScreen"
                ),
                item(
                    "Viewport Size",
                    isNum(device.viewportWidth) && isNum(device.viewportHeight) ? `${device.viewportWidth} × ${device.viewportHeight} px` : null,
                    "Viewport size not captured",
                    staticFreshness,
                    "viewportSize"
                ),
                item(
                    "Device Pixel Ratio",
                    isNum(device.devicePixelRatio) ? `${device.devicePixelRatio}x` : null,
                    "Pixel ratio unavailable",
                    staticFreshness,
                    "devicePixelRatio"
                ),
                item("Screen Orientation", device.screenOrientation, "Orientation API unavailable", staticFreshness, "screenOrientation"),
                item(
                    "Maximum Touch Points",
                    typeof device.maxTouchPoints === "number" ? String(device.maxTouchPoints) : null,
                    "Touch points unavailable",
                    staticFreshness,
                    "maxTouchPoints"
                )
            ]
        },
        {
            title: "5. Session & Heartbeat Health",
            items: [
                item(
                    "Browser Online Status",
                    isStale ? null : (device.browserOnline === true ? "Online" : device.browserOnline === false ? "Offline" : null),
                    isStale ? staleReason : "Not reported",
                    liveFreshness,
                    "browserOnline"
                ),
                item(
                    "Page Visibility",
                    isStale ? "Hidden / Backgrounded" : (device.pageVisible === true ? "Visible (foreground)" : device.pageVisible === false ? "Hidden (backgrounded)" : null),
                    "Not reported",
                    liveFreshness,
                    "pageVisibility"
                ),
                item("Connection State", connectionLabel, null, liveFreshness, "connectionState"),
                item(
                    "Session Uptime",
                    !isStale && typeof device.sessionUptimeSeconds === "number" ? formatUptime(device.sessionUptimeSeconds) : null,
                    isStale ? staleReason : "Session uptime not reported",
                    liveFreshness,
                    "sessionUptime"
                ),
                item(
                    "Successful Telemetry Requests",
                    typeof device.successfulRequests === "number" ? String(device.successfulRequests) : null,
                    "Not yet reported",
                    staticFreshness,
                    "requestCounts"
                ),
                item(
                    "Failed Telemetry Requests",
                    typeof device.failedRequests === "number" ? String(device.failedRequests) : null,
                    "Not yet reported",
                    staticFreshness,
                    "requestCounts"
                ),
                item(
                    "Last Successful Heartbeat",
                    lastUpdatedIso ? formatIsoReadable(lastUpdatedIso) : null,
                    "No successful heartbeat recorded",
                    staticFreshness,
                    "lastHeartbeat"
                ),
                item("Time Since Last Heartbeat", relativeAge, null, liveFreshness, "timeSinceHeartbeat"),
                item(
                    "Wake Lock",
                    device.wakeLockSupported ? (device.wakeLockActive ? "Active" : "Supported (Off)") : "Unsupported / Inactive",
                    device.wakeLockSupported ? null : "Requires secure HTTPS context & browser support",
                    staticFreshness,
                    "wakeLock"
                )
            ]
        },
        {
            title: "6. Battery Capabilities",
            items: [
                item(
                    "Battery Percentage",
                    !isStale && isNum(device.batteryLevel) ? `${device.batteryLevel.toFixed(0)}%` : null,
                    device.batteryReason || defaultBatReason,
                    batApiSupported && !isStale ? liveFreshness : "N/A",
                    "battery"
                ),
                item(
                    "Charging State",
                    !isStale && typeof device.charging === "boolean" ? (device.charging ? "Charging" : "On Battery") : null,
                    device.batteryReason || defaultBatReason,
                    batApiSupported && !isStale ? liveFreshness : "N/A",
                    "battery"
                ),
                item(
                    "Battery API Support",
                    batApiSupported ? "Supported" : "Unsupported",
                    batApiSupported ? null : (device.batteryReason || defaultBatReason),
                    staticFreshness,
                    "batteryApiSupport"
                ),
                item(
                    "Charging / Discharging Time",
                    !isStale && batApiSupported
                        ? formatBatteryTimes(device.batteryChargingTimeSeconds, device.batteryDischargingTimeSeconds, device.charging)
                        : null,
                    batApiSupported ? (isStale ? staleReason : "Time estimate unavailable") : defaultBatReason,
                    liveFreshness,
                    "batteryTimes"
                )
            ]
        },
        {
            title: "7. Restricted System Metrics",
            items: [
                item("CPU Usage", null, `${runtimeLabel} does not expose system CPU usage.`, "N/A", "restrictedCpu"),
                item("RAM Usage", null, `${runtimeLabel} does not expose system RAM usage.`, "N/A", "restrictedRam"),
                item("Upload Throughput", null, `System-wide network traffic is not exposed by ${browserLabel}.`, "N/A", "restrictedThroughput"),
                item("Download Throughput", null, `System-wide network traffic is not exposed by ${browserLabel}.`, "N/A", "restrictedThroughput"),
                item("Packet Loss", null, "Raw ICMP packet loss is not measurable from browser JavaScript.", "N/A", "restrictedPacketLoss")
            ]
        }
    ];
}

function buildHostSections(device, ctx) {
    const { isStale, staleReason, connectionLabel, lastUpdatedIso, relativeAge } = ctx;
    const staticFreshness = isStale ? "Last-known" : "Live";
    const liveFreshness = isStale ? "Stale" : "Live";

    return [
        {
            title: "1. Device & Host Overview",
            items: [
                item("Device Name", device.deviceName || "Unknown", null, staticFreshness, null),
                item("Device ID", device.deviceId || "N/A", null, staticFreshness, null),
                item("Platform", device.platform || "OTHER", null, staticFreshness, null),
                item("Device Type", device.deviceType || "HOST", null, staticFreshness, null),
                item("Operating System", device.osVersion || "Unavailable", device.osVersion ? null : "Not reported in sample mode", staticFreshness, "osVersion"),
                item("IPv4 Address", device.ipAddress, "No IPv4 address", staticFreshness, "ipAddress"),
                item("Network Interface", device.networkInterface || "Unavailable", device.networkInterface ? null : "Not reported", staticFreshness, "networkInterface"),
                item("Device Status", device.deviceStatus || "UNKNOWN", null, liveFreshness, "deviceStatus"),
                item("Connection State", connectionLabel, null, liveFreshness, "connectionState"),
                item("Last Seen / Heartbeat", lastUpdatedIso ? `${formatIsoReadable(lastUpdatedIso)} (${relativeAge})` : null, "Unavailable", staticFreshness, "lastSeen")
            ]
        },
        {
            title: "2. System Performance Metrics",
            items: [
                item(
                    "CPU Usage",
                    !isStale && isNum(device.cpuUsage) ? `${device.cpuUsage.toFixed(1)}%` : null,
                    isStale ? `Cleared (${staleReason})` : "Unavailable from OS collector",
                    liveFreshness,
                    "cpuUsage"
                ),
                item(
                    "RAM Usage",
                    !isStale && isNum(device.memoryUsage) ? `${device.memoryUsage.toFixed(1)}%` : null,
                    isStale ? `Cleared (${staleReason})` : "Unavailable from OS collector",
                    liveFreshness,
                    "memoryUsage"
                ),
                item(
                    "Packet Loss",
                    !isStale && isNum(device.packetLoss) ? `${device.packetLoss.toFixed(2)}%` : null,
                    isStale ? `Cleared (${staleReason})` : "Probe disabled, blocked, or offline",
                    liveFreshness,
                    "packetLoss"
                )
            ]
        },
        {
            title: "3. Network Throughput",
            items: [
                item(
                    "Download Throughput",
                    !isStale && isNum(device.downloadBandwidthMbps) ? `${device.downloadBandwidthMbps.toFixed(2)} Mbps` : null,
                    isStale ? `Cleared (${staleReason})` : "Awaiting two counter samples or unavailable in sample mode",
                    liveFreshness,
                    "downloadThroughput"
                ),
                item(
                    "Upload Throughput",
                    !isStale && isNum(device.uploadBandwidthMbps) ? `${device.uploadBandwidthMbps.toFixed(2)} Mbps` : null,
                    isStale ? `Cleared (${staleReason})` : "Awaiting two counter samples or unavailable in sample mode",
                    liveFreshness,
                    "uploadThroughput"
                ),
                item(
                    "Combined Bandwidth",
                    !isStale && isNum(device.networkBandwidth) ? `${device.networkBandwidth.toFixed(2)} Mbps` : null,
                    isStale ? `Cleared (${staleReason})` : "Awaiting throughput delta",
                    liveFreshness,
                    "combinedBandwidth"
                ),
                item(
                    "Network Connectivity",
                    device.networkConnectivity || (isStale ? "NONE" : null),
                    "Not reported",
                    liveFreshness,
                    "networkInterface"
                )
            ]
        }
    ];
}

export function renderSnapshotSections(container, device) {
    if (!container) {
        return;
    }
    while (container.firstChild) {
        container.removeChild(container.firstChild);
    }

    const { banner, sections } = buildSnapshotModel(device);

    if (banner) {
        const bannerEl = document.createElement("div");
        bannerEl.className = `snapshot-banner snapshot-banner--${banner.tone}`;

        const badge = document.createElement("span");
        badge.className = `freshness-badge freshness-badge--${banner.tone}`;
        badge.textContent = banner.freshnessLabel;

        const textWrap = document.createElement("div");
        const strong = document.createElement("strong");
        strong.textContent = banner.title;
        const sub = document.createElement("p");
        sub.textContent = banner.subtitle;
        textWrap.appendChild(strong);
        textWrap.appendChild(sub);

        bannerEl.appendChild(badge);
        bannerEl.appendChild(textWrap);
        container.appendChild(bannerEl);
    }

    for (const section of sections) {
        const secEl = document.createElement("section");
        secEl.className = "snapshot-section";

        const heading = document.createElement("h3");
        heading.className = "snapshot-section-title";
        heading.textContent = section.title;
        secEl.appendChild(heading);

        const dl = document.createElement("dl");
        dl.className = "detail-grid";

        for (const entry of section.items) {
            const box = document.createElement("div");
            box.className = `detail-item${entry.fullWidth ? " detail-item--full" : ""}`;

            const dt = document.createElement("dt");
            dt.appendChild(createLabelWithTooltip(entry.label, entry.tooltipKey));

            const dd = document.createElement("dd");
            if (entry.value !== null && entry.value !== undefined && String(entry.value).trim() !== "") {
                dd.textContent = String(entry.value);
                if (entry.freshness === "Last-known") {
                    const tag = document.createElement("span");
                    tag.className = "inline-freshness-tag";
                    tag.textContent = "Last-known";
                    dd.appendChild(tag);
                }
            } else {
                dd.className = "snapshot-na-value";
                const naSpan = document.createElement("span");
                naSpan.textContent = "N/A";
                dd.appendChild(naSpan);
                if (entry.reason) {
                    const reasonSpan = document.createElement("span");
                    reasonSpan.className = "snapshot-na-reason";
                    reasonSpan.textContent = ` — ${entry.reason}`;
                    dd.appendChild(reasonSpan);
                }
            }

            box.appendChild(dt);
            box.appendChild(dd);
            dl.appendChild(box);
        }

        secEl.appendChild(dl);
        container.appendChild(secEl);
    }
}

function item(label, value, reason, freshness, tooltipKey, fullWidth = false) {
    return {
        label,
        value: value === undefined ? null : value,
        reason: reason || null,
        freshness,
        tooltipKey,
        fullWidth
    };
}

function parseOsOnly(osVersion) {
    if (typeof osVersion !== "string") return null;
    const match = osVersion.match(/(?:iPadOS|iOS|Android|macOS|Windows(?:\s+NT)?)\s+[\d./]+/i);
    return match ? match[0] : null;
}

function formatPlatformShort(platform) {
    switch (String(platform || "").toUpperCase()) {
        case "IOS":
            return "iOS";
        case "IPADOS":
            return "iPadOS";
        case "ANDROID":
            return "Android";
        case "WINDOWS":
            return "Windows";
        case "MACOS":
            return "macOS";
        default:
            return "Browser";
    }
}

function formatBrowserVersion(device) {
    if (!device.browserName) return null;
    return device.browserVersion
        ? `${device.browserName} ${device.browserVersion}`
        : device.browserName;
}

function formatLanguages(device) {
    if (Array.isArray(device.languages) && device.languages.length > 0) {
        return device.languages.join(", ");
    }
    return device.language || null;
}

function formatUptime(seconds) {
    if (seconds < 60) return `${seconds}s`;
    const mins = Math.floor(seconds / 60);
    const remSec = seconds % 60;
    if (mins < 60) return `${mins}m ${remSec}s`;
    const hrs = Math.floor(mins / 60);
    return `${hrs}h ${mins % 60}m`;
}

function formatRelativeDuration(isoString, nowMs) {
    if (!isoString) return "--";
    const parsed = new Date(isoString);
    if (Number.isNaN(parsed.getTime())) return "--";
    const sec = Math.max(0, Math.round((nowMs - parsed.getTime()) / 1000));
    if (sec < 60) return `${sec}s ago`;
    const min = Math.round(sec / 60);
    if (min < 60) return `${min}m ago`;
    return `${Math.round(min / 60)}h ago`;
}

function formatIsoReadable(isoString) {
    if (!isoString) return "--";
    const parsed = new Date(isoString);
    if (Number.isNaN(parsed.getTime())) return isoString;
    return new Intl.DateTimeFormat(undefined, {
        year: "numeric",
        month: "short",
        day: "2-digit",
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit"
    }).format(parsed);
}

function isNum(value) {
    return typeof value === "number" && Number.isFinite(value);
}

function formatTimeShort(isoString) {
    if (!isoString) return "";
    const d = new Date(isoString);
    return Number.isNaN(d.getTime()) ? "" : d.toLocaleTimeString();
}

function formatBatteryTimes(chargingTimeSec, dischargingTimeSec, charging) {
    if (charging && isNum(chargingTimeSec)) {
        return `${Math.round(chargingTimeSec / 60)}m to full`;
    }
    if (!charging && isNum(dischargingTimeSec)) {
        return `${Math.round(dischargingTimeSec / 60)}m remaining`;
    }
    return null;
}
