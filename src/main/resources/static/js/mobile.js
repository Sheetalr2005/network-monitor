const POLL_INTERVAL_MS = 10000;
const REQUEST_TIMEOUT_MS = 5000;
const DEVICE_ID_STORAGE_KEY = "netmonitor.mobile.deviceId";
const DEVICE_NAME_STORAGE_KEY = "netmonitor.mobile.deviceName";
const TOKEN_SESSION_KEY = "netmonitor.mobile.pairingToken";

/**
 * Extracts a pairing token from a URL hash fragment such as `#token=abc123`.
 */
export function extractTokenFromHash(hash) {
    if (typeof hash !== "string" || hash.trim() === "") {
        return "";
    }
    const cleaned = hash.startsWith("#") ? hash.slice(1) : hash;
    const params = new URLSearchParams(cleaned);
    const token = params.get("token");
    return token ? token.trim() : "";
}

/**
 * Detects browser family and version cleanly without treating Android Chrome/WebViews as Safari.
 */
export function detectBrowserFromUserAgent(userAgent = "") {
    const ua = String(userAgent || "");

    const edgios = ua.match(/EdgiOS\/([\d.]+)/i);
    const edga = ua.match(/EdgA\/([\d.]+)/i);
    const edg = ua.match(/\bEdg(?:e)?\/([\d.]+)/i);
    const fxios = ua.match(/FxiOS\/([\d.]+)/i);
    const firefox = ua.match(/Firefox\/([\d.]+)/i);
    const crios = ua.match(/CriOS\/([\d.]+)/i);
    const chrome = ua.match(/(?:Chrome|Chromium)\/([\d.]+)/i);
    const safariVersion = ua.match(/Version\/([\d.]+).*Safari/i);
    const opera = ua.match(/(?:OPR|Opera)\/([\d.]+)/i);

    if (edgios) {
        return { browserName: "Edge", browserVersion: edgios[1] };
    }
    if (edga) {
        return { browserName: "Edge", browserVersion: edga[1] };
    }
    if (edg) {
        return { browserName: "Edge", browserVersion: edg[1] };
    }
    if (fxios) {
        return { browserName: "Firefox", browserVersion: fxios[1] };
    }
    if (firefox) {
        return { browserName: "Firefox", browserVersion: firefox[1] };
    }
    if (crios) {
        return { browserName: "Chrome", browserVersion: crios[1] };
    }
    if (opera) {
        return { browserName: "Unknown", browserVersion: opera[1] };
    }
    if (chrome) {
        return { browserName: "Chrome", browserVersion: chrome[1] };
    }
    if (safariVersion && !/Android/i.test(ua)) {
        return { browserName: "Safari", browserVersion: safariVersion[1] };
    }
    if (/Safari(?:\/|$)/i.test(ua) && !/Android|Chrome|CriOS|FxiOS|Edg|EdgA|EdgiOS|Firefox/i.test(ua)) {
        return { browserName: "Safari", browserVersion: null };
    }
    return { browserName: "Unknown", browserVersion: null };
}

export function networkInterfaceForBrowser(browserName) {
    switch (browserName) {
        case "Safari":
            return "SAFARI_WEB";
        case "Chrome":
            return "CHROME_WEB";
        case "Firefox":
            return "FIREFOX_WEB";
        case "Edge":
            return "EDGE_WEB";
        default:
            return "BROWSER_WEB";
    }
}

export function resolveIsSecureContext(
    win = typeof window !== "undefined" ? window : {},
    loc = typeof location !== "undefined" ? location : null
) {
    if (typeof win?.isSecureContext === "boolean") {
        return win.isSecureContext;
    }
    const protocol = String(loc?.protocol || "").toLowerCase();
    const host = String(loc?.hostname || "").toLowerCase();
    if (protocol === "https:") {
        return true;
    }
    return host === "localhost" || host === "127.0.0.1" || host === "[::1]";
}

/**
 * Detects platform, deviceType, default name, ID prefix, OS version, and browser info
 * from User-Agent, screen dimensions, touch hardware, and UA Client Hints.
 * Handles Android tablets in both mobile UA mode and Chrome auto "Desktop site" (X11; Linux) mode.
 */
export function detectDeviceProfile(navOrUa = "", { scr = null, win = null } = {}) {
    const nav = typeof navOrUa === "string" ? { userAgent: navOrUa } : (navOrUa || {});
    const ua = String(nav?.userAgent || "");
    const navPlatform = String(nav?.platform || "");
    const maxTouchPoints = typeof nav?.maxTouchPoints === "number" && Number.isFinite(nav.maxTouchPoints)
        ? nav.maxTouchPoints
        : 0;
    const uaData = nav?.userAgentData && typeof nav.userAgentData === "object" ? nav.userAgentData : null;
    const uaDataPlatform = String(uaData?.platform || "").toLowerCase();
    const screenObj = scr || (typeof screen !== "undefined" ? screen : null);
    const windowObj = win || (typeof window !== "undefined" ? window : null);
    const screenW = toNonNegInt(screenObj?.width) || toNonNegInt(windowObj?.innerWidth) || 0;
    const screenH = toNonNegInt(screenObj?.height) || toNonNegInt(windowObj?.innerHeight) || 0;
    const minScreenDim = screenW > 0 && screenH > 0 ? Math.min(screenW, screenH) : 0;

    const { browserName, browserVersion } = detectBrowserFromUserAgent(ua);
    const networkInterface = networkInterfaceForBrowser(browserName);

    let platform = "OTHER";
    let deviceType = "DESKTOP_BROWSER";
    let defaultDeviceName = "Browser Device";
    let idPrefix = "BROWSER";
    let osVersion = "Unknown OS";

    const isIpadDesktopMode = (/Macintosh/i.test(ua) || /MacIntel/i.test(navPlatform)) && maxTouchPoints > 1;
    const isIpad = /iPad/i.test(ua) || isIpadDesktopMode;
    const isIphone = !isIpad && /iPhone|iPod/i.test(ua);
    const isArmLinuxTouchAndroid = (/Linux/i.test(ua) || /^Linux/i.test(navPlatform))
        && !/CrOS|Windows|Macintosh/i.test(ua)
        && (/\b(?:arm|armv7|armv8|aarch64)\b/i.test(navPlatform) || maxTouchPoints > 1);
    const isAndroid = /Android|Adr[\s/]|Dalvik|XiaoMi|MiuiBrowser|SamsungBrowser|HeyTapBrowser|VivoBrowser|SM-X|SM-T|Pixel Tablet/i.test(ua)
        || uaDataPlatform === "android"
        || isArmLinuxTouchAndroid;

    if (isIpad) {
        platform = "IPADOS";
        deviceType = "TABLET";
        defaultDeviceName = "iPad";
        idPrefix = "IPAD";
        const ipadOsMatch = ua.match(/CPU\s+(?:iPhone\s+)?OS\s+(\d+(?:[._]\d+)*)/i);
        osVersion = ipadOsMatch ? `iPadOS ${ipadOsMatch[1].replace(/_/g, ".")}` : "iPadOS";
    } else if (isIphone) {
        platform = "IOS";
        deviceType = "PHONE";
        defaultDeviceName = "iPhone";
        idPrefix = "IPHONE";
        const iosMatch = ua.match(/OS (\d+(?:[._]\d+)*)/i);
        osVersion = iosMatch ? `iOS ${iosMatch[1].replace(/_/g, ".")}` : "iOS";
    } else if (isAndroid) {
        platform = "ANDROID";
        const isDesktopSiteMode = /X11;\s*Linux/i.test(ua) && !/Android/i.test(ua);
        const explicitTabletToken = /Tablet|SM-T|SM-X|Pixel Tablet|\bPad\b|\bTab\b|Lenovo/i.test(ua);
        const explicitMobileToken = /Mobile|Mobi/i.test(ua);
        const isTabletHint = uaData?.mobile === false
            || explicitTabletToken
            || isDesktopSiteMode
            || (!explicitMobileToken && !/Phone/i.test(ua))
            || (minScreenDim >= 600);

        if (isTabletHint) {
            deviceType = "TABLET";
            defaultDeviceName = "Android Tablet";
            idPrefix = "ANDROID-TABLET";
        } else {
            deviceType = "PHONE";
            defaultDeviceName = "Android Phone";
            idPrefix = "ANDROID-PHONE";
        }

        const hintVersion = typeof nav?.highEntropyPlatformVersion === "string" && nav.highEntropyPlatformVersion.trim()
            ? nav.highEntropyPlatformVersion.trim().split(".")[0]
            : null;
        const androidMatch = ua.match(/Android\s+(\d+(?:\.\d+)*)/i);
        if (hintVersion) {
            osVersion = `Android ${hintVersion}`;
        } else if (androidMatch) {
            osVersion = `Android ${androidMatch[1]}`;
        } else if (isDesktopSiteMode) {
            osVersion = "Android (Desktop Site UA)";
        } else {
            osVersion = "Android";
        }
    } else if (/Windows/i.test(ua) || uaDataPlatform === "windows") {
        platform = "WINDOWS";
        deviceType = "DESKTOP_BROWSER";
        defaultDeviceName = "Windows Browser";
        idPrefix = "WINDOWS-BROWSER";
        if (/Windows NT 10\.0/i.test(ua)) {
            osVersion = "Windows 10/11";
        } else if (/Windows NT 6\.3/i.test(ua)) {
            osVersion = "Windows 8.1";
        } else if (/Windows NT 6\.1/i.test(ua)) {
            osVersion = "Windows 7";
        } else {
            osVersion = "Windows";
        }
    } else if (/Macintosh|Mac OS X/i.test(ua) || uaDataPlatform === "macos") {
        platform = "MACOS";
        deviceType = "DESKTOP_BROWSER";
        defaultDeviceName = "macOS Browser";
        idPrefix = "MACOS-BROWSER";
        const macMatch = ua.match(/Mac OS X\s+(\d+(?:[._]\d+)*)/i);
        osVersion = macMatch ? `macOS ${macMatch[1].replace(/_/g, ".")}` : "macOS";
    } else if (/CrOS/i.test(ua)) {
        osVersion = "ChromeOS";
    } else if (/Linux/i.test(ua)) {
        osVersion = "Linux";
    }

    const osSummary = browserVersion
        ? `${osVersion} (${browserName} ${browserVersion})`
        : `${osVersion} (${browserName})`;

    return {
        platform,
        deviceType,
        defaultDeviceName,
        idPrefix,
        osVersion,
        browserName,
        browserVersion,
        networkInterface,
        osSummary,
        deviceModel: typeof nav?.highEntropyModel === "string" && nav.highEntropyModel.trim()
            ? nav.highEntropyModel.trim()
            : null
    };
}

/**
 * Enriches detection with Chrome High-Entropy User-Agent Client Hints when running in a Secure Context.
 */
export async function detectDeviceProfileWithHints(nav = {}, { scr = null, win = null } = {}) {
    if (!nav || typeof nav !== "object" || !nav.userAgentData || typeof nav.userAgentData.getHighEntropyValues !== "function") {
        return detectDeviceProfile(nav, { scr, win });
    }
    try {
        const hints = await nav.userAgentData.getHighEntropyValues([
            "platform",
            "platformVersion",
            "mobile",
            "model"
        ]);
        const enrichedNav = {
            userAgent: nav.userAgent,
            platform: nav.platform,
            maxTouchPoints: nav.maxTouchPoints,
            userAgentData: {
                platform: hints?.platform || nav.userAgentData.platform,
                mobile: typeof hints?.mobile === "boolean" ? hints.mobile : nav.userAgentData.mobile
            },
            highEntropyPlatformVersion: hints?.platformVersion || "",
            highEntropyModel: hints?.model || ""
        };
        return detectDeviceProfile(enrichedNav, { scr, win });
    } catch {
        return detectDeviceProfile(nav, { scr, win });
    }
}

/**
 * Parses OS version, browser name, and browser version from a User-Agent string (or navigator object).
 */
export function parseBrowserDetails(userAgentOrNav = "") {
    return detectDeviceProfile(userAgentOrNav);
}

export function parseBrowserOsSummary(userAgentOrNav = "") {
    return detectDeviceProfile(userAgentOrNav).osSummary;
}

export function defaultDeviceNameForUa(userAgentOrNav = "") {
    return detectDeviceProfile(userAgentOrNav).defaultDeviceName;
}

export const DEVICE_ID_COOKIE_NAME = "netmonitor_device_id";
const DEVICE_ID_PATTERN = /^[A-Za-z0-9._-]{3,64}$/;

export function normalizeStoredDeviceId(value) {
    if (typeof value !== "string") {
        return "";
    }
    const trimmed = value.trim();
    return DEVICE_ID_PATTERN.test(trimmed) ? trimmed : "";
}

function readCookieValue(cookieString, name) {
    if (typeof cookieString !== "string" || !cookieString) {
        return "";
    }
    const prefix = `${name}=`;
    const parts = cookieString.split(";");
    for (const part of parts) {
        const trimmed = part.trim();
        if (trimmed.startsWith(prefix)) {
            try {
                return decodeURIComponent(trimmed.slice(prefix.length));
            } catch {
                return trimmed.slice(prefix.length);
            }
        }
    }
    return "";
}

function readWindowNameDeviceId(windowNameValue) {
    if (typeof windowNameValue !== "string") {
        return "";
    }
    const prefix = "netmonitor_device_id:";
    if (!windowNameValue.startsWith(prefix)) {
        return "";
    }
    return normalizeStoredDeviceId(windowNameValue.slice(prefix.length));
}

export function generatePersistentDeviceId(prefixOrRandom = "IPHONE", maybeRandomFn = Math.random) {
    let prefix = "IPHONE";
    let randomFn = Math.random;
    if (typeof prefixOrRandom === "function") {
        randomFn = prefixOrRandom;
    } else if (typeof prefixOrRandom === "string" && prefixOrRandom.trim() !== "") {
        prefix = prefixOrRandom.trim().toUpperCase();
        if (typeof maybeRandomFn === "function") {
            randomFn = maybeRandomFn;
        }
    }
    const num = Math.floor(100000 + randomFn() * 900000);
    return `${prefix}-${num}`;
}

/**
 * Resolves a stable browser-installation Device ID across localStorage, cookie,
 * sessionStorage, and window.name fallbacks so refreshes, reconnects, and QR scans
 * reuse the exact same ID instead of creating duplicate dashboard devices.
 */
export function resolveOrCreatePersistentDeviceId({
    idPrefix: rawIdPrefix = "IPHONE",
    localStorageRef = typeof localStorage !== "undefined" ? localStorage : null,
    sessionStorageRef = typeof sessionStorage !== "undefined" ? sessionStorage : null,
    cookieGetter = typeof document !== "undefined" ? () => document.cookie : () => "",
    cookieSetter = typeof document !== "undefined"
        ? (cookieStr) => { document.cookie = cookieStr; }
        : null,
    windowNameGetter = typeof window !== "undefined" ? () => window.name : () => "",
    windowNameSetter = typeof window !== "undefined"
        ? (value) => { window.name = value; }
        : null,
    randomFn = Math.random
} = {}) {
    const prefixRegex = /^[A-Za-z0-9_-]+$/;
    const idPrefix = typeof rawIdPrefix === "string" && prefixRegex.test(rawIdPrefix.trim())
        ? rawIdPrefix.trim().toUpperCase()
        : "IPHONE";
    const expectedPrefix = `${idPrefix}-`;
    const scopedStorageKey = `${DEVICE_ID_STORAGE_KEY}.${idPrefix}`;
    const scopedCookieName = `${DEVICE_ID_COOKIE_NAME}_${idPrefix.toLowerCase().replace(/[^a-z0-9]/g, "_")}`;
    const scopedWindowPrefix = `netmonitor_device_id_${idPrefix}:`;

    const matchesPrefix = (id) => Boolean(id && id.toUpperCase().startsWith(expectedPrefix));

    let localStorageId = "";
    let localStorageReadable = false;
    try {
        if (localStorageRef && typeof localStorageRef.getItem === "function") {
            const scoped = normalizeStoredDeviceId(localStorageRef.getItem(scopedStorageKey));
            const legacy = normalizeStoredDeviceId(localStorageRef.getItem(DEVICE_ID_STORAGE_KEY));
            localStorageId = matchesPrefix(scoped) ? scoped : (matchesPrefix(legacy) ? legacy : "");
            localStorageReadable = true;
        }
    } catch {
        localStorageReadable = false;
    }

    let cookieId = "";
    try {
        const rawCookie = cookieGetter();
        const scoped = normalizeStoredDeviceId(readCookieValue(rawCookie, scopedCookieName));
        const legacy = normalizeStoredDeviceId(readCookieValue(rawCookie, DEVICE_ID_COOKIE_NAME));
        cookieId = matchesPrefix(scoped) ? scoped : (matchesPrefix(legacy) ? legacy : "");
    } catch {
        cookieId = "";
    }

    let sessionStorageId = "";
    try {
        if (sessionStorageRef && typeof sessionStorageRef.getItem === "function") {
            const scoped = normalizeStoredDeviceId(sessionStorageRef.getItem(scopedStorageKey));
            const legacy = normalizeStoredDeviceId(sessionStorageRef.getItem(DEVICE_ID_STORAGE_KEY));
            sessionStorageId = matchesPrefix(scoped) ? scoped : (matchesPrefix(legacy) ? legacy : "");
        }
    } catch {
        sessionStorageId = "";
    }

    let windowNameId = "";
    try {
        const wName = windowNameGetter();
        if (typeof wName === "string" && wName.startsWith(scopedWindowPrefix)) {
            const candidate = normalizeStoredDeviceId(wName.slice(scopedWindowPrefix.length));
            if (matchesPrefix(candidate)) {
                windowNameId = candidate;
            }
        } else {
            const legacy = readWindowNameDeviceId(wName);
            if (matchesPrefix(legacy)) {
                windowNameId = legacy;
            }
        }
    } catch {
        windowNameId = "";
    }

    let source = "generated";
    let deviceId = "";
    if (localStorageId) {
        deviceId = localStorageId;
        source = "localStorage";
    } else if (cookieId) {
        deviceId = cookieId;
        source = "cookie";
    } else if (sessionStorageId) {
        deviceId = sessionStorageId;
        source = "sessionStorage";
    } else if (windowNameId) {
        deviceId = windowNameId;
        source = "windowName";
    } else {
        deviceId = generatePersistentDeviceId(idPrefix, randomFn);
        source = "generated";
    }

    let localStorageWritable = false;
    if (localStorageRef && typeof localStorageRef.setItem === "function") {
        try {
            localStorageRef.setItem(scopedStorageKey, deviceId);
            if (idPrefix === "IPHONE") {
                localStorageRef.setItem(DEVICE_ID_STORAGE_KEY, deviceId);
            }
            const verified = normalizeStoredDeviceId(localStorageRef.getItem(scopedStorageKey));
            localStorageWritable = verified === deviceId || localStorageReadable;
        } catch {
            localStorageWritable = false;
        }
    }

    let sessionStorageWritable = false;
    if (sessionStorageRef && typeof sessionStorageRef.setItem === "function") {
        try {
            sessionStorageRef.setItem(scopedStorageKey, deviceId);
            sessionStorageWritable = true;
        } catch {
            sessionStorageWritable = false;
        }
    }

    let cookieWritable = false;
    if (typeof cookieSetter === "function") {
        try {
            cookieSetter(`${scopedCookieName}=${encodeURIComponent(deviceId)}; path=/; max-age=31536000; SameSite=Lax`);
            cookieWritable = true;
        } catch {
            cookieWritable = false;
        }
    }

    if (typeof windowNameSetter === "function") {
        try {
            windowNameSetter(`${scopedWindowPrefix}${deviceId}`);
        } catch {
            // Ignore window.name assignment restrictions
        }
    }

    const persistenceWarning = localStorageWritable
        ? null
        : (cookieWritable || sessionStorageWritable
            ? "Browser localStorage is blocked or unavailable (e.g. Private Browsing). Using temporary fallback storage — keep this tab open or disable Private Browsing so reconnects keep the same Device ID."
            : "Browser storage is disabled. This tab uses an ephemeral Device ID that resets if the tab is closed.");

    return {
        deviceId,
        source,
        localStorageAvailable: localStorageWritable,
        persistenceWarning
    };
}

/**
 * Feature-detects navigator.connection (Network Information API).
 * Never hardcodes WIFI_OR_CELLULAR and distinguishes insecure-HTTP gating from unsupported browsers.
 */
export function collectNetworkApiSnapshot(nav = {}, { secureContext = resolveIsSecureContext() } = {}) {
    const browserOnline = nav?.onLine !== false;
    const conn = nav?.connection || nav?.mozConnection || nav?.webkitConnection;
    const profile = detectDeviceProfile(nav);

    if (!conn || typeof conn !== "object") {
        const isAppleBrowser = profile.platform === "IOS" || profile.platform === "IPADOS";
        const reason = isAppleBrowser
            ? "Network Information API unsupported in Safari"
            : (!secureContext
                ? "Network Information API unavailable or restricted on HTTP (try HTTPS)"
                : `Network Information API unsupported in ${profile.browserName || "this browser"}`);
        return {
            browserOnline,
            connectionApiSupported: false,
            connectionType: "UNKNOWN",
            effectiveConnectionType: null,
            downlinkMbps: null,
            downlinkMaxMbps: null,
            rttMs: null,
            saveData: null,
            connectionReason: reason,
            networkConnectivity: browserOnline ? "UNKNOWN" : "OFFLINE",
            deviceStatus: browserOnline ? "ONLINE" : "OFFLINE"
        };
    }

    const rawType = typeof conn.type === "string" && conn.type.trim() !== ""
        ? conn.type.trim().toUpperCase()
        : "UNKNOWN";
    const effType = typeof conn.effectiveType === "string" && conn.effectiveType.trim() !== ""
        ? conn.effectiveType.trim().toUpperCase()
        : null;
    const downlink = typeof conn.downlink === "number" && Number.isFinite(conn.downlink) && conn.downlink >= 0
        ? Math.round(conn.downlink * 100) / 100
        : null;
    const downlinkMax = typeof conn.downlinkMax === "number" && Number.isFinite(conn.downlinkMax) && conn.downlinkMax > 0
        ? Math.round(conn.downlinkMax * 100) / 100
        : null;
    const rtt = typeof conn.rtt === "number" && Number.isFinite(conn.rtt) && conn.rtt >= 0
        ? Math.round(conn.rtt * 10) / 10
        : null;
    const saveData = typeof conn.saveData === "boolean" ? conn.saveData : null;

    let label = rawType !== "UNKNOWN" ? rawType : (effType || "UNKNOWN");
    if (rawType !== "UNKNOWN" && effType) {
        label = `${rawType} (${effType})`;
    }

    return {
        browserOnline,
        connectionApiSupported: true,
        connectionType: rawType,
        effectiveConnectionType: effType,
        downlinkMbps: downlink,
        downlinkMaxMbps: downlinkMax,
        rttMs: rtt,
        saveData,
        connectionReason: null,
        networkConnectivity: browserOnline ? label : "OFFLINE",
        deviceStatus: browserOnline ? "ONLINE" : "OFFLINE"
    };
}

/**
 * Feature-detects navigator.getBattery() without estimating or fabricating battery data.
 * Distinguishes insecure-HTTP gating from true browser non-support.
 */
export async function collectBatterySnapshot(nav = {}, { secureContext = resolveIsSecureContext() } = {}) {
    const profile = detectDeviceProfile(nav);
    const isAppleBrowser = profile.platform === "IOS" || profile.platform === "IPADOS" || profile.browserName === "Safari";
    const unsupportedMsg = isAppleBrowser
        ? "Battery Status API unsupported in Safari"
        : (!secureContext
            ? "Blocked on insecure HTTP (open via HTTPS to enable Battery API)"
            : `Battery Status API unsupported in ${profile.browserName || "this browser"}`);
    if (!nav || typeof nav.getBattery !== "function") {
        return {
            batteryApiSupported: false,
            batteryLevel: null,
            charging: null,
            batteryChargingTimeSeconds: null,
            batteryDischargingTimeSeconds: null,
            batteryReason: unsupportedMsg
        };
    }
    try {
        const battery = await nav.getBattery();
        const level = typeof battery?.level === "number" && Number.isFinite(battery.level)
            ? Math.round(Math.max(0, Math.min(1, battery.level)) * 1000) / 10
            : null;
        const charging = typeof battery?.charging === "boolean" ? battery.charging : null;
        const chargingTime = typeof battery?.chargingTime === "number"
            && Number.isFinite(battery.chargingTime)
            && battery.chargingTime >= 0
            ? Math.round(battery.chargingTime)
            : null;
        const dischargingTime = typeof battery?.dischargingTime === "number"
            && Number.isFinite(battery.dischargingTime)
            && battery.dischargingTime >= 0
            ? Math.round(battery.dischargingTime)
            : null;
        return {
            batteryApiSupported: true,
            batteryLevel: level,
            charging,
            batteryChargingTimeSeconds: chargingTime,
            batteryDischargingTimeSeconds: dischargingTime,
            batteryReason: level === null ? "Battery level unavailable from browser" : null
        };
    } catch {
        return {
            batteryApiSupported: false,
            batteryLevel: null,
            charging: null,
            batteryChargingTimeSeconds: null,
            batteryDischargingTimeSeconds: null,
            batteryReason: !secureContext
                ? "Blocked on insecure HTTP (open via HTTPS to enable Battery API)"
                : "Battery Status API blocked or failed"
        };
    }
}

export function collectScreenAndEnvDiagnostics({
    nav = {},
    win = {},
    scr = {},
    doc = {},
    loc = null,
    intlTimezone = null
} = {}) {
    let timezone = intlTimezone;
    if (!timezone) {
        try {
            timezone = Intl.DateTimeFormat().resolvedOptions().timeZone || null;
        } catch {
            timezone = null;
        }
    }

    const ua = typeof nav?.userAgent === "string" ? nav.userAgent.slice(0, 512) : null;
    const details = detectDeviceProfile(nav, { scr, win });
    const secureContext = resolveIsSecureContext(win, loc);
    const language = typeof nav?.language === "string" && nav.language.trim() !== "" ? nav.language.trim() : null;
    const languages = Array.isArray(nav?.languages)
        ? nav.languages.filter((l) => typeof l === "string" && l.trim() !== "").slice(0, 16)
        : (language ? [language] : null);

    const screenWidth = toNonNegInt(scr?.width);
    const screenHeight = toNonNegInt(scr?.height);
    const availableScreenWidth = toNonNegInt(scr?.availWidth);
    const availableScreenHeight = toNonNegInt(scr?.availHeight);
    const viewportWidth = toNonNegInt(win?.innerWidth);
    const viewportHeight = toNonNegInt(win?.innerHeight);
    const devicePixelRatio = typeof win?.devicePixelRatio === "number" && Number.isFinite(win.devicePixelRatio) && win.devicePixelRatio > 0
        ? Math.round(win.devicePixelRatio * 100) / 100
        : null;
    const maxTouchPoints = toNonNegInt(nav?.maxTouchPoints);
    const deviceMemoryGb = typeof nav?.deviceMemory === "number" && Number.isFinite(nav.deviceMemory) && nav.deviceMemory > 0
        ? Math.round(nav.deviceMemory * 100) / 100
        : null;
    const hardwareConcurrency = typeof nav?.hardwareConcurrency === "number"
        && Number.isFinite(nav.hardwareConcurrency)
        && nav.hardwareConcurrency > 0
        ? Math.round(nav.hardwareConcurrency)
        : null;
    const pageVisible = typeof doc?.visibilityState === "string" ? doc.visibilityState !== "hidden" : true;

    let screenOrientation = typeof scr?.orientation?.type === "string" && scr.orientation.type.trim() !== ""
        ? scr.orientation.type.trim()
        : null;
    if (!screenOrientation && viewportWidth !== null && viewportHeight !== null) {
        screenOrientation = viewportHeight >= viewportWidth ? "portrait" : "landscape";
    }

    return {
        ...details,
        secureContext,
        userAgent: ua,
        language,
        languages,
        timezone,
        screenWidth,
        screenHeight,
        availableScreenWidth,
        availableScreenHeight,
        viewportWidth,
        viewportHeight,
        devicePixelRatio,
        screenOrientation,
        maxTouchPoints,
        deviceMemoryGb,
        hardwareConcurrency,
        pageVisible,
        wakeLockSupported: Boolean(nav?.wakeLock && typeof nav.wakeLock.request === "function")
    };
}

/**
 * Runs a lightweight, explicit HTTP transfer benchmark (256 KB download + 128 KB upload)
 * to measure LAN link speed to this backend. Distinct from total system network traffic.
 */
export async function runControlledSpeedProbe({
    baseUrl,
    token,
    fetchImpl = globalThis.fetch,
    nowPerf = () => (typeof performance !== "undefined" ? performance.now() : Date.now()),
    nowDate = () => new Date(),
    downloadBytes = 262144,
    uploadBytes = 131072
} = {}) {
    if (!baseUrl || !token) {
        throw new Error("Connect to the backend first before running a controlled speed test.");
    }
    const cleanBase = String(baseUrl).replace(/\/+$/, "");

    const dlStart = nowPerf();
    const dlRes = await fetchImpl(`${cleanBase}/api/network-test/download?bytes=${downloadBytes}`, {
        method: "GET",
        headers: { "X-Agent-Token": token },
        cache: "no-store"
    });
    if (!dlRes.ok) {
        throw new Error(`Download probe failed (HTTP ${dlRes.status})`);
    }
    const dlBuf = await dlRes.arrayBuffer();
    const dlMs = Math.max(0.5, nowPerf() - dlStart);
    const probeDownloadMbps = Math.round(((dlBuf.byteLength * 8) / (dlMs * 1000)) * 100) / 100;

    const uploadPayload = new Uint8Array(uploadBytes);
    const ulStart = nowPerf();
    const ulRes = await fetchImpl(`${cleanBase}/api/network-test/upload`, {
        method: "POST",
        headers: {
            "Content-Type": "application/octet-stream",
            "X-Agent-Token": token
        },
        body: uploadPayload,
        cache: "no-store"
    });
    if (!ulRes.ok) {
        throw new Error(`Upload probe failed (HTTP ${ulRes.status})`);
    }
    const ulMs = Math.max(0.5, nowPerf() - ulStart);
    const probeUploadMbps = Math.round(((uploadPayload.byteLength * 8) / (ulMs * 1000)) * 100) / 100;

    return {
        probeDownloadMbps,
        probeUploadMbps,
        probeMeasuredAt: nowDate().toISOString(),
        downloadBytes: dlBuf.byteLength,
        uploadBytes: uploadPayload.byteLength
    };
}

function toNonNegInt(value) {
    return typeof value === "number" && Number.isFinite(value) && value >= 0
        ? Math.round(value)
        : null;
}

/**
 * Builds the telemetry payload matching POST /api/telemetry while keeping
 * OS/Safari-restricted metrics strictly null (never fabricated).
 */
export function buildPhoneTelemetryPayload({
    deviceId,
    deviceName,
    osVersion,
    backendLatencyMs = null,
    nav = {},
    win = {},
    scr = {},
    doc = {},
    battery = null,
    probe = null,
    secureContext = resolveIsSecureContext(win),
    sessionUptimeSeconds = 0,
    successfulRequests = 0,
    failedRequests = 0,
    lastSuccessfulHeartbeat = null,
    wakeLockActive = false,
    now = new Date()
}) {
    const net = collectNetworkApiSnapshot(nav, { secureContext });
    const env = collectScreenAndEnvDiagnostics({ nav, win, scr, doc });
    const isAppleBrowser = env.platform === "IOS" || env.platform === "IPADOS" || env.browserName === "Safari";
    const defaultBatReason = isAppleBrowser
        ? "Battery Status API unsupported in Safari"
        : (!secureContext
            ? "Blocked on insecure HTTP (open via HTTPS to enable Battery API)"
            : `Battery Status API unsupported in ${env.browserName || "this browser"}`);
    const bat = battery || {
        batteryApiSupported: false,
        batteryLevel: null,
        charging: null,
        batteryChargingTimeSeconds: null,
        batteryDischargingTimeSeconds: null,
        batteryReason: defaultBatReason
    };

    return {
        deviceId,
        deviceName,
        platform: env.platform,
        deviceType: env.deviceType,
        osVersion: osVersion || env.osSummary,
        networkInterface: env.networkInterface,
        timestamp: now.toISOString(),
        cpuUsage: null,
        memoryUsage: null,
        networkBandwidth: null,
        uploadBandwidthMbps: null,
        downloadBandwidthMbps: null,
        packetLoss: null,
        batteryLevel: bat.batteryLevel,
        charging: bat.charging,
        batteryChargingTimeSeconds: bat.batteryChargingTimeSeconds ?? null,
        batteryDischargingTimeSeconds: bat.batteryDischargingTimeSeconds ?? null,
        networkConnectivity: net.networkConnectivity,
        backendLatencyMs: typeof backendLatencyMs === "number" && Number.isFinite(backendLatencyMs)
            ? Math.round(backendLatencyMs * 10) / 10
            : null,
        deviceStatus: net.deviceStatus,
        browserName: env.browserName,
        browserVersion: env.browserVersion,
        userAgent: env.userAgent,
        language: env.language,
        languages: env.languages,
        timezone: env.timezone,
        screenWidth: env.screenWidth,
        screenHeight: env.screenHeight,
        availableScreenWidth: env.availableScreenWidth,
        availableScreenHeight: env.availableScreenHeight,
        viewportWidth: env.viewportWidth,
        viewportHeight: env.viewportHeight,
        devicePixelRatio: env.devicePixelRatio,
        screenOrientation: env.screenOrientation,
        maxTouchPoints: env.maxTouchPoints,
        pageVisible: env.pageVisible,
        browserOnline: net.browserOnline,
        sessionUptimeSeconds: Math.max(0, Math.floor(sessionUptimeSeconds)),
        successfulRequests: Math.max(0, successfulRequests),
        failedRequests: Math.max(0, failedRequests),
        lastSuccessfulHeartbeat,
        connectionType: net.connectionType,
        effectiveConnectionType: net.effectiveConnectionType,
        downlinkMbps: net.downlinkMbps,
        downlinkMaxMbps: net.downlinkMaxMbps,
        rttMs: net.rttMs,
        saveData: net.saveData,
        connectionReason: net.connectionReason,
        batteryReason: bat.batteryReason,
        connectionApiSupported: net.connectionApiSupported,
        batteryApiSupported: bat.batteryApiSupported,
        wakeLockSupported: env.wakeLockSupported,
        wakeLockActive: Boolean(wakeLockActive),
        secureContext,
        deviceMemoryGb: env.deviceMemoryGb,
        hardwareConcurrency: env.hardwareConcurrency,
        probeDownloadMbps: probe?.probeDownloadMbps ?? null,
        probeUploadMbps: probe?.probeUploadMbps ?? null,
        probeMeasuredAt: probe?.probeMeasuredAt ?? null
    };
}

/**
 * Stateful browser controller managing explicit CONNECT / DISCONNECT lifecycle,
 * 10-second foreground polling, lifecycle recovery, and clean teardown.
 */
export function createMobileController({
    baseUrl,
    deviceId,
    initialDeviceName,
    osVersion,
    fetchImpl = globalThis.fetch,
    nowPerf = () => (typeof performance !== "undefined" ? performance.now() : Date.now()),
    nowEpochMs = () => Date.now(),
    setIntervalImpl = globalThis.setInterval,
    clearIntervalImpl = globalThis.clearInterval,
    navigatorRef = typeof navigator !== "undefined" ? navigator : { onLine: true },
    windowRef = typeof window !== "undefined" ? window : {},
    screenRef = typeof screen !== "undefined" ? screen : {},
    documentRef = typeof document !== "undefined" ? document : { visibilityState: "visible" },
    onStateChange = () => {}
}) {
    const sessionStartedMs = nowEpochMs();
    const initialSecureContext = resolveIsSecureContext(windowRef);
    const initialEnv = collectScreenAndEnvDiagnostics({
        nav: navigatorRef,
        win: windowRef,
        scr: screenRef,
        doc: documentRef
    });
    const initialNet = collectNetworkApiSnapshot(navigatorRef, { secureContext: initialSecureContext });
    const isInitialApple = initialEnv.platform === "IOS" || initialEnv.platform === "IPADOS" || initialEnv.browserName === "Safari";

    const state = {
        status: "DISCONNECTED", // DISCONNECTED | CONNECTING | CONNECTED | RECONNECTING | BACKGROUNDED | ERROR
        baseUrl: String(baseUrl || "").replace(/\/+$/, ""),
        deviceId,
        deviceName: initialDeviceName,
        platform: initialEnv.platform,
        deviceType: initialEnv.deviceType,
        networkInterface: initialEnv.networkInterface,
        osVersion: osVersion || initialEnv.osSummary,
        secureContext: initialSecureContext,
        token: "",
        registered: false,
        clientIp: null,
        latencyMs: null,
        lastSentAt: null,
        sentCount: 0,
        failedCount: 0,
        errorMessage: null,
        browserOnline: initialNet.browserOnline,
        pageVisible: initialEnv.pageVisible,
        networkInfo: initialNet,
        envInfo: initialEnv,
        batteryInfo: {
            batteryApiSupported: typeof navigatorRef?.getBattery === "function",
            batteryLevel: null,
            charging: null,
            batteryChargingTimeSeconds: null,
            batteryDischargingTimeSeconds: null,
            batteryReason: typeof navigatorRef?.getBattery === "function"
                ? "Checking..."
                : (isInitialApple
                    ? "Battery Status API unsupported in Safari"
                    : (!initialSecureContext
                        ? "Blocked on insecure HTTP (open via HTTPS to enable Battery API)"
                        : `Battery Status API unsupported in ${initialEnv.browserName || "this browser"}`))
        },
        probeInfo: {
            running: false,
            probeDownloadMbps: null,
            probeUploadMbps: null,
            probeMeasuredAt: null,
            error: null
        },
        wakeLockActive: false,
        wakeLockError: null,
        sessionUptimeSeconds: 0,
        timerId: null,
        activeAbortController: null,
        inFlight: false,
        wakeLockSentinel: null
    };

    let boundBatteryManager = null;
    let boundBatteryHandler = null;
    let boundConnection = null;
    let boundConnectionHandler = null;

    function emit() {
        state.sessionUptimeSeconds = Math.max(0, Math.floor((nowEpochMs() - sessionStartedMs) / 1000));
        onStateChange({ ...state });
    }

    async function attachLiveApiListeners() {
        const conn = navigatorRef?.connection || navigatorRef?.mozConnection || navigatorRef?.webkitConnection;
        if (conn && typeof conn.addEventListener === "function" && !boundConnectionHandler) {
            boundConnection = conn;
            boundConnectionHandler = () => {
                state.networkInfo = collectNetworkApiSnapshot(navigatorRef, { secureContext: state.secureContext });
                state.browserOnline = state.networkInfo.browserOnline;
                emit();
                if (state.status === "CONNECTED" && state.pageVisible) {
                    void transmitSample();
                }
            };
            conn.addEventListener("change", boundConnectionHandler);
        }

        if (typeof navigatorRef?.getBattery === "function" && !boundBatteryHandler) {
            try {
                const manager = await navigatorRef.getBattery();
                if (manager && typeof manager.addEventListener === "function") {
                    boundBatteryManager = manager;
                    boundBatteryHandler = () => {
                        void collectBatterySnapshot(navigatorRef, { secureContext: state.secureContext }).then((bat) => {
                            state.batteryInfo = bat;
                            emit();
                            if (state.status === "CONNECTED" && state.pageVisible) {
                                void transmitSample();
                            }
                        });
                    };
                    manager.addEventListener("levelchange", boundBatteryHandler);
                    manager.addEventListener("chargingchange", boundBatteryHandler);
                    manager.addEventListener("chargingtimechange", boundBatteryHandler);
                    manager.addEventListener("dischargingtimechange", boundBatteryHandler);
                }
            } catch {
                // Ignore if Battery API is blocked
            }
        }
    }

    function detachLiveApiListeners() {
        if (boundConnection && boundConnectionHandler && typeof boundConnection.removeEventListener === "function") {
            boundConnection.removeEventListener("change", boundConnectionHandler);
        }
        boundConnection = null;
        boundConnectionHandler = null;

        if (boundBatteryManager && boundBatteryHandler && typeof boundBatteryManager.removeEventListener === "function") {
            boundBatteryManager.removeEventListener("levelchange", boundBatteryHandler);
            boundBatteryManager.removeEventListener("chargingchange", boundBatteryHandler);
            boundBatteryManager.removeEventListener("chargingtimechange", boundBatteryHandler);
            boundBatteryManager.removeEventListener("dischargingtimechange", boundBatteryHandler);
        }
        boundBatteryManager = null;
        boundBatteryHandler = null;
    }

    async function refreshLocalCapabilities() {
        state.secureContext = resolveIsSecureContext(windowRef);
        state.networkInfo = collectNetworkApiSnapshot(navigatorRef, { secureContext: state.secureContext });
        state.browserOnline = state.networkInfo.browserOnline;
        state.envInfo = collectScreenAndEnvDiagnostics({
            nav: navigatorRef,
            win: windowRef,
            scr: screenRef,
            doc: documentRef
        });
        state.pageVisible = state.envInfo.pageVisible;
        state.batteryInfo = await collectBatterySnapshot(navigatorRef, { secureContext: state.secureContext });
        await attachLiveApiListeners();
        emit();
    }

    async function postJson(path, payload, token, { keepalive = false } = {}) {
        const controller = new AbortController();
        state.activeAbortController = controller;
        const timeoutId = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
        const start = nowPerf();
        try {
            const response = await fetchImpl(`${state.baseUrl}${path}`, {
                method: "POST",
                headers: {
                    "Content-Type": "application/json",
                    Accept: "application/json",
                    "X-Agent-Token": token
                },
                body: JSON.stringify(payload),
                keepalive,
                signal: controller.signal
            });
            const elapsed = Math.max(0, Math.round((nowPerf() - start) * 10) / 10);
            let data = null;
            try {
                data = await response.json();
            } catch {
                data = null;
            }
            if (!response.ok) {
                const serverMsg = data?.message
                    ? `${data.message} (HTTP ${response.status})`
                    : `HTTP ${response.status}`;
                const err = new Error(
                    response.status === 401
                        ? "Invalid or missing pairing token. Re-scan the dashboard QR code."
                        : serverMsg
                );
                err.status = response.status;
                throw err;
            }
            return { elapsed, data };
        } finally {
            clearTimeout(timeoutId);
            if (state.activeAbortController === controller) {
                state.activeAbortController = null;
            }
        }
    }

    function ensureTimerRunning() {
        if (state.timerId !== null || state.status === "DISCONNECTED" || state.status === "ERROR") {
            return;
        }
        if (!state.pageVisible) {
            return;
        }
        state.timerId = setIntervalImpl(() => transmitSample(), POLL_INTERVAL_MS);
    }

    function stopTimerOnly() {
        if (state.timerId !== null) {
            clearIntervalImpl(state.timerId);
            state.timerId = null;
        }
    }

    function stopPollingAndAbort() {
        stopTimerOnly();
        if (state.activeAbortController) {
            state.activeAbortController.abort();
            state.activeAbortController = null;
        }
    }

    async function ensureRegistered() {
        if (state.registered) {
            return;
        }
        const regPayload = {
            deviceId: state.deviceId,
            deviceName: state.deviceName,
            platform: state.platform,
            deviceType: state.deviceType,
            osVersion: state.osVersion,
            networkInterface: state.networkInterface
        };
        const { elapsed, data } = await postJson("/api/devices/register", regPayload, state.token);
        state.latencyMs = elapsed;
        state.registered = true;
        if (data?.ipAddress) {
            state.clientIp = data.ipAddress;
        }
    }

    async function transmitSample({ keepalive = false } = {}) {
        if (state.status === "DISCONNECTED" || state.status === "ERROR" || state.inFlight) {
            return false;
        }
        state.inFlight = true;
        try {
            state.networkInfo = collectNetworkApiSnapshot(navigatorRef, { secureContext: state.secureContext });
            state.browserOnline = state.networkInfo.browserOnline;
            state.envInfo = collectScreenAndEnvDiagnostics({
                nav: navigatorRef,
                win: windowRef,
                scr: screenRef,
                doc: documentRef
            });
            state.pageVisible = state.envInfo.pageVisible;
            state.batteryInfo = await collectBatterySnapshot(navigatorRef, { secureContext: state.secureContext });

            if (!state.registered) {
                await ensureRegistered();
            }

            const now = new Date(nowEpochMs());
            const uptimeSec = Math.max(0, Math.floor((nowEpochMs() - sessionStartedMs) / 1000));
            const payload = buildPhoneTelemetryPayload({
                deviceId: state.deviceId,
                deviceName: state.deviceName,
                osVersion: state.osVersion,
                backendLatencyMs: state.latencyMs,
                nav: navigatorRef,
                win: windowRef,
                scr: screenRef,
                doc: documentRef,
                battery: state.batteryInfo,
                probe: state.probeInfo,
                secureContext: state.secureContext,
                sessionUptimeSeconds: uptimeSec,
                successfulRequests: state.sentCount + 1,
                failedRequests: state.failedCount,
                lastSuccessfulHeartbeat: now.toISOString(),
                wakeLockActive: state.wakeLockActive,
                now
            });

            const { elapsed, data } = await postJson("/api/telemetry", payload, state.token, { keepalive });
            if (state.status === "DISCONNECTED") {
                return false;
            }
            state.latencyMs = elapsed;
            state.lastSentAt = now.toISOString();
            state.sentCount += 1;
            state.errorMessage = null;
            if (data?.ipAddress) {
                state.clientIp = data.ipAddress;
            }
            state.status = state.pageVisible ? "CONNECTED" : "BACKGROUNDED";
            return true;
        } catch (err) {
            if (state.status === "DISCONNECTED" || err?.name === "AbortError") {
                return false;
            }
            state.failedCount += 1;
            state.errorMessage = err?.message || "Unable to reach backend.";
            if (err?.status === 401) {
                stopPollingAndAbort();
                state.registered = false;
                state.status = "ERROR";
            } else {
                state.registered = false;
                state.status = state.pageVisible ? "RECONNECTING" : "BACKGROUNDED";
            }
            return false;
        } finally {
            state.inFlight = false;
            emit();
        }
    }

    async function connect({ deviceName, token }) {
        const cleanName = String(deviceName || "").trim();
        const cleanToken = String(token || "").trim();
        if (!cleanName) {
            state.status = "ERROR";
            state.errorMessage = "Please enter a device name before connecting.";
            emit();
            return false;
        }
        if (!cleanToken) {
            state.status = "ERROR";
            state.errorMessage = "Pairing token is required. Scan the dashboard QR code or paste the token.";
            emit();
            return false;
        }

        stopPollingAndAbort();
        state.deviceName = cleanName;
        state.token = cleanToken;
        state.registered = false;
        state.errorMessage = null;
        state.status = "CONNECTING";
        emit();

        try {
            await ensureRegistered();
            state.status = "CONNECTED";
            emit();

            const sent = await transmitSample();
            if (state.status === "CONNECTED" || state.status === "RECONNECTING") {
                ensureTimerRunning();
            }
            return sent || state.registered;
        } catch (err) {
            stopPollingAndAbort();
            state.failedCount += 1;
            state.registered = false;
            state.status = "ERROR";
            state.errorMessage = err?.message || "Failed to connect to backend.";
            emit();
            return false;
        }
    }

    async function runBandwidthProbe() {
        if (!state.token || state.status === "DISCONNECTED" || state.status === "ERROR") {
            state.probeInfo = {
                ...state.probeInfo,
                running: false,
                error: "Tap CONNECT before running a controlled speed test."
            };
            emit();
            return null;
        }
        if (state.probeInfo.running) {
            return null;
        }
        state.probeInfo = {
            ...state.probeInfo,
            running: true,
            error: null
        };
        emit();
        try {
            const result = await runControlledSpeedProbe({
                baseUrl: state.baseUrl,
                token: state.token,
                fetchImpl,
                nowPerf,
                nowDate: () => new Date(nowEpochMs())
            });
            state.probeInfo = {
                running: false,
                probeDownloadMbps: result.probeDownloadMbps,
                probeUploadMbps: result.probeUploadMbps,
                probeMeasuredAt: result.probeMeasuredAt,
                error: null
            };
            emit();
            if (state.status === "CONNECTED" || state.status === "RECONNECTING") {
                await transmitSample();
            }
            return result;
        } catch (err) {
            state.probeInfo = {
                ...state.probeInfo,
                running: false,
                error: err?.message || "Speed test failed"
            };
            emit();
            return null;
        }
    }

    async function disconnect() {
        const token = state.token;
        stopPollingAndAbort();
        detachLiveApiListeners();
        await releaseWakeLock();
        state.registered = false;
        state.status = "DISCONNECTED";
        state.errorMessage = null;
        emit();

        if (token) {
            try {
                await postJson(`/api/devices/${encodeURIComponent(state.deviceId)}/disconnect`, {}, token);
            } catch {
                // Local polling has already stopped cleanly
            }
        }
    }

    async function handleVisibilityOrResume(isVisible) {
        state.pageVisible = Boolean(isVisible);
        if (state.status === "DISCONNECTED" || state.status === "ERROR") {
            emit();
            return;
        }
        if (!state.pageVisible) {
            stopTimerOnly();
            state.status = "BACKGROUNDED";
            emit();
            await transmitSample({ keepalive: true });
        } else {
            state.status = "CONNECTED";
            emit();
            await transmitSample();
            ensureTimerRunning();
        }
    }

    async function handleNetworkStatusChange(isOnline) {
        state.browserOnline = Boolean(isOnline);
        state.networkInfo = collectNetworkApiSnapshot({ ...navigatorRef, onLine: state.browserOnline });
        if (state.status === "DISCONNECTED" || state.status === "ERROR") {
            emit();
            return;
        }
        if (state.browserOnline) {
            await transmitSample();
            ensureTimerRunning();
        } else {
            state.errorMessage = "Browser reports offline. Heartbeats will resume when Wi-Fi returns.";
            state.status = "RECONNECTING";
            emit();
        }
    }

    async function setWakeLockEnabled(enabled) {
        state.wakeLockError = null;
        if (!enabled) {
            await releaseWakeLock();
            emit();
            return false;
        }
        if (!navigatorRef?.wakeLock || typeof navigatorRef.wakeLock.request !== "function") {
            state.wakeLockActive = false;
            state.wakeLockError = "Screen Wake Lock API is unsupported in this browser/context.";
            emit();
            return false;
        }
        try {
            const sentinel = await navigatorRef.wakeLock.request("screen");
            state.wakeLockSentinel = sentinel;
            state.wakeLockActive = true;
            sentinel?.addEventListener?.("release", () => {
                state.wakeLockActive = false;
                state.wakeLockSentinel = null;
                emit();
            });
            emit();
            return true;
        } catch (err) {
            state.wakeLockActive = false;
            state.wakeLockSentinel = null;
            state.wakeLockError = err?.message || "Browser refused Wake Lock request (requires HTTPS or active tab).";
            emit();
            return false;
        }
    }

    async function releaseWakeLock() {
        if (state.wakeLockSentinel && typeof state.wakeLockSentinel.release === "function") {
            try {
                await state.wakeLockSentinel.release();
            } catch {
                // Ignore release errors
            }
        }
        state.wakeLockSentinel = null;
        state.wakeLockActive = false;
    }

    function getState() {
        return { ...state };
    }

    return {
        connect,
        disconnect,
        transmitSample,
        refreshLocalCapabilities,
        handleVisibilityOrResume,
        handleNetworkStatusChange,
        setWakeLockEnabled,
        releaseWakeLock,
        runBandwidthProbe,
        getState
    };
}

async function initMobilePage() {
    const hashToken = extractTokenFromHash(window.location.hash);
    if (hashToken) {
        try {
            sessionStorage.setItem(TOKEN_SESSION_KEY, hashToken);
        } catch {
            // Ignore private-browsing storage restrictions
        }
        window.history.replaceState(null, "", window.location.pathname + window.location.search);
    }

    let storedToken = hashToken;
    if (!storedToken) {
        try {
            storedToken = sessionStorage.getItem(TOKEN_SESSION_KEY) || "";
        } catch {
            storedToken = "";
        }
    }

    const detectedProfile = await detectDeviceProfileWithHints(navigator, { scr: screen, win: window });
    const resolvedIdentity = resolveOrCreatePersistentDeviceId({ idPrefix: detectedProfile.idPrefix });
    const deviceId = resolvedIdentity.deviceId;
    const scopedNameKey = `${DEVICE_NAME_STORAGE_KEY}.${detectedProfile.idPrefix}`;
    let savedName = "";
    try {
        savedName = localStorage.getItem(scopedNameKey) || "";
        if (!savedName && detectedProfile.platform === "IOS") {
            savedName = localStorage.getItem(DEVICE_NAME_STORAGE_KEY) || "";
        }
    } catch {
        savedName = "";
    }
    const storageHintEl = document.getElementById("device-id-storage-hint");
    if (storageHintEl) {
        if (resolvedIdentity.persistenceWarning) {
            storageHintEl.textContent = resolvedIdentity.persistenceWarning;
            storageHintEl.classList.add("field-hint--warn");
        } else {
            storageHintEl.textContent = "Saved persistently in this browser — refreshes, reconnects, and QR scans reuse this ID.";
            storageHintEl.classList.remove("field-hint--warn");
        }
    }

    const defaultName = savedName || detectedProfile.defaultDeviceName;

    const els = {
        statusPill: document.getElementById("connection-status-pill"),
        statusText: document.getElementById("connection-status-text"),
        browserOnlinePill: document.getElementById("browser-online-pill"),
        backgroundNote: document.getElementById("background-status-note"),
        errorBanner: document.getElementById("mobile-error-banner"),
        errorMessage: document.getElementById("mobile-error-message"),
        serverUrl: document.getElementById("server-url-display"),
        deviceNameInput: document.getElementById("device-name-input"),
        deviceIdDisplay: document.getElementById("device-id-display"),
        tokenInput: document.getElementById("pairing-token-input"),
        toggleTokenBtn: document.getElementById("toggle-token-visibility"),
        tokenHint: document.getElementById("token-status-hint"),
        wakeLockRow: document.getElementById("wakelock-row"),
        wakeLockToggle: document.getElementById("wake-lock-toggle"),
        wakeLockStatus: document.getElementById("wake-lock-status"),
        connectBtn: document.getElementById("connect-button"),
        disconnectBtn: document.getElementById("disconnect-button"),
        speedTestBtn: document.getElementById("speed-test-button"),
        secureContextPill: document.getElementById("secure-context-pill"),
        httpsNoticeBanner: document.getElementById("https-notice-banner"),
        samplesBadge: document.getElementById("samples-sent-badge"),
        clientIp: document.getElementById("metric-client-ip"),
        latency: document.getElementById("metric-latency"),
        speedTestResult: document.getElementById("metric-speed-test"),
        lastSent: document.getElementById("metric-last-sent"),
        uptime: document.getElementById("metric-uptime"),
        visibility: document.getElementById("metric-visibility"),
        networkInterface: document.getElementById("metric-network-interface"),
        connectionType: document.getElementById("metric-connection-type"),
        connectionHints: document.getElementById("metric-connection-hints"),
        saveData: document.getElementById("metric-save-data"),
        platformOs: document.getElementById("metric-platform-os"),
        browser: document.getElementById("metric-browser"),
        hardwareHints: document.getElementById("metric-hardware-hints"),
        locale: document.getElementById("metric-locale"),
        screen: document.getElementById("metric-screen"),
        viewport: document.getElementById("metric-viewport"),
        orientationTouch: document.getElementById("metric-orientation-touch"),
        battery: document.getElementById("metric-battery"),
        batteryTimes: document.getElementById("metric-battery-times"),
        apiSupportGrid: document.getElementById("api-support-grid")
    };

    els.serverUrl.textContent = window.location.origin;
    els.deviceIdDisplay.textContent = deviceId;
    els.deviceNameInput.value = defaultName;
    els.deviceNameInput.placeholder = `e.g. ${detectedProfile.defaultDeviceName}`;
    if (els.networkInterface) {
        els.networkInterface.textContent = detectedProfile.networkInterface;
    }
    els.tokenInput.value = storedToken;
    if (hashToken) {
        els.tokenHint.textContent = "Pairing token loaded securely from QR code.";
    }

    const controller = createMobileController({
        baseUrl: window.location.origin,
        deviceId,
        initialDeviceName: defaultName,
        osVersion: detectedProfile.osSummary,
        onStateChange: render
    });

    function render(s) {
        const displayStatus = s.status === "BACKGROUNDED" ? "BACKGROUNDED / PAUSED" : s.status;
        els.statusText.textContent = displayStatus;
        els.statusPill.className = `status-pill status-pill--${
            s.status === "BACKGROUNDED" ? "reconnecting" : s.status.toLowerCase()
        }`;

        els.browserOnlinePill.textContent = s.browserOnline ? "Browser: Online" : "Browser: Offline";
        els.backgroundNote.hidden = s.pageVisible && s.status !== "BACKGROUNDED";

        const active = ["CONNECTED", "CONNECTING", "RECONNECTING", "BACKGROUNDED"].includes(s.status);
        els.connectBtn.disabled = active;
        els.disconnectBtn.disabled = !active;
        els.deviceNameInput.disabled = active;
        els.tokenInput.disabled = active;
        if (els.speedTestBtn) {
            els.speedTestBtn.disabled = !active || s.probeInfo?.running;
            els.speedTestBtn.textContent = s.probeInfo?.running
                ? "Testing LAN Speed..."
                : "Run Controlled Speed Test (256 KB)";
        }

        if (els.secureContextPill) {
            els.secureContextPill.textContent = s.secureContext ? "Context: HTTPS (Secure)" : "Context: HTTP (Insecure)";
            els.secureContextPill.className = `network-pill ${s.secureContext ? "network-pill--secure" : "network-pill--insecure"}`;
        }
        if (els.httpsNoticeBanner) {
            const isApple = s.platform === "IOS" || s.platform === "IPADOS";
            els.httpsNoticeBanner.hidden = s.secureContext || isApple;
        }

        if (s.errorMessage) {
            els.errorMessage.textContent = s.errorMessage;
            els.errorBanner.hidden = false;
        } else {
            els.errorBanner.hidden = true;
        }

        els.samplesBadge.textContent = `${s.sentCount} ok / ${s.failedCount} err`;
        els.clientIp.textContent = s.clientIp || "Pending connection";
        els.latency.textContent = typeof s.latencyMs === "number"
            ? `${s.latencyMs.toFixed(1)} ms`
            : "N/A (connect to measure)";
        if (els.speedTestResult) {
            if (s.probeInfo?.error) {
                els.speedTestResult.textContent = `Error: ${s.probeInfo.error}`;
            } else if (typeof s.probeInfo?.probeDownloadMbps === "number" || typeof s.probeInfo?.probeUploadMbps === "number") {
                const dlTxt = typeof s.probeInfo.probeDownloadMbps === "number" ? `${s.probeInfo.probeDownloadMbps} Mbps ↓` : "--";
                const ulTxt = typeof s.probeInfo.probeUploadMbps === "number" ? `${s.probeInfo.probeUploadMbps} Mbps ↑` : "--";
                els.speedTestResult.textContent = `${dlTxt} / ${ulTxt} (measured probe, not system traffic)`;
            } else {
                els.speedTestResult.textContent = "Not run yet (tap button while connected)";
            }
        }
        els.lastSent.textContent = s.lastSentAt
            ? new Date(s.lastSentAt).toLocaleTimeString()
            : "Not yet transmitted";
        els.uptime.textContent = `${s.sessionUptimeSeconds}s`;
        els.visibility.textContent = s.pageVisible ? "Visible (active)" : "Hidden (backgrounded)";

        const net = s.networkInfo;
        els.connectionType.textContent = net.connectionApiSupported
            ? `${net.connectionType}${net.effectiveConnectionType ? ` (${net.effectiveConnectionType})` : ""}`
            : `UNKNOWN (${net.connectionReason || "Network Info API unavailable"})`;
        if (net.connectionApiSupported && (net.downlinkMbps !== null || net.downlinkMaxMbps !== null || net.rttMs !== null)) {
            const parts = [];
            if (net.downlinkMbps !== null) parts.push(`${net.downlinkMbps} Mbps est.`);
            if (net.downlinkMaxMbps !== null) parts.push(`max ${net.downlinkMaxMbps} Mbps`);
            if (net.rttMs !== null) parts.push(`${net.rttMs} ms RTT est.`);
            els.connectionHints.textContent = parts.join(" · ");
        } else {
            els.connectionHints.textContent = net.connectionApiSupported
                ? "Unavailable from browser"
                : (net.connectionReason || "Unavailable");
        }
        if (els.saveData) {
            els.saveData.textContent = net.saveData === true
                ? "On (Data Saver active)"
                : net.saveData === false
                    ? "Off"
                    : "Unavailable";
        }

        const env = s.envInfo;
        els.platformOs.textContent = `${env.platform || s.platform} · ${env.deviceType || s.deviceType} · ${env.osVersion}`;
        if (els.networkInterface) {
            els.networkInterface.textContent = env.networkInterface || s.networkInterface || "BROWSER_WEB";
        }
        els.browser.textContent = env.browserVersion
            ? `${env.browserName} ${env.browserVersion}`
            : env.browserName;
        if (els.hardwareHints) {
            const ramTxt = typeof env.deviceMemoryGb === "number"
                ? `~${env.deviceMemoryGb} GB RAM hint`
                : (!s.secureContext ? "RAM hint blocked by HTTP" : "RAM hint N/A");
            const coreTxt = typeof env.hardwareConcurrency === "number"
                ? `${env.hardwareConcurrency} logical cores`
                : "Cores N/A";
            els.hardwareHints.textContent = `${ramTxt} · ${coreTxt}`;
        }
        els.locale.textContent = [env.language, env.timezone].filter(Boolean).join(" · ") || "--";
        els.screen.textContent = env.screenWidth != null
            ? `${env.screenWidth}x${env.screenHeight} (avail ${env.availableScreenWidth}x${env.availableScreenHeight})`
            : "--";
        els.viewport.textContent = env.viewportWidth != null
            ? `${env.viewportWidth}x${env.viewportHeight} @ ${env.devicePixelRatio ?? 1}x`
            : "--";
        els.orientationTouch.textContent = `${env.screenOrientation || "--"} · ${env.maxTouchPoints ?? 0} touch`;

        const bat = s.batteryInfo;
        if (bat.batteryApiSupported && bat.batteryLevel !== null) {
            els.battery.textContent = `${bat.batteryLevel}% (${bat.charging ? "Charging" : "On Battery"})`;
        } else {
            els.battery.textContent = `N/A — ${bat.batteryReason || "Unavailable"}`;
        }
        if (els.batteryTimes) {
            if (!bat.batteryApiSupported) {
                els.batteryTimes.textContent = bat.batteryReason || "Unavailable";
            } else {
                const cTime = typeof bat.batteryChargingTimeSeconds === "number"
                    ? `${Math.round(bat.batteryChargingTimeSeconds / 60)}m to full`
                    : "n/a";
                const dTime = typeof bat.batteryDischargingTimeSeconds === "number"
                    ? `${Math.round(bat.batteryDischargingTimeSeconds / 60)}m remaining`
                    : "n/a";
                els.batteryTimes.textContent = bat.charging ? `Charge time: ${cTime}` : `Discharge time: ${dTime}`;
            }
        }

        if (els.wakeLockRow) {
            els.wakeLockRow.hidden = !env.wakeLockSupported;
            if (els.wakeLockToggle) {
                els.wakeLockToggle.checked = s.wakeLockActive;
            }
            if (els.wakeLockStatus) {
                els.wakeLockStatus.textContent = s.wakeLockError
                    ? s.wakeLockError
                    : (s.wakeLockActive ? "Active" : "Off");
            }
        }

        const isApple = (env.platform || s.platform) === "IOS" || (env.platform || s.platform) === "IPADOS";
        const httpBlocked = !s.secureContext;
        renderApiSupportChips(els.apiSupportGrid, {
            "Network Info API": net.connectionApiSupported ? "Supported" : (isApple ? "Unsupported" : (httpBlocked ? "Blocked by HTTP" : "Unsupported")),
            "Battery API": bat.batteryApiSupported ? "Supported" : (isApple ? "Unsupported" : (httpBlocked ? "Blocked by HTTP" : "Unsupported")),
            "Device Memory": typeof env.deviceMemoryGb === "number" ? "Supported" : (isApple ? "Unsupported" : (httpBlocked ? "Blocked by HTTP" : "Unsupported")),
            "CPU Cores": typeof env.hardwareConcurrency === "number" ? "Supported" : "Unsupported",
            "Wake Lock API": env.wakeLockSupported ? "Supported" : (httpBlocked && !isApple ? "Blocked by HTTP" : "Unsupported"),
            "Screen / Viewport": env.screenWidth !== null ? "Supported" : "Unsupported",
            "Visibility API": typeof document.visibilityState === "string" ? "Supported" : "Unsupported"
        });
    }

    function renderApiSupportChips(container, supportMap) {
        if (!container) return;
        while (container.firstChild) {
            container.removeChild(container.firstChild);
        }
        for (const [label, status] of Object.entries(supportMap)) {
            const chip = document.createElement("span");
            const cls = status === "Supported"
                ? "api-chip--yes"
                : status === "Blocked by HTTP"
                    ? "api-chip--http"
                    : "api-chip--no";
            chip.className = `api-chip ${cls}`;
            chip.textContent = `${label}: ${status}`;
            container.appendChild(chip);
        }
    }

    els.toggleTokenBtn?.addEventListener("click", () => {
        const isHidden = els.tokenInput.type === "password";
        els.tokenInput.type = isHidden ? "text" : "password";
        els.toggleTokenBtn.textContent = isHidden ? "Hide" : "Show";
    });

    els.wakeLockToggle?.addEventListener("change", (event) => {
        controller.setWakeLockEnabled(Boolean(event.target.checked));
    });

    els.connectBtn?.addEventListener("click", async () => {
        const name = els.deviceNameInput.value.trim();
        const token = els.tokenInput.value.trim();
        try {
            if (name) localStorage.setItem(scopedNameKey, name);
            if (token) sessionStorage.setItem(TOKEN_SESSION_KEY, token);
        } catch {
            // Ignore storage errors
        }
        await controller.connect({ deviceName: name, token });
    });

    els.disconnectBtn?.addEventListener("click", () => {
        controller.disconnect();
    });

    els.speedTestBtn?.addEventListener("click", () => {
        controller.runBandwidthProbe();
    });

    // Browser lifecycle & network listeners for prompt Safari recovery
    window.addEventListener("online", () => controller.handleNetworkStatusChange(true));
    window.addEventListener("offline", () => controller.handleNetworkStatusChange(false));
    document.addEventListener("visibilitychange", () => {
        controller.handleVisibilityOrResume(document.visibilityState !== "hidden");
    });
    window.addEventListener("pageshow", () => {
        controller.handleVisibilityOrResume(document.visibilityState !== "hidden");
    });
    window.addEventListener("pagehide", () => {
        controller.handleVisibilityOrResume(false);
    });
    window.addEventListener("focus", () => {
        if (document.visibilityState !== "hidden") {
            controller.handleVisibilityOrResume(true);
        }
    });
    window.addEventListener("blur", () => {
        controller.refreshLocalCapabilities();
    });

    // Update session uptime display locally every second while page is open
    setInterval(() => {
        const s = controller.getState();
        if (els.uptime) {
            const elapsedSec = Math.max(0, s.sessionUptimeSeconds);
            els.uptime.textContent = `${elapsedSec}s`;
        }
    }, 1000);

    controller.refreshLocalCapabilities();
}

if (typeof document !== "undefined") {
    document.addEventListener("DOMContentLoaded", initMobilePage);
}
