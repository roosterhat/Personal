import React, { useEffect, useMemo, useState } from 'react'
import { Battery as BatteryIcon, BatteryLow, BatteryMedium, BatteryFull, X as XIcon, TriangleAlert } from "lucide-react";
import { loess, parseUtc, addScale } from '../utility';
import { getVoltageCurrent, getVoltageRange } from '../api';
import {
    PlotlyChart, baseConfig, baseLayout, alpha, cleanSeries, extent, medianStep, smoothSegments, themeColors, toPlotDate, withGaps,
    useIsDark, useIsMobile
} from '../chart';
import Segmented from './Segmented';

export function batteryPercent(voltage, settings) {
    const min = Number(settings.batteryMin), max = Number(settings.batteryMax);
    if (!Number.isFinite(voltage) || !Number.isFinite(min) || !Number.isFinite(max) || max <= min) return null;
    return Math.min(100, Math.max(0, Math.round((voltage - min) / (max - min) * 100)));
}

const SCALES = [
    { value: "day", label: "Day" },
    { value: "week", label: "Week" },
    { value: "month", label: "Month" },
    { value: "year", label: "Year" },
];

/** Header/stat card showing the current battery level. Clicking it opens the history. */
export default function Battery({ settings }) {
    const [reading, setReading] = useState(null);   // latest battery voltage
    const [open, setOpen] = useState(false);
    const period = Number(settings.ADSPeriod);

    useEffect(() => {
        if (!period) return;
        let controller = new AbortController();

        const load = async () => {
            controller.abort();
            controller = new AbortController();
            try {
                const rows = await getVoltageCurrent(controller.signal);
                setReading(rows.length ? rows[0][0] : null);
            } catch (e) {
                if (e.name !== "AbortError") console.error("Error fetching battery:", e);
            }
        };

        load();
        const id = setInterval(load, Math.max(period, 5) * 1000);
        return () => { clearInterval(id); controller.abort(); };
    }, [period]);

    const percent = reading == null ? null : batteryPercent(reading, settings);
    const Icon = percent == null ? BatteryIcon : percent <= 20 ? BatteryLow : percent <= 60 ? BatteryMedium : BatteryFull;
    const tone = percent == null ? "" : percent <= 20 ? " bad" : percent <= 40 ? " warn" : " good";

    return (
        <>
            <button type="button" className={"stat-card stat-button battery" + tone} onClick={() => setOpen(true)} aria-label="Show battery history">
                <div className="stat-head">
                    <Icon aria-hidden="true" />
                    <span>Battery</span>
                </div>
                <div className="stat-value">{percent == null ? "--" : percent}<small>{percent == null ? "" : "%"}</small></div>
                <div className="stat-sub">{reading == null ? "No reading yet" : `${reading.toFixed(2)} V`}</div>
            </button>
            {open ? <BatteryHistory settings={settings} onClose={() => setOpen(false)} /> : null}
        </>
    )
}

function BatteryHistory({ settings, onClose }) {
    const [scale, setScale] = useState("day");
    const [rows, setRows] = useState(null);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState("");
    const [reload, setReload] = useState(0);
    const mobile = useIsMobile();
    const dark = useIsDark();

    useEffect(() => {
        const onKey = (e) => { if (e.key === "Escape") onClose(); };
        document.addEventListener("keydown", onKey);
        return () => document.removeEventListener("keydown", onKey);
    }, [onClose]);

    useEffect(() => {
        const controller = new AbortController();
        const now = new Date();
        setLoading(true);
        setError("");
        getVoltageRange(addScale(now, -1, scale), now, controller.signal)
            .then(r => { setRows(r); setLoading(false); })
            .catch(e => {
                if (e.name === "AbortError") return;
                setError(e.message || "Could not load battery history");
                setLoading(false);
            });
        return () => controller.abort();
    }, [scale, reload]);

    const plot = useMemo(() => {
        if (!rows || !rows.length) return null;
        const colors = themeColors();
        const accuracy = Number(settings.trendlineAccuracy) || 0;

        const times = rows.map(r => parseUtc(r[2]).getTime());
        const step = medianStep(times);
        const traces = [];

        const addSeries = (values, name, color) => {
            const s = cleanSeries(times, values);
            const smooth = accuracy > 0 ? smoothSegments(s.x, s.y, step, accuracy, loess) : null;
            const raw = withGaps(s.x, s.y, step);
            traces.push({
                x: raw.x, y: raw.y, type: "scatter", mode: "lines", name, connectgaps: false,
                line: { color: smooth ? alpha(color, 0.45) : color, width: 2 },
                hovertemplate: `%{y:.2f} V<extra>${name}</extra>`,
            });
            if (smooth) {
                const t = withGaps(s.x, smooth, step);
                traces.push({
                    x: t.x, y: t.y, type: "scatter", mode: "lines", name: name + " trend", connectgaps: false,
                    line: { color, width: 2.5, dash: "dot" }, hoverinfo: "skip",
                });
            }
            return s.y;
        };

        const battery = addSeries(rows.map(r => r[0]), "Battery", colors.battery);
        const source = addSeries(rows.map(r => r[1]), "Source", colors.source);
        const [lo, hi] = extent(source, ...extent(battery));
        const padding = Math.max((hi - lo) * 0.08, 0.05);

        const now = Date.now();
        const start = Math.max(addScale(new Date(now), -1, scale).getTime(), times[0]);
        const xRange = [toPlotDate(start), toPlotDate(Math.max(now, start + 60000))];

        const layout = {
            ...baseLayout({ mobile, colors, dragmode: mobile ? false : "pan", uirevision: scale, xRange, hoverformat: "%b %d, %H:%M" }),
            yaxis: {
                range: [lo - padding, hi + padding],
                ticksuffix: " V",
                gridcolor: colors.grid,
                zeroline: false,
                fixedrange: true,
                automargin: true,
            },
        };
        return { traces, layout, config: baseConfig({ mobile }), colors };
    }, [rows, settings.trendlineAccuracy, scale, mobile, dark]);

    return (
        <div className="overlay" onMouseDown={(e) => { if (e.target === e.currentTarget) onClose(); }}>
            <div className="sheet battery-sheet" role="dialog" aria-modal="true" aria-labelledby="battery-title">
                <div className="sheet-header">
                    <h2 id="battery-title">Battery history</h2>
                    <button type="button" className="icon-btn" onClick={onClose} aria-label="Close battery history"><XIcon /></button>
                </div>
                <div className="sheet-toolbar">
                    <Segmented label="Time range" value={scale} onChange={setScale} options={SCALES} />
                    {plot ? (
                        <div className="legend">
                            <span><i style={{ background: plot.colors.battery }} />Battery</span>
                            <span><i style={{ background: plot.colors.source }} />Source</span>
                        </div>
                    ) : null}
                </div>
                <div className="chart-area">
                    {plot ? <PlotlyChart className="chart" data={plot.traces} layout={plot.layout} config={plot.config} /> : null}
                    {loading ? <div className="chart-overlay"><span className="spinner" aria-label="Loading" /></div> : null}
                    {!loading && error ? (
                        <div className="chart-overlay message">
                            <TriangleAlert aria-hidden="true" />
                            <p>{error}</p>
                            <button type="button" className="btn" onClick={() => setReload(r => r + 1)}>Try again</button>
                        </div>
                    ) : null}
                    {!loading && !error && rows && !rows.length ? <div className="chart-overlay message"><p>No battery readings in this period.</p></div> : null}
                </div>
            </div>
        </div>
    )
}
