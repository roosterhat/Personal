import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
    Settings as SettingsIcon, RefreshCw, ChevronLeft, ChevronRight, Droplets, Thermometer, Waves, TriangleAlert
} from "lucide-react";
import Settings from './Settings';
import Battery from './Battery';
import Segmented from './Segmented';
import Switch from './Switch';
import { loess, parseUtc, addScale, endOfToday } from '../utility';
import * as api from '../api';
import {
    PlotlyChart, baseConfig, baseLayout, alpha, cleanSeries, extent, medianStep, smoothSegments, themeColors, toPlotDate, withGaps,
    useIsDark, useIsMobile, useIsTouch
} from '../chart';

const SCALES = [
    { value: "day", label: "Day" },
    { value: "week", label: "Week" },
    { value: "month", label: "Month" },
    { value: "year", label: "Year" },
];

const VIEWS = [
    { value: "full", label: "Raw" },
    { value: "hour", label: "Hourly" },
    { value: "day", label: "Daily" },
];

// Which resolutions make sense for each range (raw data for a month+ is far too heavy, daily for one day is a single point)
const ALLOWED_VIEWS = {
    day: ["full", "hour"],
    week: ["full", "hour", "day"],
    month: ["hour", "day"],
    year: ["hour", "day"],
};

const REFRESH_MS = 60000;

const fmtDay = new Intl.DateTimeFormat(undefined, { month: "short", day: "numeric" });
const fmtDayLong = new Intl.DateTimeFormat(undefined, { weekday: "short", month: "short", day: "numeric", year: "numeric" });
const fmtDayYear = new Intl.DateTimeFormat(undefined, { month: "short", day: "numeric", year: "numeric" });

function rangeLabel(start, end, scale) {
    const last = new Date(end.getTime() - 1);   // `end` is exclusive (midnight after the last day)
    if (scale === "day") return fmtDayLong.format(last);
    return `${fmtDay.format(start)} – ${fmtDayYear.format(last)}`;
}

const fmt = (v, digits = 1) => (v == null || !Number.isFinite(v) ? "--" : v.toFixed(digits));
const signed = (v) => (v == null || !Number.isFinite(v) ? "--" : (v > 0 ? "+" : v < 0 ? "−" : "") + Math.abs(v).toFixed(1));

/** Turn the API payload into Plotly traces + summary numbers. */
function buildPlot({ payload, settings, mobile, colors, showTrend, pan }) {
    const { start, end, viewType } = payload;
    const rows = payload.data;
    const values = rows.map(r => r[0]).filter(v => v != null);
    const average = payload.metadata.average ?? (values.length ? values.reduce((a, b) => a + b, 0) / values.length : 0);
    const useF = settings.temperatureUnit === "F";
    const accuracy = showTrend ? Number(settings.trendlineAccuracy) || 0 : 0;

    const times = rows.map(r => parseUtc(r[2]).getTime());
    const level = rows.map(r => (r[0] == null ? null : average - r[0]));    // relative to the long-term average
    const temp = rows.map(r => (r[1] == null ? null : (useF ? r[1] * 9 / 5 + 32 : r[1])));
    const step = medianStep(times);

    const traces = [];
    const addSeries = ({ values: ys, name, color, yaxis, unit }) => {
        const s = cleanSeries(times, ys);
        const smooth = accuracy > 0 ? smoothSegments(s.x, s.y, step, accuracy, loess) : null;
        const raw = withGaps(s.x, s.y, step);
        traces.push({
            x: raw.x, y: raw.y, yaxis, type: "scatter", mode: "lines", name, connectgaps: false,
            line: { color: smooth ? alpha(color, 0.45) : color, width: 2, shape: "linear" },
            hovertemplate: `%{y:.1f}${unit}<extra>${name}</extra>`,
        });
        if (smooth) {
            const t = withGaps(s.x, smooth, step);
            traces.push({
                x: t.x, y: t.y, yaxis, type: "scatter", mode: "lines", name: name + " trend", connectgaps: false,
                line: { color, width: 2.5, dash: "dot" }, hoverinfo: "skip",
            });
        }
        return s;
    };

    const levelSeries = addSeries({ values: level, name: "Level", color: colors.level, yaxis: "y", unit: " cm" });
    const tempSeries = addSeries({ values: temp, name: "Temperature", color: colors.temp, yaxis: "y2", unit: useF ? "°F" : "°C" });

    // y ranges: level always spans at least ±5 cm around the average; temperature hugs the data
    const [lvLo, lvHi] = extent(levelSeries.y, -5, 5);
    const lvPad = (lvHi - lvLo) * 0.06;
    let tRange;
    if (tempSeries.y.length) {
        const [tLo, tHi] = extent(tempSeries.y);
        const tPad = Math.max(2, (tHi - tLo) * 0.15);
        tRange = [tLo - tPad, tHi + tPad];
    }

    // x range: the selected period, trimmed to the data that exists and to "now" for the current period
    const now = Date.now();
    let xStart = start.getTime();
    let xEnd = end.getTime();
    if (times.length) {
        xStart = Math.max(xStart, times[0]);
        xEnd = Math.min(xEnd, Math.max(now, times[times.length - 1]));
    }
    if (xEnd - xStart < 3600000) {
        xStart -= 1800000;
        xEnd += 1800000;
    }

    const layout = {
        ...baseLayout({
            mobile, colors,
            dragmode: pan ? "pan" : false,
            uirevision: `${start.getTime()}|${end.getTime()}|${viewType}`,
            xRange: [toPlotDate(xStart), toPlotDate(xEnd)],
            hoverformat: viewType === "day" ? "%a, %b %d" : "%a %b %d, %H:%M",
        }),
        yaxis: {
            range: [lvLo - lvPad, lvHi + lvPad],
            ticksuffix: " cm",
            gridcolor: colors.grid,
            zerolinecolor: alpha(colors.muted, 0.5),
            zeroline: true,
            fixedrange: mobile,
            automargin: true,
            tickfont: { color: colors.level },
        },
        yaxis2: {
            overlaying: "y",
            side: "right",
            range: tRange,
            ticksuffix: useF ? "°F" : "°C",
            showgrid: false,
            zeroline: false,
            fixedrange: mobile,
            automargin: true,
            tickfont: { color: colors.temp },
        },
    };
    layout.margin = mobile ? { l: 52, r: 46, t: 8, b: 32 } : { l: 70, r: 64, t: 12, b: 40 };
    if (!mobile) layout.yaxis.title = { text: "Relative water level", font: { color: colors.level } };

    const last = (arr) => (arr.length ? arr[arr.length - 1] : null);
    const [tMin, tMax] = tempSeries.y.length ? extent(tempSeries.y) : [null, null];
    const [lMin, lMax] = levelSeries.y.length ? extent(levelSeries.y) : [null, null];

    return {
        traces,
        layout,
        config: baseConfig({ mobile }),
        stats: {
            level: last(levelSeries.y), levelMin: lMin, levelMax: lMax,
            temp: last(tempSeries.y), tempMin: tMin, tempMax: tMax,
            unit: useF ? "°F" : "°C",
            count: levelSeries.y.length + tempSeries.y.length,
        },
    };
}

export default function Main() {
    const [settings, setSettings] = useState({});
    const [scale, setScale] = useState("day");
    const [viewType, setViewType] = useState("full");
    const [end, setEnd] = useState(endOfToday);
    const [payload, setPayload] = useState(null);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState("");
    const [reload, setReload] = useState(0);
    const [settingsOpen, setSettingsOpen] = useState(false);
    const [showTrend, setShowTrend] = useState(true);
    const [explore, setExplore] = useState(false);

    const mobile = useIsMobile();
    const touch = useIsTouch();
    const dark = useIsDark();

    const start = useMemo(() => addScale(end, -1, scale), [end, scale]);
    const live = end.getTime() >= endOfToday().getTime();

    // keep a ref so the refresh timer knows whether we are looking at the current period
    const liveRef = useRef(live);
    liveRef.current = live;

    /* settings */
    useEffect(() => {
        const controller = new AbortController();
        api.getSettings(controller.signal)
            .then(setSettings)
            .catch(e => { if (e.name !== "AbortError") console.error("Error fetching settings:", e); });
        return () => controller.abort();
    }, []);

    const saveSettings = useCallback(async (draft) => {
        const saved = await api.saveSettings(draft);
        setSettings(saved);
    }, []);

    /* data */
    useEffect(() => {
        const controller = new AbortController();
        setLoading(true);
        api.getMeasurements(start, end, viewType, controller.signal)
            .then(result => { setPayload({ ...result, start, end, viewType }); setError(""); setLoading(false); })
            .catch(e => {
                if (e.name === "AbortError") return;    // a newer request replaced this one
                console.error("Error fetching data:", e);
                setError(e.message || "Could not load data");
                setLoading(false);
            });
        return () => controller.abort();
    }, [start, end, viewType, reload]);

    // new readings arrive every few seconds: refresh quietly while viewing the current period
    useEffect(() => {
        const id = setInterval(() => {
            if (document.hidden || !liveRef.current) return;
            const eod = endOfToday();
            setEnd(prev => (prev.getTime() === eod.getTime() ? prev : eod));    // roll over at midnight
            setReload(n => n + 1);
        }, REFRESH_MS);
        return () => clearInterval(id);
    }, []);

    /* controls */
    const changeScale = (next) => {
        const allowed = ALLOWED_VIEWS[next];
        if (!allowed.includes(viewType)) setViewType(allowed.includes("hour") ? "hour" : allowed[0]);
        setScale(next);
        setEnd(endOfToday());
    };

    const step = (dir) => {
        const next = addScale(end, dir, scale);
        const eod = endOfToday();
        setEnd(next.getTime() > eod.getTime() ? eod : next);
    };

    const refresh = () => {
        setEnd(endOfToday());
        setReload(n => n + 1);
    };

    const viewOptions = VIEWS.map(v => ({ ...v, disabled: !ALLOWED_VIEWS[scale].includes(v.value) }));

    /* chart */
    const plot = useMemo(() => {
        if (!payload) return null;
        return buildPlot({ payload, settings, mobile, colors: themeColors(), showTrend, pan: !touch || explore });
    }, [payload, settings, mobile, touch, dark, showTrend, explore]);

    const stats = plot ? plot.stats : null;
    const noData = !!payload && !loading && !error && (!plot || plot.stats.count === 0);
    const trendAvailable = Number(settings.trendlineAccuracy) > 0;
    const initialLoad = loading && !payload;

    return (
        <div className="app">
            <header className="topbar">
                <div className="brand">
                    <span className="brand-icon"><Waves aria-hidden="true" /></span>
                    <div>
                        <h1>Stream</h1>
                        <p>Water level monitor</p>
                    </div>
                </div>
                <div className="topbar-actions">
                    <button type="button" className={"icon-btn" + (loading ? " spinning" : "")} onClick={refresh} aria-label="Refresh data" title="Refresh">
                        <RefreshCw />
                    </button>
                    <button type="button" className="icon-btn" onClick={() => setSettingsOpen(true)} aria-label="Open settings" title="Settings">
                        <SettingsIcon />
                    </button>
                </div>
            </header>

            <main>
                <section className="stats" aria-label="Current readings">
                    <div className="stat-card level">
                        <div className="stat-head"><Droplets aria-hidden="true" /><span>Water level</span></div>
                        <div className="stat-value">{signed(stats && stats.level)}<small>{stats && stats.level != null ? " cm" : ""}</small></div>
                        <div className="stat-sub">
                            {stats && stats.levelMin != null ? `Low ${signed(stats.levelMin)} · High ${signed(stats.levelMax)}` : "Relative to the average"}
                        </div>
                    </div>
                    <div className="stat-card temp">
                        <div className="stat-head"><Thermometer aria-hidden="true" /><span>Temperature</span></div>
                        <div className="stat-value">{fmt(stats && stats.temp)}<small>{stats && stats.temp != null ? stats.unit : ""}</small></div>
                        <div className="stat-sub">
                            {stats && stats.tempMin != null ? `Low ${fmt(stats.tempMin)} · High ${fmt(stats.tempMax)}` : "No readings"}
                        </div>
                    </div>
                    <Battery settings={settings} />
                </section>

                <section className="card chart-card">
                    <div className="toolbar">
                        <div className="range-nav">
                            <button type="button" className="icon-btn" onClick={() => step(-1)} aria-label={`Previous ${scale}`}><ChevronLeft /></button>
                            <div className="range-label" aria-live="polite">{rangeLabel(start, end, scale)}</div>
                            <button type="button" className="icon-btn" onClick={() => step(1)} disabled={live} aria-label={`Next ${scale}`}><ChevronRight /></button>
                        </div>
                        <div className="toolbar-controls">
                            <Segmented label="Time range" value={scale} onChange={changeScale} options={SCALES} />
                            <Segmented label="Resolution" value={viewType} onChange={setViewType} options={viewOptions} />
                        </div>
                        <div className="toolbar-extras">
                            <Switch label="Trend" checked={showTrend && trendAvailable} disabled={!trendAvailable} onChange={setShowTrend} />
                            {touch ? <Switch label="Explore" checked={explore} onChange={setExplore} /> : null}
                        </div>
                    </div>

                    <div className={"chart-area" + (loading && plot ? " stale" : "")}>
                        {plot ? <PlotlyChart className={"chart" + (!touch || explore ? " exploring" : "")} data={plot.traces} layout={plot.layout} config={plot.config} /> : null}
                        {initialLoad || (loading && noData) ? <div className="chart-overlay"><span className="spinner" aria-label="Loading" /></div> : null}
                        {error ? (
                            <div className="chart-overlay message">
                                <TriangleAlert aria-hidden="true" />
                                <p>{error}</p>
                                <button type="button" className="btn" onClick={() => setReload(n => n + 1)}>Try again</button>
                            </div>
                        ) : null}
                        {noData ? <div className="chart-overlay message"><p>No readings in this period.</p></div> : null}
                    </div>
                </section>
            </main>

            <Settings
                open={settingsOpen}
                settings={settings}
                onClose={() => setSettingsOpen(false)}
                onSave={saveSettings}
            />
        </div>
    );
}
