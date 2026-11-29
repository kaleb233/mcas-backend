import type { QrCodeDto } from '../api/types.gen';
import { QR_QUIET_ZONE, qrPath } from '../lib/qr';

/** Black on white in both color schemes – scanners need the contrast. */
export function QrCode({ qr, label, size = 220 }: { qr: QrCodeDto; label: string; size?: number }) {
  const total = qr.size + 2 * QR_QUIET_ZONE;
  return (
    <svg role="img" aria-label={label} width={size} height={size} viewBox={`0 0 ${total} ${total}`} shapeRendering="crispEdges" style={{ borderRadius: 8 }}>
      <rect width={total} height={total} fill="#ffffff" />
      <path d={qrPath(qr.modules)} fill="#000000" />
    </svg>
  );
}
