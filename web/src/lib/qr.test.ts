import { describe, expect, it } from 'vitest';
import { formatCountdown, qrPath, QR_QUIET_ZONE } from './qr';

describe('QR code drawing', () => {
  it('draws one rectangle per horizontal run of dark modules, shifted by the quiet zone', () => {
    expect(qrPath(['110', '011'])).toBe(`M${QR_QUIET_ZONE} ${QR_QUIET_ZONE}h2v1h-2zM${QR_QUIET_ZONE + 1} ${QR_QUIET_ZONE + 1}h2v1h-2z`);
    expect(qrPath(['101'], 0)).toBe('M0 0h1v1h-1zM2 0h1v1h-1z');
    expect(qrPath(['000', '000'])).toBe('');
  });

  it('counts down to zero and never below', () => {
    expect(formatCountdown(10 * 60_000, 0)).toBe('10:00');
    expect(formatCountdown(65_500, 0)).toBe('1:05');
    expect(formatCountdown(1_000, 5_000)).toBe('0:00');
  });
});
