const CANVAS_IDS = Object.freeze({
    cpuMemory: "cpu-memory-chart",
    throughput: "throughput-chart",
    packetLoss: "packet-loss-chart"
});

const EMPTY_STATE_IDS = Object.freeze({
    cpuMemory: "cpu-memory-chart-empty",
    throughput: "throughput-chart-empty",
    packetLoss: "packet-loss-chart-empty"
});

const chartInstances = new Map();

/**
 * Updates all rolling time-series charts from chronological MacBook telemetry history entries.
 * Unavailable metrics remain {@code null} (leaving gaps rather than fabricating zeros).
 *
 * @param {Array<object>} historyEntries Chronological TelemetryHistoryEntry array from GET /api/history.
 */
export function updateTimeSeriesCharts(historyEntries) {
    const entries = Array.isArray(historyEntries)
        ? historyEntries.filter((entry) => entry && typeof entry === "object")
        : [];

    const labels = entries.map((entry) => formatTimeLabel(entry.timestamp));

    updateCpuMemoryTimeSeries(labels, entries);
    updateThroughputTimeSeries(labels, entries);
    updatePacketLossTimeSeries(labels, entries);
}

/**
 * Destroys all tracked Chart.js instances.
 */
export function destroyAllCharts() {
    for (const canvasId of [...chartInstances.keys()]) {
        destroyChart(canvasId);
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

function buildLineChartConfig(dataConfig, { yTitle, suggestedMax, tickSuffix, tooltipFormatter }) {
    return {
        type: "line",
        data: cloneChartData(dataConfig),
        options: {
            responsive: true,
            maintainAspectRatio: false,
            animation: {
                duration: 200
            },
            interaction: {
                mode: "index",
                intersect: false
            },
            plugins: {
                legend: {
                    position: "top"
                },
                tooltip: {
                    callbacks: {
                        label: tooltipFormatter
                    }
                }
            },
            scales: {
                x: {
                    ticks: {
                        maxTicksLimit: 10,
                        autoSkip: true
                    }
                },
                y: {
                    beginAtZero: true,
                    suggestedMax,
                    title: {
                        display: true,
                        text: yTitle
                    },
                    ticks: {
                        callback: (value) => `${value}${tickSuffix}`
                    }
                }
            }
        }
    };
}

function renderOrUpdateChart(canvasId, emptyId, hasData, emptyMessage, nextData, buildConfig) {
    const canvas = document.getElementById(canvasId);
    const emptyEl = document.getElementById(emptyId);

    if (!canvas) {
        return;
    }

    if (typeof globalThis.Chart !== "function") {
        destroyChart(canvasId);
        toggleChartVisibility(canvas, emptyEl, false, "Chart library unavailable.");
        return;
    }

    if (!hasData) {
        destroyChart(canvasId);
        toggleChartVisibility(canvas, emptyEl, false, emptyMessage);
        return;
    }

    toggleChartVisibility(canvas, emptyEl, true, emptyMessage);

    const existingChart = chartInstances.get(canvasId);
    if (existingChart && existingChart.canvas === canvas) {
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
        widePanel.classList.toggle("panel-card--compact-unavailable", !showChart);
        const wrapper = typeof canvas.closest === "function" ? canvas.closest(".chart-wrapper") : null;
        if (wrapper) {
            wrapper.classList.toggle("chart-wrapper--compact", !showChart);
        }
    }

    if (emptyEl) {
        emptyEl.textContent = emptyMessage;
        emptyEl.hidden = showChart;
    }
}

function toNullableFiniteNumber(value) {
    return typeof value === "number" && Number.isFinite(value) && value >= 0
        ? value
        : null;
}

function hasAnyNonNull(values) {
    return values.some((value) => value !== null);
}

function formatTimeLabel(isoTimestamp) {
    if (typeof isoTimestamp !== "string" || isoTimestamp.trim() === "") {
        return "--";
    }
    const parsed = new Date(isoTimestamp);
    if (Number.isNaN(parsed.getTime())) {
        return isoTimestamp;
    }
    return new Intl.DateTimeFormat(undefined, {
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit"
    }).format(parsed);
}

function formatTooltipValue(value, decimals, suffix) {
    return typeof value === "number" && Number.isFinite(value)
        ? `${value.toFixed(decimals)}${suffix}`
        : "Unavailable";
}
