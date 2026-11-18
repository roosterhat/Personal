import React from 'react'

export default function Switch({ checked, onChange, label, disabled }) {
    return (
        <button
            type="button"
            role="switch"
            aria-checked={!!checked}
            disabled={disabled}
            className={"switch" + (checked ? " on" : "")}
            onClick={() => onChange(!checked)}
        >
            <span className="switch-track"><span className="switch-thumb" /></span>
            {label ? <span className="switch-label">{label}</span> : null}
        </button>
    )
}
