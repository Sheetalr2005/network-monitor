const DEFAULT_TIMEOUT_MS = 8000;
const DEFAULT_HISTORY_LIMIT = 60;

const API_ENDPOINTS = Object.freeze({
    health: "/api/health",
    statistics: "/api/statistics",
    devices: "/api/devices",
    alerts: "/api/alerts",
    pairingInfo: "/api/pairing/info",
    history: (limit) => `/api/history?limit=${encodeURIComponent(String(limit))}`,
    deviceById: (id) => `/api/devices/${encodeURIComponent(id)}`,
    deviceHistory: (id, limit) => `/api/devices/${encodeURIComponent(id)}/history?limit=${encodeURIComponent(String(limit))}`,
    deviceSupersede: (id) => `/api/devices/${encodeURIComponent(id)}/supersede`
});

export class ApiError extends Error {
    constructor(message, { status = 0, code = "API_ERROR", details = [], isTimeout = false, isNetworkError = false } = {}) {
        super(message);
        this.name = "ApiError";
        this.status = status;
        this.code = code;
        this.details = Array.isArray(details) ? [...details] : [];
        this.isTimeout = Boolean(isTimeout);
        this.isNetworkError = Boolean(isNetworkError);
    }
}

export async function requestJson(url, { timeoutMs = DEFAULT_TIMEOUT_MS, signal } = {}) {
    if (typeof url !== "string" || url.trim() === "") {
        throw new ApiError("Invalid API endpoint path.", { code: "INVALID_URL" });
    }

    const effectiveTimeoutMs = Number.isFinite(timeoutMs) && timeoutMs > 0
        ? timeoutMs
        : DEFAULT_TIMEOUT_MS;

    const controller = new AbortController();
    let timedOut = false;

    const timeoutId = setTimeout(() => {
        timedOut = true;
        controller.abort();
    }, effectiveTimeoutMs);

    const onExternalAbort = () => controller.abort();
    if (signal) {
        if (signal.aborted) {
            clearTimeout(timeoutId);
            throw new ApiError("Request was cancelled.", { code: "ABORTED" });
        }
        signal.addEventListener("abort", onExternalAbort, { once: true });
    }

    let response;
    let rawText = "";
    try {
        response = await fetch(url, {
            method: "GET",
            headers: {
                Accept: "application/json"
            },
            cache: "no-store",
            signal: controller.signal
        });
        rawText = await response.text();
    } catch (error) {
        if (timedOut) {
            throw new ApiError("The telemetry server took too long to respond. Please try again.", {
                code: "TIMEOUT",
                isTimeout: true
            });
        }
        if (error && error.name === "AbortError") {
            throw new ApiError("Request was cancelled.", { code: "ABORTED" });
        }
        throw new ApiError("Unable to reach the telemetry server. Check that the service is running.", {
            code: "NETWORK_ERROR",
            isNetworkError: true
        });
    } finally {
        clearTimeout(timeoutId);
        if (signal) {
            signal.removeEventListener("abort", onExternalAbort);
        }
    }

    const payload = parseJsonBody(rawText);

    if (!response.ok) {
        throw buildHttpApiError(response.status, payload);
    }

    if (payload.parseError) {
        throw new ApiError("Received an invalid data format from the telemetry server.", {
            status: response.status,
            code: "INVALID_JSON"
        });
    }

    return payload.data;
}

function parseJsonBody(rawText) {
    if (!rawText || rawText.trim() === "") {
        return { data: null, parseError: true };
    }
    try {
        return { data: JSON.parse(rawText), parseError: false };
    } catch {
        return { data: null, parseError: true };
    }
}

function buildHttpApiError(status, payload) {
    const apiError = payload && !payload.parseError && payload.data && typeof payload.data === "object"
        ? payload.data
        : null;

    const details = apiError && Array.isArray(apiError.details)
        ? apiError.details.filter((item) => typeof item === "string" && item.trim() !== "")
        : [];

    if (status >= 500) {
        return new ApiError("The telemetry server encountered an unexpected error. Please try again later.", {
            status,
            code: "SERVER_ERROR"
        });
    }

    const fallbackMessage = status === 404
        ? "The requested telemetry resource was not found."
        : `Request failed with status ${status}.`;
    const serverMessage = apiError && typeof apiError.message === "string" && apiError.message.trim() !== ""
        ? apiError.message.trim()
        : fallbackMessage;

    return new ApiError(serverMessage, {
        status,
        code: status === 404 ? "NOT_FOUND" : status === 400 ? "BAD_REQUEST" : "HTTP_ERROR",
        details
    });
}

export async function fetchHealth(options) {
    return requestJson(API_ENDPOINTS.health, options);
}

export async function fetchDevices(options) {
    return requestJson(API_ENDPOINTS.devices, options);
}

export async function fetchAlerts(options) {
    return requestJson(API_ENDPOINTS.alerts, options);
}

export async function fetchPairingInfo(options) {
    return requestJson(API_ENDPOINTS.pairingInfo, options);
}

export async function fetchDeviceById(deviceId, options) {
    if (typeof deviceId !== "string" || deviceId.trim() === "") {
        throw new ApiError("Device ID is required.", { status: 400, code: "INVALID_PARAMETER" });
    }
    return requestJson(API_ENDPOINTS.deviceById(deviceId), options);
}

export async function fetchDeviceHistory(deviceId, limit = DEFAULT_HISTORY_LIMIT, options) {
    const effectiveLimit = Number.isInteger(limit) && limit >= 1 && limit <= DEFAULT_HISTORY_LIMIT
        ? limit
        : DEFAULT_HISTORY_LIMIT;
    if (typeof deviceId === "string" && deviceId.trim() !== "") {
        return requestJson(API_ENDPOINTS.deviceHistory(deviceId, effectiveLimit), options);
    }
    return requestJson(API_ENDPOINTS.history(effectiveLimit), options);
}

export async function supersedeDuplicateDevice(
    deviceId,
    { canonicalDeviceId = null, agentToken = "", timeoutMs = DEFAULT_TIMEOUT_MS } = {}
) {
    if (typeof deviceId !== "string" || deviceId.trim() === "") {
        throw new ApiError("Device ID is required.", { status: 400, code: "INVALID_PARAMETER" });
    }
    const headers = {
        Accept: "application/json",
        "Content-Type": "application/json"
    };
    if (typeof agentToken === "string" && agentToken.trim() !== "") {
        headers["X-Agent-Token"] = agentToken.trim();
    }
    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), timeoutMs);
    let response;
    let rawText = "";
    try {
        response = await fetch(API_ENDPOINTS.deviceSupersede(deviceId.trim()), {
            method: "POST",
            headers,
            body: JSON.stringify(
                canonicalDeviceId && String(canonicalDeviceId).trim() !== ""
                    ? { canonicalDeviceId: String(canonicalDeviceId).trim() }
                    : {}
            ),
            cache: "no-store",
            signal: controller.signal
        });
        rawText = await response.text();
    } catch (error) {
        if (error && error.name === "AbortError") {
            throw new ApiError("The supersede request timed out.", { code: "TIMEOUT", isTimeout: true });
        }
        throw new ApiError("Unable to reach telemetry server to remove duplicate device.", {
            code: "NETWORK_ERROR",
            isNetworkError: true
        });
    } finally {
        clearTimeout(timeoutId);
    }

    const payload = parseJsonBody(rawText);
    if (!response.ok) {
        throw buildHttpApiError(response.status, payload);
    }
    return payload.parseError ? null : payload.data;
}

export async function fetchDashboardOverview(options) {
    const [health, devices, alerts, pairing] = await Promise.allSettled([
        fetchHealth(options),
        fetchDevices(options),
        fetchAlerts(options),
        fetchPairingInfo(options)
    ]);

    return { health, devices, alerts, pairing };
}
