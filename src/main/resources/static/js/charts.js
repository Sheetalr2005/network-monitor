const CANVAS_IDS = Object.freeze({
    cpuMemory: "cpu-memory-chart",
    throughput: "throughput-chart",
    packetLoss: "packet-loss-chart",
    latency: "latency-chart",
    heartbeat: "heartbeat-chart",
    connectivity: "connectivity-chart",
    battery: "battery-chart"
});

const PANEL_IDS = Object.freeze({
    cpuMemory: "panel-cpu-memory",
    throughput: "panel-throughput",
    packetLoss: "panel-packet-loss",
    latency: "panel-latency",
    heartbeat: "panel-heartbeat",
    connectivity: "panel-connectivity",
    battery: "panel-battery"
});

const EMPTY_STATE_IDS = Object.freeze({
    cpuMemory: "cpu-memory-chart-empty",
    throughput: "throughput-chart-empty",
    packetLoss: "packet-loss-chart-empty",
    latency: "latency-chart-empty",
    heartbeat: "heartbeat-chart-empty",
    connectivity: "connectivity-chart-empty",
    battery: "battery-chart-empty"
});

const chartInstances = new Map();

/**
 * Builds a Chart.js line chart configuration with explicit axis title and tick formatting.
 */
export function buildLineChartConfig(dataConfig, { yTitle, suggestedMax, min, max, stepSize, tickFormatter, tickSuffix = "", tooltipFormatter }) {
    return {
        type: "line",
        data: cloneChartData(dataConfig),
        options: {
            responsive: true,
            maintainAspectRatio: false,
            animation: { duration: 200 },
            interaction: { mode: "index", intersect: false },
            plugins: {
                legend: { position: "top" },
                tooltip: { callbacks: { label: tooltipFormatter } }
            },
            scales: {
                x: {
                    ticks: { maxTicksLimit: 10, autoSkip: true }
                },
                y: {
                    beginAtZero: true,
                    min,
                    max,
                    suggestedMax,
                    title: { display: true, text: yTitle },
                    ticks: {
                        stepSize,
                        callback: tickFormatter || ((value) => `${value}${tickSuffix}`)
                    }
                }
            }
        }
    };
}

export function buildLatencyChartConfig(labels, latencyValues) {
    const dataConfig = {
        labels,
        datasets: [
            {
                label: "Backend Response Latency (ms)",
                data: latencyValues,
                borderColor: "#2563eb",
                backgroundColor: "rgba(37, 99, 235, 0.14)",
                tension: 0.2,
                spanGaps: false,
                pointRadius: 3,
                fill: true
            }
        ]
    };
    return {
        dataConfig,
        config: buildLineChartConfig(dataConfig, {
            yTitle: "Latency (ms)",
            suggestedMax: undefined,
            tickSuffix: " ms",
            tooltipFormatter: (ctx) => `Backend Latency: ${formatTooltipValue(ctx.parsed.y, 1, " ms")}`
        })
    };
}

export function buildConnectivityChartConfig(labels, stateValues) {
    const dataConfig = {
        labels,
        datasets: [
            {
                label: "Session Connectivity (Active=2, Backgrounded=1, Offline=0)",
                data: stateValues,
                borderColor: "#0d9488",
                backgroundColor: "rgba(13, 148, 136, 0.14)",
                stepped: true,
                spanGaps: false,
                pointRadius: 3,
                fill: true
            }
        ]
    };
    return {
        dataConfig,
        config: buildLineChartConfig(dataConfig, {
            yTitle: "Session State",
            min: 0,
            max: 2,
            stepSize: 1,
            tickFormatter: (val) => (val === 2 ? "Active" : val === 1 ? "Backgrounded" : val === 0 ? "Offline" : ""),
            tooltipFormatter: (ctx) => {
                const v = ctx.parsed.y;
                const stateText = v === 2 ? "Active & Online" : v === 1 ? "Backgrounded (Paused)" : "Offline";
                return `Session State: ${stateText}`;
            }
        })
    };
}

/**
 * Updates rolling time-series charts from chronological telemetry history entries.
 * Hides unsupported host charts for phones and switches cleanly between device types
 * without retaining old device data or stale y-axis labels.
 */
export function updateTimeSeriesCharts(historyEntries, platform = null, device = null) {
    const entries = Array.isArray(historyEntries)
        ? historyEntries.filter((entry) => entry && typeof entry === "object")
        : [];

    const labels = entries.map((entry) => formatTimeLabel(entry.timestamp));
    const upperPlatform = String(platform || device?.platform || "").toUpperCase();
    const upperType = String(device?.deviceType || "").toUpperCase();
    const upperIface = String(device?.networkInterface || "").toUpperCase();
    const isBrowser = upperPlatform === "IOS"
        || upperPlatform === "IPADOS"
        || upperPlatform === "ANDROID"
        || upperType === "DESKTOP_BROWSER"
        || upperType === "TABLET"
        || ["SAFARI_WEB", "CHROME_WEB", "FIREFOX_WEB", "EDGE_WEB", "BROWSER_WEB"].includes(upperIface)
        || Boolean(device?.browserName);

    setPanelVisible(PANEL_IDS.cpuMemory, !isBrowser);
    setPanelVisible(PANEL_IDS.throughput, !isBrowser);
    setPanelVisible(PANEL_IDS.packetLoss, !isBrowser);

    setPanelVisible(PANEL_IDS.latency, isBrowser);
    setPanelVisible(PANEL_IDS.heartbeat, isBrowser);
    setPanelVisible(PANEL_IDS.connectivity, isBrowser);

    const hasBattery = isBrowser && entries.some((e) => toNullableFiniteNumber(e.batteryLevel) !== null);
    setPanelVisible(PANEL_IDS.battery, hasBattery);

    if (isBrowser) {
        destroyChart(CANVAS_IDS.cpuMemory);
        destroyChart(CANVAS_IDS.throughput);
        destroyChart(CANVAS_IDS.packetLoss);

        updateLatencyTimeSeries(labels, entries);
        updateHeartbeatTrendTimeSeries(labels, entries);
        updateConnectivityTimeSeries(labels, entries);
        if (hasBattery) {
            updateBatteryTimeSeries(labels, entries);
        } else {
            destroyChart(CANVAS_IDS.battery);
        }
    } else {
        destroyChart(CANVAS_IDS.latency);
        destroyChart(CANVAS_IDS.heartbeat);
        destroyChart(CANVAS_IDS.connectivity);
        destroyChart(CANVAS_IDS.battery);

        updateCpuMemoryTimeSeries(labels, entries);
        updateThroughputTimeSeries(labels, entries);
        updatePacketLossTimeSeries(labels, entries);
    }
}

export function destroyAllCharts() {
    for (const canvasId of [...chartInstances.keys()]) {
        destroyChart(canvasId);
    }
}

function setPanelVisible(panelId, visible) {
    const el = typeof document !== "undefined" ? document.getElementById(panelId) : null;
    if (el) {
        el.hidden = !visible;
    }
}

function updateCpuMemoryTimeSeries(labels, entries) {
    const cpuValues = entries.map((entry) => toNullableFiniteNumber(entry.cpuUsage));
    const memoryValues = entries.map((entry) => toNullableFiniteNumber(entry.memoryUsage));
    const hasData = entries.length > 0 && (hasAnyNonNull(cpuValues) || hasAnyNonNull(memoryValues));

    const dataConfig = {
        labels,
        datasets: [
            {
                label: "CPU Usage (%)",
                data: cpuValues,
                borderColor: "#2563eb",
                backgroundColor: "rgba(37, 99, 235, 0.12)",
                tension: 0.25,
                spanGaps: false,
                pointRadius: 2.5,
                fill: true
            },
            {
                label: "Memory Usage (%)",
                data: memoryValues,
                borderColor: "#6366f1",
                backgroundColor: "rgba(99, 102, 241, 0.10)",
                tension: 0.25,
                spanGaps: false,
                pointRadius: 2.5,
                fill: true
            }
        ]
    };

    renderOrUpdateChart(
        CANVAS_IDS.cpuMemory,
        EMPTY_STATE_IDS.cpuMemory,
        "cpu-memory-pct",
        hasData,
        "No CPU or memory history available yet.",
        dataConfig,
        () => buildLineChartConfig(dataConfig, {
            yTitle: "Utilization (%)",
            suggestedMax: 100,
            tickSuffix: "%",
            tooltipFormatter: (ctx) => `${ctx.dataset.label}: ${formatTooltipValue(ctx.parsed.y, 1, "%")}`
        })
    );
}

function updateThroughputTimeSeries(labels, entries) {
    const downloadValues = entries.map((entry) => toNullableFiniteNumber(entry.downloadBandwidthMbps));
    const uploadValues = entries.map((entry) => toNullableFiniteNumber(entry.uploadBandwidthMbps));
    const hasData = entries.length > 0 && (hasAnyNonNull(downloadValues) || hasAnyNonNull(uploadValues));

    const dataConfig = {
        labels,
        datasets: [
            {
                label: "Download (Mbps)",
                data: downloadValues,
                borderColor: "#0d9488",
                backgroundColor: "rgba(13, 148, 136, 0.12)",
                tension: 0.25,
                spanGaps: false,
                pointRadius: 2.5,
                fill: true
            },
            {
                label: "Upload (Mbps)",
                data: uploadValues,
                borderColor: "#10b981",
                backgroundColor: "rgba(16, 185, 129, 0.10)",
                tension: 0.25,
                spanGaps: false,
                pointRadius: 2.5,
                fill: true
            }
        ]
    };

    renderOrUpdateChart(
        CANVAS_IDS.throughput,
        EMPTY_STATE_IDS.throughput,
        "throughput-mbps",
        hasData,
        "Awaiting throughput counter intervals.",
        dataConfig,
        () => buildLineChartConfig(dataConfig, {
            yTitle: "Throughput (Mbps)",
            suggestedMax: undefined,
            tickSuffix: " Mbps",
            tooltipFormatter: (ctx) => `${ctx.dataset.label}: ${formatTooltipValue(ctx.parsed.y, 2, " Mbps")}`
        })
    );
}

function updatePacketLossTimeSeries(labels, entries) {
    const lossValues = entries.map((entry) => toNullableFiniteNumber(entry.packetLoss));
    const hasData = entries.length > 0 && hasAnyNonNull(lossValues);

    const dataConfig = {
        labels,
        datasets: [
            {
                label: "Packet Loss (%)",
                data: lossValues,
                borderColor: "#f59e0b",
                backgroundColor: "rgba(245, 158, 11, 0.14)",
                tension: 0.2,
                spanGaps: false,
                pointRadius: 3,
                fill: true
            }
        ]
    };

    renderOrUpdateChart(
        CANVAS_IDS.packetLoss,
        EMPTY_STATE_IDS.packetLoss,
        "packet-loss-pct",
        hasData,
        "Packet loss measurement is currently unavailable.",
        dataConfig,
        () => buildLineChartConfig(dataConfig, {
            yTitle: "Packet Loss (%)",
            suggestedMax: 100,
            tickSuffix: "%",
            tooltipFormatter: (ctx) => `Packet Loss: ${formatTooltipValue(ctx.parsed.y, 2, "%")}`
        })
    );
}

function updateLatencyTimeSeries(labels, entries) {
    const latencyValues = entries.map((entry) => toNullableFiniteNumber(entry.backendLatencyMs));
    const hasData = entries.length > 0 && hasAnyNonNull(latencyValues);
    const { dataConfig, config } = buildLatencyChartConfig(labels, latencyValues);

    renderOrUpdateChart(
        CANVAS_IDS.latency,
        EMPTY_STATE_IDS.latency,
        "latency-ms",
        hasData,
        "No backend latency samples recorded for this phone yet.",
        dataConfig,
        () => config
    );
}

function updateHeartbeatTrendTimeSeries(labels, entries) {
    const okValues = entries.map((entry) => toNullableFiniteNumber(entry.successfulRequests));
    const errValues = entries.map((entry) => toNullableFiniteNumber(entry.failedRequests));
    const hasData = entries.length > 0 && (hasAnyNonNull(okValues) || hasAnyNonNull(errValues));

    const dataConfig = {
        labels,
        datasets: [
            {
                label: "Successful Heartbeats",
                data: okValues,
                borderColor: "#10b981",
                backgroundColor: "rgba(16, 185, 129, 0.12)",
                tension: 0.2,
                spanGaps: false,
                pointRadius: 2.5,
                fill: true
            },
            {
                label: "Failed Requests",
                data: errValues,
                borderColor: "#ef4444",
                backgroundColor: "rgba(239, 68, 68, 0.10)",
                tension: 0.2,
                spanGaps: false,
                pointRadius: 2.5,
                fill: true
            }
        ]
    };

    renderOrUpdateChart(
        CANVAS_IDS.heartbeat,
        EMPTY_STATE_IDS.heartbeat,
        "heartbeat-count",
        hasData,
        "No heartbeat counter history recorded for this phone yet.",
        dataConfig,
        () => buildLineChartConfig(dataConfig, {
            yTitle: "Requests (count)",
            suggestedMax: undefined,
            tickSuffix: "",
            tooltipFormatter: (ctx) => `${ctx.dataset.label}: ${formatTooltipValue(ctx.parsed.y, 0, "")}`
        })
    );
}

function updateConnectivityTimeSeries(labels, entries) {
    const stateValues = entries.map((entry) => {
        const status = String(entry.deviceStatus || "").toUpperCase();
        if (status === "OFFLINE" || entry.browserOnline === false) {
            return 0;
        }
        if (entry.pageVisible === false) {
            return 1;
        }
        return 2;
    });
    const hasData = entries.length > 0;
    const { dataConfig, config } = buildConnectivityChartConfig(labels, stateValues);

    renderOrUpdateChart(
        CANVAS_IDS.connectivity,
        EMPTY_STATE_IDS.connectivity,
        "connectivity-state",
        hasData,
        "No session connectivity samples recorded yet.",
        dataConfig,
        () => config
    );
}

function updateBatteryTimeSeries(labels, entries) {
    const batteryValues = entries.map((entry) => toNullableFiniteNumber(entry.batteryLevel));
    const hasData = entries.length > 0 && hasAnyNonNull(batteryValues);

    const dataConfig = {
        labels,
        datasets: [
            {
                label: "Battery Level (%)",
                data: batteryValues,
                borderColor: "#10b981",
                backgroundColor: "rgba(16, 185, 129, 0.14)",
                tension: 0.25,
                spanGaps: false,
                pointRadius: 2.5,
                fill: true
            }
        ]
    };

    renderOrUpdateChart(
        CANVAS_IDS.battery,
        EMPTY_STATE_IDS.battery,
        "battery-pct",
        hasData,
        "Battery telemetry unavailable in this browser.",
        dataConfig,
        () => buildLineChartConfig(dataConfig, {
            yTitle: "Battery (%)",
            suggestedMax: 100,
            tickSuffix: "%",
            tooltipFormatter: (ctx) => `Battery: ${formatTooltipValue(ctx.parsed.y, 0, "%")}`
        })
    );
}

function renderOrUpdateChart(canvasId, emptyId, signature, hasData, emptyMessage, nextData, buildConfig) {
    const canvas = document.getElementById(canvasId);
    const emptyEl = document.getElementById(emptyId);

    if (!canvas) {
        return;
    }

    if (typeof globalThis.Chart !== "function") {
        destroyChart(canvasId);
        toggleChartVisibility(canvas, emptyEl, false, "Chart rendering unavailable offline (metrics and tables remain live).");
        return;
    }

    if (!hasData) {
        destroyChart(canvasId);
        toggleChartVisibility(canvas, emptyEl, false, emptyMessage);
        return;
    }

    toggleChartVisibility(canvas, emptyEl, true, emptyMessage);

    const existingChart = chartInstances.get(canvasId);
    if (existingChart && existingChart.canvas === canvas && existingChart.$signature === signature) {
        syncChartData(existingChart, nextData);
        existingChart.update();
        return;
    }

    if (existingChart) {
        existingChart.destroy();
        chartInstances.delete(canvasId);
    }

    const context = canvas.getContext("2d");
    if (!context) {
        return;
    }

    const chart = new globalThis.Chart(context, buildConfig());
    chart.$signature = signature;
    chartInstances.set(canvasId, chart);
}

function syncChartData(chart, nextData) {
    chart.data.labels = [...nextData.labels];
    nextData.datasets.forEach((nextDataset, index) => {
        if (chart.data.datasets[index]) {
            Object.assign(chart.data.datasets[index], nextDataset, {
                data: [...nextDataset.data]
            });
        } else {
            chart.data.datasets.push({
                ...nextDataset,
                data: [...nextDataset.data]
            });
        }
    });
    if (chart.data.datasets.length > nextData.datasets.length) {
        chart.data.datasets.length = nextData.datasets.length;
    }
}

function cloneChartData(dataConfig) {
    return {
        labels: [...dataConfig.labels],
        datasets: dataConfig.datasets.map((ds) => ({
            ...ds,
            data: [...ds.data]
        }))
    };
}

function destroyChart(canvasId) {
    const existing = chartInstances.get(canvasId);
    if (existing) {
        existing.destroy();
        chartInstances.delete(canvasId);
    }
}

function toggleChartVisibility(canvas, emptyEl, showChart, emptyMessage) {
    canvas.hidden = !showChart;
    canvas.style.display = showChart ? "" : "none";

    const widePanel = typeof canvas.closest === "function" ? canvas.closest(".panel-card--wide") : null;
    if (widePanel) {
        widePanel.classList.toggle("panel-card--wide-empty", !showChart);
    }

    if (emptyEl) {
        emptyEl.hidden = showChart;
        if (!showChart && typeof emptyMessage === "string") {
            emptyEl.textContent = emptyMessage;
        }
    }
}

function toNullableFiniteNumber(value) {
    return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function hasAnyNonNull(values) {
    return values.some((value) => value !== null);
}

function formatTimeLabel(isoString) {
    if (typeof isoString !== "string" || isoString.trim() === "") {
        return "--";
    }
    const parsed = new Date(isoString);
    if (Number.isNaN(parsed.getTime())) {
        return isoString;
    }
    return new Intl.DateTimeFormat(undefined, {
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit"
    }).format(parsed);
}

function formatTooltipValue(value, decimals, suffix) {
    if (typeof value !== "number" || !Number.isFinite(value)) {
        return "N/A";
    }
    return `${value.toFixed(decimals)}${suffix}`;
}
