import { Badge, Box, Group, Stack, Text, Tooltip } from '@mantine/core';
import { IconAlertTriangle, IconCircleDashed, IconEye, IconHelpCircle, IconMinus, IconStethoscope } from '@tabler/icons-react';
import type { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import type { LatencyBinDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { CATEGORY_COLORS, formatNumber, logPosition, type Category } from '../../lib/analysis';

const CATEGORY_ICONS: Record<Category, ReactNode> = {
  SUSPICIOUS: <IconAlertTriangle size={12} />,
  WATCH: <IconEye size={12} />,
  NO_SIGNAL: <IconMinus size={12} />,
  NOT_ASSESSABLE: <IconHelpCircle size={12} />,
  TOO_LITTLE_DATA: <IconCircleDashed size={12} />,
};

/** Evidence category as a status badge: colour, icon and label together, never colour alone. */
export function EvidenceBadge({ category, size = 'sm' }: { category: string; size?: 'xs' | 'sm' | 'md' }) {
  const { t } = useTranslation();
  const key = category as Category;
  return (
    <Tooltip label={t(`analysis.categoryHints.${key}`)} multiline w={260} withArrow>
      <Badge
        size={size}
        color={CATEGORY_COLORS[key] ?? 'gray'}
        variant={key === 'SUSPICIOUS' ? 'filled' : 'light'}
        leftSection={CATEGORY_ICONS[key]}
        style={{ flexShrink: 0 }}
      >
        {t(`analysis.categories.${key}`)}
      </Badge>
    </Tooltip>
  );
}

/**
 * Observed ÷ expected on a log scale with its 95 % range and the reference line at 1.
 * A tiny forest plot: the line shows how unsure the estimate still is.
 */
export function RatioScale({
  ratio,
  low,
  high,
  category,
  width = 168,
}: {
  ratio: number | null;
  low: number | null;
  high: number | null;
  category: string;
  width?: number;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  if (ratio === null || low === null || high === null) return null;
  const height = 22;
  const pad = 6;
  const x = (value: number) => pad + logPosition(value) * (width - 2 * pad);
  const color = `var(--mantine-color-${CATEGORY_COLORS[category as Category] ?? 'gray'}-${category === 'WATCH' ? 6 : 7})`;
  return (
    <Tooltip
      label={`${t('analysis.ratio', { value: formatNumber(ratio, locale) })} (${t('analysis.ratioRange', {
        low: formatNumber(low, locale),
        high: formatNumber(high, locale),
      })}) · ${t('analysis.ratioHint')}`}
      multiline
      w={260}
      withArrow
    >
      <svg width={width} height={height} role="img" aria-label={t('analysis.ratioHint')} style={{ display: 'block' }}>
        <line x1={pad} x2={width - pad} y1={height / 2} y2={height / 2} stroke="var(--mcas-outline-variant)" strokeWidth={1} />
        <line x1={x(1)} x2={x(1)} y1={3} y2={height - 3} stroke="var(--mcas-on-surface-variant)" strokeWidth={1} />
        <line x1={x(low)} x2={x(high)} y1={height / 2} y2={height / 2} stroke={color} strokeWidth={2} strokeLinecap="round" />
        <circle cx={x(ratio)} cy={height / 2} r={4.5} fill={color} stroke="var(--mcas-card)" strokeWidth={2} />
      </svg>
    </Tooltip>
  );
}

/** Reactions per latency window: observed as a bar, expected as a tick on the same scale. */
export function LatencyBars({ bins }: { bins: LatencyBinDto[] }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const max = Math.max(1, ...bins.map((bin) => Math.max(bin.observed, bin.expected)));
  return (
    <Stack gap={4}>
      <Text size="xs" c="dimmed">
        {t('analysis.latencyHint')}
      </Text>
      {bins.map((bin) => (
        <Tooltip
          key={bin.window}
          label={`${t(`analysis.windows.${bin.window}`)}: ${t('analysis.counts', { observed: bin.observed, n: bin.n })} · ${t('analysis.expected', {
            value: formatNumber(bin.expected, locale),
          })}`}
          withArrow
        >
          <Group gap={8} wrap="nowrap">
            <Text size="xs" w={52} ta="right" style={{ flexShrink: 0, fontVariantNumeric: 'tabular-nums' }}>
              {t(`analysis.windows.${bin.window}`)}
            </Text>
            <Box pos="relative" h={10} style={{ flex: 1, minWidth: 80 }}>
              <Box
                pos="absolute"
                left={0}
                top={1}
                h={8}
                w={`${(bin.observed / max) * 100}%`}
                bg="var(--mantine-primary-color-filled)"
                style={{ borderRadius: '0 4px 4px 0' }}
              />
              <Box
                pos="absolute"
                top={-2}
                h={14}
                w={2}
                left={`calc(${(bin.expected / max) * 100}% - 1px)`}
                bg="var(--mantine-color-text)"
                style={{ borderRadius: 1, boxShadow: '0 0 0 2px var(--mcas-card)' }}
              />
            </Box>
            <Text size="xs" w={72} style={{ flexShrink: 0, fontVariantNumeric: 'tabular-nums', whiteSpace: 'nowrap' }}>
              {bin.observed} / {formatNumber(bin.expected, locale)}
            </Text>
          </Group>
        </Tooltip>
      ))}
    </Stack>
  );
}

/** "Talk to a doctor first": a severe reaction or airway/circulation symptoms followed this candidate. Never cut off: a table column makes room for it. */
export function SevereBadge() {
  const { t } = useTranslation();
  return (
    <Tooltip label={t('analysis.severe')} multiline w={280} withArrow>
      <Badge size="xs" color="red" variant="outline" leftSection={<IconStethoscope size={12} />} miw="max-content" style={{ flexShrink: 0 }}>
        {t('analysis.severeShort')}
      </Badge>
    </Tooltip>
  );
}
