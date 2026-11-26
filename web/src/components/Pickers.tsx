import { Group, Text, Tooltip, UnstyledButton, useComputedColorScheme } from '@mantine/core';
import { useTranslation } from 'react-i18next';
import { contrastText, energyColor, ENERGY_LEVELS, formatSg, SG_STEPS } from '../lib/colors';

interface EnergyPickerProps {
  value: number | null;
  onChange: (value: number | null) => void;
  size?: number;
}

/** −3 … +3 chips in the app's energy colours; clicking the selected chip clears it. */
export function EnergyPicker({ value, onChange, size = 40 }: EnergyPickerProps) {
  const { t } = useTranslation();
  const dark = useComputedColorScheme('light') === 'dark';
  return (
    <Group gap={6} wrap="nowrap" role="radiogroup" aria-label={t('journal.energy')}>
      {ENERGY_LEVELS.map((level) => {
        const selected = value === level;
        const color = energyColor(level, dark);
        return (
          <Tooltip key={level} label={t(`energyLabels.${level}`)} withArrow>
            <UnstyledButton
              role="radio"
              aria-checked={selected}
              aria-label={`${level > 0 ? '+' : ''}${level} ${t(`energyLabels.${level}`)}`}
              onClick={() => onChange(selected ? null : level)}
              style={{
                width: size,
                height: size,
                borderRadius: '50%',
                background: color,
                color: contrastText(color),
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                fontWeight: 700,
                fontSize: 14,
                transform: selected ? 'scale(1.15)' : 'scale(1)',
                opacity: value === null || selected ? 1 : 0.45,
                boxShadow: selected ? '0 0 0 3px var(--mantine-color-body), 0 0 0 5px var(--mantine-primary-color-filled)' : 'none',
                transition: 'transform 140ms ease, opacity 140ms ease',
              }}
            >
              {level > 0 ? `+${level}` : level}
            </UnstyledButton>
          </Tooltip>
        );
      })}
    </Group>
  );
}

interface SgPickerProps {
  value: number | null;
  onChange: (value: number | null) => void;
}

/** Combur-10 style urine specific gravity scale (1.000 – 1.030). */
export function SgPicker({ value, onChange }: SgPickerProps) {
  const { t } = useTranslation();
  return (
    <Group gap={4} wrap="nowrap" role="radiogroup" aria-label={t('journal.urineSg')}>
      {SG_STEPS.map((step) => {
        const selected = value !== null && Math.abs(value - step.value) < 0.0001;
        return (
          <UnstyledButton
            key={step.value}
            role="radio"
            aria-checked={selected}
            aria-label={formatSg(step.value)}
            onClick={() => onChange(selected ? null : step.value)}
            style={{
              flex: 1,
              minWidth: 36,
              height: 34,
              borderRadius: 8,
              background: step.color,
              color: contrastText(step.color),
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              opacity: value === null || selected ? 1 : 0.45,
              boxShadow: selected ? '0 0 0 2px var(--mantine-color-body), 0 0 0 4px var(--mantine-primary-color-filled)' : 'none',
            }}
          >
            <Text size="10px" fw={700}>
              {formatSg(step.value)}
            </Text>
          </UnstyledButton>
        );
      })}
    </Group>
  );
}

export function EnergyDot({ value, size = 22 }: { value: number | null | undefined; size?: number }) {
  const dark = useComputedColorScheme('light') === 'dark';
  const color = energyColor(value, dark);
  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        justifyContent: 'center',
        width: size,
        height: size,
        borderRadius: '50%',
        background: color,
        color: contrastText(color),
        fontSize: 11,
        fontWeight: 700,
      }}
    >
      {value === null || value === undefined ? '' : value > 0 ? `+${value}` : value}
    </span>
  );
}
