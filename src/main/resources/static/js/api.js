const DEFAULT_TIMEOUT_MS = 8000;

const DEFAULT_HISTORY_LIMIT = 60;

const API_ENDPOINTS = Object.freeze({
    health: "/api/health",
    statistics: "/api/statistics",
    devices: "/api/devices",
    alerts: "/api/alerts",
    history: (limit) => `/api/history?limit=${encodeURIComponent(String(limit))}`,
    deviceById: (id) => `/api/devices/${encodeURIComponent(id)}`
});

/**
 * Represents a normalized client, HTTP, timeout, or parsing error from the telemetry API.
 */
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

/**
 * Fetches JSON from a relative API endpoint with timeout, HTTP status, and error normalization.
 *
 * @param {string} url Relative API endpoint path.
 * @param {object} [options] Optional request settings.
 * @param {number} [options.timeoutMs=8000] Request timeout in milliseconds.
 * @param {AbortSignal} [options.signal] Optional external AbortSignal.
 * @returns {Promise<any>} Parsed JSON response payload.
 */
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

    const fallbackMessage = defaultStatusMessage(status);
    const serverMessage = apiError && typeof apiError.message === "string" && apiError.message.trim() !== ""
        ? apiError.message.trim()
        : fallbackMessage;

    return new ApiError(serverMessage, {
        status,
        code: mapHttpErrorCode(status),
        details
    });
}

function mapHttpErrorCode(status) {
    switch (status) {
        case 400:
            return "BAD_REQUEST";
        case 404:
            return "NOT_FOUND";
        case 405:
            return "METHOD_NOT_ALLOWED";
        default:
            return "HTTP_ERROR";
    }
}

function defaultStatusMessage(status) {
    switch (status) {
        case 400:
            return "The request parameters are invalid.";
        case 404:
            return "The requested telemetry resource was not found.";
        case 405:
            return "This operation is not supported.";
        default:
            return `Request failed with status ${status}.`;
    }
}

/**
 * Fetches application health status and live device/alert counts from GET /api/health.
 */
export async function fetchHealth(options) {
    return requestJson(API_ENDPOINTS.health, options);
}

/**
 * Fetches aggregated fleet statistics from GET /api/statistics.
 */
export async function fetchStatistics(options) {
    return requestJson(API_ENDPOINTS.statistics, options);
}

/**
 * Fetches all monitored network device records from GET /api/devices.
 */
export async function fetchDevices(options) {
    return requestJson(API_ENDPOINTS.devices, options);
}

/**
 * Fetches active anomaly alerts from GET /api/alerts.
 */
export async function fetchAlerts(options) {
    return requestJson(API_ENDPOINTS.alerts, options);
}

/**
 * Fetches recent MacBook telemetry samples from GET /api/history.
 *
 * @param {number} [limit=60] Maximum number of samples to retrieve (1-60).
 * @param {object} [options] Optional request settings.
 */
export async function fetchHistory(limit = DEFAULT_HISTORY_LIMIT, options) {
    const effectiveLimit = Number.isInteger(limit) && limit >= 1 && limit <= DEFAULT_HISTORY_LIMIT
        ? limit
        : DEFAULT_HISTORY_LIMIT;
    return requestJson(API_ENDPOINTS.history(effectiveLimit), options);
}

/**
 * Fetches a single telemetry device snapshot from GET /api/devices/{id}.
 *
 * @param {string} deviceId Target device identifier.
 * @param {object} [options] Optional request settings.
 */
export async function fetchDeviceById(deviceId, options) {
    if (typeof deviceId !== "string" || deviceId.trim() === "") {
        throw new ApiError("Device ID is required.", {
            status: 400,
            code: "INVALID_PARAMETER"
        });
    }
    return requestJson(API_ENDPOINTS.deviceById(deviceId), options);
}

/**
 * Fetches all primary MacBook dashboard datasets concurrently using Promise.allSettled
 * so partial endpoint failures do not block the rest of the dashboard.
 */
export async function fetchDashboardData(options) {
    const [health, devices, history, alerts] = await Promise.allSettled([
        fetchHealth(options),
        fetchDevices(options),
        fetchHistory(DEFAULT_HISTORY_LIMIT, options),
        fetchAlerts(options)
    ]);

    return { health, devices, history, alerts };
}
