import {
    fetchDashboardOverview,
    fetchDeviceById,
    fetchDeviceHistory,
    supersedeDuplicateDevice
} from "./api.js";
import { updateTimeSeriesCharts } from "./charts.js";
import {
    createLabelWithTooltip,
    initTooltipSystem,
    METRIC_TOOLTIPS
} from "./tooltips.js";
import {
    describeDeviceConnectionState,
    isPhoneDevice,
    renderSnapshotSections
} from "./snapshot.js";

const AUTO_REFRESH_INTERVAL_MS = 10000;
const MAX_HISTORY_WINDOW = 60;

const SEVERITY_PRIORITY = Object.freeze({
    CRITICAL: 0,
    WARNING: 1
});

const METRIC_LABELS = Object.freeze({
    CPU_USAGE: "CPU Usage",
    MEMORY_USAGE: "Memory Usage",
    PACKET_LOSS: "Packet Loss",
    NETWORK_BANDWIDTH: "Network Bandwidth"
});

const PLATFORM_LABELS = Object.freeze({
    MACOS: "macOS",
    WINDOWS: "Windows",
    IOS: "iOS",
    IPADOS: "iPadOS",
    ANDROID: "Android",
    OTHER: "Device"
});

const ALLOWED_STATUSES = new Set(["ONLINE", "DEGRADED", "OFFLINE", "MAINTENANCE"]);

const state = {
    selectedDeviceId: null,
    devices: [],
    alerts: [],
    sourceMode: null,
    pairingInfo: null,
    tokenVisible: false,
    lastFocusedElement: null,
    dashboardAbortController: null,
    historyAbortController: null,
    modalAbortController: null,
    autoRefreshTimerId: null
};

const elements = {
    appNameLabel: document.getElementById("app-name-label"),
    sourceModeLabel: document.getElementById("source-mode-label"),
    healthBadge: document.getElementById("health-status-badge"),
    healthText: document.getElementById("health-status-text"),
    lastUpdatedTime: document.getElementById("last-updated-time"),
    autoRefreshToggle: document.getElementById("auto-refresh-toggle"),
    togglePairingButton: document.getElementById("toggle-pairing-button"),
    refreshButton: document.getElementById("refresh-button"),

    errorBanner: document.getElementById("error-banner"),
    errorBannerTitle: document.getElementById("error-banner-title"),
    errorBannerMessage: document.getElementById("error-banner-message"),
    dismissErrorButton: document.getElementById("dismiss-error-button"),

    fleetTotalDevices: document.getElementById("fleet-total-devices"),
    fleetOnlineDevices: document.getElementById("fleet-online-devices"),
    fleetOfflineDevices: document.getElementById("fleet-offline-devices"),
    fleetActiveAlerts: document.getElementById("fleet-active-alerts"),

    pairingPanel: document.getElementById("pairing-panel"),
    pairingBaseUrl: document.getElementById("pairing-base-url"),
    pairingMobileUrl: document.getElementById("pairing-mobile-url"),
    pairingHttpsField: document.getElementById("pairing-https-field"),
    pairingHttpsUrl: document.getElementById("pairing-https-url"),
    pairingToken: document.getElementById("pairing-token"),
    pairingQrImage: document.getElementById("pairing-qr-image"),
    copyUrlButton: document.getElementById("copy-url-button"),
    copyMobileUrlButton: document.getElementById("copy-mobile-url-button"),
    toggleTokenButton: document.getElementById("toggle-token-button"),
    copyTokenButton: document.getElementById("copy-token-button"),

    devicesCountBadge: document.getElementById("devices-count-badge"),
    deviceCardsGrid: document.getElementById("device-cards-grid"),
    devicesEmptyState: document.getElementById("devices-empty-state"),

    macbookDeviceName: document.getElementById("macbook-device-name"),
    selectedDevicePlatform: document.getElementById("selected-device-platform"),
    selectedTelemetryKind: document.getElementById("selected-telemetry-kind"),
    selectedFreshnessBadge: document.getElementById("selected-freshness-badge"),
    selectedStateExplanation: document.getElementById("selected-state-explanation"),
    macbookDeviceId: document.getElementById("macbook-device-id"),
    macbookIpAddress: document.getElementById("macbook-ip-address"),
    selectedDeviceLastSeen: document.getElementById("selected-device-last-seen"),
    macbookNetworkStatus: document.getElementById("macbook-network-status"),
    historyCountLabel: document.getElementById("history-count-label"),
    deviceSelector: document.getElementById("device-selector"),
    inspectDeviceButton: document.getElementById("inspect-device-button"),

    kpiSlot1Label: document.getElementById("kpi-slot-1-label"),
    kpiSlot1Tip: document.getElementById("kpi-slot-1-tip"),
    kpiSlot1Meta: document.getElementById("kpi-slot-1-meta"),
    kpiSlot2Label: document.getElementById("kpi-slot-2-label"),
    kpiSlot2Tip: document.getElementById("kpi-slot-2-tip"),
    kpiSlot2Meta: document.getElementById("kpi-slot-2-meta"),
    kpiSlot3Label: document.getElementById("kpi-slot-3-label"),
    kpiSlot3Tip: document.getElementById("kpi-slot-3-tip"),
    kpiSlot3Meta: document.getElementById("kpi-slot-3-meta"),
    kpiSlot4Label: document.getElementById("kpi-slot-4-label"),
    kpiSlot4Tip: document.getElementById("kpi-slot-4-tip"),
    kpiSlot4Meta: document.getElementById("kpi-slot-4-meta"),
    kpiSlot5Label: document.getElementById("kpi-slot-5-label"),
    kpiSlot5Tip: document.getElementById("kpi-slot-5-tip"),
    kpiCpuUsage: document.getElementById("kpi-cpu-usage"),
    kpiMemoryUsage: document.getElementById("kpi-memory-usage"),
    kpiUploadBandwidth: document.getElementById("kpi-upload-bandwidth"),
    kpiDownloadBandwidth: document.getElementById("kpi-download-bandwidth"),
    kpiPacketLoss: document.getElementById("kpi-packet-loss"),
    kpiPacketLossMeta: document.getElementById("kpi-packet-loss-meta"),

    phoneDiagnosticsPanel: document.getElementById("phone-diagnostics-panel"),
    diagPanelTitle: document.getElementById("diag-panel-title"),
    diagPanelSubtitle: document.getElementById("diag-panel-subtitle"),
    diagBrowserOs: document.getElementById("diag-browser-os"),
    diagScreen: document.getElementById("diag-screen"),
    diagViewport: document.getElementById("diag-viewport"),
    diagLocale: document.getElementById("diag-locale"),
    diagNetworkApi: document.getElementById("diag-network-api"),
    diagBattery: document.getElementById("diag-battery"),
    diagHardware: document.getElementById("diag-hardware"),
    diagProbe: document.getElementById("diag-probe"),
    diagSecureContext: document.getElementById("diag-secure-context"),
    diagRestricted: document.getElementById("diag-restricted"),

    alertsCountBadge: document.getElementById("alerts-count-badge"),
    alertsSelectedOnly: document.getElementById("alerts-selected-only"),
    alertsContainer: document.getElementById("alerts-container"),
    alertsEmptyState: document.getElementById("alerts-empty-state"),

    historyCountBadge: document.getElementById("history-count-badge"),
    historyTableHead: document.getElementById("history-table-head"),
    historyTableBody: document.getElementById("history-table-body"),
    historyEmptyState: document.getElementById("history-empty-state"),

    modalOverlay: document.getElementById("device-detail-modal"),
    modalBackdrop: document.getElementById("modal-backdrop"),
    closeModalButton: document.getElementById("close-modal-button"),
    modalDeviceTitle: document.getElementById("modal-device-title"),
    modalTelemetryKind: document.getElementById("modal-telemetry-kind"),
    modalDeviceId: document.getElementById("modal-device-id"),
    modalStatusRow: document.getElementById("modal-status-row"),
    modalDeviceStatus: document.getElementById("modal-device-status"),
    modalSnapshotSections: document.getElementById("modal-snapshot-sections"),
    modalErrorState: document.getElementById("modal-error-state")
};

function init() {
    initTooltipSystem();
    bindEvents();
    if (elements.autoRefreshToggle?.checked) {
        startAutoRefresh();
    }
    loadDashboard();
}

function bindEvents() {
    elements.refreshButton?.addEventListener("click", () => loadDashboard());
    elements.dismissErrorButton?.addEventListener("click", hideErrorBanner);

    elements.autoRefreshToggle?.addEventListener("change", (event) => {
        if (event.target.checked) {
            startAutoRefresh();
        } else {
            stopAutoRefresh();
        }
    });

    elements.togglePairingButton?.addEventListener("click", () => {
        if (!elements.pairingPanel) return;
        const nextHidden = !elements.pairingPanel.hidden;
        elements.pairingPanel.hidden = nextHidden;
        elements.togglePairingButton.setAttribute("aria-expanded", String(!nextHidden));
    });

    elements.toggleTokenButton?.addEventListener("click", () => {
        state.tokenVisible = !state.tokenVisible;
        renderPairingToken();
    });

    elements.copyUrlButton?.addEventListener("click", () => {
        copyToClipboard(state.pairingInfo?.baseUrl, elements.copyUrlButton, "Copy URL");
    });

    elements.copyMobileUrlButton?.addEventListener("click", () => {
        copyToClipboard(state.pairingInfo?.mobilePageUrl, elements.copyMobileUrlButton, "Copy Link");
    });

    elements.copyTokenButton?.addEventListener("click", () => {
        copyToClipboard(state.pairingInfo?.agentToken, elements.copyTokenButton, "Copy Token");
    });

    elements.deviceSelector?.addEventListener("change", (event) => {
        const nextId = event.target.value;
        if (nextId) {
            selectDevice(nextId);
        }
    });

    elements.alertsSelectedOnly?.addEventListener("change", () => renderAlerts());

    elements.inspectDeviceButton?.addEventListener("click", () => {
        if (state.selectedDeviceId) {
            openDeviceModal(state.selectedDeviceId);
        }
    });

    elements.closeModalButton?.addEventListener("click", closeDeviceModal);
    elements.modalBackdrop?.addEventListener("click", closeDeviceModal);
    document.addEventListener("keydown", (event) => {
        if (event.key === "Escape" && elements.modalOverlay && !elements.modalOverlay.hidden) {
            closeDeviceModal();
        }
    });
}

function startAutoRefresh() {
    stopAutoRefresh();
    state.autoRefreshTimerId = setInterval(() => {
        loadDashboard();
    }, AUTO_REFRESH_INTERVAL_MS);
}

function stopAutoRefresh() {
    if (state.autoRefreshTimerId !== null) {
        clearInterval(state.autoRefreshTimerId);
        state.autoRefreshTimerId = null;
    }
}

async function loadDashboard() {
    if (state.dashboardAbortController) {
        state.dashboardAbortController.abort();
    }
    const controller = new AbortController();
    state.dashboardAbortController = controller;

    setLoadingState(true);

    try {
        const results = await fetchDashboardOverview({ signal: controller.signal });
        if (controller.signal.aborted) {
            return;
        }

        const errors = [];
        applyHealthResult(results.health, errors);
        applyPairingResult(results.pairing);
        applyDevicesResult(results.devices, errors);
        applyAlertsResult(results.alerts, errors);
        renderFleetSummary();

        await loadSelectedDeviceHistory(controller.signal, errors);

        if (errors.length > 0) {
            showErrorBanner("Partial or failed telemetry refresh", errors.join(" "));
        } else {
            hideErrorBanner();
        }
    } finally {
        if (state.dashboardAbortController === controller) {
            state.dashboardAbortController = null;
            setLoadingState(false);
        }
    }
}

function applyHealthResult(result, errors) {
    if (result.status !== "fulfilled") {
        if (result.reason?.code !== "ABORTED") {
            setHealthStatus("DOWN", "Status: Unavailable", null);
            errors.push(`Health: ${result.reason?.message || "Unable to load health status."}`);
        }
        return;
    }

    const health = result.value || {};
    state.sourceMode = typeof health.sourceMode === "string" ? health.sourceMode : null;
    setText(elements.sourceModeLabel, state.sourceMode || "--");
    const statusValue = typeof health.status === "string" ? health.status.toUpperCase() : "UNKNOWN";
    setHealthStatus(statusValue === "UP" ? "UP" : "DOWN", `Status: ${statusValue}`, health.timestamp);

    if (elements.appNameLabel && typeof health.applicationName === "string" && health.applicationName.trim() !== "") {
        elements.appNameLabel.textContent = health.applicationName;
    }
}

function applyPairingResult(result) {
    if (result.status !== "fulfilled" || !result.value) {
        return;
    }
    state.pairingInfo = result.value;
    setText(elements.pairingBaseUrl, state.pairingInfo.baseUrl || "--");
    setText(elements.pairingMobileUrl, state.pairingInfo.mobilePageUrl || "--");
    if (elements.pairingHttpsField && elements.pairingHttpsUrl) {
        const hasHttps = Boolean(state.pairingInfo.httpsEnabled && state.pairingInfo.httpsMobileConnectUrl);
        elements.pairingHttpsField.hidden = !hasHttps;
        setText(elements.pairingHttpsUrl, hasHttps ? state.pairingInfo.httpsMobileConnectUrl : "--");
    }
    renderPairingToken();
}

function renderPairingToken() {
    const token = state.pairingInfo?.agentToken;
    if (!elements.pairingToken) return;
    if (!token) {
        elements.pairingToken.textContent = state.pairingInfo?.authRequired ? "Unavailable" : "Disabled";
        return;
    }
    elements.pairingToken.textContent = state.tokenVisible ? token : "••••••••••••••••••••";
    if (elements.toggleTokenButton) {
        elements.toggleTokenButton.textContent = state.tokenVisible ? "Hide" : "Show";
    }
}

function applyDevicesResult(result, errors) {
    if (result.status !== "fulfilled") {
        state.devices = [];
        renderDeviceCards();
        renderDeviceSelector();
        resetSelectedDeviceView("Unable to load monitored devices");
        if (result.reason?.code !== "ABORTED") {
            errors.push(`Devices: ${result.reason?.message || "Unable to load devices."}`);
        }
        return;
    }

    state.devices = Array.isArray(result.value)
        ? result.value.filter((item) => item && typeof item === "object")
        : [];

    if (state.devices.length === 0) {
        state.selectedDeviceId = null;
    } else if (!state.devices.some((d) => d.deviceId === state.selectedDeviceId)) {
        const preferred = state.devices.find(
            (d) => d.stale !== true && String(d.deviceStatus || "").toUpperCase() !== "OFFLINE"
        ) || state.devices[0];
        state.selectedDeviceId = preferred.deviceId;
    }

    renderDeviceCards();
    renderDeviceSelector();
    renderSelectedDeviceSummary();
}

function renderFleetSummary() {
    const total = state.devices.length;
    const online = state.devices.filter((d) => {
        const s = String(d.deviceStatus || "").toUpperCase();
        return s === "ONLINE" || s === "DEGRADED";
    }).length;
    const offline = state.devices.filter((d) => String(d.deviceStatus || "").toUpperCase() === "OFFLINE").length;

    setText(elements.fleetTotalDevices, String(total));
    setText(elements.fleetOnlineDevices, String(online));
    setText(elements.fleetOfflineDevices, String(offline));
    setText(elements.fleetActiveAlerts, String(state.alerts.length));
}

function renderDeviceCards() {
    if (!elements.deviceCardsGrid) return;
    clearChildren(elements.deviceCardsGrid);
    setText(elements.devicesCountBadge, String(state.devices.length));

    if (state.devices.length === 0) {
        if (elements.devicesEmptyState) elements.devicesEmptyState.hidden = false;
        return;
    }

    if (elements.devicesEmptyState) elements.devicesEmptyState.hidden = true;

    const fragment = document.createDocumentFragment();
    for (const device of state.devices) {
        fragment.appendChild(createDeviceCard(device));
    }
    elements.deviceCardsGrid.appendChild(fragment);
}

/**
 * Builds a device-aware card. MacBook/Windows cards show CPU, RAM, Download, Upload.
 * iPhone cards show Browser Latency, Browser Online, Session Uptime, Last Heartbeat
 * along with a "Browser telemetry" badge.
 */
export function createDeviceCard(device) {
    const isSelected = device.deviceId === state.selectedDeviceId;
    const platformKey = String(device.platform || "OTHER").toUpperCase();
    const isPhone = isPhoneDevice(device);
    const isStaleOrOffline = device.stale === true || String(device.deviceStatus || "").toUpperCase() === "OFFLINE";

    const card = document.createElement("article");
    card.className = `device-card${isSelected ? " device-card--selected" : ""}${isStaleOrOffline ? " device-card--offline" : ""}`;
    card.tabIndex = 0;
    card.setAttribute("role", "button");
    card.setAttribute("aria-pressed", String(isSelected));
    card.addEventListener("click", (event) => {
        if (event.target?.closest?.(".info-icon-btn")) return;
        selectDevice(device.deviceId);
    });
    card.addEventListener("keydown", (event) => {
        if (event.target?.closest?.(".info-icon-btn")) return;
        if (event.key === "Enter" || event.key === " ") {
            event.preventDefault();
            selectDevice(device.deviceId);
        }
    });

    const topRow = document.createElement("div");
    topRow.className = "device-card-top";

    const badges = document.createElement("div");
    badges.className = "device-card-badges";

    const platformBadge = document.createElement("span");
    platformBadge.className = `platform-badge platform-badge--${platformKey.toLowerCase()}`;
    platformBadge.textContent = PLATFORM_LABELS[platformKey] || platformKey;
    badges.appendChild(platformBadge);

    if (device.deviceType) {
        const typeTag = document.createElement("span");
        typeTag.className = "type-tag";
        typeTag.textContent = device.deviceType;
        badges.appendChild(typeTag);
    }
    if (isPhone) {
        const browserTag = document.createElement("span");
        browserTag.className = "telemetry-kind-badge";
        browserTag.textContent = "Browser telemetry";
        badges.appendChild(browserTag);
    }

    topRow.appendChild(badges);
    topRow.appendChild(createStatusBadge(device.deviceStatus));
    card.appendChild(topRow);

    const title = document.createElement("h3");
    title.className = "device-card-title";
    title.textContent = device.deviceName || device.deviceId || "Unknown Device";
    card.appendChild(title);

    const meta = document.createElement("p");
    meta.className = "device-card-meta";
    const subParts = isPhone
        ? [
            device.deviceId,
            device.ipAddress,
            device.browserName ? `${device.browserName}${device.browserVersion ? ` ${device.browserVersion}` : ""}` : null,
            device.osVersion,
            isFiniteNumber(device.batteryLevel) ? `Bat ${device.batteryLevel.toFixed(0)}%` : null
        ]
        : [device.deviceId, device.ipAddress, device.osVersion];
    meta.textContent = subParts.filter(Boolean).join(" · ");
    card.appendChild(meta);

    const metricsGrid = document.createElement("div");
    metricsGrid.className = "device-card-metrics";

    const hbRef = device.lastSuccessfulHeartbeat || device.lastSeen || device.timestamp;

    if (isPhone) {
        metricsGrid.appendChild(createCardMetric(
            "Browser Latency",
            !isStaleOrOffline && isFiniteNumber(device.backendLatencyMs) ? `${device.backendLatencyMs.toFixed(1)} ms` : "N/A",
            "backendLatency"
        ));
        const onlineLabel = isStaleOrOffline
            ? "Paused / Offline"
            : (device.browserOnline === false ? "Offline" : "Online");
        metricsGrid.appendChild(createCardMetric("Browser Online", onlineLabel, "browserOnline", isStaleOrOffline));
        metricsGrid.appendChild(createCardMetric(
            "Session Uptime",
            !isStaleOrOffline && typeof device.sessionUptimeSeconds === "number"
                ? formatDurationShort(device.sessionUptimeSeconds)
                : "N/A",
            "sessionUptime"
        ));
        metricsGrid.appendChild(createCardMetric(
            "Last Heartbeat",
            hbRef ? formatTimeOnly(hbRef) : "N/A",
            "lastHeartbeat"
        ));
    } else {
        metricsGrid.appendChild(createCardMetric(
            "CPU Usage",
            !isStaleOrOffline && isFiniteNumber(device.cpuUsage) ? `${device.cpuUsage.toFixed(1)}%` : "N/A",
            "cpuUsage"
        ));
        metricsGrid.appendChild(createCardMetric(
            "RAM Usage",
            !isStaleOrOffline && isFiniteNumber(device.memoryUsage) ? `${device.memoryUsage.toFixed(1)}%` : "N/A",
            "memoryUsage"
        ));
        metricsGrid.appendChild(createCardMetric(
            "Download",
            !isStaleOrOffline && isFiniteNumber(device.downloadBandwidthMbps) ? `${device.downloadBandwidthMbps.toFixed(2)} Mbps` : "N/A",
            "downloadThroughput"
        ));
        metricsGrid.appendChild(createCardMetric(
            "Upload",
            !isStaleOrOffline && isFiniteNumber(device.uploadBandwidthMbps) ? `${device.uploadBandwidthMbps.toFixed(2)} Mbps` : "N/A",
            "uploadThroughput"
        ));
    }
    card.appendChild(metricsGrid);

    const footer = document.createElement("div");
    footer.className = "device-card-footer";

    const footerText = document.createElement("span");
    footerText.className = "device-card-footer-text";
    footerText.textContent = `${describeDeviceConnectionState(device)} · Seen ${formatRelativeAge(hbRef)}`;
    footer.appendChild(footerText);

    if (isStaleOrOffline) {
        const removeBtn = document.createElement("button");
        removeBtn.type = "button";
        removeBtn.className = "btn btn-ghost btn-sm device-card-remove-btn";
        removeBtn.textContent = "Remove Stale";
        removeBtn.title = "Remove this stale/offline record (and preserve non-overlapping history if a matching active device exists)";
        removeBtn.addEventListener("click", (event) => {
            event.stopPropagation();
            void handleSupersedeDuplicateClick(device, removeBtn);
        });
        footer.appendChild(removeBtn);
    }
    card.appendChild(footer);

    return card;
}

export function findCanonicalDeviceCandidate(staleDevice, devices = []) {
    if (!staleDevice || !Array.isArray(devices)) {
        return null;
    }
    const targetPlatform = String(staleDevice.platform || "").toUpperCase();
    return devices.find((candidate) => (
        candidate
        && candidate.deviceId !== staleDevice.deviceId
        && String(candidate.platform || "").toUpperCase() === targetPlatform
        && candidate.stale !== true
        && String(candidate.deviceStatus || "").toUpperCase() !== "OFFLINE"
    )) || null;
}

async function handleSupersedeDuplicateClick(device, buttonEl) {
    if (!device?.deviceId) return;
    const candidate = findCanonicalDeviceCandidate(device, state.devices);
    const confirmMsg = candidate
        ? `Mark ${device.deviceId} (${device.deviceName || "Device"}) as superseded by active ${candidate.deviceId} and remove it from the dashboard? Non-overlapping history will be preserved.`
        : `Remove stale device ${device.deviceId} (${device.deviceName || "Device"}) from the dashboard?`;

    if (typeof window !== "undefined" && typeof window.confirm === "function") {
        if (!window.confirm(confirmMsg)) {
            return;
        }
    }

    if (buttonEl) {
        buttonEl.disabled = true;
        buttonEl.textContent = "Removing...";
    }
    try {
        await supersedeDuplicateDevice(device.deviceId, {
            canonicalDeviceId: candidate?.deviceId || null,
            agentToken: state.pairingInfo?.agentToken || ""
        });
        if (state.selectedDeviceId === device.deviceId) {
            state.selectedDeviceId = candidate?.deviceId || null;
        }
        await loadDashboard({ isManual: false });
    } catch (error) {
        if (buttonEl) {
            buttonEl.disabled = false;
            buttonEl.textContent = "Remove Stale";
        }
        showError(error?.message || `Failed to remove ${device.deviceId}.`);
    }
}

function createCardMetric(label, valueText, tooltipKey, forceMuted = false) {
    const item = document.createElement("div");
    item.className = "device-card-metric";

    const labelSpan = document.createElement("span");
    labelSpan.className = "device-card-metric-label";
    labelSpan.appendChild(createLabelWithTooltip(label, tooltipKey));

    const valStrong = document.createElement("strong");
    valStrong.className = "device-card-metric-value";
    if (forceMuted || valueText === "N/A" || valueText.startsWith("N/A")) {
        valStrong.classList.add("metric-unavailable");
    }
    valStrong.textContent = valueText;

    item.appendChild(labelSpan);
    item.appendChild(valStrong);
    return item;
}

function renderDeviceSelector() {
    if (!elements.deviceSelector) return;
    clearChildren(elements.deviceSelector);
    if (state.devices.length === 0) {
        const opt = document.createElement("option");
        opt.value = "";
        opt.textContent = "No devices";
        elements.deviceSelector.appendChild(opt);
        elements.deviceSelector.disabled = true;
        return;
    }
    elements.deviceSelector.disabled = false;
    for (const device of state.devices) {
        const opt = document.createElement("option");
        opt.value = device.deviceId;
        const pLabel = PLATFORM_LABELS[String(device.platform || "OTHER").toUpperCase()] || "Device";
        opt.textContent = `${device.deviceName || device.deviceId} (${pLabel})`;
        opt.selected = device.deviceId === state.selectedDeviceId;
        elements.deviceSelector.appendChild(opt);
    }
}

async function selectDevice(deviceId) {
    state.selectedDeviceId = deviceId;
    renderDeviceCards();
    renderDeviceSelector();
    renderSelectedDeviceSummary();
    renderAlerts();
    await loadSelectedDeviceHistory();
}

function setSlotTooltip(tipEl, key, label) {
    if (!tipEl) return;
    tipEl.setAttribute("data-tooltip-key", key);
    tipEl.setAttribute("aria-label", `Info about ${label}`);
    tipEl.hidden = !METRIC_TOOLTIPS[key];
}

function renderSelectedDeviceSummary() {
    const device = state.devices.find((d) => d.deviceId === state.selectedDeviceId) || null;
    if (!device) {
        resetSelectedDeviceView("Waiting for devices");
        return;
    }

    const platformKey = String(device.platform || "OTHER").toUpperCase();
    const isPhone = isPhoneDevice(device);
    const isOffline = device.stale === true || String(device.deviceStatus || "").toUpperCase() === "OFFLINE";
    const stateDescription = describeDeviceConnectionState(device);
    const hbRef = device.lastSuccessfulHeartbeat || device.lastSeen || device.timestamp;

    setText(elements.macbookDeviceName, device.deviceName || device.deviceId);
    setText(elements.selectedDevicePlatform, PLATFORM_LABELS[platformKey] || platformKey);
    setText(elements.macbookDeviceId, device.deviceId || "--");
    setText(elements.macbookIpAddress, device.ipAddress || "Unavailable");
    setText(elements.selectedDeviceLastSeen, formatTimestamp(hbRef));
    applyStatusBadge(elements.macbookNetworkStatus, device.deviceStatus);

    if (elements.selectedTelemetryKind) {
        elements.selectedTelemetryKind.hidden = !isPhone;
    }
    if (elements.selectedFreshnessBadge) {
        elements.selectedFreshnessBadge.className = `freshness-badge freshness-badge--${isOffline ? "stale" : "live"}`;
        elements.selectedFreshnessBadge.textContent = isOffline ? "LAST-KNOWN (STALE)" : "LIVE";
    }
    if (elements.selectedStateExplanation) {
        elements.selectedStateExplanation.textContent = stateDescription;
        elements.selectedStateExplanation.hidden = !isOffline && String(device.connectionState || "").toUpperCase() !== "BACKGROUNDED";
    }
    if (elements.inspectDeviceButton) {
        elements.inspectDeviceButton.disabled = false;
    }

    if (isPhone) {
        setText(elements.kpiSlot1Label, "Browser Latency");
        setSlotTooltip(elements.kpiSlot1Tip, "backendLatency", "Browser Latency");
        setText(elements.kpiSlot1Meta, isOffline ? stateDescription : "API round-trip (not throughput)");
        applyMetricCard(elements.kpiCpuUsage, isOffline ? null : device.backendLatencyMs, 1, " ms", "N/A");

        setText(elements.kpiSlot2Label, "Browser Online");
        setSlotTooltip(elements.kpiSlot2Tip, "browserOnline", "Browser Online");
        setText(elements.kpiSlot2Meta, device.pageVisible === false ? "Page backgrounded" : stateDescription);
        const onlineLabel = isOffline
            ? "Paused / Offline"
            : (device.browserOnline === false ? "Offline" : "Online");
        setKpiText(elements.kpiMemoryUsage, onlineLabel, isOffline || device.browserOnline === false);

        setText(elements.kpiSlot3Label, "Client IP");
        setSlotTooltip(elements.kpiSlot3Tip, "ipAddress", "Client IP");
        setText(elements.kpiSlot3Meta, device.networkInterface || "BROWSER_WEB");
        setKpiText(elements.kpiUploadBandwidth, device.ipAddress || "N/A", !device.ipAddress);

        setText(elements.kpiSlot4Label, "Session Uptime");
        setSlotTooltip(elements.kpiSlot4Tip, "sessionUptime", "Session Uptime");
        const okCount = typeof device.successfulRequests === "number" ? device.successfulRequests : null;
        const errCount = typeof device.failedRequests === "number" ? device.failedRequests : null;
        setText(
            elements.kpiSlot4Meta,
            okCount !== null ? `${okCount} ok / ${errCount ?? 0} err` : `Active ${device.browserName || "browser"} session`
        );
        setKpiText(
            elements.kpiDownloadBandwidth,
            !isOffline && typeof device.sessionUptimeSeconds === "number"
                ? formatDurationShort(device.sessionUptimeSeconds)
                : "N/A",
            isOffline || typeof device.sessionUptimeSeconds !== "number"
        );

        setText(elements.kpiSlot5Label, "Last Heartbeat");
        setSlotTooltip(elements.kpiSlot5Tip, "lastHeartbeat", "Last Heartbeat");
        setText(elements.kpiPacketLossMeta, stateDescription);
        setKpiText(elements.kpiPacketLoss, hbRef ? formatRelativeAge(hbRef) : "N/A", isOffline || !hbRef);

        renderPhoneDiagnosticsPanel(device);
    } else {
        if (elements.phoneDiagnosticsPanel) {
            elements.phoneDiagnosticsPanel.hidden = true;
        }

        setText(elements.kpiSlot1Label, "CPU Usage");
        setSlotTooltip(elements.kpiSlot1Tip, "cpuUsage", "CPU Usage");
        setText(elements.kpiSlot1Meta, isOffline ? stateDescription : "System processor load");
        applyMetricCard(elements.kpiCpuUsage, isOffline ? null : device.cpuUsage, 1, "%", "N/A");

        setText(elements.kpiSlot2Label, "Memory Usage");
        setSlotTooltip(elements.kpiSlot2Tip, "memoryUsage", "Memory Usage");
        setText(elements.kpiSlot2Meta, isOffline ? stateDescription : "System RAM utilization");
        applyMetricCard(elements.kpiMemoryUsage, isOffline ? null : device.memoryUsage, 1, "%", "N/A");

        setText(elements.kpiSlot3Label, "Upload Throughput");
        setSlotTooltip(elements.kpiSlot3Tip, "uploadThroughput", "Upload Throughput");
        setText(elements.kpiSlot3Meta, isOffline ? stateDescription : "Outbound counter rate");
        applyMetricCard(elements.kpiUploadBandwidth, isOffline ? null : device.uploadBandwidthMbps, 2, " Mbps", "N/A");

        setText(elements.kpiSlot4Label, "Download Throughput");
        setSlotTooltip(elements.kpiSlot4Tip, "downloadThroughput", "Download Throughput");
        setText(elements.kpiSlot4Meta, isOffline ? stateDescription : "Inbound counter rate");
        applyMetricCard(elements.kpiDownloadBandwidth, isOffline ? null : device.downloadBandwidthMbps, 2, " Mbps", "N/A");

        setText(elements.kpiSlot5Label, "Packet Loss");
        setSlotTooltip(elements.kpiSlot5Tip, "packetLoss", "Packet Loss");
        if (!isOffline && isFiniteNumber(device.packetLoss)) {
            setText(elements.kpiPacketLossMeta, "Measured via connectivity probe");
        } else if (isOffline) {
            setText(elements.kpiPacketLossMeta, stateDescription);
        } else {
            setText(elements.kpiPacketLossMeta, "Unavailable (probe disabled or awaiting sample)");
        }
        applyMetricCard(elements.kpiPacketLoss, isOffline ? null : device.packetLoss, 2, "%", "N/A");
    }
}

function renderPhoneDiagnosticsPanel(device) {
    if (!elements.phoneDiagnosticsPanel) return;
    elements.phoneDiagnosticsPanel.hidden = false;

    const platformKey = String(device.platform || "OTHER").toUpperCase();
    const platformName = PLATFORM_LABELS[platformKey] || platformKey;
    const browserLabel = device.browserName
        ? `${device.browserName}${device.browserVersion ? ` ${device.browserVersion}` : ""}`
        : "Browser";

    setText(elements.diagPanelTitle, `${device.deviceName || platformName} — Browser & Capability Diagnostics`);
    setText(
        elements.diagPanelSubtitle,
        `Genuine browser telemetry exposed by ${browserLabel} on ${platformName}${device.deviceType ? ` (${device.deviceType})` : ""} — no native CPU/RAM/throughput counters`
    );

    setText(
        elements.diagBrowserOs,
        [browserLabel, device.osVersion].filter(Boolean).join(" · ") || `${platformName} Browser`
    );

    setText(
        elements.diagScreen,
        device.screenWidth && device.screenHeight
            ? `${device.screenWidth}x${device.screenHeight} (avail ${device.availableScreenWidth ?? "--"}x${device.availableScreenHeight ?? "--"}) @ ${device.devicePixelRatio ?? 1}x`
            : "N/A — Screen dimensions not reported"
    );

    setText(
        elements.diagViewport,
        [
            device.viewportWidth && device.viewportHeight ? `${device.viewportWidth}x${device.viewportHeight}` : null,
            device.screenOrientation,
            typeof device.maxTouchPoints === "number" ? `${device.maxTouchPoints} touch` : null
        ].filter(Boolean).join(" · ") || "N/A"
    );

    setText(
        elements.diagLocale,
        [device.language, device.timezone].filter(Boolean).join(" · ") || "N/A"
    );

    if (device.connectionApiSupported) {
        const parts = [
            device.connectionType || "UNKNOWN",
            device.effectiveConnectionType ? `(${device.effectiveConnectionType})` : null,
            isFiniteNumber(device.downlinkMbps) ? `${device.downlinkMbps} Mbps est.` : null,
            isFiniteNumber(device.downlinkMaxMbps) ? `max ${device.downlinkMaxMbps} Mbps` : null,
            isFiniteNumber(device.rttMs) ? `${device.rttMs} ms RTT est.` : null,
            device.saveData === true ? "Data Saver ON" : device.saveData === false ? "Data Saver OFF" : null
        ].filter(Boolean);
        setText(elements.diagNetworkApi, parts.join(" · "));
    } else {
        setText(
            elements.diagNetworkApi,
            `UNKNOWN — ${device.connectionReason || `Network Information API unsupported in ${device.browserName || "this browser"}`}`
        );
    }

    if (isFiniteNumber(device.batteryLevel)) {
        const timeExtra = device.charging && isFiniteNumber(device.batteryChargingTimeSeconds)
            ? ` · ${Math.round(device.batteryChargingTimeSeconds / 60)}m to full`
            : (!device.charging && isFiniteNumber(device.batteryDischargingTimeSeconds)
                ? ` · ${Math.round(device.batteryDischargingTimeSeconds / 60)}m left`
                : "");
        setText(elements.diagBattery, `${formatBattery(device.batteryLevel, device.charging)}${timeExtra}`);
    } else {
        setText(elements.diagBattery, `N/A — ${device.batteryReason || `Battery Status API unsupported in ${device.browserName || "this browser"}`}`);
    }

    const memText = isFiniteNumber(device.deviceMemoryGb)
        ? `~${device.deviceMemoryGb} GB RAM hint`
        : (!platformKey.startsWith("I") && device.secureContext === false
            ? "RAM hint blocked by HTTP"
            : "RAM hint N/A");
    const coreText = typeof device.hardwareConcurrency === "number"
        ? `${device.hardwareConcurrency} logical cores`
        : "Cores N/A";
    setText(elements.diagHardware, `${memText} · ${coreText}`);

    if (isFiniteNumber(device.probeDownloadMbps) || isFiniteNumber(device.probeUploadMbps)) {
        const dlTxt = isFiniteNumber(device.probeDownloadMbps) ? `${device.probeDownloadMbps.toFixed(2)} Mbps ↓` : "--";
        const ulTxt = isFiniteNumber(device.probeUploadMbps) ? `${device.probeUploadMbps.toFixed(2)} Mbps ↑` : "--";
        setText(elements.diagProbe, `${dlTxt} / ${ulTxt} (manual LAN probe)`);
    } else {
        setText(elements.diagProbe, "Not run yet (explicit LAN probe, distinct from system traffic)");
    }

    setText(
        elements.diagSecureContext,
        device.secureContext === true
            ? "HTTPS (Secure Context)"
            : device.secureContext === false
                ? "HTTP (Insecure — Battery & Device Memory gated by Android Chrome)"
                : "Unknown"
    );

    setText(
        elements.diagRestricted,
        `CPU: N/A (${platformName} ${browserLabel} does not expose system CPU) · RAM: N/A (total RAM restricted by browser) · Upload/Download: N/A (system-wide traffic not exposed) · Packet Loss: N/A`
    );
}

function resetSelectedDeviceView(message) {
    if (elements.phoneDiagnosticsPanel) elements.phoneDiagnosticsPanel.hidden = true;
    if (elements.selectedTelemetryKind) elements.selectedTelemetryKind.hidden = true;
    if (elements.selectedStateExplanation) elements.selectedStateExplanation.hidden = true;
    setText(elements.macbookDeviceName, message);
    setText(elements.selectedDevicePlatform, "--");
    setText(elements.macbookDeviceId, "--");
    setText(elements.macbookIpAddress, "--");
    setText(elements.selectedDeviceLastSeen, "--");
    applyStatusBadge(elements.macbookNetworkStatus, null);
    if (elements.inspectDeviceButton) elements.inspectDeviceButton.disabled = true;
    applyMetricCard(elements.kpiCpuUsage, null, 1, "%", "N/A");
    applyMetricCard(elements.kpiMemoryUsage, null, 1, "%", "N/A");
    applyMetricCard(elements.kpiUploadBandwidth, null, 2, " Mbps", "N/A");
    applyMetricCard(elements.kpiDownloadBandwidth, null, 2, " Mbps", "N/A");
    applyMetricCard(elements.kpiPacketLoss, null, 2, "%", "N/A");
    updateTimeSeriesCharts([], null);
    renderHistoryTable([], false, false);
    setText(elements.historyCountLabel, `0 / ${MAX_HISTORY_WINDOW}`);
    setText(elements.historyCountBadge, "0");
}

async function loadSelectedDeviceHistory(parentSignal = null, errors = []) {
    if (!state.selectedDeviceId) {
        updateTimeSeriesCharts([], null);
        renderHistoryTable([], false, false);
        setText(elements.historyCountLabel, `0 / ${MAX_HISTORY_WINDOW}`);
        setText(elements.historyCountBadge, "0");
        return;
    }

    if (state.historyAbortController) {
        state.historyAbortController.abort();
    }
    const controller = new AbortController();
    state.historyAbortController = controller;

    if (parentSignal) {
        if (parentSignal.aborted) {
            controller.abort();
            return;
        }
        parentSignal.addEventListener("abort", () => controller.abort(), { once: true });
    }

    try {
        const entries = await fetchDeviceHistory(state.selectedDeviceId, MAX_HISTORY_WINDOW, {
            signal: controller.signal
        });
        if (controller.signal.aborted) {
            return;
        }
        const safeEntries = Array.isArray(entries)
            ? entries.filter((item) => item && typeof item === "object")
            : [];
        const selected = state.devices.find((d) => d.deviceId === state.selectedDeviceId);
        const platform = selected?.platform ? String(selected.platform).toUpperCase() : null;
        const isPhone = isPhoneDevice(selected);

        setText(elements.historyCountLabel, `${safeEntries.length} / ${MAX_HISTORY_WINDOW}`);
        setText(elements.historyCountBadge, String(safeEntries.length));
        updateTimeSeriesCharts(safeEntries, platform, selected);
        renderHistoryTable(safeEntries, false, isPhone);
    } catch (error) {
        if (error?.code === "ABORTED") return;
        updateTimeSeriesCharts([], null);
        renderHistoryTable([], true, false);
        setText(elements.historyCountLabel, `0 / ${MAX_HISTORY_WINDOW}`);
        setText(elements.historyCountBadge, "0");
        if (Array.isArray(errors)) {
            errors.push(`History: ${error?.message || "Unable to load device history."}`);
        }
    } finally {
        if (state.historyAbortController === controller) {
            state.historyAbortController = null;
        }
    }
}

function renderHistoryTable(entries, hasError, isPhone) {
    if (!elements.historyTableBody) return;

    if (elements.historyTableHead) {
        clearChildren(elements.historyTableHead);
        const headerRow = document.createElement("tr");
        const cols = isPhone
            ? ["Timestamp", "Status", "Latency (ms)", "Online", "Visibility", "Uptime", "Heartbeats", "Connection"]
            : ["Timestamp", "Status", "CPU (%)", "Memory (%)", "Upload (Mbps)", "Download (Mbps)", "Packet Loss (%)"];
        for (const colTitle of cols) {
            const th = document.createElement("th");
            th.scope = "col";
            th.textContent = colTitle;
            headerRow.appendChild(th);
        }
        elements.historyTableHead.appendChild(headerRow);
    }

    clearChildren(elements.historyTableBody);

    if (entries.length === 0) {
        if (elements.historyEmptyState) {
            elements.historyEmptyState.textContent = hasError
                ? "Unable to load telemetry history at this time."
                : "No telemetry samples have been collected for this device yet.";
            elements.historyEmptyState.hidden = false;
        }
        return;
    }

    if (elements.historyEmptyState) {
        elements.historyEmptyState.hidden = true;
    }

    const fragment = document.createDocumentFragment();
    const newestFirst = [...entries].reverse();
    for (const entry of newestFirst) {
        const row = document.createElement("tr");
        row.appendChild(createTextCell(formatTimestamp(entry.timestamp)));

        const statusCell = document.createElement("td");
        statusCell.appendChild(createStatusBadge(entry.deviceStatus));
        row.appendChild(statusCell);

        if (isPhone) {
            row.appendChild(createMetricCell(entry.backendLatencyMs, 1, " ms"));
            row.appendChild(createTextCell(entry.browserOnline === false ? "Offline" : entry.browserOnline === true ? "Online" : "N/A"));
            row.appendChild(createTextCell(entry.pageVisible === false ? "Backgrounded" : entry.pageVisible === true ? "Visible" : "N/A"));
            row.appendChild(createTextCell(typeof entry.sessionUptimeSeconds === "number" ? formatDurationShort(entry.sessionUptimeSeconds) : "N/A"));
            row.appendChild(createTextCell(typeof entry.successfulRequests === "number" ? `${entry.successfulRequests} ok / ${entry.failedRequests ?? 0} err` : "N/A"));
            row.appendChild(createTextCell(entry.networkConnectivity || entry.connectionType || "UNKNOWN"));
        } else {
            row.appendChild(createMetricCell(entry.cpuUsage, 1, "%"));
            row.appendChild(createMetricCell(entry.memoryUsage, 1, "%"));
            row.appendChild(createMetricCell(entry.uploadBandwidthMbps, 2, " Mbps"));
            row.appendChild(createMetricCell(entry.downloadBandwidthMbps, 2, " Mbps"));
            row.appendChild(createMetricCell(entry.packetLoss, 2, "%"));
        }
        fragment.appendChild(row);
    }
    elements.historyTableBody.appendChild(fragment);
}

function applyAlertsResult(result, errors) {
    if (result.status !== "fulfilled") {
        state.alerts = [];
        renderAlerts();
        if (result.reason?.code !== "ABORTED") {
            errors.push(`Alerts: ${result.reason?.message || "Unable to load alerts."}`);
        }
        return;
    }
    state.alerts = Array.isArray(result.value) ? [...result.value] : [];
    renderAlerts();
}

function renderAlerts() {
    if (!elements.alertsContainer) return;

    const filterSelected = Boolean(elements.alertsSelectedOnly?.checked && state.selectedDeviceId);
    const filtered = filterSelected
        ? state.alerts.filter((a) => a?.deviceId === state.selectedDeviceId)
        : [...state.alerts];

    filtered.sort((a, b) => {
        const rankA = SEVERITY_PRIORITY[String(a?.severity || "").toUpperCase()] ?? 99;
        const rankB = SEVERITY_PRIORITY[String(b?.severity || "").toUpperCase()] ?? 99;
        return rankA - rankB;
    });

    clearChildren(elements.alertsContainer);
    setText(elements.alertsCountBadge, String(filtered.length));

    if (filtered.length === 0) {
        if (elements.alertsEmptyState) {
            elements.alertsEmptyState.textContent = filterSelected
                ? "No active anomalies detected for the selected device."
                : "No active anomalies detected. Monitored devices are within configured thresholds.";
            elements.alertsEmptyState.hidden = false;
        }
        return;
    }

    if (elements.alertsEmptyState) elements.alertsEmptyState.hidden = true;

    const fragment = document.createDocumentFragment();
    for (const alert of filtered) {
        fragment.appendChild(createAlertCard(alert));
    }
    elements.alertsContainer.appendChild(fragment);
}

function createAlertCard(alert) {
    const severityKey = String(alert?.severity || "WARNING").toUpperCase();
    const isCritical = severityKey === "CRITICAL";
    const platformKey = alert?.platform ? String(alert.platform).toUpperCase() : null;

    const article = document.createElement("article");
    article.className = `alert-item ${isCritical ? "alert-item--critical" : "alert-item--warning"}`;

    const mainDiv = document.createElement("div");
    mainDiv.className = "alert-main";

    const badge = document.createElement("span");
    badge.className = `severity-badge ${isCritical ? "severity-badge--critical" : "severity-badge--warning"}`;
    badge.textContent = isCritical ? "CRITICAL" : "WARNING";

    const textGroup = document.createElement("div");
    const title = document.createElement("strong");
    title.className = "alert-title";
    const metricLabel = METRIC_LABELS[alert?.metric] || String(alert?.metric || "Metric");
    const platformText = platformKey ? `[${PLATFORM_LABELS[platformKey] || platformKey}] ` : "";
    const deviceLabel = [alert?.deviceName, alert?.deviceId].filter(Boolean).join(" (")
        + (alert?.deviceId && alert?.deviceName ? ")" : "");
    title.textContent = `${platformText}${deviceLabel || "Device"} — ${metricLabel}`;

    const details = document.createElement("p");
    details.className = "alert-details";
    const actualText = formatMetricValue(alert?.metric, alert?.actualValue);
    const thresholdText = formatMetricValue(alert?.metric, alert?.threshold);
    details.textContent = `Actual: ${actualText} (Threshold: ${thresholdText})`;

    textGroup.appendChild(title);
    textGroup.appendChild(details);
    mainDiv.appendChild(badge);
    mainDiv.appendChild(textGroup);

    const timeSpan = document.createElement("span");
    timeSpan.className = "alert-timestamp";
    timeSpan.textContent = formatTimestamp(alert?.timestamp);

    article.appendChild(mainDiv);
    article.appendChild(timeSpan);
    return article;
}

async function openDeviceModal(deviceId) {
    if (!elements.modalOverlay) return;

    if (state.modalAbortController) {
        state.modalAbortController.abort();
    }
    const controller = new AbortController();
    state.modalAbortController = controller;

    state.lastFocusedElement = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    showModalLoading(deviceId);

    try {
        const device = await fetchDeviceById(deviceId, { signal: controller.signal });
        if (controller.signal.aborted) return;
        populateDeviceModal(device);
    } catch (error) {
        if (error?.code === "ABORTED") return;
        showModalError(error?.message || "Unable to retrieve device details.");
    } finally {
        if (state.modalAbortController === controller) {
            state.modalAbortController = null;
        }
    }
}

function showModalLoading(deviceId) {
    elements.modalOverlay.hidden = false;
    document.body.style.overflow = "hidden";
    if (elements.modalErrorState) elements.modalErrorState.hidden = true;
    if (elements.modalStatusRow) elements.modalStatusRow.hidden = false;
    if (elements.modalSnapshotSections) {
        elements.modalSnapshotSections.hidden = false;
        clearChildren(elements.modalSnapshotSections);
    }
    if (elements.modalTelemetryKind) elements.modalTelemetryKind.hidden = true;
    setText(elements.modalDeviceTitle, "Loading Snapshot...");
    setText(elements.modalDeviceId, deviceId);
    applyStatusBadge(elements.modalDeviceStatus, null);
    elements.closeModalButton?.focus();
}

function populateDeviceModal(device) {
    if (!device || typeof device !== "object") {
        showModalError("Received empty device details from the server.");
        return;
    }
    if (elements.modalErrorState) elements.modalErrorState.hidden = true;
    if (elements.modalStatusRow) elements.modalStatusRow.hidden = false;
    if (elements.modalSnapshotSections) elements.modalSnapshotSections.hidden = false;

    const isPhone = isPhoneDevice(device);
    if (elements.modalTelemetryKind) {
        elements.modalTelemetryKind.hidden = !isPhone;
    }

    setText(elements.modalDeviceTitle, `${device.deviceName || "Device"} — Snapshot`);
    setText(elements.modalDeviceId, [device.deviceId, device.platform].filter(Boolean).join(" · "));
    applyStatusBadge(elements.modalDeviceStatus, device.deviceStatus);
    renderSnapshotSections(elements.modalSnapshotSections, device);
}

function showModalError(message) {
    setText(elements.modalDeviceTitle, "Snapshot Details Unavailable");
    if (elements.modalStatusRow) elements.modalStatusRow.hidden = true;
    if (elements.modalSnapshotSections) elements.modalSnapshotSections.hidden = true;
    if (elements.modalErrorState) {
        elements.modalErrorState.textContent = message;
        elements.modalErrorState.hidden = false;
    }
}

function closeDeviceModal() {
    if (state.modalAbortController) {
        state.modalAbortController.abort();
        state.modalAbortController = null;
    }
    if (elements.modalOverlay) {
        elements.modalOverlay.hidden = true;
    }
    document.body.style.overflow = "";
    state.lastFocusedElement?.focus();
    state.lastFocusedElement = null;
}

function setLoadingState(isLoading) {
    if (!elements.refreshButton) return;
    elements.refreshButton.disabled = isLoading;
    elements.refreshButton.textContent = isLoading ? "Refreshing..." : "Refresh";
}

function setHealthStatus(level, label, timestamp) {
    if (elements.healthBadge) {
        elements.healthBadge.className = "health-pill";
        if (level === "UP") elements.healthBadge.classList.add("health-pill--up");
        else if (level === "DOWN") elements.healthBadge.classList.add("health-pill--down");
        else elements.healthBadge.classList.add("health-pill--unknown");
    }
    setText(elements.healthText, label);
    setText(elements.lastUpdatedTime, timestamp ? formatTimestamp(timestamp) : "--");
}

function applyMetricCard(element, value, decimals, suffix, unavailableText = "N/A") {
    if (!element) return;
    if (isFiniteNumber(value)) {
        element.classList.remove("kpi-value--unavailable");
        element.textContent = `${value.toFixed(decimals)}${suffix}`;
    } else {
        element.classList.add("kpi-value--unavailable");
        element.textContent = unavailableText;
    }
}

function setKpiText(element, text, isUnavailable) {
    if (!element) return;
    element.classList.toggle("kpi-value--unavailable", Boolean(isUnavailable));
    element.textContent = text;
}

function createStatusBadge(status) {
    const badge = document.createElement("span");
    applyStatusBadge(badge, status);
    return badge;
}

function applyStatusBadge(badgeElement, status) {
    if (!badgeElement) return;
    const normalized = String(status || "").toUpperCase();
    if (ALLOWED_STATUSES.has(normalized)) {
        badgeElement.className = `status-badge status-badge--${normalized.toLowerCase()}`;
        badgeElement.textContent = normalized;
    } else {
        badgeElement.className = "status-badge status-badge--maintenance";
        badgeElement.textContent = "UNAVAILABLE";
    }
}

function createTextCell(text) {
    const cell = document.createElement("td");
    cell.textContent = text;
    return cell;
}

function createMetricCell(value, decimals, suffix) {
    const cell = document.createElement("td");
    if (isFiniteNumber(value)) {
        cell.textContent = `${value.toFixed(decimals)}${suffix}`;
    } else {
        cell.className = "metric-unavailable";
        cell.textContent = "N/A";
    }
    return cell;
}

function showErrorBanner(title, message) {
    if (!elements.errorBanner) return;
    setText(elements.errorBannerTitle, title);
    setText(elements.errorBannerMessage, message);
    elements.errorBanner.hidden = false;
}

function hideErrorBanner() {
    if (elements.errorBanner) elements.errorBanner.hidden = true;
}

function formatMetricValue(metric, value) {
    if (metric === "NETWORK_BANDWIDTH") {
        return formatMetricOrUnavailable(value, 2, " Mbps", "N/A");
    }
    const decimals = metric === "PACKET_LOSS" ? 2 : 1;
    return formatMetricOrUnavailable(value, decimals, "%", "N/A");
}

function formatMetricOrUnavailable(value, decimals, suffix, fallback = "N/A") {
    return isFiniteNumber(value) ? `${value.toFixed(decimals)}${suffix}` : fallback;
}

function formatBattery(level, charging) {
    if (!isFiniteNumber(level)) return "N/A";
    const suffix = charging === true ? " (Charging)" : "";
    return `${level.toFixed(0)}%${suffix}`;
}

function formatDurationShort(seconds) {
    if (seconds < 60) return `${seconds}s`;
    const mins = Math.floor(seconds / 60);
    const rem = seconds % 60;
    if (mins < 60) return `${mins}m ${rem}s`;
    const hrs = Math.floor(mins / 60);
    return `${hrs}h ${mins % 60}m`;
}

function formatTimeOnly(isoString) {
    if (typeof isoString !== "string" || isoString.trim() === "") return "--";
    const parsed = new Date(isoString);
    if (Number.isNaN(parsed.getTime())) return isoString;
    return new Intl.DateTimeFormat(undefined, {
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit"
    }).format(parsed);
}

function isFiniteNumber(value) {
    return typeof value === "number" && Number.isFinite(value);
}

function formatTimestamp(isoString) {
    if (typeof isoString !== "string" || isoString.trim() === "") return "--";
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

function formatRelativeAge(isoString) {
    if (typeof isoString !== "string" || isoString.trim() === "") return "--";
    const parsed = new Date(isoString);
    if (Number.isNaN(parsed.getTime())) return isoString;
    const diffSec = Math.max(0, Math.round((Date.now() - parsed.getTime()) / 1000));
    if (diffSec < 60) return `${diffSec}s ago`;
    const diffMin = Math.round(diffSec / 60);
    if (diffMin < 60) return `${diffMin}m ago`;
    return formatTimestamp(isoString);
}

async function copyToClipboard(text, buttonEl, defaultLabel) {
    if (!text || !navigator.clipboard) return;
    try {
        await navigator.clipboard.writeText(text);
        if (buttonEl) {
            buttonEl.textContent = "Copied!";
            setTimeout(() => {
                buttonEl.textContent = defaultLabel;
            }, 1500);
        }
    } catch {
        // Ignore clipboard errors in restricted contexts
    }
}

function setText(element, value) {
    if (element) element.textContent = value;
}

function clearChildren(element) {
    while (element.firstChild) {
        element.removeChild(element.firstChild);
    }
}

if (typeof document !== "undefined") {
    document.addEventListener("DOMContentLoaded", init);
}
