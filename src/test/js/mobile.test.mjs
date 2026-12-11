import test from "node:test";
import assert from "node:assert/strict";
import {
    extractTokenFromHash,
    parseBrowserDetails,
    parseBrowserOsSummary,
    collectNetworkApiSnapshot,
    collectBatterySnapshot,
    collectScreenAndEnvDiagnostics,
    buildPhoneTelemetryPayload,
    createMobileController,
    resolveOrCreatePersistentDeviceId,
    detectDeviceProfile,
    detectDeviceProfileWithHints,
    detectBrowserFromUserAgent,
    generatePersistentDeviceId,
    runControlledSpeedProbe
} from "../../main/resources/static/js/mobile.js";

test("extractTokenFromHash reads token fragment cleanly", () => {
    assert.equal(extractTokenFromHash("#token=abc-123"), "abc-123");
    assert.equal(extractTokenFromHash("#foo=bar&token=my_secret"), "my_secret");
    assert.equal(extractTokenFromHash(""), "");
});

test("parseBrowserDetails identifies iPhone Safari name and version cleanly", () => {
    const iphoneUa = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.2 Mobile/15E148 Safari/604.1";
    const parsed = parseBrowserDetails(iphoneUa);
    assert.equal(parsed.osVersion, "iOS 18.2");
    assert.equal(parsed.browserName, "Safari");
    assert.equal(parsed.browserVersion, "18.2");
    assert.equal(parseBrowserOsSummary(iphoneUa), "iOS 18.2 (Safari 18.2)");
});

test("collectNetworkApiSnapshot handles missing Network Information API without hardcoding WiFi/Cellular", () => {
    const missingApi = collectNetworkApiSnapshot({ onLine: true });
    assert.equal(missingApi.connectionApiSupported, false);
    assert.equal(missingApi.connectionType, "UNKNOWN");
    assert.equal(missingApi.effectiveConnectionType, null);
    assert.equal(missingApi.downlinkMbps, null);
    assert.equal(missingApi.rttMs, null);
    assert.equal(missingApi.networkConnectivity, "UNKNOWN");

    const presentApi = collectNetworkApiSnapshot({
        onLine: true,
        connection: { type: "wifi", effectiveType: "4g", downlink: 18.4, rtt: 50 }
    });
    assert.equal(presentApi.connectionApiSupported, true);
    assert.equal(presentApi.connectionType, "WIFI");
    assert.equal(presentApi.effectiveConnectionType, "4G");
    assert.equal(presentApi.downlinkMbps, 18.4);
    assert.equal(presentApi.rttMs, 50);
});

test("collectBatterySnapshot handles unsupported Battery API on iOS Safari and supported Battery API", async () => {
    const unsupported = await collectBatterySnapshot({ userAgent: "Safari" });
    assert.equal(unsupported.batteryApiSupported, false);
    assert.equal(unsupported.batteryLevel, null);
    assert.equal(unsupported.charging, null);
    assert.match(unsupported.batteryReason, /unsupported/i);

    const supported = await collectBatterySnapshot({
        getBattery: async () => ({ level: 0.74, charging: true })
    });
    assert.equal(supported.batteryApiSupported, true);
    assert.equal(supported.batteryLevel, 74);
    assert.equal(supported.charging, true);
    assert.equal(supported.batteryReason, null);
});

test("buildPhoneTelemetryPayload includes browser/screen diagnostics and keeps OS-restricted metrics null", () => {
    const payload = buildPhoneTelemetryPayload({
        deviceId: "IPHONE-1001",
        deviceName: "Student iPhone",
        osVersion: "iOS 18.2",
        backendLatencyMs: 12.34,
        nav: {
            onLine: true,
            language: "en-US",
            languages: ["en-US", "en"],
            maxTouchPoints: 5,
            userAgent: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) Version/18.2 Safari/604.1"
        },
        win: { innerWidth: 393, innerHeight: 659, devicePixelRatio: 3 },
        scr: { width: 393, height: 852, availWidth: 393, availHeight: 852, orientation: { type: "portrait-primary" } },
        doc: { visibilityState: "visible" },
        sessionUptimeSeconds: 25,
        successfulRequests: 3,
        failedRequests: 0,
        lastSuccessfulHeartbeat: "2026-12-10T03:30:00.000Z",
        now: new Date("2026-12-10T03:30:00.000Z")
    });

    assert.equal(payload.platform, "IOS");
    assert.equal(payload.deviceType, "PHONE");
    assert.equal(payload.networkInterface, "SAFARI_WEB");
    assert.equal(payload.browserName, "Safari");
    assert.equal(payload.browserVersion, "18.2");
    assert.equal(payload.screenWidth, 393);
    assert.equal(payload.viewportHeight, 659);
    assert.equal(payload.devicePixelRatio, 3);
    assert.equal(payload.maxTouchPoints, 5);
    assert.equal(payload.pageVisible, true);
    assert.equal(payload.browserOnline, true);
    assert.equal(payload.sessionUptimeSeconds, 25);
    assert.equal(payload.successfulRequests, 3);
    assert.equal(payload.connectionType, "UNKNOWN");
    assert.equal(payload.connectionApiSupported, false);
    assert.equal(payload.cpuUsage, null);
    assert.equal(payload.memoryUsage, null);
    assert.equal(payload.networkBandwidth, null);
    assert.equal(payload.uploadBandwidthMbps, null);
    assert.equal(payload.downloadBandwidthMbps, null);
    assert.equal(payload.packetLoss, null);
    assert.equal(payload.batteryLevel, null);
    assert.equal(payload.charging, null);
    assert.equal(payload.backendLatencyMs, 12.3);
});

test("controller handles visibility, online/offline events, duplicate-timer avoidance, and disconnect cleanup", async () => {
    const calls = [];
    const activeTimers = new Map();
    let nextTimerId = 1;
    let wakeReleased = false;

    const navMock = {
        onLine: true,
        userAgent: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) Version/18.2 Safari/604.1",
        language: "en-US",
        maxTouchPoints: 5,
        wakeLock: {
            request: async () => ({
                release: async () => {
                    wakeReleased = true;
                },
                addEventListener: () => {}
            })
        }
    };
    const docMock = { visibilityState: "visible" };

    const fakeFetch = async (url, init) => {
        calls.push({ url, method: init.method, headers: init.headers, body: JSON.parse(init.body) });
        return {
            ok: true,
            status: 200,
            json: async () => ({ ipAddress: "192.168.1.41" })
        };
    };

    const controller = createMobileController({
        baseUrl: "http://192.168.1.3:8081",
        deviceId: "IPHONE-999111",
        initialDeviceName: "iPhone (Safari)",
        fetchImpl: fakeFetch,
        navigatorRef: navMock,
        windowRef: { innerWidth: 393, innerHeight: 659, devicePixelRatio: 3 },
        screenRef: { width: 393, height: 852, availWidth: 393, availHeight: 852 },
        documentRef: docMock,
        setIntervalImpl: (fn) => {
            const id = nextTimerId++;
            activeTimers.set(id, fn);
            return id;
        },
        clearIntervalImpl: (id) => {
            activeTimers.delete(id);
        }
    });

    assert.equal(controller.getState().status, "DISCONNECTED");
    assert.equal(calls.length, 0);

    await controller.connect({ deviceName: "Demo iPhone", token: "demo-token" });
    assert.equal(controller.getState().status, "CONNECTED");
    assert.equal(controller.getState().sentCount, 1);
    assert.equal(controller.getState().clientIp, "192.168.1.41");
    assert.equal(activeTimers.size, 1);
    assert.equal(calls.filter((c) => c.url.endsWith("/register")).length, 1);

    // Enable optional Wake Lock
    assert.equal(await controller.setWakeLockEnabled(true), true);
    assert.equal(controller.getState().wakeLockActive, true);

    // Offline event updates status to RECONNECTING; Online event recovers immediately without duplicate register/timers
    await controller.handleNetworkStatusChange(false);
    assert.equal(controller.getState().status, "RECONNECTING");
    assert.equal(controller.getState().browserOnline, false);

    navMock.onLine = true;
    await controller.handleNetworkStatusChange(true);
    assert.equal(controller.getState().status, "CONNECTED");
    assert.equal(controller.getState().sentCount, 2);
    assert.equal(activeTimers.size, 1);
    assert.equal(calls.filter((c) => c.url.endsWith("/register")).length, 1);

    // Visibility hidden pauses timer and sends backgrounded state
    docMock.visibilityState = "hidden";
    await controller.handleVisibilityOrResume(false);
    assert.equal(controller.getState().status, "BACKGROUNDED");
    assert.equal(activeTimers.size, 0);
    assert.equal(calls.at(-1).body.pageVisible, false);

    // Visibility visible resumes immediately and restores single timer
    docMock.visibilityState = "visible";
    await controller.handleVisibilityOrResume(true);
    assert.equal(controller.getState().status, "CONNECTED");
    assert.equal(activeTimers.size, 1);
    assert.equal(calls.at(-1).body.pageVisible, true);

    // DISCONNECT cleans up timer, releases wake lock, and notifies /disconnect
    await controller.disconnect();
    assert.equal(activeTimers.size, 0);
    assert.equal(wakeReleased, true);
    assert.equal(controller.getState().status, "DISCONNECTED");
    assert.equal(calls.at(-1).url, "http://192.168.1.3:8081/api/devices/IPHONE-999111/disconnect");
});

test("controller handles refused Wake Lock gracefully without claiming it is active", async () => {
    const controller = createMobileController({
        baseUrl: "http://192.168.1.3:8081",
        deviceId: "IPHONE-WL",
        initialDeviceName: "iPhone",
        navigatorRef: {
            onLine: true,
            wakeLock: {
                request: async () => {
                    throw new Error("Wake Lock requires secure HTTPS context");
                }
            }
        }
    });

    const acquired = await controller.setWakeLockEnabled(true);
    assert.equal(acquired, false);
    assert.equal(controller.getState().wakeLockActive, false);
    assert.match(controller.getState().wakeLockError, /HTTPS/i);
});

test("resolveOrCreatePersistentDeviceId preserves ID across refreshes and uses documented fallback when localStorage is unavailable", () => {
    const createMemoryStorage = () => {
        const map = new Map();
        return {
            getItem: (k) => (map.has(k) ? map.get(k) : null),
            setItem: (k, v) => { map.set(k, String(v)); }
        };
    };

    const ls = createMemoryStorage();
    const ss = createMemoryStorage();
    let cookieJar = "";
    let winName = "";

    const firstLoad = resolveOrCreatePersistentDeviceId({
        localStorageRef: ls,
        sessionStorageRef: ss,
        cookieGetter: () => cookieJar,
        cookieSetter: (str) => { cookieJar = str.split(";")[0]; },
        windowNameGetter: () => winName,
        windowNameSetter: (v) => { winName = v; },
        randomFn: () => 0.42
    });
    assert.equal(firstLoad.deviceId, "IPHONE-478000");
    assert.equal(firstLoad.localStorageAvailable, true);
    assert.equal(firstLoad.persistenceWarning, null);

    // Simulate page refresh / future QR scan loading the same origin
    const refreshLoad = resolveOrCreatePersistentDeviceId({
        localStorageRef: ls,
        sessionStorageRef: createMemoryStorage(),
        cookieGetter: () => "",
        cookieSetter: () => {},
        windowNameGetter: () => "",
        windowNameSetter: () => {},
        randomFn: () => 0.99
    });
    assert.equal(refreshLoad.deviceId, "IPHONE-478000");
    assert.equal(refreshLoad.source, "localStorage");

    // Simulate Private Browsing / blocked localStorage with sessionStorage fallback
    const blockedLs = {
        getItem: () => { throw new Error("SecurityError"); },
        setItem: () => { throw new Error("QuotaExceededError"); }
    };
    const fallbackFirst = resolveOrCreatePersistentDeviceId({
        localStorageRef: blockedLs,
        sessionStorageRef: ss,
        cookieGetter: () => "",
        cookieSetter: () => { throw new Error("Blocked"); },
        windowNameGetter: () => "",
        windowNameSetter: () => {},
        randomFn: () => 0.12
    });
    assert.equal(fallbackFirst.deviceId, "IPHONE-478000"); // Recovered from sessionStorage
    assert.equal(fallbackFirst.source, "sessionStorage");
    assert.equal(fallbackFirst.localStorageAvailable, false);
    assert.match(fallbackFirst.persistenceWarning, /localStorage is blocked or unavailable/i);
});

test("repeated CONNECT, DISCONNECT, and reconnect reuse the exact same deviceId without regenerating", async () => {
    const sentPayloads = [];
    const controller = createMobileController({
        baseUrl: "http://192.168.1.3:8081",
        deviceId: "IPHONE-275096",
        initialDeviceName: "My iPhone",
        fetchImpl: async (url, init) => {
            const body = init?.body ? JSON.parse(init.body) : null;
            sentPayloads.push({ url, body });
            if (url.endsWith("/register")) {
                return { ok: true, status: 200, text: async () => JSON.stringify({ ipAddress: "192.168.1.8" }) };
            }
            if (url.endsWith("/disconnect")) {
                return { ok: true, status: 200, text: async () => JSON.stringify({ connected: false }) };
            }
            return { ok: true, status: 200, text: async () => JSON.stringify({ deviceId: "IPHONE-275096" }) };
        },
        setIntervalFn: () => 1,
        clearIntervalFn: () => {}
    });

    await controller.connect({ deviceName: "My iPhone", token: "tok" });
    assert.equal(controller.getState().deviceId, "IPHONE-275096");
    await controller.disconnect();
    assert.equal(controller.getState().deviceId, "IPHONE-275096");
    await controller.connect({ deviceName: "My iPhone", token: "tok" });
    assert.equal(controller.getState().deviceId, "IPHONE-275096");

    const registerIds = sentPayloads
        .filter((p) => p.url.endsWith("/register"))
        .map((p) => p.body.deviceId);
    assert.deepEqual(registerIds, ["IPHONE-275096", "IPHONE-275096"]);
    await controller.disconnect();
});

test("detectDeviceProfile identifies iPhone, iPad (including desktop-mode Safari), Android Phone, Android Tablet, Windows, and macOS browsers", () => {
    const iphone = detectDeviceProfile({
        userAgent: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.2 Mobile/15E148 Safari/604.1",
        maxTouchPoints: 5
    });
    assert.equal(iphone.platform, "IOS");
    assert.equal(iphone.deviceType, "PHONE");
    assert.equal(iphone.defaultDeviceName, "iPhone");
    assert.equal(iphone.idPrefix, "IPHONE");
    assert.equal(iphone.browserName, "Safari");
    assert.equal(iphone.networkInterface, "SAFARI_WEB");

    const ipadClassic = detectDeviceProfile({
        userAgent: "Mozilla/5.0 (iPad; CPU OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1",
        maxTouchPoints: 5
    });
    assert.equal(ipadClassic.platform, "IPADOS");
    assert.equal(ipadClassic.deviceType, "TABLET");
    assert.equal(ipadClassic.defaultDeviceName, "iPad");
    assert.equal(ipadClassic.idPrefix, "IPAD");
    assert.equal(ipadClassic.osVersion, "iPadOS 17.5");
    assert.equal(ipadClassic.browserName, "Safari");

    // Modern iPadOS reports Macintosh UA + multi-touch points > 1
    const ipadDesktopMode = detectDeviceProfile({
        userAgent: "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.2 Safari/605.1.15",
        platform: "MacIntel",
        maxTouchPoints: 5
    });
    assert.equal(ipadDesktopMode.platform, "IPADOS");
    assert.equal(ipadDesktopMode.deviceType, "TABLET");
    assert.equal(ipadDesktopMode.idPrefix, "IPAD");
    assert.equal(ipadDesktopMode.browserName, "Safari");

    const androidPhoneChrome = detectDeviceProfile({
        userAgent: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36",
        maxTouchPoints: 5
    });
    assert.equal(androidPhoneChrome.platform, "ANDROID");
    assert.equal(androidPhoneChrome.deviceType, "PHONE");
    assert.equal(androidPhoneChrome.defaultDeviceName, "Android Phone");
    assert.equal(androidPhoneChrome.idPrefix, "ANDROID-PHONE");
    assert.equal(androidPhoneChrome.osVersion, "Android 14");
    assert.equal(androidPhoneChrome.browserName, "Chrome");
    assert.equal(androidPhoneChrome.browserVersion, "131.0.6778.135");
    assert.equal(androidPhoneChrome.networkInterface, "CHROME_WEB");

    const androidTabletChrome = detectDeviceProfile({
        userAgent: "Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Safari/537.36",
        maxTouchPoints: 5
    });
    assert.equal(androidTabletChrome.platform, "ANDROID");
    assert.equal(androidTabletChrome.deviceType, "TABLET");
    assert.equal(androidTabletChrome.defaultDeviceName, "Android Tablet");
    assert.equal(androidTabletChrome.idPrefix, "ANDROID-TABLET");
    assert.equal(androidTabletChrome.osVersion, "Android 14");
    assert.equal(androidTabletChrome.browserName, "Chrome");
    assert.equal(androidTabletChrome.networkInterface, "CHROME_WEB");

    const windowsEdge = detectDeviceProfile({
        userAgent: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.2903.86",
        maxTouchPoints: 0
    });
    assert.equal(windowsEdge.platform, "WINDOWS");
    assert.equal(windowsEdge.deviceType, "DESKTOP_BROWSER");
    assert.equal(windowsEdge.osVersion, "Windows 10/11");
    assert.equal(windowsEdge.browserName, "Edge");
    assert.equal(windowsEdge.idPrefix, "WINDOWS-BROWSER");
    assert.equal(windowsEdge.networkInterface, "EDGE_WEB");

    const macChrome = detectDeviceProfile({
        userAgent: "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        platform: "MacIntel",
        maxTouchPoints: 0
    });
    assert.equal(macChrome.platform, "MACOS");
    assert.equal(macChrome.deviceType, "DESKTOP_BROWSER");
    assert.equal(macChrome.osVersion, "macOS 10.15.7");
    assert.equal(macChrome.browserName, "Chrome");
    assert.equal(macChrome.idPrefix, "MACOS-BROWSER");

    assert.equal(detectBrowserFromUserAgent("Mozilla/5.0 (Android 14; Mobile; rv:133.0) Gecko/133.0 Firefox/133.0").browserName, "Firefox");
    assert.equal(detectBrowserFromUserAgent("CustomClient/1.0").browserName, "Unknown");
});

test("platform-scoped persistent IDs avoid legacy IPHONE leakage onto Android Tablet and stay independent per device type", async () => {
    const createMemoryStorage = () => {
        const map = new Map();
        return {
            getItem: (k) => (map.has(k) ? map.get(k) : null),
            setItem: (k, v) => { map.set(k, String(v)); }
        };
    };

    // Simulate Android tablet that previously cached a legacy buggy IPHONE-999000 key
    const tabletStorage = createMemoryStorage();
    tabletStorage.setItem("netmonitor.mobile.deviceId", "IPHONE-999000");

    const tabletIdentity = resolveOrCreatePersistentDeviceId({
        idPrefix: "ANDROID-TABLET",
        localStorageRef: tabletStorage,
        sessionStorageRef: createMemoryStorage(),
        cookieGetter: () => "",
        cookieSetter: () => {},
        windowNameGetter: () => "",
        windowNameSetter: () => {},
        randomFn: () => 0.25
    });
    assert.equal(tabletIdentity.deviceId, "ANDROID-TABLET-325000");

    // Independent device types in storage get distinct prefixes & keys
    const ipadIdentity = resolveOrCreatePersistentDeviceId({
        idPrefix: "IPAD",
        localStorageRef: createMemoryStorage(),
        sessionStorageRef: createMemoryStorage(),
        cookieGetter: () => "",
        cookieSetter: () => {},
        windowNameGetter: () => "",
        windowNameSetter: () => {},
        randomFn: () => 0.5
    });
    assert.equal(ipadIdentity.deviceId, "IPAD-550000");
    assert.match(generatePersistentDeviceId("ANDROID-PHONE", () => 0.1), /^ANDROID-PHONE-190000$/);

    // Controller registers Android tablet with ANDROID, TABLET, CHROME_WEB, and user-edited deviceName
    const calls = [];
    const controller = createMobileController({
        baseUrl: "http://192.168.1.3:8081",
        deviceId: tabletIdentity.deviceId,
        initialDeviceName: "Android Tablet",
        navigatorRef: {
            onLine: true,
            maxTouchPoints: 5,
            userAgent: "Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Safari/537.36"
        },
        fetchImpl: async (url, init) => {
            const body = init?.body ? JSON.parse(init.body) : null;
            calls.push({ url, body });
            return { ok: true, status: 200, text: async () => JSON.stringify({ ipAddress: "192.168.1.55" }) };
        },
        setIntervalImpl: () => 1,
        clearIntervalImpl: () => {}
    });

    await controller.connect({ deviceName: "Lab Galaxy Tab", token: "tok" });
    const regReq = calls.find((c) => c.url.endsWith("/register"));
    assert.equal(regReq.body.deviceId, "ANDROID-TABLET-325000");
    assert.equal(regReq.body.deviceName, "Lab Galaxy Tab");
    assert.equal(regReq.body.platform, "ANDROID");
    assert.equal(regReq.body.deviceType, "TABLET");
    assert.equal(regReq.body.networkInterface, "CHROME_WEB");

    const telReq = calls.find((c) => c.url.endsWith("/api/telemetry"));
    assert.equal(telReq.body.platform, "ANDROID");
    assert.equal(telReq.body.deviceType, "TABLET");
    assert.equal(telReq.body.browserName, "Chrome");
    assert.equal(telReq.body.networkInterface, "CHROME_WEB");
    await controller.disconnect();
});

test("detectDeviceProfile and high-entropy hints catch Android tablets even in X11 Desktop Site mode", async () => {
    // 1. Over HTTP, Chrome on Android tablet with "Desktop site" sends X11; Linux x86_64 but retains ARM platform or touch points
    const armDesktopSite = detectDeviceProfile({
        userAgent: "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        platform: "Linux armv8l",
        maxTouchPoints: 5
    }, { scr: { width: 1280, height: 800 } });
    assert.equal(armDesktopSite.platform, "ANDROID");
    assert.equal(armDesktopSite.deviceType, "TABLET");
    assert.equal(armDesktopSite.defaultDeviceName, "Android Tablet");
    assert.equal(armDesktopSite.idPrefix, "ANDROID-TABLET");
    assert.equal(armDesktopSite.browserName, "Chrome");
    assert.equal(armDesktopSite.networkInterface, "CHROME_WEB");

    // 2. Touch Linux X11 with tablet screen size on Chrome OS-reduced UA
    const touchTablet = detectDeviceProfile({
        userAgent: "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        platform: "Linux x86_64",
        maxTouchPoints: 10
    }, { scr: { width: 1200, height: 720 } });
    assert.equal(touchTablet.platform, "ANDROID");
    assert.equal(touchTablet.deviceType, "TABLET");
    assert.equal(touchTablet.idPrefix, "ANDROID-TABLET");

    // 3. Real non-touch Linux desktop stays non-Android
    const linuxDesktop = detectDeviceProfile({
        userAgent: "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        platform: "Linux x86_64",
        maxTouchPoints: 0
    });
    assert.equal(linuxDesktop.platform, "OTHER");
    assert.equal(linuxDesktop.deviceType, "DESKTOP_BROWSER");

    // 4. High-entropy Client Hints over HTTPS resolve exact Android version & model
    const hinted = await detectDeviceProfileWithHints({
        userAgent: "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36",
        platform: "Linux armv8l",
        maxTouchPoints: 5,
        userAgentData: {
            platform: "Android",
            mobile: false,
            getHighEntropyValues: async () => ({
                platform: "Android",
                platformVersion: "14.0.0",
                mobile: false,
                model: "SM-X710"
            })
        }
    });
    assert.equal(hinted.platform, "ANDROID");
    assert.equal(hinted.deviceType, "TABLET");
    assert.equal(hinted.osVersion, "Android 14");
    assert.equal(hinted.deviceModel, "SM-X710");
});

test("Android Battery, Network Info, Hardware hints, HTTPS blocking distinction, live listeners, and controlled speed probe", async () => {
    // Blocked on HTTP vs genuinely unsupported in Safari
    const blockedHttpBat = await collectBatterySnapshot({
        userAgent: "Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36"
    }, { secureContext: false });
    assert.equal(blockedHttpBat.batteryApiSupported, false);
    assert.match(blockedHttpBat.batteryReason, /insecure HTTP/i);

    const safariBat = await collectBatterySnapshot({
        userAgent: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) Version/18.2 Mobile/15E148 Safari/604.1"
    }, { secureContext: true });
    assert.match(safariBat.batteryReason, /unsupported in Safari/i);

    // Rich Battery + Network + Hardware hints + live change events on Android Chrome (HTTPS)
    const batteryListeners = new Map();
    const connListeners = new Map();
    let batState = { level: 0.82, charging: false, chargingTime: Infinity, dischargingTime: 7200 };
    const connMock = {
        type: "wifi",
        effectiveType: "4g",
        downlink: 42.5,
        downlinkMax: 150.0,
        rtt: 25,
        saveData: false,
        addEventListener: (evt, fn) => connListeners.set(evt, fn),
        removeEventListener: (evt) => connListeners.delete(evt)
    };
    const navMock = {
        onLine: true,
        maxTouchPoints: 5,
        deviceMemory: 8,
        hardwareConcurrency: 8,
        userAgent: "Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36",
        connection: connMock,
        getBattery: async () => ({
            ...batState,
            addEventListener: (evt, fn) => batteryListeners.set(evt, fn),
            removeEventListener: (evt) => batteryListeners.delete(evt)
        })
    };

    const telemetryPosts = [];
    let tMs = 1000;
    const controller = createMobileController({
        baseUrl: "https://192.168.1.3:8443",
        deviceId: "ANDROID-TABLET-881122",
        initialDeviceName: "Android Tablet",
        navigatorRef: navMock,
        windowRef: { isSecureContext: true, innerWidth: 1200, innerHeight: 720, devicePixelRatio: 2 },
        nowPerf: () => { tMs += 20; return tMs; },
        fetchImpl: async (url, init) => {
            if (url.includes("/api/network-test/download")) {
                return { ok: true, status: 200, arrayBuffer: async () => new ArrayBuffer(262144) };
            }
            if (url.includes("/api/network-test/upload")) {
                return { ok: true, status: 200, json: async () => ({ receivedBytes: 131072 }) };
            }
            const body = init?.body ? JSON.parse(init.body) : null;
            telemetryPosts.push({ url, body });
            return { ok: true, status: 200, text: async () => JSON.stringify({ ipAddress: "192.168.1.55" }) };
        },
        setIntervalImpl: () => 1,
        clearIntervalImpl: () => {}
    });

    await controller.refreshLocalCapabilities();
    assert.equal(controller.getState().secureContext, true);
    assert.equal(controller.getState().batteryInfo.batteryLevel, 82);
    assert.equal(controller.getState().batteryInfo.batteryDischargingTimeSeconds, 7200);
    assert.equal(controller.getState().networkInfo.downlinkMaxMbps, 150);
    assert.equal(controller.getState().networkInfo.saveData, false);

    await controller.connect({ deviceName: "Galaxy Tab", token: "tok" });
    const firstPost = telemetryPosts.find((p) => p.url.endsWith("/api/telemetry")).body;
    assert.equal(firstPost.deviceMemoryGb, 8);
    assert.equal(firstPost.hardwareConcurrency, 8);
    assert.equal(firstPost.downlinkMaxMbps, 150);
    assert.equal(firstPost.saveData, false);
    assert.equal(firstPost.batteryLevel, 82);
    assert.equal(firstPost.batteryDischargingTimeSeconds, 7200);
    assert.equal(firstPost.cpuUsage, null);
    assert.equal(firstPost.memoryUsage, null);
    assert.equal(firstPost.uploadBandwidthMbps, null);
    assert.equal(firstPost.downloadBandwidthMbps, null);

    // Controlled speed test sets probeDownloadMbps & probeUploadMbps without touching host traffic fields
    const probeRes = await controller.runBandwidthProbe();
    assert.ok(probeRes.probeDownloadMbps > 0);
    assert.ok(probeRes.probeUploadMbps > 0);
    const afterProbe = telemetryPosts.at(-1).body;
    assert.equal(afterProbe.probeDownloadMbps, probeRes.probeDownloadMbps);
    assert.equal(afterProbe.probeUploadMbps, probeRes.probeUploadMbps);
    assert.equal(afterProbe.downloadBandwidthMbps, null);

    // Battery & connection change listeners registered and detach cleanly on disconnect
    assert.ok(batteryListeners.has("levelchange"));
    assert.ok(connListeners.has("change"));
    await controller.disconnect();
    assert.equal(batteryListeners.size, 0);
    assert.equal(connListeners.size, 0);

    // Direct speed probe helper rejects missing token
    await assert.rejects(() => runControlledSpeedProbe({ baseUrl: "http://192.168.1.3:8081", token: "" }), /Connect/);
});
