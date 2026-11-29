/** Modules around the code that must stay light, so scanners find its edges. */
export const QR_QUIET_ZONE = 4;

/**
 * SVG path of the dark modules of a QR code (rows of '0'/'1' as sent by the server), one rectangle per horizontal
 * run, shifted by the quiet zone.
 */
export function qrPath(modules: string[], quiet = QR_QUIET_ZONE): string {
  const parts: string[] = [];
  modules.forEach((row, y) => {
    let x = 0;
    while (x < row.length) {
      if (row[x] !== '1') {
        x++;
        continue;
      }
      const start = x;
      while (x < row.length && row[x] === '1') x++;
      const run = x - start;
      parts.push(`M${start + quiet} ${y + quiet}h${run}v1h-${run}z`);
    }
  });
  return parts.join('');
}

/** "9:05" for the time left until [expiresAt] (whole seconds left); "0:00" once it has passed. */
export function formatCountdown(expiresAt: number, now: number): string {
  const seconds = Math.max(0, Math.floor((expiresAt - now) / 1000));
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
}
