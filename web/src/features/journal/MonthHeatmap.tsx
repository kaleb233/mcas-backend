import { ActionIcon, Box, Group, Paper, SimpleGrid, Stack, Text, Tooltip, useComputedColorScheme } from '@mantine/core';
import { IconChevronLeft, IconChevronRight } from '@tabler/icons-react';
import dayjs from 'dayjs';
import { useMemo } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useDays } from '../../api/hooks';
import type { DaySummaryDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { contrastText, energyColor } from '../../lib/colors';
import { ISO, today } from '../../lib/dates';

interface Props {
  month: string; // YYYY-MM
  selected: string;
  onSelect: (date: string) => void;
  onMonthChange: (month: string) => void;
}

/** Month calendar coloured by energy level, with a red dot on days that have symptom tags. */
export function MonthHeatmap({ month, selected, onSelect, onMonthChange }: Props) {
  const { t } = useTranslation();
  const dark = useComputedColorScheme('light') === 'dark';
  const start = dayjs(`${month}-01`);
  const end = start.endOf('month');
  const days = useDays(start.format(ISO), end.format(ISO));
  const catalog = useCatalog();
  const locale = currentLocale();
  const todayIso = today();

  const symptomTags = useMemo(
    () => new Set(catalog.data?.tags.filter((tag) => tag.category === 'SYMPTOM').map((tag) => tag.id) ?? []),
    [catalog.data],
  );
  const byDate = useMemo(() => new Map((days.data ?? []).map((d) => [d.date, d])), [days.data]);

  const weekdayNames = useMemo(() => {
    const formatter = new Intl.DateTimeFormat(locale, { weekday: 'short' });
    return Array.from({ length: 7 }, (_, i) => formatter.format(dayjs('2024-01-01').add(i, 'day').toDate()));
  }, [locale]);

  const leading = (start.day() + 6) % 7;
  const cells: (string | null)[] = [
    ...Array.from({ length: leading }, () => null),
    ...Array.from({ length: end.date() }, (_, i) => start.add(i, 'day').format(ISO)),
  ];
  const isCurrentMonth = start.isSame(dayjs(), 'month');

  return (
    <Paper className="mcas-card" p="md">
      <Stack gap="sm">
        <Group justify="space-between">
          <ActionIcon variant="subtle" onClick={() => onMonthChange(start.subtract(1, 'month').format('YYYY-MM'))} aria-label="‹">
            <IconChevronLeft size={18} />
          </ActionIcon>
          <Text fw={700}>{new Intl.DateTimeFormat(locale, { month: 'long', year: 'numeric' }).format(start.toDate())}</Text>
          <ActionIcon
            variant="subtle"
            disabled={isCurrentMonth}
            onClick={() => onMonthChange(start.add(1, 'month').format('YYYY-MM'))}
            aria-label="›"
          >
            <IconChevronRight size={18} />
          </ActionIcon>
        </Group>
        <SimpleGrid cols={7} spacing={4} verticalSpacing={4}>
          {weekdayNames.map((name) => (
            <Text key={name} size="xs" c="dimmed" ta="center" fw={600}>
              {name}
            </Text>
          ))}
          {cells.map((date, index) => {
            if (!date) return <Box key={`empty-${index}`} />;
            const summary = byDate.get(date);
            const energy = summary?.dailyLog?.energyLevel;
            const background = energyColor(energy, dark);
            const future = date > todayIso;
            const hasSymptoms = (summary?.reactionCount ?? 0) > 0 || (summary?.tagIds.some((id) => symptomTags.has(id)) ?? false);
            return (
              <Tooltip key={date} label={<DayTooltip summary={summary} />} disabled={!summary} withArrow openDelay={300}>
                <Box
                  className="mcas-heatmap-cell"
                  data-today={date === todayIso}
                  data-selected={date === selected}
                  data-future={future}
                  style={{ background, color: contrastText(background) }}
                  onClick={() => !future && onSelect(date)}
                  aria-label={date}
                  role="button"
                >
                  {Number(date.slice(8))}
                  {hasSymptoms && <span className="mcas-symptom-dot" />}
                </Box>
              </Tooltip>
            );
          })}
        </SimpleGrid>
        <Group gap={4} justify="center">
          <Text size="xs" c="dimmed">
            {t('journal.energy')}
          </Text>
          {[-3, -2, -1, 0, 1, 2, 3].map((level) => (
            <Box key={level} w={14} h={14} style={{ borderRadius: 4, background: energyColor(level, dark) }} />
          ))}
        </Group>
      </Stack>
    </Paper>
  );
}

function DayTooltip({ summary }: { summary?: DaySummaryDto }) {
  const { t } = useTranslation();
  if (!summary) return null;
  const total = summary.fluidDayMl + summary.fluidNightMl;
  return (
    <Stack gap={0}>
      {summary.dailyLog?.energyLevel !== null && summary.dailyLog?.energyLevel !== undefined && (
        <Text size="xs">
          {t('journal.energy')}: {summary.dailyLog.energyLevel}
        </Text>
      )}
      <Text size="xs">
        {t('journal.fluidTotal')}: {total} ml
      </Text>
      <Text size="xs">
        {t('journal.meals')}: {summary.mealCount}
      </Text>
    </Stack>
  );
}
