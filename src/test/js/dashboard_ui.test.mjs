import test from "node:test";
import assert from "node:assert/strict";
import { buildSnapshotModel, describeDeviceConnectionState } from "../../main/resources/static/js/snapshot.js";
import { METRIC_TOOLTIPS } from "../../main/resources/static/js/tooltips.js";

test("snapshot model builds 7 structured sections for live iPhone with all available fields and N/A reasons", () => {
    const iphoneRecord = {
        deviceId: "IPHONE-551122",
        deviceName: "Sheetal iPhone",
        platform: "IOS",
        deviceType: "PHONE",
        osVersion: "iOS 18.2 (Safari 18.2)",
        browserName: "Safari",
        browserVersion: "18.2",
        userAgent: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) Version/18.2 Safari/604.1",
        language: "en-US",
        languages: ["en-US", "en"],
        timezone: "Asia/Kolkata",
        ipAddress: "192.168.1.41",
        networkInterface: "SAFARI_WEB",
        screenWidth: 393,
        screenHeight: 852,
        availableScreenWidth: 393,
        availableScreenHeight: 852,
        viewportWidth: 393,
        viewportHeight: 659,
        devicePixelRatio: 3,
        screenOrientation: "portrait-primary",
        maxTouchPoints: 5,
        browserOnline: true,
        pageVisible: true,
        connectionState: "CONNECTED",
        sessionUptimeSeconds: 75,
        successfulRequests: 8,
        failedRequests: 1,
        lastSuccessfulHeartbeat: "2026-12-10T04:00:00Z",
        backendLatencyMs: 16.4,
        connectionApiSupported: false,
        batteryApiSupported: false,
        batteryReason: "Battery Status API unsupported in iOS Safari",
        cpuUsage: null,
        memoryUsage: null,
        networkBandwidth: null,
        uploadBandwidthMbps: null,
        downloadBandwidthMbps: null,
        packetLoss: null,
        batteryLevel: null,
        charging: null,
        deviceStatus: "ONLINE",
        stale: false
    };

    const model = buildSnapshotModel(iphoneRecord, { nowMs: Date.parse("2026-12-10T04:00:05Z") });

    assert.equal(model.banner.tone, "live");
    assert.equal(model.banner.freshnessLabel, "LIVE");
    assert.equal(model.sections.length, 7);
    assert.deepEqual(
        model.sections.map((s) => s.title),
        [
            "1. Device Overview",
            "2. Browser & Operating System",
            "3. Network Diagnostics",
            "4. Screen & Hardware Capabilities",
            "5. Session & Heartbeat Health",
            "6. Battery Capabilities",
            "7. Restricted System Metrics"
        ]
    );

    const netItems = model.sections[2].items;
    const latencyItem = netItems.find((i) => i.label === "Backend Response Latency");
    assert.equal(latencyItem.value, "16.4 ms");

    const batterySection = model.sections[5].items;
    const batPct = batterySection.find((i) => i.label === "Battery Percentage");
    assert.equal(batPct.value, null); // Never converted to 0%
    assert.match(batPct.reason, /unsupported/i);

    const restricted = model.sections[6].items;
    const cpu = restricted.find((i) => i.label === "CPU Usage");
    assert.equal(cpu.value, null);
    assert.match(cpu.reason, /does not expose system CPU usage/i);
});

test("snapshot model distinguishes Safari stale backgrounded state from explicit user disconnect", () => {
    const staleBgPhone = {
        deviceId: "IPHONE-BG",
        deviceName: "BG-iPhone",
        platform: "IOS",
        networkInterface: "SAFARI_WEB",
        ipAddress: "192.168.1.41",
        browserName: "Safari",
        browserVersion: "18.2",
        screenWidth: 393,
        screenHeight: 852,
        deviceStatus: "OFFLINE",
        stale: true,
        connectionState: "STALE_BACKGROUNDED",
        backendLatencyMs: null,
        lastSuccessfulHeartbeat: "2026-12-10T04:00:00Z"
    };

    const bgModel = buildSnapshotModel(staleBgPhone, { nowMs: Date.parse("2026-12-10T04:00:45Z") });
    assert.equal(bgModel.banner.tone, "stale");
    assert.equal(bgModel.banner.freshnessLabel, "LAST-KNOWN (STALE)");
    assert.equal(bgModel.banner.title, "Safari backgrounded — heartbeat paused");
    assert.equal(describeDeviceConnectionState(staleBgPhone), "Safari backgrounded — heartbeat paused");

    // Volatile metrics remain null (not fake live values), while static metadata shows Last-known
    const latencyItem = bgModel.sections[2].items.find((i) => i.label === "Backend Response Latency");
    assert.equal(latencyItem.value, null);
    assert.match(latencyItem.reason, /Safari backgrounded/i);

    const screenItem = bgModel.sections[3].items.find((i) => i.label === "Screen Resolution");
    assert.equal(screenItem.value, "393 × 852 px");
    assert.equal(screenItem.freshness, "Last-known");

    const disconnectedPhone = {
        ...staleBgPhone,
        connectionState: "DISCONNECTED"
    };
    const discModel = buildSnapshotModel(disconnectedPhone, { nowMs: Date.parse("2026-12-10T04:00:45Z") });
    assert.equal(discModel.banner.title, "Disconnected by user");
    assert.equal(describeDeviceConnectionState(disconnectedPhone), "Disconnected by user");
});

test("snapshot model preserves full MacBook system and throughput metrics", () => {
    const macRecord = {
        deviceId: "MACBOOK-01",
        deviceName: "MacBook-1",
        platform: "MACOS",
        deviceType: "MACBOOK",
        osVersion: "Mac OS X 26.7.3",
        ipAddress: "192.168.1.3",
        networkInterface: "en0",
        cpuUsage: 24.5,
        memoryUsage: 68.1,
        downloadBandwidthMbps: 12.4,
        uploadBandwidthMbps: 3.2,
        networkBandwidth: 15.6,
        packetLoss: 0.0,
        deviceStatus: "ONLINE",
        connectionState: "CONNECTED",
        stale: false,
        lastSeen: "2026-12-10T04:00:00Z"
    };

    const model = buildSnapshotModel(macRecord, { nowMs: Date.parse("2026-12-10T04:00:05Z") });
    assert.equal(model.sections.length, 3);
    assert.equal(model.sections[1].items.find((i) => i.label === "CPU Usage").value, "24.5%");
    assert.equal(model.sections[1].items.find((i) => i.label === "RAM Usage").value, "68.1%");
    assert.equal(model.sections[2].items.find((i) => i.label === "Download Throughput").value, "12.40 Mbps");
    assert.equal(model.sections[2].items.find((i) => i.label === "Upload Throughput").value, "3.20 Mbps");
});

test("tooltip dictionary covers all core MacBook, iPhone, screen, battery, and chart metrics", () => {
    const requiredKeys = [
        "cpuUsage",
        "memoryUsage",
        "downloadThroughput",
        "uploadThroughput",
        "backendLatency",
        "browserOnline",
        "lastHeartbeat",
        "sessionUptime",
        "screenResolution",
        "battery",
        "packetLoss",
        "chartLatency",
        "chartHeartbeat",
        "chartConnectivity"
    ];
    for (const key of requiredKeys) {
        assert.ok(
            typeof METRIC_TOOLTIPS[key] === "string" && METRIC_TOOLTIPS[key].length > 20,
            `Expected meaningful tooltip copy for ${key}`
        );
    }
});

test("device cards render device-specific metrics, Browser telemetry label, and accessible info tooltips", async () => {
    function makeEl(tag = "div") {
        return {
            tagName: tag.toUpperCase(),
            className: "",
            textContent: "",
            hidden: false,
            tabIndex: 0,
            children: [],
            attributes: {},
            classList: {
                add: () => {},
                remove: () => {},
                toggle: () => {}
            },
            setAttribute(k, v) { this.attributes[k] = v; },
            getAttribute(k) { return this.attributes[k] ?? null; },
            addEventListener() {},
            appendChild(child) {
                this.children.push(child);
                return child;
            }
        };
    }

    function collectText(node) {
        if (!node) return "";
        const own = node.textContent || "";
        const kids = (node.children || []).map(collectText).join(" ");
        return `${own} ${kids}`.trim();
    }

    function countClass(node, cls) {
        let count = String(node.className || "").split(/\s+/).includes(cls) ? 1 : 0;
        for (const child of node.children || []) {
            count += countClass(child, cls);
        }
        return count;
    }

    globalThis.document = {
        getElementById: () => null,
        addEventListener: () => {},
        createElement: (tag) => makeEl(tag)
    };

    try {
        const { createDeviceCard } = await import("../../main/resources/static/js/dashboard.js");

        const macCard = createDeviceCard({
            deviceId: "MACBOOK-01",
            deviceName: "MacBook-1",
            platform: "MACOS",
            deviceType: "MACBOOK",
            ipAddress: "192.168.1.3",
            osVersion: "Mac OS X 26.7.3",
            cpuUsage: 21.5,
            memoryUsage: 64.2,
            downloadBandwidthMbps: 14.2,
            uploadBandwidthMbps: 3.1,
            deviceStatus: "ONLINE",
            connectionState: "CONNECTED"
        });
        const macText = collectText(macCard);
        assert.match(macText, /CPU Usage/);
        assert.match(macText, /21\.5%/);
        assert.match(macText, /RAM Usage/);
        assert.match(macText, /14\.20 Mbps/);
        assert.doesNotMatch(macText, /Browser telemetry/);
        assert.ok(countClass(macCard, "info-icon-btn") >= 4);

        const iphoneCard = createDeviceCard({
            deviceId: "IPHONE-77",
            deviceName: "Demo-iPhone",
            platform: "IOS",
            deviceType: "PHONE",
            ipAddress: "192.168.1.41",
            browserName: "Safari",
            browserVersion: "18.2",
            backendLatencyMs: 18.4,
            browserOnline: true,
            sessionUptimeSeconds: 95,
            lastSuccessfulHeartbeat: "2026-12-10T04:00:00Z",
            deviceStatus: "ONLINE",
            connectionState: "CONNECTED"
        });
        const iphoneText = collectText(iphoneCard);
        assert.match(iphoneText, /Browser telemetry/);
        assert.match(iphoneText, /Browser Latency/);
        assert.match(iphoneText, /18\.4 ms/);
        assert.match(iphoneText, /Browser Online/);
        assert.match(iphoneText, /Session Uptime/);
        assert.match(iphoneText, /1m 35s/);
        assert.match(iphoneText, /Last Heartbeat/);
        assert.doesNotMatch(iphoneText, /CPU Usage/);
        assert.ok(countClass(iphoneCard, "info-icon-btn") >= 4);

        const androidTabletCard = createDeviceCard({
            deviceId: "ANDROID-TABLET-881122",
            deviceName: "Lab Galaxy Tab",
            platform: "ANDROID",
            deviceType: "TABLET",
            ipAddress: "192.168.1.55",
            osVersion: "Android 14 (Chrome 131.0)",
            browserName: "Chrome",
            browserVersion: "131.0",
            networkInterface: "CHROME_WEB",
            backendLatencyMs: 9.2,
            browserOnline: true,
            sessionUptimeSeconds: 45,
            deviceStatus: "ONLINE",
            connectionState: "CONNECTED"
        });
        const tabletText = collectText(androidTabletCard);
        assert.match(tabletText, /Android/);
        assert.match(tabletText, /TABLET/);
        assert.match(tabletText, /Chrome 131\.0/);
        assert.doesNotMatch(tabletText, /iPhone|Safari/);

        const tabletSnapshot = buildSnapshotModel({
            deviceId: "ANDROID-TABLET-881122",
            deviceName: "Lab Galaxy Tab",
            platform: "ANDROID",
            deviceType: "TABLET",
            osVersion: "Android 14 (Chrome 131.0)",
            browserName: "Chrome",
            browserVersion: "131.0",
            networkInterface: "CHROME_WEB",
            deviceStatus: "OFFLINE",
            stale: true,
            connectionState: "STALE_BACKGROUNDED"
        });
        assert.equal(tabletSnapshot.banner.title, "Chrome backgrounded — heartbeat paused");
        const tabletCpu = tabletSnapshot.sections[6].items.find((i) => i.label === "CPU Usage");
        assert.match(tabletCpu.reason, /Android Chrome does not expose system CPU usage/);

        const ipadSnapshot = buildSnapshotModel({
            deviceId: "IPAD-441122",
            deviceName: "Study iPad",
            platform: "IPADOS",
            deviceType: "TABLET",
            osVersion: "iPadOS 17.5 (Safari 17.5)",
            browserName: "Safari",
            browserVersion: "17.5",
            networkInterface: "SAFARI_WEB",
            deviceStatus: "ONLINE"
        });
        assert.match(ipadSnapshot.sections[0].items.find((i) => i.label === "Platform").value, /IPADOS/);
        assert.equal(ipadSnapshot.sections[0].items.find((i) => i.label === "Device Type").value, "TABLET");

        // Android Tablet over HTTPS with Battery, Network Info, Hardware Hints, and Controlled Probe
        const richAndroidSnapshot = buildSnapshotModel({
            deviceId: "ANDROID-TABLET-9001",
            deviceName: "Lab Galaxy Tab",
            platform: "ANDROID",
            deviceType: "TABLET",
            osVersion: "Android 14 (Chrome 131.0)",
            browserName: "Chrome",
            browserVersion: "131.0",
            networkInterface: "CHROME_WEB",
            secureContext: true,
            batteryApiSupported: true,
            batteryLevel: 81,
            charging: true,
            batteryChargingTimeSeconds: 2400,
            connectionApiSupported: true,
            connectionType: "WIFI",
            effectiveConnectionType: "4G",
            downlinkMbps: 35.2,
            downlinkMaxMbps: 150.0,
            rttMs: 20,
            saveData: false,
            deviceMemoryGb: 8,
            hardwareConcurrency: 8,
            probeDownloadMbps: 112.4,
            probeUploadMbps: 68.5,
            probeMeasuredAt: "2026-12-10T05:00:00Z",
            deviceStatus: "ONLINE",
            connectionState: "CONNECTED"
        });
        const androidNet = richAndroidSnapshot.sections[2].items;
        assert.match(androidNet.find((i) => i.label === "Controlled LAN Probe").value, /112\.40 Mbps ↓ \/ 68\.50 Mbps ↑/);
        assert.equal(androidNet.find((i) => i.label === "Downlink Max Estimate").value, "150.00 Mbps");
        assert.equal(androidNet.find((i) => i.label === "Data Saver Mode").value, "Off");
        const androidHw = richAndroidSnapshot.sections[3].items;
        assert.equal(androidHw.find((i) => i.label === "Device Memory (Hint)").value, "~8 GB RAM tier");
        assert.equal(androidHw.find((i) => i.label === "Logical CPU Cores").value, "8 cores");
        const androidBat = richAndroidSnapshot.sections[5].items;
        assert.equal(androidBat.find((i) => i.label === "Battery Percentage").value, "81%");
        assert.equal(androidBat.find((i) => i.label === "Charging / Discharging Time").value, "40m to full");

        // Insecure HTTP distinguishes HTTP gating from unsupported APIs
        const httpAndroidSnapshot = buildSnapshotModel({
            deviceId: "ANDROID-TABLET-HTTP",
            deviceName: "Android Tablet",
            platform: "ANDROID",
            deviceType: "TABLET",
            browserName: "Chrome",
            secureContext: false,
            batteryApiSupported: false,
            batteryReason: "Blocked on insecure HTTP (open via HTTPS to enable Battery API)",
            deviceMemoryGb: null,
            deviceStatus: "ONLINE"
        });
        assert.match(httpAndroidSnapshot.sections[3].items.find((i) => i.label === "Device Memory (Hint)").reason, /insecure HTTP/i);
        assert.match(httpAndroidSnapshot.sections[5].items.find((i) => i.label === "Battery Percentage").reason, /insecure HTTP/i);
        assert.ok(METRIC_TOOLTIPS.probeSpeedTest && METRIC_TOOLTIPS.deviceMemory && METRIC_TOOLTIPS.secureContext);
    } finally {
        delete globalThis.document;
    }
});
