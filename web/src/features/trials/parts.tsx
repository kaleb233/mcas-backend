import { Alert, Badge, Box, Checkbox, List, Stack, Table, Text, ThemeIcon, Tooltip, useComputedColorScheme } from '@mantine/core';
import {
  IconAlertTriangle,
  IconApple,
  IconArrowsExchange,
  IconCalendarPause,
  IconCircleCheck,
  IconEqual,
  IconHelpCircle,
  IconHourglass,
  IconPill,
  IconRun,
  IconStethoscope,
  IconTrendingDown,
  IconTrendingUp,
} from '@tabler/icons-react';
import type { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import type { CatalogDto, ChallengeSafetyDto, TrialDto, TrialGroupDto, TrialPartDto, TrialResultDto, TrialSignDaysDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { energyColor } from '../../lib/colors';
import { formatDateShort, today } from '../../lib/dates';
import type { Confirmation } from '../../lib/useConfirmation';
import { currentOf, hasEvenings, isCritical, isEnergyOnly, isOpen, overOf, SIGNS, valueOf, VERDICT_COLORS, type Sign } from '../../lib/trials';
import { EmergencyHint, reasonText } from '../challenges/parts';

const KIND_LOOKS: Record<string, { icon: typeof IconApple; color: string }> = {
  FOOD: { icon: IconApple, color: 'orange' },
  MEDICATION: { icon: IconPill, color: 'grape' },
  DOSE: { icon: IconArrowsExchange, color: 'grape' },
  OMIT: { icon: IconCalendarPause, color: 'grape' },
  HABIT: { icon: IconRun, color: 'teal' },
};

export function KindIcon({ kind, size = 40 }: { kind: string; size?: number }) {
  const { icon: Icon, color } = KIND_LOOKS[kind] ?? KIND_LOOKS.HABIT;
  return (
    <ThemeIcon size={size} radius="xl" variant="light" color={color} style={{ flexShrink: 0 }}>
      <Icon size={size * 0.55} />
    </ThemeIcon>
  );
}

export function VerdictBadge({ verdict }: { verdict: string }) {
  const { t } = useTranslation();
  return (
    <Badge color={VERDICT_COLORS[verdict] ?? 'gray'} variant="light">
      {t(`trials.verdicts.${verdict}`, { defaultValue: verdict })}
    </Badge>
  );
}

const STATE_COLORS: Record<string, string> = { RUNNING: 'teal', PLANNED: 'gray', HELD: 'red' };

export function HeldBadge() {
  const { t } = useTranslation();
  return (
    <Badge color={STATE_COLORS.HELD} variant="light">
      {t('trials.states.HELD')}
    </Badge>
  );
}

/** Where the trial stands that matters now; once all are over, what the person said about the latest. */
export function StateBadge({ group }: { group: TrialGroupDto }) {
  const { t } = useTranslation();
  if (group.state === 'WAITING') {
    return (
      <Tooltip label={t('trials.states.waitingHint')} withArrow>
        <Badge color="gray" variant="light">
          {t('trials.states.waiting', { day: group.day, days: group.days })}
        </Badge>
      </Tooltip>
    );
  }
  if (group.state !== 'OVER') {
    return (
      <Badge color={STATE_COLORS[group.state] ?? 'gray'} variant="light">
        {t(`trials.states.${group.state}`)}
      </Badge>
    );
  }
  if (group.verdict) return <VerdictBadge verdict={group.verdict} />;
  return (
    <Badge color="gray" variant="outline">
      {t('trials.states.unjudged')}
    </Badge>
  );
}

const SIGN_COLORS: Record<Sign, string> = { ENERGY: 'teal', THIRST: 'blue', NIGHT: 'indigo', COMPLAINTS: 'pink' };

/** One cell per day and sign: the energy in its own colours, of the others only what was different stands out. */
export function DayStrips({ trial, part }: { trial: TrialDto; part: TrialPartDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const dark = useComputedColorScheme('light') === 'dark';
  const signs = hasEvenings(part) ? SIGNS : (['ENERGY'] as const);
  const mine = (day: (typeof part.days)[number]) => day.part === 'TRIAL' || day.part === 'NEXT';
  // Its name stands below all of its days, whichever of them count, and the one after it.
  const first = part.days.findIndex((day) => day.date >= trial.startDate);
  const last = part.days.findLastIndex((day) => day.date <= trial.endDate || day.part === 'NEXT');
  const columns = `auto repeat(${part.days.length}, minmax(7px, 1fr))`;

  const look = (sign: Sign, value: number | null) => {
    if (value === null) return { border: '1px dashed var(--mcas-outline-variant)' };
    if (sign === 'ENERGY') return { background: energyColor(value, dark) };
    if (value === 0) return { background: 'var(--mcas-surface-container-high)' };
    const color = `var(--mantine-color-${SIGN_COLORS[sign]}-${dark ? 4 : 7})`;
    // Less or better than usual: the same colour, hollow.
    return value > 0 ? { background: color } : { border: `2px solid ${color}` };
  };
  const word = (sign: Sign, value: number | null) =>
    value === null ? t('trials.notSaid') : sign === 'ENERGY' ? `${value > 0 ? '+' : ''}${value} · ${t(`energyLabels.${value}`)}` : t(`trials.values.${sign}.${value}`);

  return (
    <Box style={{ overflowX: 'auto' }} data-testid="trial-strips">
      <Box
        role="table"
        aria-label={t('trials.strips')}
        style={{ display: 'grid', gridTemplateColumns: columns, gap: 3, minWidth: 90 + part.days.length * 10, alignItems: 'center' }}
      >
        <span />
        {part.days.map((day) => (
          <Box key={day.date} h={5} style={{ borderRadius: 3, background: mine(day) ? 'var(--mantine-primary-color-filled)' : undefined }} />
        ))}
        {signs.map((sign) => (
          <Box key={sign} role="row" style={{ display: 'contents' }}>
            <Text role="rowheader" size="sm" pr="xs" style={{ whiteSpace: 'nowrap' }}>
              {t(`trials.signs.${sign}`)}
            </Text>
            {part.days.map((day) => {
              const value = valueOf(sign, day);
              const skipped = day.part === 'SKIPPED' ? ` · ${t('trials.skippedDay')}` : '';
              return (
                <Tooltip key={day.date} label={`${formatDateShort(day.date, locale)}${skipped}: ${word(sign, value)}`} withArrow>
                  <Box
                    role="cell"
                    aria-label={`${formatDateShort(day.date, locale)}${skipped}: ${word(sign, value)}`}
                    h={24}
                    // What is not compared is there to see, but steps back.
                    style={{ borderRadius: 4, opacity: day.part === 'LEFT_OUT' || day.part === 'SKIPPED' ? 0.35 : 1, ...look(sign, value) }}
                  />
                </Tooltip>
              );
            })}
          </Box>
        ))}
        <span />
        {first > 0 && (
          <Text size="xs" c="dimmed" style={{ gridColumn: `span ${first}` }} truncate>
            {t('trials.before', { count: first })}
          </Text>
        )}
        <Text size="xs" fw={700} c="var(--mantine-primary-color-filled)" style={{ gridColumn: `span ${last - first + 1}`, whiteSpace: 'nowrap', overflow: 'visible' }}>
          {t('trials.trial')}
        </Text>
        {part.days.length - 1 - last > 3 && (
          <Text size="xs" c="dimmed" ta="right" style={{ gridColumn: `span ${part.days.length - 1 - last}` }}>
            {t('trials.after')}
          </Text>
        )}
      </Box>
      {signs.length > 1 && (
        <Text size="xs" c="dimmed" mt={6}>
          {t('trials.legend')}
        </Text>
      )}
    </Box>
  );
}

const NUMBER = { whiteSpace: 'nowrap' } as const;

/** The same days in numbers. What stands out in [result] is marked, and counted the way it stands out: better nights, not fewer bad ones. */
export function NumbersTable({ part, result }: { part: TrialPartDto; result: TrialResultDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const rows = part.numbers.filter((row) => row.sign === 'ENERGY' || hasEvenings(part));
  const clear = new Map((result.clear ?? []).map((item) => [item.sign, item.worse]));
  // Compared by the energy alone, nothing leads: it is all there is.
  const alone = (result.signs ?? []).length === 1 && (result.outcome === 'WORSE' || result.outcome === 'BETTER');
  const marked = (sign: string) => clear.has(sign) || (result.leading ?? []).includes(sign) || (alone && result.signs?.[0] === sign);
  const better = (sign: string) => !(clear.get(sign) ?? result.outcome !== 'BETTER');
  const cell = (sign: string, days: TrialSignDaysDto) => {
    if (days.days === 0) return '–';
    if (sign === 'ENERGY') return days.mean === null ? '–' : days.mean.toLocaleString(locale, { maximumFractionDigits: 1, signDisplay: 'exceptZero' });
    return t('trials.ofDays', { value: better(sign) ? days.less : days.more, days: days.days });
  };
  return (
    <Table verticalSpacing="xs" data-testid="trial-numbers">
      <Table.Thead>
        <Table.Tr>
          <Table.Th />
          <Table.Th ta="right" style={NUMBER}>
            {t('trials.during')}
          </Table.Th>
          <Table.Th ta="right" style={NUMBER}>
            {t('trials.otherwise')}
          </Table.Th>
        </Table.Tr>
      </Table.Thead>
      <Table.Tbody>
        {rows.map((row) => (
          <Table.Tr key={row.sign} fw={marked(row.sign) ? 700 : undefined}>
            <Table.Td>{row.sign === 'ENERGY' ? t('trials.energyMean') : t(`trials.rows.${better(row.sign) ? 'less' : 'more'}.${row.sign}`)}</Table.Td>
            <Table.Td ta="right" style={NUMBER}>
              {cell(row.sign, row.trial)}
            </Table.Td>
            <Table.Td ta="right" style={NUMBER}>
              {cell(row.sign, row.around)}
            </Table.Td>
          </Table.Tr>
        ))}
      </Table.Tbody>
    </Table>
  );
}

const OUTCOMES: Record<string, { color: string; icon: ReactNode }> = {
  WORSE: { color: 'orange', icon: <IconTrendingDown size={20} /> },
  BETTER: { color: 'teal', icon: <IconTrendingUp size={20} /> },
  NO_CLEAR_DIFFERENCE: { color: 'gray', icon: <IconEqual size={20} /> },
  GAPS: { color: 'gray', icon: <IconHelpCircle size={20} /> },
  TOO_FEW_DAYS: { color: 'gray', icon: <IconHelpCircle size={20} /> },
  TOO_LITTLE_HISTORY: { color: 'gray', icon: <IconHelpCircle size={20} /> },
  WAITING: { color: 'gray', icon: <IconHourglass size={20} /> },
  RUNNING: { color: 'gray', icon: <IconHourglass size={20} /> },
};

/** What all trials of the same thing say together, in words. It says that something was different, never why. */
export function ResultCard({ group }: { group: TrialGroupDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const { outcome, leading = [], clear = [], trials = 0 } = group.result;
  const names = (signs: string[]) => signs.map((sign) => t(`trials.signs.${sign}`)).join(t('trials.and'));
  const date = group.resultOn ? formatDateShort(group.resultOn, locale) : '';
  const food = group.trials[0].kind === 'FOOD';
  const energy = isEnergyOnly(group);
  const over = overOf(group, today()).length;
  // Nothing to wait for: whatever is still said, there are too few days around it.
  const said = (outcome === 'WAITING' || outcome === 'RUNNING') && group.comparable === false ? 'NOT_COMPARABLE' : outcome;
  const look = OUTCOMES[said] ?? OUTCOMES.GAPS;
  // After a severe reaction nothing invites to do it again.
  const critical = group.safety.required;
  const together = (once: string) => (trials === 1 && over === 1 ? (critical ? null : t(once)) : t(trials < over ? 'trials.result.togetherSome' : 'trials.result.together', { used: trials, all: over }));
  const lines = [
    ...(isOpen(group) && trials > 0 ? [t('trials.result.reactionFirst')] : []),
    ...(outcome === 'WORSE' || outcome === 'BETTER'
      ? [
          leading.length > 0 ? t('trials.result.leading', { signs: names(leading) }) : null,
          t('trials.result.rare'),
          together('trials.result.repeat'),
          energy ? t('trials.result.energyOnly') : null,
          t('trials.result.why'),
        ]
      : []),
    ...(outcome === 'NO_CLEAR_DIFFERENCE'
      ? [
          clear.length > 0 ? t('trials.result.alone', { signs: clear.map((item) => t(`trials.${item.worse ? 'worse' : 'better'}.${item.sign}`)).join(', ') }) : null,
          t(food ? 'trials.result.notYetTolerated' : 'trials.result.notYetNothing'),
          energy ? t('trials.result.energyOnly') : null,
          together('trials.result.misses'),
        ]
      : []),
    ...(['GAPS', 'TOO_FEW_DAYS', 'TOO_LITTLE_HISTORY', 'WAITING', 'RUNNING', 'NOT_COMPARABLE'].includes(said) ? [t(`trials.result.texts.${said}`, { date })] : []),
  ].filter(Boolean);
  const title = energy && ['WORSE', 'BETTER', 'NO_CLEAR_DIFFERENCE'].includes(outcome) ? `trials.result.energyTitles.${outcome}` : `trials.result.titles.${said}`;
  return (
    <Alert color={look.color} variant="light" icon={look.icon} title={t(title, { date })} data-testid="trial-result">
      <Text size="sm">{lines.join(' ')}</Text>
    </Alert>
  );
}

/** What [trial] needs a doctor for, if it goes on or would begin: it happened in it, before it, or keeps it from beginning. */
export function safetyStage(group: TrialGroupDto, trial: TrialDto): 'stop' | 'before' | 'held' | undefined {
  if (trial.held) return 'held';
  if (group.state !== 'RUNNING' || trial.id !== currentOf(group).id) return undefined;
  return isCritical(group, trial) ? 'stop' : 'before';
}

/**
 * A severe reaction, or one of airways or circulation, that goes with the thing (ADR 0008): only after talking to a doctor.
 * While it is being tried, the advice is to stop; one that was planned before does not begin.
 */
export function TrialSafety({
  safety,
  catalog,
  stage,
  brief = false,
  confirmation,
}: {
  safety: ChallengeSafetyDto;
  catalog: CatalogDto | undefined;
  /** Of the trial that it is about, if there is one already ([safetyStage]). */
  stage?: 'stop' | 'before' | 'held';
  /** The page says already what happened and what to do in an emergency. */
  brief?: boolean;
  /** Where a new trial starts: the person has to confirm. */
  confirmation?: Pick<Confirmation, 'confirmed' | 'onChange'>;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  // One that does not begin always says why, also after another trial was confirmed or the entry was put right.
  if (stage !== 'held' && (!safety.required || (safety.confirmed && !confirmation))) return null;
  return (
    <Alert color="red" variant="light" icon={<IconStethoscope size={20} />} title={t(`trials.safety.${stage ?? 'title'}`)}>
      <Stack gap="xs">
        <Text size="sm">{t(`trials.safety.${stage ? `${stage}Text` : 'text'}`)}</Text>
        {!brief && (
          <List size="sm" spacing={2}>
            {safety.reasons.map((reason) => (
              <List.Item key={`${reason.kind}-${reason.time}`}>{reasonText(reason, t, locale)}</List.Item>
            ))}
          </List>
        )}
        {confirmation && (
          <Checkbox color="red" label={t('trials.safety.confirm')} checked={confirmation.confirmed} onChange={(event) => confirmation.onChange(event.currentTarget.checked)} />
        )}
        {!brief && <EmergencyHint catalog={catalog} />}
      </Stack>
    </Alert>
  );
}

/** Something about trials could not be loaded, and without a word it would look as if there was nothing to know. */
export function Unknown({ children }: { children: ReactNode }) {
  return (
    <Alert color="yellow" variant="light" icon={<IconAlertTriangle size={20} />}>
      {children}
    </Alert>
  );
}

/** Done as planned, or not on this day. */
export function DoneMark({ done, children }: { done: boolean; children: ReactNode }) {
  return (
    <Text size="sm" c={done ? 'dimmed' : 'orange'} component="span" style={{ display: 'inline-flex', gap: 4, alignItems: 'center' }}>
      {done && <IconCircleCheck size={14} />}
      {children}
    </Text>
  );
}
