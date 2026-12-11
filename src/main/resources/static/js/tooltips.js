/**
 * Centralized tooltip definitions and floating accessible popover manager.
 * Supports desktop hover/focus and mobile tap without clipping inside cards or modals.
 */

export const METRIC_TOOLTIPS = Object.freeze({
    cpuUsage: "Percentage of processor capacity currently in use. Collected by the MacBook or Windows system collector. Not accessible through web browsers (Safari/Chrome).",
    memoryUsage: "Percentage of system memory currently in use. Collected by the system collector (macOS vm_stat/sysctl or Windows OSHI). Web browsers do not expose total system RAM usage.",
    downloadThroughput: "Estimated incoming network traffic rate in Mbps, measured by the host collector from interface/process byte deltas. Not available as system-wide traffic from browsers.",
    uploadThroughput: "Estimated outgoing network traffic rate in Mbps, measured by the host collector from interface byte deltas. Not available from browsers.",
    combinedBandwidth: "Sum of measured upload and download throughput in Mbps during the latest sampling interval.",
    packetLoss: "Percentage of ICMP network probes that fail (ping). Only shown when an actual probe measurement is available.",
    networkInterface: "Active network interface or browser transport label (e.g., en0 on MacBook, Wi-Fi on Windows, SAFARI_WEB or CHROME_WEB on mobile browsers).",
    ipAddress: "IPv4 address of the host or client IP observed by the backend when telemetry was received.",
    osVersion: "Operating system version reported by the host agent or parsed from the mobile browser.",
    deviceStatus: "Current operational status: ONLINE, DEGRADED (e.g., packet loss), OFFLINE (disconnected or timed out), or MAINTENANCE.",
    lastSeen: "Timestamp of the most recent heartbeat or telemetry sample received by the backend.",

    backendLatency: "Time taken for the browser's telemetry request to reach the backend and receive a response, measured in milliseconds. This is not download speed.",
    browserOnline: "Indicates whether the browser currently reports network connectivity (navigator.onLine). It does not guarantee that the backend is reachable.",
    lastHeartbeat: "Timestamp of the most recent successfully received telemetry update.",
    timeSinceHeartbeat: "Elapsed time since the backend last received a successful telemetry update from this device.",
    sessionUptime: "Time elapsed since the current browser telemetry page session began.",
    pageVisibility: "Whether the browser telemetry tab is currently visible in the foreground or hidden/backgrounded.",
    connectionState: "Detailed link state distinguishing active CONNECTED sessions, BACKGROUNDED/STALE_BACKGROUNDED browser tabs, and explicit user DISCONNECT.",
    requestCounts: "Cumulative successful and failed telemetry POST attempts during the active mobile browser session.",
    connectionType: "Physical or logical link type reported by the Network Information API (navigator.connection.type), if supported by the browser.",
    effectiveConnectionType: "Effective bandwidth tier (such as 4G) estimated by navigator.connection.effectiveType, if supported.",
    downlinkMbps: "Browser-estimated effective downlink bandwidth hint from navigator.connection.downlink, if supported (estimate, not measured traffic).",
    downlinkMaxMbps: "Browser-reported theoretical maximum downlink speed for the active network interface (navigator.connection.downlinkMax), if supported.",
    rttMs: "Browser-estimated round-trip time hint from navigator.connection.rtt, if supported (estimate).",
    saveData: "Indicates whether the device has Data Saver / Reduced Data mode enabled in browser settings (navigator.connection.saveData).",
    probeSpeedTest: "On-demand controlled HTTP payload transfer benchmark (256 KB download / 128 KB upload) to this backend. Measures probe throughput only — not total device traffic.",
    secureContext: "Whether the page loaded in a Secure Context (HTTPS or localhost). Android Chrome blocks Battery, Device Memory, and Wake Lock APIs over plain HTTP.",
    deviceMemory: "Approximate device RAM tier in GB exposed by Chromium navigator.deviceMemory (requires HTTPS Secure Context; unavailable in Safari).",
    hardwareConcurrency: "Logical processor core count exposed to browser JavaScript via navigator.hardwareConcurrency.",
    batteryTimes: "Estimated minutes/seconds to full charge or complete discharge reported by the Battery Status API, when available.",

    browserInfo: "Browser name and version reasonably detected from the User-Agent reported by the device.",
    userAgent: "Raw HTTP User-Agent string reported by the mobile browser for diagnostic identification.",
    language: "Primary preferred language and language list configured in the browser.",
    timezone: "IANA timezone reported by the browser environment (Intl.DateTimeFormat).",
    screenResolution: "Physical screen dimensions reported by the browser in CSS pixels. Device pixel ratio describes the relationship between CSS pixels and display pixels.",
    availableScreen: "Screen width and height available to browser windows in CSS pixels, excluding OS bars where applicable.",
    viewportSize: "Current browser viewport width and height in CSS pixels.",
    devicePixelRatio: "Ratio of physical device pixels to CSS pixels reported by window.devicePixelRatio.",
    screenOrientation: "Current screen orientation reported by the browser (e.g., portrait-primary or landscape).",
    maxTouchPoints: "Maximum simultaneous touch contact points supported by the device hardware.",

    battery: "Battery percentage and charging state are shown only if the browser exposes the Battery Status API (navigator.getBattery).",
    batteryApiSupport: "Indicates whether the browser exposes navigator.getBattery(). Safari on iOS/iPadOS blocks this API for privacy, while some Chromium browsers support it.",
    wakeLock: "Indicates whether the optional Screen Wake Lock API is supported and currently preventing the display from sleeping.",

    restrictedCpu: "N/A — Web browsers do not expose system-wide CPU utilization to web pages.",
    restrictedRam: "N/A — Web browsers do not expose total system memory usage to web pages.",
    restrictedThroughput: "N/A — System-wide upload/download interface counters are not exposed by browsers.",
    restrictedPacketLoss: "N/A — Raw ICMP ping probes are not permitted from browser JavaScript.",

    fleetTotal: "Total number of registered or active devices currently tracked in the local registry.",
    fleetOnline: "Devices actively reporting within the configured offline timeout (ONLINE or DEGRADED).",
    fleetOffline: "Devices that were explicitly disconnected or stopped reporting past the timeout threshold.",
    fleetAlerts: "Active device-specific threshold warnings or critical anomalies across monitored hosts.",
    pairingQr: "Encodes the local LAN URL for /mobile.html with the pairing token in the URL fragment (#token=), so iPhone, iPad, or Android devices open the browser telemetry page directly without exposing the token in server GET logs.",

    chartCpuMemory: "Tracks CPU and RAM utilization percentages over the last 60 samples for MacBook and Windows hosts.",
    chartThroughput: "Tracks directional upload and download throughput in Mbps over the last 60 samples for host collectors.",
    chartPacketLoss: "Tracks ICMP packet loss percentage over the last 60 samples for host collectors.",
    chartLatency: "Tracks backend API round-trip latency in milliseconds measured by the mobile browser. Lower and steadier values indicate responsive local Wi-Fi.",
    chartHeartbeat: "Tracks cumulative successful and failed telemetry transmissions during the mobile browser session.",
    chartConnectivity: "Tracks browser online and foreground visibility state over time (Active = visible & online, Backgrounded = tab hidden, Offline = disconnected or offline).",
    chartBattery: "Tracks battery percentage over time only when the browser genuinely exposes the Battery Status API."
});

let popoverEl = null;
let activeTrigger = null;
let listenersBound = false;

/**
 * Creates an accessible info icon button wired to a tooltip key in METRIC_TOOLTIPS.
 */
export function createTooltipTrigger(tooltipKey, labelContext = "metric") {
    const text = METRIC_TOOLTIPS[tooltipKey];
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "info-icon-btn";
    btn.setAttribute("data-tooltip-key", tooltipKey);
    btn.setAttribute("aria-label", `Info about ${labelContext}`);
    btn.setAttribute("aria-expanded", "false");
    btn.textContent = "i";
    if (!text) {
        btn.hidden = true;
    }
    return btn;
}

/**
 * Creates a span containing text + an inline info icon trigger.
 */
export function createLabelWithTooltip(labelText, tooltipKey) {
    const wrapper = document.createElement("span");
    wrapper.className = "label-with-tooltip";
    const textNode = document.createElement("span");
    textNode.textContent = labelText;
    wrapper.appendChild(textNode);
    if (tooltipKey && METRIC_TOOLTIPS[tooltipKey]) {
        wrapper.appendChild(createTooltipTrigger(tooltipKey, labelText));
    }
    return wrapper;
}

export function initTooltipSystem() {
    if (typeof document === "undefined" || listenersBound) {
        return;
    }
    listenersBound = true;

    popoverEl = document.createElement("div");
    popoverEl.id = "global-tooltip-popover";
    popoverEl.className = "tooltip-popover";
    popoverEl.setAttribute("role", "tooltip");
    popoverEl.hidden = true;
    document.body.appendChild(popoverEl);

    document.addEventListener("pointerenter", (event) => {
        if (event.pointerType === "touch") {
            return;
        }
        const trigger = findTrigger(event.target);
        if (trigger) {
            showTooltip(trigger);
        }
    }, true);

    document.addEventListener("pointerleave", (event) => {
        if (event.pointerType === "touch") {
            return;
        }
        const trigger = findTrigger(event.target);
        if (trigger && trigger === activeTrigger) {
            hideTooltip();
        }
    }, true);

    document.addEventListener("focusin", (event) => {
        const trigger = findTrigger(event.target);
        if (trigger) {
            showTooltip(trigger);
        }
    });

    document.addEventListener("focusout", (event) => {
        const trigger = findTrigger(event.target);
        if (trigger && trigger === activeTrigger) {
            const nextTrigger = findTrigger(event.relatedTarget);
            if (!nextTrigger) {
                hideTooltip();
            }
        }
    });

    document.addEventListener("click", (event) => {
        const trigger = findTrigger(event.target);
        if (trigger) {
            event.stopPropagation();
            if (activeTrigger === trigger && !popoverEl.hidden) {
                hideTooltip();
            } else {
                showTooltip(trigger);
            }
            return;
        }
        if (popoverEl && !popoverEl.hidden && !popoverEl.contains(event.target)) {
            hideTooltip();
        }
    });

    document.addEventListener("keydown", (event) => {
        if (event.key === "Escape" && popoverEl && !popoverEl.hidden) {
            hideTooltip();
        }
    });

    window.addEventListener("scroll", () => {
        if (activeTrigger && popoverEl && !popoverEl.hidden) {
            positionPopover(activeTrigger);
        }
    }, true);

    window.addEventListener("resize", () => {
        if (activeTrigger && popoverEl && !popoverEl.hidden) {
            positionPopover(activeTrigger);
        }
    });
}

export function showTooltip(trigger) {
    if (!popoverEl || !trigger) {
        return;
    }
    const key = trigger.getAttribute("data-tooltip-key");
    const text = key ? METRIC_TOOLTIPS[key] : null;
    if (!text) {
        return;
    }

    if (activeTrigger && activeTrigger !== trigger) {
        activeTrigger.setAttribute("aria-expanded", "false");
    }

    activeTrigger = trigger;
    trigger.setAttribute("aria-expanded", "true");
    popoverEl.textContent = text;
    popoverEl.hidden = false;
    positionPopover(trigger);
}

export function hideTooltip() {
    if (activeTrigger) {
        activeTrigger.setAttribute("aria-expanded", "false");
        activeTrigger = null;
    }
    if (popoverEl) {
        popoverEl.hidden = true;
    }
}

function positionPopover(trigger) {
    if (!popoverEl || typeof trigger.getBoundingClientRect !== "function") {
        return;
    }
    const rect = trigger.getBoundingClientRect();
    const popRect = popoverEl.getBoundingClientRect();
    const margin = 10;
    const vw = window.innerWidth || 1024;
    const vh = window.innerHeight || 768;

    let left = rect.left + rect.width / 2 - popRect.width / 2;
    left = Math.max(margin, Math.min(left, vw - popRect.width - margin));

    let top = rect.bottom + 8;
    if (top + popRect.height > vh - margin) {
        top = Math.max(margin, rect.top - popRect.height - 8);
    }

    popoverEl.style.left = `${Math.round(left)}px`;
    popoverEl.style.top = `${Math.round(top)}px`;
}

function findTrigger(target) {
    if (!target || typeof target.closest !== "function") {
        return null;
    }
    return target.closest(".info-icon-btn");
}
