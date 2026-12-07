import { fetchDashboardData, fetchDeviceById } from "./api.js";
import { updateTimeSeriesCharts } from "./charts.js";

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

const ALLOWED_STATUSES = new Set(["ONLINE", "DEGRADED", "OFFLINE", "MAINTENANCE"]);

const state = {
    activeDeviceId: null,
    sourceMode: null,
    lastFocusedElement: null,
    dashboardAbortController: null,
    modalAbortController: null,
    autoRefreshTimerId: null
};

const elements = {
    appNameLabel: document.getElementById("app-name-label"),
    healthBadge: document.getElementById("health-status-badge"),
    healthText: document.getElementById("health-status-text"),
    lastUpdatedTime: document.getElementById("last-updated-time"),
    autoRefreshToggle: document.getElementById("auto-refresh-toggle"),
    refreshButton: document.getElementById("refresh-button"),

    errorBanner: document.getElementById("error-banner"),
    errorBannerTitle: document.getElementById("error-banner-title"),
    errorBannerMessage: document.getElementById("error-banner-message"),
    dismissErrorButton: document.getElementById("dismiss-error-button"),

    macbookDeviceName: document.getElementById("macbook-device-name"),
    macbookDeviceId: document.getElementById("macbook-device-id"),
    macbookIpAddress: document.getElementById("macbook-ip-address"),
    macbookNetworkStatus: document.getElementById("macbook-network-status"),
    historyCountLabel: document.getElementById("history-count-label"),
    inspectDeviceButton: document.getElementById("inspect-device-button"),

    kpiCpuUsage: document.getElementById("kpi-cpu-usage"),
    kpiMemoryUsage: document.getElementById("kpi-memory-usage"),
    kpiUploadBandwidth: document.getElementById("kpi-upload-bandwidth"),
    kpiDownloadBandwidth: document.getElementById("kpi-download-bandwidth"),
    kpiPacketLoss: document.getElementById("kpi-packet-loss"),
    kpiPacketLossMeta: document.getElementById("kpi-packet-loss-meta"),

    alertsCountBadge: document.getElementById("alerts-count-badge"),
    alertsContainer: document.getElementById("alerts-container"),
    alertsEmptyState: document.getElementById("alerts-empty-state"),

    historyCountBadge: document.getElementById("history-count-badge"),
    historyTableBody: document.getElementById("history-table-body"),
    historyEmptyState: document.getElementById("history-empty-state"),

    modalOverlay: document.getElementById("device-detail-modal"),
    modalBackdrop: document.getElementById("modal-backdrop"),
    closeModalButton: document.getElementById("close-modal-button"),
    modalDeviceTitle: document.getElementById("modal-device-title"),
    modalDeviceId: document.getElementById("modal-device-id"),
    modalStatusRow: document.getElementById("modal-status-row"),
    modalDeviceStatus: document.getElementById("modal-device-status"),
    modalDeviceDetails: document.getElementById("modal-device-details"),
    modalDeviceName: document.getElementById("modal-device-name"),
    modalDeviceIp: document.getElementById("modal-device-ip"),
    modalDeviceCpu: document.getElementById("modal-device-cpu"),
    modalDeviceMemory: document.getElementById("modal-device-memory"),
    modalDeviceUpload: document.getElementById("modal-device-upload"),
    modalDeviceDownload: document.getElementById("modal-device-download"),
    modalDeviceBandwidth: document.getElementById("modal-device-bandwidth"),
    modalDevicePacketLoss: document.getElementById("modal-device-packet-loss"),
    modalDeviceTimestamp: document.getElementById("modal-device-timestamp"),
    modalErrorState: document.getElementById("modal-error-state")
};

function init() {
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

    elements.inspectDeviceButton?.addEventListener("click", () => {
        if (state.activeDeviceId) {
            openDeviceModal(state.activeDeviceId);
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
        const results = await fetchDashboardData({ signal: controller.signal });
        if (controller.signal.aborted) {
            return;
        }

        const errors = [];
        applyHealthResult(results.health, errors);

        const historyEntries = extractHistoryEntries(results.history);
        const hasHistorySamples = historyEntries.length > 0;
        const hasMultiDeviceSamplePayload = results.devices.status === "fulfilled"
            && Array.isArray(results.devices.value)
            && results.devices.value.length > 1;
        const blockSampleData = (state.sourceMode !== null && state.sourceMode !== "macos")
            || hasMultiDeviceSamplePayload;

        applyMacBookSnapshotResult(results.devices, errors, { blockSampleData, hasHistorySamples });
        applyHistoryResult(results.history, historyEntries, errors, { blockSampleData });
        applyAlertsResult(results.alerts, errors, { blockSampleData });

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

function setLoadingState(isLoading) {
    if (!elements.refreshButton) {
        return;
    }
    elements.refreshButton.disabled = isLoading;
    elements.refreshButton.textContent = isLoading ? "Refreshing..." : "Refresh";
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
    state.sourceMode = typeof health.sourceMode === "string" && health.sourceMode.trim() !== ""
        ? health.sourceMode.trim().toLowerCase()
        : null;
    const statusValue = typeof health.status === "string" ? health.status.toUpperCase() : "UNKNOWN";
    const isUp = statusValue === "UP";

    setHealthStatus(isUp ? "UP" : "DOWN", `Status: ${statusValue}`, health.timestamp);
    if (elements.appNameLabel && typeof health.applicationName === "string" && health.applicationName.trim() !== "") {
        elements.appNameLabel.textContent = health.applicationName;
    }
}

function setHealthStatus(level, label, timestamp) {
    if (elements.healthBadge) {
        elements.healthBadge.className = "health-pill";
        if (level === "UP") {
            elements.healthBadge.classList.add("health-pill--up");
        } else if (level === "DOWN") {
            elements.healthBadge.classList.add("health-pill--down");
        } else {
            elements.healthBadge.classList.add("health-pill--unknown");
        }
    }
    if (elements.healthText) {
        elements.healthText.textContent = label;
    }
    if (elements.lastUpdatedTime) {
        elements.lastUpdatedTime.textContent = timestamp ? formatTimestamp(timestamp) : "--";
    }
}

function applyMacBookSnapshotResult(result, errors, { blockSampleData = false, hasHistorySamples = false } = {}) {
    if (result.status !== "fulfilled") {
        resetMacBookCards("MacBook telemetry currently unavailable");
        if (result.reason?.code !== "ABORTED") {
            errors.push(`Telemetry: ${result.reason?.message || "Unable to load MacBook snapshot."}`);
        }
        return;
    }

    if (blockSampleData) {
        resetMacBookCards("Waiting for live MacBook telemetry (sample mode active)");
        return;
    }

    const devices = Array.isArray(result.value)
        ? result.value.filter((item) => item && typeof item === "object")
        : [];
    const macbook = devices[0] || null;

    if (!macbook) {
        const emptyMessage = hasHistorySamples
            ? "MacBook telemetry currently unavailable"
            : "Waiting for live MacBook telemetry";
        resetMacBookCards(emptyMessage);
        return;
    }

    state.activeDeviceId = typeof macbook.deviceId === "string" && macbook.deviceId.trim() !== ""
        ? macbook.deviceId
        : null;

    setText(elements.macbookDeviceName, macbook.deviceName || "MacBook");
    setText(elements.macbookDeviceId, state.activeDeviceId || "--");
    setText(elements.macbookIpAddress, macbook.ipAddress || "Unavailable");
    applyStatusBadge(elements.macbookNetworkStatus, macbook.deviceStatus);

    if (elements.inspectDeviceButton) {
        elements.inspectDeviceButton.disabled = state.activeDeviceId === null;
    }

    applyMetricCard(elements.kpiCpuUsage, macbook.cpuUsage, 1, "%");
    applyMetricCard(elements.kpiMemoryUsage, macbook.memoryUsage, 1, "%");
    applyMetricCard(elements.kpiUploadBandwidth, macbook.uploadBandwidthMbps, 2, " Mbps");
    applyMetricCard(elements.kpiDownloadBandwidth, macbook.downloadBandwidthMbps, 2, " Mbps");
    applyMetricCard(elements.kpiPacketLoss, macbook.packetLoss, 2, "%");

    if (elements.kpiPacketLossMeta) {
        if (isFiniteNumber(macbook.packetLoss)) {
            elements.kpiPacketLossMeta.textContent = "Measured via connectivity probe";
        } else if (String(macbook.deviceStatus || "").toUpperCase() === "OFFLINE") {
            elements.kpiPacketLossMeta.textContent = "Unavailable while interface is offline";
        } else {
            elements.kpiPacketLossMeta.textContent = "Unavailable (probe disabled or blocked)";
        }
    }
}

function resetMacBookCards(message) {
    state.activeDeviceId = null;
    setText(elements.macbookDeviceName, message);
    setText(elements.macbookDeviceId, "--");
    setText(elements.macbookIpAddress, "--");
    applyStatusBadge(elements.macbookNetworkStatus, null);
    if (elements.inspectDeviceButton) {
        elements.inspectDeviceButton.disabled = true;
    }
    applyMetricCard(elements.kpiCpuUsage, null, 1, "%");
    applyMetricCard(elements.kpiMemoryUsage, null, 1, "%");
    applyMetricCard(elements.kpiUploadBandwidth, null, 2, " Mbps");
    applyMetricCard(elements.kpiDownloadBandwidth, null, 2, " Mbps");
    applyMetricCard(elements.kpiPacketLoss, null, 2, "%");
    setText(elements.kpiPacketLossMeta, "Measured via connectivity probe");
}

function applyMetricCard(element, value, decimals, suffix) {
    if (!element) {
        return;
    }
    if (isFiniteNumber(value)) {
        element.classList.remove("kpi-value--unavailable");
        element.textContent = `${value.toFixed(decimals)}${suffix}`;
    } else {
        element.classList.add("kpi-value--unavailable");
        element.textContent = "Unavailable";
    }
}

function extractHistoryEntries(result) {
    if (result.status !== "fulfilled" || !Array.isArray(result.value)) {
        return [];
    }
    return result.value.filter((item) => item && typeof item === "object");
}

function applyHistoryResult(result, entries, errors, { blockSampleData = false } = {}) {
    if (result.status !== "fulfilled") {
        updateTimeSeriesCharts([]);
        renderHistoryTable([], true);
        setText(elements.historyCountLabel, `0 / ${MAX_HISTORY_WINDOW}`);
        setText(elements.historyCountBadge, "0");
        if (result.reason?.code !== "ABORTED") {
            errors.push(`History: ${result.reason?.message || "Unable to load telemetry history."}`);
        }
        return;
    }

    const safeEntries = blockSampleData ? [] : entries;
    setText(elements.historyCountLabel, `${safeEntries.length} / ${MAX_HISTORY_WINDOW}`);
    setText(elements.historyCountBadge, String(safeEntries.length));
    updateTimeSeriesCharts(safeEntries);
    renderHistoryTable(safeEntries, false);
}

function renderHistoryTable(entries, hasError) {
    if (!elements.historyTableBody) {
        return;
    }

    clearChildren(elements.historyTableBody);

    if (entries.length === 0) {
        if (elements.historyEmptyState) {
            elements.historyEmptyState.textContent = hasError
                ? "Unable to load MacBook telemetry history at this time."
                : "No MacBook telemetry samples have been collected yet.";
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
        fragment.appendChild(createHistoryRow(entry));
    }
    elements.historyTableBody.appendChild(fragment);
}

function createHistoryRow(entry) {
    const row = document.createElement("tr");

    row.appendChild(createTextCell(formatTimestamp(entry.timestamp)));

    const statusCell = document.createElement("td");
    statusCell.appendChild(createStatusBadge(entry.deviceStatus));
    row.appendChild(statusCell);

    row.appendChild(createMetricCell(entry.cpuUsage, 1, "%"));
    row.appendChild(createMetricCell(entry.memoryUsage, 1, "%"));
    row.appendChild(createMetricCell(entry.uploadBandwidthMbps, 2, " Mbps"));
    row.appendChild(createMetricCell(entry.downloadBandwidthMbps, 2, " Mbps"));
    row.appendChild(createMetricCell(entry.packetLoss, 2, "%"));

    return row;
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
        cell.textContent = "Unavailable";
    }
    return cell;
}

function applyAlertsResult(result, errors, { blockSampleData = false } = {}) {
    if (!elements.alertsContainer) {
        return;
    }

    if (result.status !== "fulfilled") {
        clearChildren(elements.alertsContainer);
        setText(elements.alertsCountBadge, "0");
        if (elements.alertsEmptyState) {
            elements.alertsEmptyState.textContent = "Unable to load anomaly alerts at this time.";
            elements.alertsEmptyState.hidden = false;
        }
        if (result.reason?.code !== "ABORTED") {
            errors.push(`Alerts: ${result.reason?.message || "Unable to load alerts."}`);
        }
        return;
    }

    if (blockSampleData) {
        clearChildren(elements.alertsContainer);
        setText(elements.alertsCountBadge, "0");
        if (elements.alertsEmptyState) {
            elements.alertsEmptyState.textContent =
                "Live MacBook monitoring is inactive while backend runs in sample mode.";
            elements.alertsEmptyState.hidden = false;
        }
        return;
    }

    const alerts = Array.isArray(result.value) ? [...result.value] : [];
    alerts.sort((a, b) => {
        const rankA = SEVERITY_PRIORITY[String(a?.severity || "").toUpperCase()] ?? 99;
        const rankB = SEVERITY_PRIORITY[String(b?.severity || "").toUpperCase()] ?? 99;
        return rankA - rankB;
    });

    clearChildren(elements.alertsContainer);
    setText(elements.alertsCountBadge, String(alerts.length));

    if (alerts.length === 0) {
        if (elements.alertsEmptyState) {
            elements.alertsEmptyState.textContent =
                "No active anomalies detected. MacBook metrics are within configured thresholds.";
            elements.alertsEmptyState.hidden = false;
        }
        return;
    }

    if (elements.alertsEmptyState) {
        elements.alertsEmptyState.hidden = true;
    }

    const fragment = document.createDocumentFragment();
    for (const alert of alerts) {
        fragment.appendChild(createAlertCard(alert));
    }
    elements.alertsContainer.appendChild(fragment);
}

function createAlertCard(alert) {
    const severityKey = String(alert?.severity || "WARNING").toUpperCase();
    const isCritical = severityKey === "CRITICAL";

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
    const deviceLabel = [alert?.deviceName, alert?.deviceId].filter(Boolean).join(" (")
        + (alert?.deviceId && alert?.deviceName ? ")" : "");
    title.textContent = `${deviceLabel || "MacBook"} — ${metricLabel}`;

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
    if (!elements.modalOverlay) {
        return;
    }

    if (state.modalAbortController) {
        state.modalAbortController.abort();
    }
    const controller = new AbortController();
    state.modalAbortController = controller;

    state.lastFocusedElement = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    showModalLoading(deviceId);

    try {
        const device = await fetchDeviceById(deviceId, { signal: controller.signal });
        if (controller.signal.aborted) {
            return;
        }
        populateDeviceModal(device);
    } catch (error) {
        if (error?.code === "ABORTED") {
            return;
        }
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

    if (elements.modalErrorState) {
        elements.modalErrorState.hidden = true;
    }
    if (elements.modalStatusRow) {
        elements.modalStatusRow.hidden = false;
    }
    if (elements.modalDeviceDetails) {
        elements.modalDeviceDetails.hidden = false;
    }

    setText(elements.modalDeviceTitle, "Loading Snapshot...");
    setText(elements.modalDeviceId, deviceId);
    applyStatusBadge(elements.modalDeviceStatus, null);
    setText(elements.modalDeviceName, "Loading...");
    setText(elements.modalDeviceIp, "--");
    setText(elements.modalDeviceCpu, "--");
    setText(elements.modalDeviceMemory, "--");
    setText(elements.modalDeviceUpload, "--");
    setText(elements.modalDeviceDownload, "--");
    setText(elements.modalDeviceBandwidth, "--");
    setText(elements.modalDevicePacketLoss, "--");
    setText(elements.modalDeviceTimestamp, "--");

    elements.closeModalButton?.focus();
}

function populateDeviceModal(device) {
    if (!device || typeof device !== "object") {
        showModalError("Received empty device details from the server.");
        return;
    }

    if (elements.modalErrorState) {
        elements.modalErrorState.hidden = true;
    }
    if (elements.modalStatusRow) {
        elements.modalStatusRow.hidden = false;
    }
    if (elements.modalDeviceDetails) {
        elements.modalDeviceDetails.hidden = false;
    }

    setText(elements.modalDeviceTitle, device.deviceName || "MacBook Snapshot Details");
    setText(elements.modalDeviceId, device.deviceId || "--");
    applyStatusBadge(elements.modalDeviceStatus, device.deviceStatus);
    setText(elements.modalDeviceName, device.deviceName || "--");
    setText(elements.modalDeviceIp, device.ipAddress || "--");
    setText(elements.modalDeviceCpu, formatMetricOrUnavailable(device.cpuUsage, 1, "%"));
    setText(elements.modalDeviceMemory, formatMetricOrUnavailable(device.memoryUsage, 1, "%"));
    setText(elements.modalDeviceUpload, formatMetricOrUnavailable(device.uploadBandwidthMbps, 2, " Mbps"));
    setText(elements.modalDeviceDownload, formatMetricOrUnavailable(device.downloadBandwidthMbps, 2, " Mbps"));
    setText(elements.modalDeviceBandwidth, formatMetricOrUnavailable(device.networkBandwidth, 2, " Mbps"));
    setText(elements.modalDevicePacketLoss, formatMetricOrUnavailable(device.packetLoss, 2, "%"));
    setText(elements.modalDeviceTimestamp, formatTimestamp(device.timestamp));
}

function showModalError(message) {
    setText(elements.modalDeviceTitle, "Snapshot Details Unavailable");
    if (elements.modalStatusRow) {
        elements.modalStatusRow.hidden = true;
    }
    if (elements.modalDeviceDetails) {
        elements.modalDeviceDetails.hidden = true;
    }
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

function createStatusBadge(status) {
    const badge = document.createElement("span");
    applyStatusBadge(badge, status);
    return badge;
}

function applyStatusBadge(badgeElement, status) {
    if (!badgeElement) {
        return;
    }
    const normalized = String(status || "").toUpperCase();
    if (ALLOWED_STATUSES.has(normalized)) {
        badgeElement.className = `status-badge status-badge--${normalized.toLowerCase()}`;
        badgeElement.textContent = normalized;
    } else {
        badgeElement.className = "status-badge status-badge--maintenance";
        badgeElement.textContent = "UNAVAILABLE";
    }
}

function showErrorBanner(title, message) {
    if (!elements.errorBanner) {
        return;
    }
    setText(elements.errorBannerTitle, title);
    setText(elements.errorBannerMessage, message);
    elements.errorBanner.hidden = false;
}

function hideErrorBanner() {
    if (elements.errorBanner) {
        elements.errorBanner.hidden = true;
    }
}

function formatMetricValue(metric, value) {
    if (metric === "NETWORK_BANDWIDTH") {
        return formatMetricOrUnavailable(value, 2, " Mbps");
    }
    const decimals = metric === "PACKET_LOSS" ? 2 : 1;
    return formatMetricOrUnavailable(value, decimals, "%");
}

function formatMetricOrUnavailable(value, decimals, suffix) {
    return isFiniteNumber(value)
        ? `${value.toFixed(decimals)}${suffix}`
        : "Unavailable";
}

function isFiniteNumber(value) {
    return typeof value === "number" && Number.isFinite(value);
}

function formatTimestamp(isoString) {
    if (typeof isoString !== "string" || isoString.trim() === "") {
        return "--";
    }
    const parsed = new Date(isoString);
    if (Number.isNaN(parsed.getTime())) {
        return isoString;
    }
    return new Intl.DateTimeFormat(undefined, {
        year: "numeric",
        month: "short",
        day: "2-digit",
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit"
    }).format(parsed);
}

function setText(element, value) {
    if (element) {
        element.textContent = value;
    }
}

function clearChildren(element) {
    while (element.firstChild) {
        element.removeChild(element.firstChild);
    }
}

document.addEventListener("DOMContentLoaded", init);
