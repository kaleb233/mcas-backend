// Colour scales of the Android app (ui/theme/Color.kt, UrinSGSelector.kt).

const energyLight: Record<number, string> = {
  [-3]: '#C62828',
  [-2]: '#E64A19',
  [-1]: '#F9A825',
  0: '#9E9E9E',
  1: '#9CCC65',
  2: '#66BB6A',
  3: '#2E7D32',
};

const energyDark: Record<number, string> = {
  [-3]: '#FF8A80',
  [-2]: '#FFAB91',
  [-1]: '#FFE082',
  0: '#BDBDBD',
  1: '#C5E1A5',
  2: '#A5D6A7',
  3: '#81C784',
};

export const ENERGY_LEVELS = [-3, -2, -1, 0, 1, 2, 3] as const;

export function energyColor(level: number | null | undefined, dark: boolean): string {
  if (level === null || level === undefined) return dark ? '#3A3F3D' : '#E0E0E0';
  const clamped = Math.max(-3, Math.min(3, Math.round(level)));
  return (dark ? energyDark : energyLight)[clamped];
}

/** Black or white text, whichever reads better on [hex]. */
export function contrastText(hex: string): string {
  const value = hex.replace('#', '');
  const [r, g, b] = [0, 2, 4].map((i) => parseInt(value.slice(i, i + 2), 16) / 255);
  const lin = (c: number) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4);
  const luminance = 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b);
  return luminance > 0.179 ? 'rgba(0,0,0,0.8)' : '#ffffff';
}

export const SG_STEPS: { value: number; color: string }[] = [
  { value: 1.0, color: '#1A1A2E' },
  { value: 1.005, color: '#2D4A3E' },
  { value: 1.01, color: '#4A8C5C' },
  { value: 1.015, color: '#7AB648' },
  { value: 1.02, color: '#9EC840' },
  { value: 1.025, color: '#C8A83E' },
  { value: 1.03, color: '#D4A017' },
];

export function formatSg(value: number | null | undefined): string {
  return value === null || value === undefined ? '–' : value.toFixed(3).replace('.', ',');
}

export const TAG_CATEGORY_COLORS: Record<string, string> = {
  TRIGGER: 'orange',
  ACTIVITY: 'blue',
  SYMPTOM: 'red',
  ENVIRONMENT: 'grape',
  OTHER: 'gray',
};

export const TOLERANCE_COLORS: Record<string, string> = {
  UNKNOWN: 'gray',
  SAFE: 'green',
  DOSE_DEPENDENT: 'yellow',
  AVOID: 'red',
  TESTING: 'blue',
};
