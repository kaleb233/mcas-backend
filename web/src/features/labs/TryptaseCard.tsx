import { Anchor, Badge, Collapse, Group, Paper, Stack, Table, Text, Title, UnstyledButton } from '@mantine/core';
import { IconAlertTriangle, IconChevronDown, IconInfoCircle } from '@tabler/icons-react';
import { useNavigate } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import type { TryptaseBaselineDto, TryptaseRuleDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatDateShort, timeOf } from '../../lib/dates';
import { comparatorSymbol, formatNumber, OUTCOME_COLORS, ruleFormula, TIMING_COLORS } from '../../lib/labs';

function latencyText(minutes: number, locale: string): string {
  if (Math.abs(minutes) < 120) return `${minutes} min`;
  return `${formatNumber(Math.round((minutes / 60) * 10) / 10, locale)} h`;
}

function BaselineNote({ baseline }: { baseline: TryptaseBaselineDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  if (!baseline.afterReaction) return null;
  const hours = baseline.hoursAfterReaction;
  return (
    <Text size="xs" c="orange">
      {hours === null || hours === undefined
        ? t('tryptase.afterReaction')
        : hours === 0
          ? t('tryptase.during')
          : t('tryptase.hoursAfter', { hours: formatNumber(hours, locale) })}
    </Text>
  );
}

/** One acute tryptase value: the arithmetic, its timing and every caveat that applies. */
export function TryptaseRuleItem({ rule, showReactionLink = true }: { rule: TryptaseRuleDto; showReactionLink?: boolean }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const value = rule.value === null || rule.value === undefined ? '' : `${comparatorSymbol(rule.comparator)} ${formatNumber(rule.value, locale)}`.trim();
  const episodeId = rule.episodeId;
  return (
    <Stack gap={6}>
      <Group justify="space-between" wrap="wrap" gap="xs">
        <Text fw={600}>
          {formatDateShort(rule.date, locale)}
          {rule.timestamp ? ` ${timeOf(rule.timestamp)}` : ''} · {t('tryptase.acute')} {value} {rule.unit}
        </Text>
        <Badge color={OUTCOME_COLORS[rule.outcome] ?? 'gray'} variant={rule.outcome === 'MET' ? 'filled' : 'light'}>
          {t(`tryptase.outcome.${rule.outcome}`)}
        </Badge>
      </Group>
      {rule.baseline && (
        <Stack gap={0}>
          <Text size="sm">
            {t('tryptase.baselineFrom', { date: formatDateShort(rule.baseline.date, locale) })}: {t('tryptase.threshold')}{' '}
            <Text span ff="monospace" fw={600}>
              {ruleFormula(rule, locale)} {rule.unit}
            </Text>
          </Text>
          <BaselineNote baseline={rule.baseline} />
        </Stack>
      )}
      <Text size="sm" c="dimmed">
        {t(`tryptase.explain.${rule.outcome}`)}
      </Text>
      <Group gap="xs">
        <Badge variant="light" color={TIMING_COLORS[rule.timing] ?? 'gray'}>
          {t(`tryptase.timing.${rule.timing}`)}
          {rule.latencyMin !== null && rule.latencyMin !== undefined ? ` · ${t('tryptase.latency', { value: latencyText(rule.latencyMin, locale) })}` : ''}
        </Badge>
        {showReactionLink && episodeId && (
          <Anchor size="sm" onClick={() => void navigate({ to: '/reactions', search: { episode: episodeId } })}>
            {t('labs.openReaction')}
          </Anchor>
        )}
      </Group>
      {rule.timing === 'UNKNOWN' && rule.outcome !== 'NO_VALUE' && (
        <Text size="xs" c="dimmed">
          {t('tryptase.unknownTiming')}
        </Text>
      )}
      {rule.notes.map((note) => (
        <Group key={note} gap={6} wrap="nowrap" align="flex-start">
          <IconAlertTriangle size={14} color="var(--mantine-color-orange-6)" style={{ flexShrink: 0, marginTop: 3 }} />
          <Text size="xs">{t(`tryptase.notes.${note}`)}</Text>
        </Group>
      ))}
      {rule.alternatives.length > 0 && (
        <>
          <UnstyledButton onClick={() => setOpen(!open)}>
            <Group gap={4}>
              <IconChevronDown size={14} style={{ transform: open ? 'rotate(180deg)' : undefined }} />
              <Text size="xs" c="dimmed">
                {t('tryptase.alternatives')} ({rule.alternatives.length})
              </Text>
            </Group>
          </UnstyledButton>
          <Collapse expanded={open}>
            <Table fz="xs" withRowBorders={false}>
              <Table.Tbody>
                {rule.alternatives.map((baseline) => (
                  <Table.Tr key={baseline.resultId}>
                    <Table.Td>{formatDateShort(baseline.date, locale)}</Table.Td>
                    <Table.Td>
                      {comparatorSymbol(baseline.comparator)} {formatNumber(baseline.value, locale)} → {comparatorSymbol(baseline.thresholdComparator)}{' '}
                      {formatNumber(baseline.threshold, locale)} {rule.unit}
                    </Table.Td>
                    <Table.Td>
                      <Badge size="xs" variant="light" color={OUTCOME_COLORS[baseline.outcome] ?? 'gray'}>
                        {t(`tryptase.outcome.${baseline.outcome}`)}
                      </Badge>
                    </Table.Td>
                    <Table.Td>{baseline.afterReaction && <BaselineNote baseline={baseline} />}</Table.Td>
                  </Table.Tr>
                ))}
              </Table.Tbody>
            </Table>
          </Collapse>
        </>
      )}
    </Stack>
  );
}

export function TryptaseCard({ rules }: { rules: TryptaseRuleDto[] }) {
  const { t } = useTranslation();
  const [showAll, setShowAll] = useState(false);
  const shown = showAll ? rules : rules.slice(0, 3);
  return (
    <Paper className="mcas-card" p="lg">
      <Stack gap="sm">
        <Stack gap={2}>
          <Title order={4}>{t('tryptase.title')}</Title>
          <Text size="sm">{t('tryptase.rule')}</Text>
          <Group gap={6} wrap="nowrap">
            <IconInfoCircle size={14} style={{ flexShrink: 0 }} />
            <Text size="xs" c="dimmed">
              {t('tryptase.disclaimer')}
            </Text>
          </Group>
        </Stack>
        {shown.map((rule) => (
          <Paper key={rule.resultId} withBorder p="sm" radius="md">
            <TryptaseRuleItem rule={rule} />
          </Paper>
        ))}
        {rules.length > 3 && (
          <Anchor size="sm" onClick={() => setShowAll(!showAll)}>
            {showAll ? t('common.close') : `${t('common.all')} (${rules.length})`}
          </Anchor>
        )}
      </Stack>
    </Paper>
  );
}
