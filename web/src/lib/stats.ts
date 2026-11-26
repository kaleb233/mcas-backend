/** Trailing moving average over [window] points; null values are skipped, gaps stay null. */
export function movingAverage(values: (number | null)[], window = 7): (number | null)[] {
  return values.map((_, index) => {
    const slice = values.slice(Math.max(0, index - window + 1), index + 1).filter((v): v is number => v !== null);
    if (slice.length < Math.ceil(window / 2)) return null;
    return slice.reduce((sum, v) => sum + v, 0) / slice.length;
  });
}

export function average(values: (number | null | undefined)[]): number | null {
  const present = values.filter((v): v is number => v !== null && v !== undefined);
  if (present.length === 0) return null;
  return present.reduce((sum, v) => sum + v, 0) / present.length;
}

export function round(value: number | null, digits = 1): number | null {
  if (value === null) return null;
  const factor = 10 ** digits;
  return Math.round(value * factor) / factor;
}
