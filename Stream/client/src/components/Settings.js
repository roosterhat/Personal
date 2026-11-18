import React, { useEffect, useRef, useState } from 'react'
import { X as XIcon } from 'lucide-react'
import Segmented from './Segmented';

// [key, label, hint, min, max, step]
const GROUPS = [
    {
        title: "Sensor intervals",
        fields: [
            ["ultrasonicPeriod", "Water level", "Seconds between distance readings", 1, 86400, 1],
            ["temperaturePeriod", "Temperature", "Seconds between temperature readings", 2, 86400, 1],
            ["ADSPeriod", "Battery", "Seconds between voltage readings", 1, 86400, 1],
        ]
    },
    {
        title: "Charts",
        fields: [
            ["trendlineAccuracy", "Trend smoothing", "Share of points used per fit (0 – 1). Higher is smoother, 0 hides the trend lines.", 0, 1, 0.01],
        ]
    },
    {
        title: "Battery",
        fields: [
            ["batteryMin", "Empty voltage", "Voltage shown as 0%", 0, 100, 0.01],
            ["batteryMax", "Full voltage", "Voltage shown as 100%", 0, 100, 0.01],
        ]
    }
]

const toDraft = (settings) => {
    const draft = {};
    for (const g of GROUPS) for (const f of g.fields) draft[f[0]] = settings[f[0]] ?? "";
    draft.temperatureUnit = settings.temperatureUnit === "F" ? "F" : "C";
    return draft;
}

function validate(draft) {
    const errors = {};
    for (const g of GROUPS) {
        for (const [key, , , min, max] of g.fields) {
            const raw = String(draft[key]).trim();
            const n = Number(raw);
            if (raw === "" || !Number.isFinite(n)) errors[key] = "Enter a number";
            else if (n < min || n > max) errors[key] = `Must be between ${min} and ${max}`;
        }
    }
    if (!errors.batteryMin && !errors.batteryMax && Number(draft.batteryMin) >= Number(draft.batteryMax)) {
        errors.batteryMax = "Must be higher than the empty voltage";
    }
    return errors;
}

export default function Settings({ open, settings, onClose, onSave }) {
    const [draft, setDraft] = useState(() => toDraft(settings));
    const [saving, setSaving] = useState(false);
    const [error, setError] = useState("");
    const [touched, setTouched] = useState(false);
    const panelRef = useRef(null);

    // start from the saved values every time the panel opens
    useEffect(() => {
        if (open) {
            setDraft(toDraft(settings));
            setError("");
            setTouched(false);
            const first = panelRef.current && panelRef.current.querySelector("input");
            if (first) first.focus({ preventScroll: true });
        }
    }, [open]); // eslint-disable-line react-hooks/exhaustive-deps

    useEffect(() => {
        if (!open) return;
        const onKey = (e) => { if (e.key === "Escape") onClose(); };
        document.addEventListener("keydown", onKey);
        return () => document.removeEventListener("keydown", onKey);
    }, [open, onClose]);

    if (!open) return null;

    const errors = validate(draft);
    const set = (key, value) => setDraft(d => ({ ...d, [key]: value }));

    const submit = async (e) => {
        e.preventDefault();
        setTouched(true);
        if (Object.keys(errors).length) return;
        setSaving(true);
        setError("");
        try {
            await onSave(draft);
            onClose();
        } catch (err) {
            setError(err.message || "Could not save settings");
        } finally {
            setSaving(false);
        }
    }

    return (
        <div className="overlay" onMouseDown={(e) => { if (e.target === e.currentTarget) onClose(); }}>
            <form className="sheet settings" role="dialog" aria-modal="true" aria-labelledby="settings-title" ref={panelRef} onSubmit={submit} noValidate>
                <div className="sheet-header">
                    <h2 id="settings-title">Settings</h2>
                    <button type="button" className="icon-btn" onClick={onClose} aria-label="Close settings"><XIcon /></button>
                </div>

                <div className="sheet-body">
                    <fieldset>
                        <legend>Display</legend>
                        <div className="field">
                            <div className="field-label">
                                <span>Temperature unit</span>
                            </div>
                            <Segmented
                                label="Temperature unit"
                                value={draft.temperatureUnit}
                                onChange={v => set("temperatureUnit", v)}
                                options={[{ value: "C", label: "°C" }, { value: "F", label: "°F" }]}
                            />
                        </div>
                    </fieldset>

                    {GROUPS.map(g => (
                        <fieldset key={g.title}>
                            <legend>{g.title}</legend>
                            {g.fields.map(([key, label, hint, min, max, step]) => (
                                <label className="field" key={key}>
                                    <div className="field-label">
                                        <span>{label}</span>
                                        <small>{hint}</small>
                                    </div>
                                    <input
                                        type="number"
                                        inputMode="decimal"
                                        min={min}
                                        max={max}
                                        step={step}
                                        value={draft[key]}
                                        aria-invalid={touched && !!errors[key]}
                                        onChange={e => set(key, e.target.value)}
                                    />
                                    {touched && errors[key] ? <span className="field-error">{errors[key]}</span> : null}
                                </label>
                            ))}
                        </fieldset>
                    ))}
                </div>

                <div className="sheet-footer">
                    {error ? <div className="form-error" role="alert">{error}</div> : null}
                    <button type="button" className="btn" onClick={onClose}>Cancel</button>
                    <button type="submit" className="btn primary" disabled={saving}>{saving ? "Saving…" : "Save"}</button>
                </div>
            </form>
        </div>
    )
}
