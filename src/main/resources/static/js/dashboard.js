import { fetchDashboardData, fetchDeviceById } from "./api.js";
import { updateDeviceCharts, updateStatusChart } from "./charts.js";

const AUTO_REFRESH_INTERVAL_MS = 30000;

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
    devices: [],
    devicesLoadError: false,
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

    kpiTotalDevices: document.getElementById("kpi-total-devices"),
    kpiOnlineDevices: document.getElementById("kpi-online-devices"),
    kpiDegradedDevices: document.getElementById("kpi-degraded-devices"),
    kpiOfflineDevices: document.getElementById("kpi-offline-devices"),
    kpiMaintenanceDevices: document.getElementById("kpi-maintenance-devices"),

    kpiAvgCpu: document.getElementById("kpi-avg-cpu"),
    kpiAvgMemory: document.getElementById("kpi-avg-memory"),
    kpiTotalBandwidth: document.getElementById("kpi-total-bandwidth"),
    kpiAvgBandwidth: document.getElementById("kpi-avg-bandwidth"),
    kpiAvgPacketLoss: document.getElementById("kpi-avg-packet-loss"),
    kpiPeakCpuDevice: document.getElementById("kpi-peak-cpu-device"),
    kpiPeakBandwidthDevice: document.getElementById("kpi-peak-bandwidth-device"),

    alertsCountBadge: document.getElementById("alerts-count-badge"),
    alertsContainer: document.getElementById("alerts-container"),
    alertsEmptyState: document.getElementById("alerts-empty-state"),

    devicesCountBadge: document.getElementById("devices-count-badge"),
    deviceSearchInput: document.getElementById("device-search-input"),
    deviceStatusFilter: document.getElementById("device-status-filter"),
    devicesTableBody: document.getElementById("devices-table-body"),
    devicesEmptyState: document.getElementById("devices-empty-state"),

    modalOverlay: document.getElementById("device-detail-modal"),
    modalBackdrop: document.getElementById("modal-backdrop"),
    closeModalButton: document.getElementById("close-modal-button"),
    modalDeviceTitle: document.getElementById("modal-device-title"),
    modalDeviceId: document.getElementById("modal-device-id"),
    modalDeviceStatus: document.getElementById("modal-device-status"),
    modalDeviceDetails: document.getElementById("modal-device-details"),
    modalDeviceName: document.getElementById("modal-device-name"),
    modalDeviceIp: document.getElementById("modal-device-ip"),
    modalDeviceCpu: document.getElementById("modal-device-cpu"),
    modalDeviceMemory: document.getElementById("modal-device-memory"),
    modalDeviceBandwidth: document.getElementById("modal-device-bandwidth"),
    modalDevicePacketLoss: document.getElementById("modal-device-packet-loss"),
    modalDeviceTimestamp: document.getElementById("modal-device-timestamp"),
    modalErrorState: document.getElementById("modal-error-state")
};

function init() {
    bindEvents();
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

    elements.deviceSearchInput?.addEventListener("input", renderFilteredDevices);
    elements.deviceStatusFilter?.addEventListener("change", renderFilteredDevices);

    elements.devicesTableBody?.addEventListener("click", handleTableRowInteraction);
    elements.devicesTableBody?.addEventListener("keydown", (event) => {
        if (event.key === "Enter" || event.key === " ") {
            handleTableRowInteraction(event);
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

function handleTableRowInteraction(event) {
    const row = event.target.closest("tr[data-device-id]");
    if (!row) {
        return;
    }
    if (event.type === "keydown") {
        event.preventDefault();
    }
    const deviceId = row.dataset.deviceId;
    if (deviceId) {
        openDeviceModal(deviceId);
    }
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
        applyStatisticsResult(results.statistics, errors);
        applyDevicesResult(results.devices, errors);
        applyAlertsResult(results.alerts, errors);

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
        elements.lastUpdatedTime.textContent = timestamp ? formatTimestamp(timestamp) : formatTimestamp(new Date().toISOString());
    }
}

function applyStatisticsResult(result, errors) {
    if (result.status !== "fulfilled") {
        resetStatisticsCards();
        updateStatusChart(null);
        if (result.reason?.code !== "ABORTED") {
            errors.push(`Statistics: ${result.reason?.message || "Unable to load statistics."}`);
        }
        return;
    }

    const stats = result.value || {};
    updateStatusChart(stats);
    setText(elements.kpiTotalDevices, formatInteger(stats.totalDevices));
    setText(elements.kpiOnlineDevices, formatInteger(stats.onlineDevices));
    setText(elements.kpiDegradedDevices, formatInteger(stats.degradedDevices));
    setText(elements.kpiOfflineDevices, formatInteger(stats.offlineDevices));
    setText(elements.kpiMaintenanceDevices, formatInteger(stats.maintenanceDevices));

    setText(elements.kpiAvgCpu, formatNumber(stats.averageCpuUsage, 1, "%"));
    setText(elements.kpiAvgMemory, formatNumber(stats.averageMemoryUsage, 1, "%"));
    setText(elements.kpiTotalBandwidth, formatNumber(stats.totalNetworkBandwidth, 1, " Mbps"));
    setText(elements.kpiAvgBandwidth, formatNumber(stats.averageNetworkBandwidth, 1, " Mbps"));
    setText(elements.kpiAvgPacketLoss, formatNumber(stats.averagePacketLoss, 2, "%"));

    setText(
        elements.kpiPeakCpuDevice,
        formatPeakDevice(stats.highestCpuDevice, (d) => formatNumber(d.cpuUsage, 1, "%"))
    );
    setText(
        elements.kpiPeakBandwidthDevice,
        formatPeakDevice(stats.highestBandwidthDevice, (d) => formatNumber(d.networkBandwidth, 1, " Mbps"))
    );
}

function resetStatisticsCards() {
    setText(elements.kpiTotalDevices, "--");
    setText(elements.kpiOnlineDevices, "--");
    setText(elements.kpiDegradedDevices, "--");
    setText(elements.kpiOfflineDevices, "--");
    setText(elements.kpiMaintenanceDevices, "--");
    setText(elements.kpiAvgCpu, "--%");
    setText(elements.kpiAvgMemory, "--%");
    setText(elements.kpiTotalBandwidth, "-- Mbps");
    setText(elements.kpiAvgBandwidth, "-- Mbps");
    setText(elements.kpiAvgPacketLoss, "--%");
    setText(elements.kpiPeakCpuDevice, "--");
    setText(elements.kpiPeakBandwidthDevice, "--");
}

function applyDevicesResult(result, errors) {
    if (result.status !== "fulfilled") {
        state.devices = [];
        state.devicesLoadError = true;
        updateDeviceCharts([]);
        if (result.reason?.code !== "ABORTED") {
            errors.push(`Devices: ${result.reason?.message || "Unable to load devices."}`);
        }
        renderFilteredDevices();
        return;
    }

    state.devices = Array.isArray(result.value) ? result.value : [];
    state.devicesLoadError = false;
    updateDeviceCharts(state.devices);
    renderFilteredDevices();
}

function renderFilteredDevices() {
    if (!elements.devicesTableBody) {
        return;
    }

    const searchTerm = (elements.deviceSearchInput?.value || "").trim().toLowerCase();
    const selectedStatus = (elements.deviceStatusFilter?.value || "ALL").toUpperCase();

    const filtered = state.devices.filter((device) => {
        if (!device || typeof device !== "object") {
            return false;
        }
        const statusMatches = selectedStatus === "ALL"
            || String(device.deviceStatus || "").toUpperCase() === selectedStatus;
        if (!statusMatches) {
            return false;
        }
        if (searchTerm === "") {
            return true;
        }
        const searchable = [device.deviceId, device.deviceName, device.ipAddress]
            .filter((val) => typeof val === "string")
            .join(" ")
            .toLowerCase();
        return searchable.includes(searchTerm);
    });

    clearChildren(elements.devicesTableBody);
    setText(elements.devicesCountBadge, String(filtered.length));

    if (filtered.length === 0) {
        if (elements.devicesEmptyState) {
            if (state.devicesLoadError) {
                elements.devicesEmptyState.textContent = "Unable to load network devices at this time.";
            } else if (state.devices.length === 0) {
                elements.devicesEmptyState.textContent = "No network telemetry devices are currently loaded.";
            } else {
                elements.devicesEmptyState.textContent = "No devices match the current filter criteria.";
            }
            elements.devicesEmptyState.hidden = false;
        }
        return;
    }

    if (elements.devicesEmptyState) {
        elements.devicesEmptyState.hidden = true;
    }

    const fragment = document.createDocumentFragment();
    for (const device of filtered) {
        fragment.appendChild(createDeviceRow(device));
    }
    elements.devicesTableBody.appendChild(fragment);
}

function createDeviceRow(device) {
    const row = document.createElement("tr");
    if (typeof device.deviceId === "string" && device.deviceId.trim() !== "") {
        row.dataset.deviceId = device.deviceId;
        row.tabIndex = 0;
        row.setAttribute("role", "button");
        row.setAttribute("aria-label", `Inspect device ${device.deviceId}`);
    }

    row.appendChild(createTextCell(device.deviceId || "--"));
    row.appendChild(createTextCell(device.deviceName || "--"));
    row.appendChild(createTextCell(device.ipAddress || "--"));

    const statusCell = document.createElement("td");
    statusCell.appendChild(createStatusBadge(device.deviceStatus));
    row.appendChild(statusCell);

    row.appendChild(createTextCell(formatNumber(device.cpuUsage, 1, "%")));
    row.appendChild(createTextCell(formatNumber(device.memoryUsage, 1, "%")));
    row.appendChild(createTextCell(formatNumber(device.networkBandwidth, 1, " Mbps")));
    row.appendChild(createTextCell(formatNumber(device.packetLoss, 2, "%")));
    row.appendChild(createTextCell(formatTimestamp(device.timestamp)));

    return row;
}

function createTextCell(text) {
    const cell = document.createElement("td");
    cell.textContent = text;
    return cell;
}

function applyAlertsResult(result, errors) {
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
                "No active anomalies detected. All monitored online and degraded devices are within configured thresholds.";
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
    const deviceLabel = [alert?.deviceName, alert?.deviceId].filter(Boolean).join(" (") + (alert?.deviceId && alert?.deviceName ? ")" : "");
    title.textContent = `${deviceLabel || "Unknown Device"} — ${metricLabel}`;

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
    if (elements.modalDeviceDetails) {
        elements.modalDeviceDetails.hidden = false;
    }

    setText(elements.modalDeviceTitle, "Loading Device...");
    setText(elements.modalDeviceId, deviceId);
    applyStatusBadge(elements.modalDeviceStatus, null);
    setText(elements.modalDeviceName, "Loading...");
    setText(elements.modalDeviceIp, "--");
    setText(elements.modalDeviceCpu, "--%");
    setText(elements.modalDeviceMemory, "--%");
    setText(elements.modalDeviceBandwidth, "-- Mbps");
    setText(elements.modalDevicePacketLoss, "--%");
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
    if (elements.modalDeviceDetails) {
        elements.modalDeviceDetails.hidden = false;
    }

    setText(elements.modalDeviceTitle, device.deviceName || "Device Details");
    setText(elements.modalDeviceId, device.deviceId || "--");
    applyStatusBadge(elements.modalDeviceStatus, device.deviceStatus);
    setText(elements.modalDeviceName, device.deviceName || "--");
    setText(elements.modalDeviceIp, device.ipAddress || "--");
    setText(elements.modalDeviceCpu, formatNumber(device.cpuUsage, 1, "%"));
    setText(elements.modalDeviceMemory, formatNumber(device.memoryUsage, 1, "%"));
    setText(elements.modalDeviceBandwidth, formatNumber(device.networkBandwidth, 1, " Mbps"));
    setText(elements.modalDevicePacketLoss, formatNumber(device.packetLoss, 2, "%"));
    setText(elements.modalDeviceTimestamp, formatTimestamp(device.timestamp));
}

function showModalError(message) {
    setText(elements.modalDeviceTitle, "Device Details Unavailable");
    applyStatusBadge(elements.modalDeviceStatus, null);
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
        badgeElement.textContent = "--";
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

function formatPeakDevice(device, metricFormatter) {
    if (!device || typeof device !== "object") {
        return "--";
    }
    const name = device.deviceName || device.deviceId || "Unknown";
    return `${name} (${metricFormatter(device)})`;
}

function formatMetricValue(metric, value) {
    if (metric === "NETWORK_BANDWIDTH") {
        return formatNumber(value, 1, " Mbps");
    }
    const decimals = metric === "PACKET_LOSS" ? 2 : 1;
    return formatNumber(value, decimals, "%");
}

function formatInteger(value) {
    return typeof value === "number" && Number.isFinite(value)
        ? String(Math.trunc(value))
        : "--";
}

function formatNumber(value, decimals = 1, suffix = "") {
    return typeof value === "number" && Number.isFinite(value)
        ? `${value.toFixed(decimals)}${suffix}`
        : `--${suffix}`;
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
