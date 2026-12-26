import { Alert, Badge, Checkbox, Group, List, Stack, Text, ThemeIcon, Tooltip } from '@mantine/core';
import {
  IconAlertTriangle,
  IconCircleCheck,
  IconCircleDashed,
  IconFirstAidKit,
  IconFlask2,
  IconHelpCircle,
  IconPhone,
  IconStethoscope,
} from '@tabler/icons-react';
import type { TFunction } from 'i18next';
import type { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import type { CatalogDto, ChallengeCheckDto, ChallengeConfounderDto, ChallengeSafetyDto, SafetyReasonDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatMinutes } from '../../lib/analysis';
import { CHECK_COLORS, OUTCOME_COLORS, STATUS_COLORS, VERDICT_COLORS } from '../../lib/challenges';
import { formatDateShort, formatDateTime } from '../../lib/dates';

export function StatusBadge({ status }: { status: string }) {
  const { t } = useTranslation();
  return (
    <Badge color={STATUS_COLORS[status] ?? 'gray'} variant="light" leftSection={<IconFlask2 size={12} />}>
      {t(`challenges.statuses.${status}`, { defaultValue: status })}
    </Badge>
  );
}

export function VerdictBadge({ verdict, size = 'sm' }: { verdict: string | null; size?: 'xs' | 'sm' | 'md' }) {
  const { t } = useTranslation();
  if (!verdict) return null;
  return (
    <Badge size={size} color={VERDICT_COLORS[verdict] ?? 'gray'} variant={verdict === 'NOT_TOLERATED' ? 'filled' : 'light'}>
      {t(`challenges.verdicts.${verdict}`, { defaultValue: verdict })}
    </Badge>
  );
}

const OUTCOME_ICONS: Record<string, ReactNode> = {
  NONE: <IconCircleCheck size={12} />,
  MILD: <IconAlertTriangle size={12} />,
  REACTION: <IconAlertTriangle size={12} />,
  SEVERE: <IconStethoscope size={12} />,
  UNCLEAR: <IconHelpCircle size={12} />,
};

/** Step outcome as a status badge: colour, icon and label together. */
export function OutcomeBadge({ outcome, suggested = false }: { outcome: string; suggested?: boolean }) {
  const { t } = useTranslation();
  return (
    <Badge
      color={OUTCOME_COLORS[outcome] ?? 'gray'}
      variant={outcome === 'SEVERE' ? 'filled' : suggested ? 'outline' : 'light'}
      leftSection={OUTCOME_ICONS[outcome] ?? <IconCircleDashed size={12} />}
      tt="none"
    >
      {t(`challenges.outcomes.${outcome}`, { defaultValue: outcome })}
    </Badge>
  );
}

/** Names for ids in check and confounder lists. */
export function useRefNames(catalog: CatalogDto | undefined) {
  const names = new Map<string, string>();
  catalog?.foods.forEach((food) => names.set(food.id, food.name));
  catalog?.tags.forEach((tag) => names.set(tag.id, tag.name));
  catalog?.medications.forEach((med) => names.set(med.id, med.name));
  return (id: string | null | undefined) => (id ? (names.get(id) ?? '?') : '');
}

export function CheckList({ checks, catalog }: { checks: ChallengeCheckDto[]; catalog: CatalogDto | undefined }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const name = useRefNames(catalog);
  return (
    <Stack gap="xs">
      {checks.map((check) => {
        const values = {
          dates: (check.dates ?? []).map((date) => formatDateShort(date, locale)).join(', '),
          names: (check.refIds ?? []).map(name).join(', '),
        };
        return (
          <Group key={check.key} gap="sm" wrap="nowrap" align="flex-start">
            <ThemeIcon size={22} radius="xl" variant="light" color={CHECK_COLORS[check.status] ?? 'gray'}>
              {check.status === 'OK' ? <IconCircleCheck size={14} /> : check.status === 'WARN' ? <IconAlertTriangle size={14} /> : <IconHelpCircle size={14} />}
            </ThemeIcon>
            <Stack gap={0} style={{ flex: 1 }}>
              <Group gap={6}>
                <Text size="sm" fw={500}>
                  {t(`challenges.checks.keys.${check.key}`, { defaultValue: check.key })}
                </Text>
                <Badge size="xs" variant="light" color={CHECK_COLORS[check.status] ?? 'gray'}>
                  {t(`challenges.checks.statuses.${check.status}`)}
                </Badge>
              </Group>
              {(check.reasons ?? []).map((reason) => (
                <Text key={reason} size="xs" c="dimmed">
                  {t(`challenges.checks.reasons.${reason}`, { ...values, defaultValue: reason })}
                </Text>
              ))}
            </Stack>
          </Group>
        );
      })}
    </Stack>
  );
}

/** A severe reaction in words; how long after the food it was is only said if the time of eating is known. */
export function reasonText(reason: SafetyReasonDto, t: TFunction, locale: string) {
  const values = { grade: reason.grade ?? '?', date: formatDateShort(reason.date, locale), delay: formatMinutes(reason.delayMin) };
  if (reason.kind === 'TRIAL_REACTION') return t(`trials.safety.kinds.${reason.grade !== null && reason.grade >= 3 ? 'grade' : 'organ'}`, values);
  const untimed = reason.delayMin === null && (reason.kind === 'SEVERE_REACTION' || reason.kind === 'CRITICAL_SYMPTOM');
  return t(`challenges.safety.kinds.${reason.kind}${untimed ? '_THAT_DAY' : ''}`, { ...values, defaultValue: reason.kind });
}

/**
 * "Only after medical consultation" (ADR 0008): the reasons, the emergency hint and – when the
 * challenge is about to start – the confirmation the server requires.
 */
export function SafetyAlert({
  safety,
  catalog,
  confirmable,
  confirmed,
  onConfirm,
  confirmedAt,
}: {
  safety: ChallengeSafetyDto;
  catalog: CatalogDto | undefined;
  confirmable: boolean;
  confirmed: boolean;
  onConfirm: (value: boolean) => void;
  confirmedAt?: number | null;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  if (!safety.required) return null;
  const stale = confirmedAt !== null && confirmedAt !== undefined && !safety.confirmed;
  return (
    <Alert color="red" variant="light" icon={<IconStethoscope size={20} />} title={t('challenges.safety.title')}>
      <Stack gap="xs">
        <Text size="sm">{t('challenges.safety.text')}</Text>
        <List size="sm" spacing={2}>
          {safety.reasons.map((reason) => (
            <List.Item key={`${reason.kind}-${reason.time}`}>{reasonText(reason, t, locale)}</List.Item>
          ))}
        </List>
        {stale && (
          <Text size="sm" fw={600}>
            {t('challenges.safety.stale')}
          </Text>
        )}
        {confirmable ? (
          <Checkbox label={t('challenges.safety.confirm')} checked={confirmed} onChange={(e) => onConfirm(e.currentTarget.checked)} color="red" />
        ) : (
          safety.confirmed &&
          confirmedAt && (
            <Text size="xs" c="dimmed">
              {t('challenges.safety.confirmedAt', { date: formatDateTime(confirmedAt, locale) })}
            </Text>
          )
        )}
        <EmergencyHint catalog={catalog} />
      </Stack>
    </Alert>
  );
}

/** Emergency medication from the catalog and the 112 hint. */
export function EmergencyHint({ catalog }: { catalog: CatalogDto | undefined }) {
  const { t } = useTranslation();
  const emergency = (catalog?.medications ?? []).filter((med) => med.kind === 'EMERGENCY' && med.isActive);
  return (
    <Stack gap={4}>
      <Group gap={6} wrap="nowrap" align="flex-start">
        <IconPhone size={16} style={{ flexShrink: 0, marginTop: 2 }} />
        <Text size="sm">{t('challenges.safety.emergency')}</Text>
      </Group>
      <Group gap={6} wrap="nowrap" align="flex-start">
        <IconFirstAidKit size={16} style={{ flexShrink: 0, marginTop: 2 }} />
        <Text size="sm">
          {emergency.length > 0
            ? t('challenges.safety.medications', { names: emergency.map((med) => med.name).join(', ') })
            : t('challenges.safety.noMedications')}
        </Text>
      </Group>
    </Stack>
  );
}

export function ConfounderList({ confounders, catalog }: { confounders: ChallengeConfounderDto[]; catalog: CatalogDto | undefined }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const name = useRefNames(catalog);
  if (confounders.length === 0) {
    return (
      <Text size="sm" c="dimmed">
        {t('challenges.detail.noConfounders')}
      </Text>
    );
  }
  return (
    <Stack gap={4}>
      {confounders.map((item, index) => {
        const label = item.kind === 'EXTRA_EXPOSURE' || item.kind === 'MISSING_DATA' || item.kind === 'RECENT_REACTION' ? '' : name(item.refId);
        return (
          <Group key={`${item.kind}-${item.refId}-${item.time ?? item.date}-${index}`} gap={6} wrap="nowrap" align="flex-start">
            <IconAlertTriangle size={14} style={{ flexShrink: 0, marginTop: 3, color: 'var(--mantine-color-orange-6)' }} />
            <Text size="sm">
              {t(`challenges.confounderKinds.${item.kind}`, { defaultValue: item.kind })}
              {label && `: ${label}`}
              <Text span size="xs" c="dimmed">
                {' · '}
                {item.time ? formatDateTime(item.time, locale) : item.date ? formatDateShort(item.date, locale) : ''}
                {item.inStepMeal && ` · ${t('challenges.inStepMeal')}`}
              </Text>
            </Text>
          </Group>
        );
      })}
    </Stack>
  );
}

/** Small "in challenge" marker for food lists. */
export function InChallengeBadge() {
  const { t } = useTranslation();
  return (
    <Tooltip label={t('challenges.title')} withArrow>
      <Badge size="xs" color="blue" variant="light" leftSection={<IconFlask2 size={12} />}>
        {t('challenges.foodBadge')}
      </Badge>
    </Tooltip>
  );
}
