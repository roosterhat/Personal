function uuidv4() {
    return ([1e7] + -1e3 + -4e3 + -8e3 + -1e11).replace(/[018]/g, c =>
        (c ^ crypto.getRandomValues(new Uint8Array(1))[0] & 15 >> c / 4).toString(16)
    );
}

function tricube(x) {
    const tmp = 1 - x * x * x;
    return tmp * tmp * tmp;
}

/**
 * LOESS smoothing of yval over xval (xval must be ascending).
 * `bandwidth` is the fraction (0-1) of points used for each local fit.
 * Returns a copy of yval untouched when smoothing is switched off (bandwidth <= 0) or there is too little data.
 */
function loess(xval, yval, bandwidth) {
    const n = xval.length;
    if (!(bandwidth > 0) || n < 3) return yval.slice();

    const span = Math.min(n, Math.max(3, Math.floor(bandwidth * n)));
    const res = new Array(n);
    let left = 0;
    let right = span - 1;

    for (let i = 0; i < n; i++) {
        const x = xval[i];

        // slide the window so it stays centred on x
        while (right < n - 1 && xval[right + 1] - x < x - xval[left]) {
            left++;
            right++;
        }

        const maxDist = Math.max(x - xval[left], xval[right] - x);
        if (maxDist === 0) {
            res[i] = yval[i];
            continue;
        }

        let sumWeights = 0, sumX = 0, sumXSquared = 0, sumY = 0, sumXY = 0;
        for (let k = left; k <= right; k++) {
            const xk = xval[k];
            const yk = yval[k];
            const w = tricube(Math.abs(xk - x) / maxDist);
            const xkw = xk * w;
            sumWeights += w;
            sumX += xkw;
            sumXSquared += xk * xkw;
            sumY += yk * w;
            sumXY += yk * xkw;
        }

        const meanX = sumX / sumWeights;
        const meanY = sumY / sumWeights;
        const meanXY = sumXY / sumWeights;
        const meanXSquared = sumXSquared / sumWeights;

        const beta = meanXSquared === meanX * meanX ? 0 : (meanXY - meanX * meanY) / (meanXSquared - meanX * meanX);
        const alpha = meanY - beta * meanX;

        const val = beta * x + alpha;
        res[i] = Number.isFinite(val) ? val : yval[i];
    }

    return res;
}

/** Server timestamps are UTC. Parse them as UTC even when the string has no zone designator. */
function parseUtc(value) {
    if (value instanceof Date) return value;
    const s = String(value);
    return new Date(/(?:[zZ]|[+-]\d\d:?\d\d)$/.test(s) || /^\d{4}-\d\d-\d\d$/.test(s) ? s : s + "Z");
}

/** Move a date by whole days/weeks/months/years, in local time (so DST and short months behave). */
function addScale(date, amount, scale) {
    const d = new Date(date.getTime());
    if (scale === "day") {
        d.setDate(d.getDate() + amount);
    } else if (scale === "week") {
        d.setDate(d.getDate() + amount * 7);
    } else {
        const months = scale === "year" ? amount * 12 : amount;
        const day = d.getDate();
        d.setDate(1);
        d.setMonth(d.getMonth() + months);
        const daysInMonth = new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate();
        d.setDate(Math.min(day, daysInMonth));
    }
    return d;
}

/** Local midnight at the end of today: the (exclusive) upper bound of "today". */
function endOfToday() {
    const d = new Date();
    d.setHours(0, 0, 0, 0);
    d.setDate(d.getDate() + 1);
    return d;
}

export { uuidv4, loess, parseUtc, addScale, endOfToday }
