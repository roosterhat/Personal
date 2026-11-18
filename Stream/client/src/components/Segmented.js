import React from 'react'

/** Compact radio-style button group. options: [{ value, label, disabled? }] */
export default function Segmented({ label, options, value, onChange }) {
    return (
        <div className="segmented" role="radiogroup" aria-label={label}>
            {options.map(o => (
                <button
                    key={o.value}
                    type="button"
                    role="radio"
                    aria-checked={value === o.value}
                    disabled={o.disabled}
                    className={value === o.value ? "active" : ""}
                    onClick={() => onChange(o.value)}
                >
                    {o.label}
                </button>
            ))}
        </div>
    )
}
