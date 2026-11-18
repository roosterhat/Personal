// Relative URLs work both when Flask serves the build and with the CRA dev server ("proxy" in package.json).

async function request(url, options = {}) {
    const response = await fetch(url, options);
    if (!response.ok) {
        let message = `Request failed (${response.status})`;
        try {
            const text = await response.text();
            if (text && text.length < 200) message = text;
        } catch (e) { /* keep default message */ }
        throw new Error(message);
    }
    return response.json();
}

function post(url, body, signal) {
    return request(url, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
        signal
    });
}

export const getMeasurements = (start, end, type, signal) =>
    post("/api/measurements", { start: start.toISOString(), end: end.toISOString(), type }, signal);

export const getVoltageRange = (start, end, signal) =>
    post("/api/voltage", { start: start.toISOString(), end: end.toISOString(), type: "range" }, signal);

export const getVoltageCurrent = (signal) =>
    post("/api/voltage", { type: "current" }, signal);

export const getSettings = (signal) => request("/api/settings", { signal });

export const saveSettings = (settings) => post("/api/settings", settings);
