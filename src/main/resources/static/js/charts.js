const CANVAS_IDS = Object.freeze({
    status: "status-distribution-chart",
    cpuMemory: "cpu-memory-chart",
    bandwidth: "bandwidth-chart",
    packetLoss: "packet-loss-chart"
});

const EMPTY_STATE_IDS = Object.freeze({
    status: "status-chart-empty",
    cpuMemory: "cpu-memory-chart-empty",
    bandwidth: "bandwidth-chart-empty",
    packetLoss: "packet-loss-chart-empty"
});

const STATUS_COLORS = Object.freeze({
    online: "#10b981",
    degraded: "#f59e0b",
    offline: "#ef4444",
    maintenance: "#64748b"
});

const chartInstances = new Map();

/**
 * Updates the Device Status Doughnut Chart from aggregated statistics.
 *
 * @param {object|null} statistics TelemetryStatistics payload from GET /api/statistics.
 */
export function updateStatusChart(statistics) {
    const counts = statistics && typeof statistics === "object"
        ? [
            toSafeCount(statistics.onlineDevices),
            toSafeCount(statistics.degradedDevices),
            toSafeCount(statistics.offlineDevices),
            toSafeCount(statistics.maintenanceDevices)
        ]
        : [0, 0, 0, 0];

    const total = counts.reduce((sum, count) => sum + count, 0);
    const labels = ["Online", "Degraded", "Offline", "Maintenance"];

    renderOrUpdateChart(
        CANVAS_IDS.status,
        EMPTY_STATE_IDS.status,
        total > 0,
        "No device status data available.",
        {
            labels,
            datasets: [
                {
                    label: "Devices",
                    data: counts,
                    backgroundColor: [
                        STATUS_COLORS.online,
                        STATUS_COLORS.degraded,
                        STATUS_COLORS.offline,
                        STATUS_COLORS.maintenance
                    ],
                    borderColor: "#ffffff",
                    borderWidth: 2
                }
            ]
        },
        () => ({
            type: "doughnut",
            data: {
                labels,
                datasets: [
                    {
                        label: "Devices",
                        data: counts,
                        backgroundColor: [
                            STATUS_COLORS.online,
                            STATUS_COLORS.degraded,
                            STATUS_COLORS.offline,
                            STATUS_COLORS.maintenance
                        ],
                        borderColor: "#ffffff",
                        borderWidth: 2
                    }
                ]
            },
            options: {
                responsive: true,
                maintainAspectRatio: false,
                cutout: "60%",
                plugins: {
                    legend: {
                        position: "bottom",
                        labels: {
                            usePointStyle: true,
                            padding: 16
                        }
                    },
                    tooltip: {
                        callbacks: {
                            label: (context) => `${context.label}: ${context.parsed} device(s)`
                        }
                    }
                }
            }
        })
    );
}

/**
 * Updates all device-level telemetry charts from the current device array.
 *
 * @param {Array<object>} devices TelemetryRecord array from GET /api/devices.
 */
export function updateDeviceCharts(devices) {
    const validDevices = Array.isArray(devices)
        ? devices.filter((device) => device && typeof device === "object")
        : [];

    updateCpuMemoryChart(validDevices);
    updateBandwidthChart(validDevices);
    updatePacketLossChart(validDevices);
}

/**
 * Updates the CPU and Memory Usage grouped bar chart.
 */
export function updateCpuMemoryChart(devices) {
    const validDevices = filterValidDevices(devices);
    const labels = validDevices.map(formatDeviceLabel);
    const cpuValues = validDevices.map((d) => toSafeMetric(d.cpuUsage));
    const memoryValues = validDevices.map((d) => toSafeMetric(d.memoryUsage));

    const dataConfig = {
        labels,
        datasets: [
            {
                label: "CPU Usage (%)",
                data: cpuValues,
                backgroundColor: "#2563eb",
                borderRadius: 4
            },
            {
                label: "Memory Usage (%)",
                data: memoryValues,
                backgroundColor: "#6366f1",
                borderRadius: 4
            }
        ]
    };

    renderOrUpdateChart(
        CANVAS_IDS.cpuMemory,
        EMPTY_STATE_IDS.cpuMemory,
        validDevices.length > 0,
        "No CPU or memory telemetry available.",
        dataConfig,
        () => ({
            type: "bar",
            data: cloneChartData(dataConfig),
            options: {
                responsive: true,
                maintainAspectRatio: false,
                plugins: {
                    legend: {
                        position: "top"
                    },
                    tooltip: {
                        callbacks: {
                            label: (context) => `${context.dataset.label}: ${formatTooltipNumber(context.parsed.y, 1, "%")}`
                        }
                    }
                },
                scales: {
                    y: {
                        beginAtZero: true,
                        suggestedMax: 100,
                        title: {
                            display: true,
                            text: "Utilization (%)"
                        },
                        ticks: {
                            callback: (value) => `${value}%`
                        }
                    }
                }
            }
        })
    );
}

/**
 * Updates the Network Bandwidth horizontal bar chart (in Mbps).
 */
export function updateBandwidthChart(devices) {
    const validDevices = filterValidDevices(devices);
    const labels = validDevices.map(formatDeviceLabel);
    const bandwidthValues = validDevices.map((d) => toSafeMetric(d.networkBandwidth));

    const dataConfig = {
        labels,
        datasets: [
            {
                label: "Bandwidth (Mbps)",
                data: bandwidthValues,
                backgroundColor: "#0d9488",
                borderRadius: 4
            }
        ]
    };

    renderOrUpdateChart(
        CANVAS_IDS.bandwidth,
        EMPTY_STATE_IDS.bandwidth,
        validDevices.length > 0,
        "No bandwidth telemetry available.",
        dataConfig,
        () => ({
            type: "bar",
            data: cloneChartData(dataConfig),
            options: {
                indexAxis: "y",
                responsive: true,
                maintainAspectRatio: false,
                plugins: {
                    legend: {
                        position: "top"
                    },
                    tooltip: {
                        callbacks: {
                            label: (context) => `Bandwidth: ${formatTooltipNumber(context.parsed.x, 1, " Mbps")}`
                        }
                    }
                },
                scales: {
                    x: {
                        beginAtZero: true,
                        title: {
                            display: true,
                            text: "Throughput (Mbps)"
                        }
                    }
                }
            }
        })
    );
}

/**
 * Updates the Packet Loss percentage bar chart.
 */
export function updatePacketLossChart(devices) {
    const validDevices = filterValidDevices(devices);
    const labels = validDevices.map(formatDeviceLabel);
    const lossValues = validDevices.map((d) => toSafeMetric(d.packetLoss));
    const barColors = lossValues.map(packetLossColor);

    const dataConfig = {
        labels,
        datasets: [
            {
                label: "Packet Loss (%)",
                data: lossValues,
                backgroundColor: barColors,
                borderRadius: 4
            }
        ]
    };

    renderOrUpdateChart(
        CANVAS_IDS.packetLoss,
        EMPTY_STATE_IDS.packetLoss,
        validDevices.length > 0,
        "No packet loss telemetry available.",
        dataConfig,
        () => ({
            type: "bar",
            data: cloneChartData(dataConfig),
            options: {
                responsive: true,
                maintainAspectRatio: false,
                plugins: {
                    legend: {
                        position: "top"
                    },
                    tooltip: {
                        callbacks: {
                            label: (context) => `Packet Loss: ${formatTooltipNumber(context.parsed.y, 2, "%")}`
                        }
                    }
                },
                scales: {
                    y: {
                        beginAtZero: true,
                        suggestedMax: 100,
                        title: {
                            display: true,
                            text: "Packet Loss (%)"
                        },
                        ticks: {
                            callback: (value) => `${value}%`
                        }
                    }
                }
            }
        })
    );
}

/**
 * Destroys all tracked Chart.js instances.
 */
export function destroyAllCharts() {
    for (const canvasId of [...chartInstances.keys()]) {
        destroyChart(canvasId);
    }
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
                data: [...nextDataset.data],
                backgroundColor: Array.isArray(nextDataset.backgroundColor)
                    ? [...nextDataset.backgroundColor]
                    : nextDataset.backgroundColor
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
            data: [...ds.data],
            backgroundColor: Array.isArray(ds.backgroundColor) ? [...ds.backgroundColor] : ds.backgroundColor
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
    if (emptyEl) {
        emptyEl.textContent = emptyMessage;
        emptyEl.hidden = showChart;
    }
}

function filterValidDevices(devices) {
    return Array.isArray(devices)
        ? devices.filter((device) => device && typeof device === "object")
        : [];
}

function formatDeviceLabel(device) {
    return device.deviceName || device.deviceId || "Unknown";
}

function toSafeCount(value) {
    return typeof value === "number" && Number.isFinite(value) && value > 0
        ? Math.trunc(value)
        : 0;
}

function toSafeMetric(value) {
    return typeof value === "number" && Number.isFinite(value) && value >= 0
        ? value
        : 0;
}

function packetLossColor(value) {
    if (value >= 5.0) {
        return STATUS_COLORS.offline;
    }
    if (value >= 1.0) {
        return STATUS_COLORS.degraded;
    }
    return "#3b82f6";
}

function formatTooltipNumber(value, decimals, suffix) {
    return typeof value === "number" && Number.isFinite(value)
        ? `${value.toFixed(decimals)}${suffix}`
        : `--${suffix}`;
}
