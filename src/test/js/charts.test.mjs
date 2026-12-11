import test from "node:test";
import assert from "node:assert/strict";
import {
    updateTimeSeriesCharts,
    destroyAllCharts,
    buildLatencyChartConfig,
    buildConnectivityChartConfig
} from "../../main/resources/static/js/charts.js";

test("latency chart config uses Latency (ms) y-axis title and ms units", () => {
    const { config } = buildLatencyChartConfig(["10:00:00", "10:00:10"], [12.4, 18.9]);
    assert.equal(config.options.scales.y.title.text, "Latency (ms)");
    assert.equal(config.options.scales.y.suggestedMax, undefined);
    assert.equal(config.options.scales.y.ticks.callback(15), "15 ms");
    assert.equal(config.options.plugins.tooltip.callbacks.label({ parsed: { y: 12.4 } }), "Backend Latency: 12.4 ms");
});

test("connectivity chart config maps Active, Backgrounded, and Offline states cleanly", () => {
    const { config } = buildConnectivityChartConfig(["10:00:00"], [2]);
    assert.equal(config.options.scales.y.title.text, "Session State");
    assert.equal(config.options.scales.y.ticks.callback(2), "Active");
    assert.equal(config.options.scales.y.ticks.callback(1), "Backgrounded");
    assert.equal(config.options.scales.y.ticks.callback(0), "Offline");
});

test("switching between MacBook and iPhone hides unsupported charts and never retains stale labels or data", () => {
    const createdCharts = [];
    const destroyedCanvasIds = [];

    function makePanel(id) {
        return { id, hidden: false, classList: { toggle: () => {} } };
    }

    function makeCanvas(id) {
        const ctx = { canvasId: id };
        const el = {
            id,
            hidden: false,
            style: { display: "" },
            getContext: () => ctx,
            closest: () => null
        };
        ctx.canvas = el;
        return el;
    }

    const panels = {
        "panel-cpu-memory": makePanel("panel-cpu-memory"),
        "panel-throughput": makePanel("panel-throughput"),
        "panel-packet-loss": makePanel("panel-packet-loss"),
        "panel-latency": makePanel("panel-latency"),
        "panel-heartbeat": makePanel("panel-heartbeat"),
        "panel-connectivity": makePanel("panel-connectivity"),
        "panel-battery": makePanel("panel-battery")
    };

    const elements = {
        ...panels,
        "cpu-memory-chart": makeCanvas("cpu-memory-chart"),
        "cpu-memory-chart-empty": { hidden: false, textContent: "" },
        "throughput-chart": makeCanvas("throughput-chart"),
        "throughput-chart-empty": { hidden: false, textContent: "" },
        "packet-loss-chart": makeCanvas("packet-loss-chart"),
        "packet-loss-chart-empty": { hidden: false, textContent: "" },
        "latency-chart": makeCanvas("latency-chart"),
        "latency-chart-empty": { hidden: false, textContent: "" },
        "heartbeat-chart": makeCanvas("heartbeat-chart"),
        "heartbeat-chart-empty": { hidden: false, textContent: "" },
        "connectivity-chart": makeCanvas("connectivity-chart"),
        "connectivity-chart-empty": { hidden: false, textContent: "" },
        "battery-chart": makeCanvas("battery-chart"),
        "battery-chart-empty": { hidden: false, textContent: "" }
    };

    globalThis.document = {
        getElementById: (id) => elements[id] || null
    };
    globalThis.Chart = class FakeChart {
        constructor(ctx, config) {
            this.canvas = ctx.canvas;
            this.data = config.data;
            this.options = config.options;
            createdCharts.push({ canvasId: ctx.canvas.id, config });
        }
        update() {}
        destroy() {
            destroyedCanvasIds.push(this.canvas.id);
        }
    };

    try {
        // 1. MacBook selected -> host panels visible, phone panels hidden
        updateTimeSeriesCharts([
            {
                timestamp: "2026-12-10T03:30:00Z",
                cpuUsage: 30,
                memoryUsage: 50,
                uploadBandwidthMbps: 2.0,
                downloadBandwidthMbps: 10.0,
                packetLoss: 0.0
            }
        ], "MACOS");

        assert.equal(panels["panel-cpu-memory"].hidden, false);
        assert.equal(panels["panel-throughput"].hidden, false);
        assert.equal(panels["panel-packet-loss"].hidden, false);
        assert.equal(panels["panel-latency"].hidden, true);
        assert.equal(panels["panel-heartbeat"].hidden, true);
        assert.equal(panels["panel-connectivity"].hidden, true);
        assert.equal(panels["panel-battery"].hidden, true);

        const macLoss = createdCharts.find((c) => c.canvasId === "packet-loss-chart");
        assert.equal(macLoss.config.options.scales.y.title.text, "Packet Loss (%)");

        // 2. Switch to iPhone (without battery) -> host panels hidden & destroyed, iPhone charts shown with Latency (ms)
        createdCharts.length = 0;
        destroyedCanvasIds.length = 0;

        updateTimeSeriesCharts([
            {
                timestamp: "2026-12-10T03:30:10Z",
                cpuUsage: null,
                memoryUsage: null,
                uploadBandwidthMbps: null,
                downloadBandwidthMbps: null,
                packetLoss: null,
                backendLatencyMs: 14.2,
                successfulRequests: 3,
                failedRequests: 0,
                browserOnline: true,
                pageVisible: true,
                deviceStatus: "ONLINE"
            }
        ], "IOS");

        assert.equal(panels["panel-cpu-memory"].hidden, true);
        assert.equal(panels["panel-throughput"].hidden, true);
        assert.equal(panels["panel-packet-loss"].hidden, true);
        assert.equal(panels["panel-latency"].hidden, false);
        assert.equal(panels["panel-heartbeat"].hidden, false);
        assert.equal(panels["panel-connectivity"].hidden, false);
        assert.equal(panels["panel-battery"].hidden, true);

        assert.ok(destroyedCanvasIds.includes("cpu-memory-chart"));
        assert.ok(destroyedCanvasIds.includes("throughput-chart"));
        assert.ok(destroyedCanvasIds.includes("packet-loss-chart"));

        const iphoneLatency = createdCharts.find((c) => c.canvasId === "latency-chart");
        assert.equal(iphoneLatency.config.options.scales.y.title.text, "Latency (ms)");
        assert.equal(iphoneLatency.config.options.scales.y.ticks.callback(14), "14 ms");

        const iphoneHeartbeat = createdCharts.find((c) => c.canvasId === "heartbeat-chart");
        assert.equal(iphoneHeartbeat.config.options.scales.y.title.text, "Requests (count)");

        const iphoneConnectivity = createdCharts.find((c) => c.canvasId === "connectivity-chart");
        assert.equal(iphoneConnectivity.config.options.scales.y.title.text, "Session State");

        // 3. Switch to iPad (IPADOS) and Windows Desktop Browser -> browser charts render cleanly
        createdCharts.length = 0;
        destroyedCanvasIds.length = 0;
        updateTimeSeriesCharts([
            {
                timestamp: "2026-12-10T03:30:15Z",
                cpuUsage: null,
                memoryUsage: null,
                backendLatencyMs: 9.8,
                successfulRequests: 4,
                failedRequests: 0,
                browserOnline: true,
                pageVisible: true,
                deviceStatus: "ONLINE"
            }
        ], "IPADOS", { platform: "IPADOS", deviceType: "TABLET", browserName: "Safari" });

        assert.equal(panels["panel-cpu-memory"].hidden, true);
        assert.equal(panels["panel-latency"].hidden, false);

        createdCharts.length = 0;
        destroyedCanvasIds.length = 0;
        updateTimeSeriesCharts([
            {
                timestamp: "2026-12-10T03:30:18Z",
                cpuUsage: null,
                memoryUsage: null,
                backendLatencyMs: 6.4,
                successfulRequests: 2,
                failedRequests: 0,
                browserOnline: true,
                pageVisible: true,
                deviceStatus: "ONLINE"
            }
        ], "WINDOWS", { platform: "WINDOWS", deviceType: "DESKTOP_BROWSER", browserName: "Chrome", networkInterface: "CHROME_WEB" });

        assert.equal(panels["panel-cpu-memory"].hidden, true);
        assert.equal(panels["panel-latency"].hidden, false);

        // 4. Switch back to MacBook -> phone/browser charts destroyed, host charts restored cleanly
        createdCharts.length = 0;
        destroyedCanvasIds.length = 0;

        updateTimeSeriesCharts([
            {
                timestamp: "2026-12-10T03:30:20Z",
                cpuUsage: 40,
                memoryUsage: 55,
                uploadBandwidthMbps: 1.5,
                downloadBandwidthMbps: 8.2,
                packetLoss: 0.0
            }
        ], "MACOS", { platform: "MACOS", deviceType: "MACBOOK", networkInterface: "en0" });

        assert.equal(panels["panel-cpu-memory"].hidden, false);
        assert.equal(panels["panel-latency"].hidden, true);
        assert.ok(destroyedCanvasIds.includes("latency-chart"));
        assert.ok(destroyedCanvasIds.includes("heartbeat-chart"));
        assert.ok(destroyedCanvasIds.includes("connectivity-chart"));
    } finally {
        destroyAllCharts();
        delete globalThis.document;
        delete globalThis.Chart;
    }
});
