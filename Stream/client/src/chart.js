import React, { useEffect, useRef, useState } from "react";

/* ---------- hooks ---------- */

export function useMediaQuery(query) {
    const get = () => typeof window !== "undefined" && window.matchMedia ? window.matchMedia(query).matches : false;
    const [matches, setMatches] = useState(get);

    useEffect(() => {
        if (!window.matchMedia) return;
        const mq = window.matchMedia(query);
        const onChange = () => setMatches(mq.matches);
        onChange();
        mq.addEventListener ? mq.addEventListener("change", onChange) : mq.addListener(onChange);
        return () => mq.removeEventListener ? mq.removeEventListener("change", onChange) : mq.removeListener(onChange);
    }, [query]);

    return matches;
}

export const useIsMobile = () => useMediaQuery("(max-width: 640px)");
export const useIsDark = () => useMediaQuery("(prefers-color-scheme: dark)");
export const useIsTouch = () => useMediaQuery("(pointer: coarse)");

/* ---------- helpers ---------- */

const pad = (n) => String(n).padStart(2, "0");

/** Plotly treats date strings as wall-clock time, so format local time explicitly (DST-correct per point). */
export function toPlotDate(ms) {
    const d = new Date(ms);
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}

export function alpha(hex, a) {
    const m = /^#?([0-9a-f]{6})$/i.exec(String(hex).trim());
    if (!m) return hex;
    const n = parseInt(m[1], 16);
    return `rgba(${(n >> 16) & 255}, ${(n >> 8) & 255}, ${n & 255}, ${a})`;
}

/** Read the palette from CSS variables so the chart follows the light/dark theme. */
export function themeColors() {
    const css = getComputedStyle(document.documentElement);
    const get = (name, fallback) => css.getPropertyValue(name).trim() || fallback;
    return {
        text: get("--text", "#0f1b2a"),
        muted: get("--muted", "#5b6b7d"),
        grid: get("--grid", "#e8edf2"),
        surface: get("--surface", "#ffffff"),
        level: get("--c-level", "#1d6fdc"),
        temp: get("--c-temp", "#e8871e"),
        battery: get("--c-battery", "#1a9d5a"),
        source: get("--c-source", "#7a5af8"),
        font: get("--font", "system-ui, sans-serif"),
    };
}

/** Keep only finite (x, y) pairs. */
export function cleanSeries(xs, ys) {
    const x = [], y = [];
    for (let i = 0; i < xs.length; i++) {
        if (ys[i] != null && Number.isFinite(ys[i]) && Number.isFinite(xs[i])) {
            x.push(xs[i]);
            y.push(ys[i]);
        }
    }
    return { x, y };
}

export function medianStep(xs) {
    if (xs.length < 2) return 0;
    const diffs = [];
    for (let i = 1; i < xs.length; i++) diffs.push(xs[i] - xs[i - 1]);
    diffs.sort((a, b) => a - b);
    return diffs[Math.floor(diffs.length / 2)];
}

/** Convert ms timestamps to plot dates and break the line where the sensor was offline (>4x the usual interval). */
export function withGaps(xs, ys, step) {
    const threshold = step > 0 ? step * 4 : Infinity;
    const x = [], y = [];
    for (let i = 0; i < xs.length; i++) {
        if (i > 0 && xs[i] - xs[i - 1] > threshold) {
            x.push(toPlotDate((xs[i] + xs[i - 1]) / 2));
            y.push(null);
        }
        x.push(toPlotDate(xs[i]));
        y.push(ys[i]);
    }
    return { x, y };
}

/** LOESS applied separately to each uninterrupted stretch, so the trend never bends across an outage. */
export function smoothSegments(xs, ys, step, bandwidth, loess) {
    const threshold = step > 0 ? step * 4 : Infinity;
    const out = [];
    let from = 0;
    for (let i = 1; i <= xs.length; i++) {
        if (i === xs.length || xs[i] - xs[i - 1] > threshold) {
            const seg = ys.slice(from, i);
            out.push(...loess(seg.map((_, k) => k), seg, bandwidth));
            from = i;
        }
    }
    return out;
}

export function extent(values, min = Infinity, max = -Infinity) {
    let lo = min, hi = max;
    for (let i = 0; i < values.length; i++) {
        if (values[i] < lo) lo = values[i];
        if (values[i] > hi) hi = values[i];
    }
    return [lo, hi];
}

/** Layout shared by every chart in the app. */
export function baseLayout({ mobile, colors, dragmode, uirevision, xRange, hoverformat }) {
    return {
        autosize: true,
        uirevision,
        dragmode,
        hovermode: "x unified",
        showlegend: false,
        paper_bgcolor: "rgba(0,0,0,0)",
        plot_bgcolor: "rgba(0,0,0,0)",
        font: { family: colors.font, size: mobile ? 11 : 12, color: colors.muted },
        margin: mobile ? { l: 46, r: 8, t: 8, b: 32 } : { l: 64, r: 16, t: 12, b: 40 },
        hoverlabel: { font: { family: colors.font, size: mobile ? 12 : 13 }, namelength: -1 },
        xaxis: {
            type: "date",
            range: xRange,
            hoverformat,
            gridcolor: colors.grid,
            linecolor: colors.grid,
            tickfont: { size: mobile ? 10 : 12 },
            nticks: mobile ? 4 : 8,
            fixedrange: false,
            automargin: true,
        },
    };
}

export function baseConfig({ mobile }) {
    return {
        responsive: true,
        displaylogo: false,
        displayModeBar: mobile ? false : "hover",
        scrollZoom: false,
        doubleClick: "reset",
        modeBarButtonsToRemove: ["select2d", "lasso2d", "autoScale2d"],
    };
}

/* ---------- component ---------- */

export function PlotlyChart({ data, layout, config, className }) {
    const ref = useRef(null);
    const [missing, setMissing] = useState(false);

    useEffect(() => {
        const el = ref.current;
        if (!el) return;
        if (!window.Plotly) {
            setMissing(true);
            return;
        }
        window.Plotly.react(el, data, layout, config).catch(e => console.error("Plot error:", e));
    }, [data, layout, config]);

    useEffect(() => {
        const el = ref.current;
        const Plotly = window.Plotly;
        if (!el || !Plotly) return;

        let observer;
        if (typeof ResizeObserver !== "undefined") {
            observer = new ResizeObserver(() => {
                try { Plotly.Plots.resize(el); } catch (e) { /* not plotted yet */ }
            });
            observer.observe(el);
        }
        return () => {
            if (observer) observer.disconnect();
            Plotly.purge(el);
        };
    }, []);

    return (
        <>
            <div ref={ref} className={className} />
            {missing ? <div className="chart-message">The chart library failed to load.</div> : null}
        </>
    );
}
