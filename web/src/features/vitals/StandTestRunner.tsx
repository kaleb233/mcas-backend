import {
  Alert,
  Badge,
  Button,
  Grid,
  Group,
  Modal,
  NumberInput,
  Paper,
  Progress,
  SegmentedControl,
  Stack,
  Table,
  Text,
  TextInput,
  Title,
} from '@mantine/core';
import { IconAlertTriangle, IconBed, IconBulb, IconPlayerPlay, IconWalk } from '@tabler/icons-react';
import { useNavigate } from '@tanstack/react-router';
import dayjs from 'dayjs';
import { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useSaveStandTest, useStandTestPrecheck } from '../../api/hooks';
import type { StandTestDto, StandTestReadingDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatDateShort, ISO, timeOf } from '../../lib/dates';
import { notifyError, notifyProblem } from '../../lib/notify';
import {
  abortMinute,
  canContinue,
  cleanReadings,
  clearDraft,
  clockAt,
  DRAFT_VERSION,
  formatClock,
  hasAlarm,
  loadDraft,
  MINUTE,
  nextPlanned,
  passedMark,
  PHASE_MINUTES,
  planned,
  PROTOCOLS,
  readingIssues,
  readingOf,
  saveDraft,
  setReading,
  wakeLockAvailable,
  type ClockView,
  type GuidedTimes,
  type Phase,
  type StandTestDraft,
} from '../../lib/vitals';
import { AlarmBanner, allMinutes, ProtocolInfo, SAFETY_ITEMS, SafetyChecklist, StopSigns, SymptomChips } from './StandTestParts';

type Beeper = { prepare: () => void; beep: () => void };

/** A short sine tone. Generated, because the CSP blocks data: audio; the context is created in a click (autoplay rules). */
function useBeeper(): Beeper {
  const context = useRef<AudioContext | null>(null);
  useEffect(() => () => void context.current?.close().catch(() => undefined), []);
  return {
    prepare: () => {
      try {
        context.current ??= new AudioContext();
        void context.current.resume();
      } catch {
        context.current = null;
      }
    },
    beep: () => {
      const audio = context.current;
      if (!audio) return;
      try {
        if (audio.state === 'suspended') void audio.resume();
        const oscillator = audio.createOscillator();
        const gain = audio.createGain();
        oscillator.frequency.value = 880;
        gain.gain.setValueAtTime(0.0001, audio.currentTime);
        gain.gain.exponentialRampToValueAtTime(0.35, audio.currentTime + 0.02);
        gain.gain.exponentialRampToValueAtTime(0.0001, audio.currentTime + 0.35);
        oscillator.connect(gain).connect(audio.destination);
        oscillator.start();
        oscillator.stop(audio.currentTime + 0.4);
      } catch {
        // No sound is no reason to stop the test.
      }
    },
  };
}

/** Keeps the screen on where the browser allows it (secure context) and asks again after the tab was hidden. */
function useWakeLock(active: boolean): boolean {
  const [held, setHeld] = useState(false);
  useEffect(() => {
    if (!active || !wakeLockAvailable(window)) return;
    let sentinel: WakeLockSentinel | null = null;
    let cancelled = false;
    const request = async () => {
      try {
        const next = await navigator.wakeLock.request('screen');
        if (cancelled) return void next.release();
        sentinel = next;
        setHeld(true);
        next.addEventListener('release', () => setHeld(false));
      } catch {
        setHeld(false);
      }
    };
    const onVisibility = () => {
      if (document.visibilityState === 'visible' && (!sentinel || sentinel.released)) void request();
    };
    void request();
    document.addEventListener('visibilitychange', onVisibility);
    return () => {
      cancelled = true;
      document.removeEventListener('visibilitychange', onVisibility);
      void sentinel?.release().catch(() => undefined);
    };
  }, [active]);
  return held;
}

/** Re-renders a few times per second; the time itself always comes from Date.now(). */
function useNow(intervalMs = 250): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const tick = () => setNow(Date.now());
    const id = window.setInterval(tick, intervalMs);
    document.addEventListener('visibilitychange', tick);
    return () => {
      window.clearInterval(id);
      document.removeEventListener('visibilitychange', tick);
    };
  }, [intervalMs]);
  return now;
}

/** Setup (or resume) and the guided run. */
export function GuidedStandTest({ onSaved }: { onSaved: (test: StandTestDto) => void }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const locale = currentLocale();
  const beeper = useBeeper();
  const [draft, setDraft] = useState(loadDraft);
  const [session, setSession] = useState<StandTestDraft | null>(null);
  const [protocol, setProtocol] = useState<string>('NASA_LEAN');
  const [checked, setChecked] = useState<string[]>([]);
  const precheck = useStandTestPrecheck(session === null && draft === null);

  if (session) {
    return (
      <Runner
        initial={session}
        beeper={beeper}
        onSaved={onSaved}
        onDiscard={() => {
          clearDraft();
          void navigate({ to: '/vitals', search: { tab: 'stand-tests' } });
        }}
      />
    );
  }

  if (draft) {
    const continuable = canContinue(draft, Date.now());
    return (
      <Paper className="mcas-card" p="lg" maw={720}>
        <Stack>
          <Title order={4}>{t('standTest.draftFound', { time: `${formatDateShort(draft.date, locale)} ${timeOf(draft.startedAt)}` })}</Title>
          {!continuable && <Text size="sm">{t('standTest.draftTooOld')}</Text>}
          <Group gap="xs">
            {continuable && (
              <Button
                leftSection={<IconPlayerPlay size={16} />}
                onClick={() => {
                  beeper.prepare();
                  setSession(draft);
                }}
              >
                {t('standTest.draftContinue')}
              </Button>
            )}
            <Button variant="light" onClick={() => void navigate({ to: '/vitals/stand-tests/new', search: { mode: 'manual', fromDraft: true } })}>
              {t('standTest.draftSaveManual')}
            </Button>
            <Button
              variant="subtle"
              color="red"
              onClick={() => {
                clearDraft();
                setDraft(null);
              }}
            >
              {t('standTest.draftDiscard')}
            </Button>
          </Group>
        </Stack>
      </Paper>
    );
  }

  const start = () => {
    beeper.prepare();
    const now = Date.now();
    const next: StandTestDraft = { version: DRAFT_VERSION, protocol, date: dayjs(now).format(ISO), startedAt: now, standingAt: null, readings: [] };
    saveDraft(next);
    setSession(next);
  };

  return (
    <Grid gap="lg">
      <Grid.Col span={{ base: 12, lg: 7 }}>
        <Paper className="mcas-card" p="lg">
          <Stack>
            <Title order={4}>{t('standTest.safetyTitle')}</Title>
            {precheck.data?.severeReaction && (
              <Alert color="red" icon={<IconAlertTriangle size={18} />}>
                {t('standTest.precheckSevere')}
              </Alert>
            )}
            {precheck.data?.recentReaction && (
              <Alert color="yellow" icon={<IconAlertTriangle size={18} />}>
                {t('standTest.precheckRecent', { time: precheck.data.lastReactionStart ? timeOf(precheck.data.lastReactionStart) : '' })}
              </Alert>
            )}
            <Stack gap={4}>
              <Text size="sm" fw={500}>
                {t('standTest.protocol')}
              </Text>
              <SegmentedControl value={protocol} onChange={setProtocol} data={PROTOCOLS.map((value) => ({ value, label: t(`standTest.protocols.${value}`) }))} />
            </Stack>
            <ProtocolInfo protocol={protocol} />
            <SafetyChecklist checked={checked} onChange={setChecked} />
            <StopSigns />
            {!wakeLockAvailable(window) && (
              <Alert color="blue" variant="light" icon={<IconBulb size={18} />}>
                {t('standTest.noWakeLock')}
              </Alert>
            )}
            <Group justify="flex-end">
              <Button leftSection={<IconPlayerPlay size={16} />} disabled={checked.length < SAFETY_ITEMS} onClick={start}>
                {t('standTest.start')}
              </Button>
            </Group>
          </Stack>
        </Paper>
      </Grid.Col>
      <Grid.Col span={{ base: 12, lg: 5 }}>
        <Paper className="mcas-card" p="lg">
          <Stack gap="xs">
            <Title order={5}>{t('standTest.howTitle')}</Title>
            <Text size="sm">{t('standTest.how')}</Text>
            <Text size="xs" c="dimmed">
              {t('standTest.adolescents')}
            </Text>
          </Stack>
        </Paper>
      </Grid.Col>
    </Grid>
  );
}

function Runner({
  initial,
  beeper,
  onSaved,
  onDiscard,
}: {
  initial: StandTestDraft;
  beeper: Beeper;
  onSaved: (test: StandTestDto) => void;
  onDiscard: () => void;
}) {
  const { t } = useTranslation();
  const save = useSaveStandTest();
  const [times, setTimes] = useState<GuidedTimes>({ startedAt: initial.startedAt, standingAt: initial.standingAt });
  const [readings, setReadings] = useState<StandTestReadingDto[]>(initial.readings);
  const [selected, setSelected] = useState<{ phase: Phase; minute: number } | null>(null);
  const [comment, setComment] = useState('');
  const [aborting, setAborting] = useState(false);
  const [abortReason, setAbortReason] = useState('SYMPTOMS');
  const now = useNow();
  const view = clockAt(times, now);
  const wakeLock = useWakeLock(true);
  const previous = useRef<ClockView | null>(null);

  useEffect(() => {
    const before = previous.current;
    if (passedMark(before, view)) beeper.beep();
    // A new minute or phase: the input card follows the clock again.
    if (before && (before.phase !== view.phase || before.minute !== view.minute)) setSelected(null);
    previous.current = view;
    // Only minute marks matter; the view object changes on every tick.
  }, [view.phase, view.minute]);

  useEffect(() => {
    saveDraft({ ...initial, ...times, readings });
  }, [initial, times, readings]);

  const current: { phase: Phase; minute: number } | null =
    selected ?? (view.phase === 'SUPINE' ? (view.minute >= 1 ? { phase: 'SUPINE', minute: view.minute } : null) : { phase: 'STANDING', minute: view.minute });
  const reading = current ? readingOf(readings, current.phase, current.minute) : undefined;
  const update = (patch: Partial<StandTestReadingDto>) => current && setReadings((old) => setReading(old, current.phase, current.minute, patch));
  const toNumber = (value: number | string) => (value === '' ? null : Number(value));

  const finish = async (status: 'COMPLETED' | 'ABORTED') => {
    const clean = cleanReadings(readings);
    const issues = readingIssues(clean);
    if (clean.length === 0) return notifyProblem(t('standTest.readingsEmpty'));
    if (issues.length > 0) {
      return notifyProblem(t('standTest.bpPairIssue', { minutes: issues.map((r) => `${t(`standTest.phases.${r.phase}`)} ${r.minute}`).join(', ') }));
    }
    try {
      const saved = await save.mutateAsync({
        input: {
          date: initial.date,
          startTime: times.startedAt,
          protocol: initial.protocol,
          mode: 'GUIDED',
          status,
          abortedAtMinute: status === 'ABORTED' ? abortMinute(view) : null,
          abortReason: status === 'ABORTED' ? abortReason : null,
          readings: clean,
          comment: comment.trim() || null,
        },
      });
      clearDraft();
      onSaved(saved);
    } catch (error) {
      notifyError(error);
    }
  };

  const plan = current ? planned(current.phase, current.minute) : null;
  const next = nextPlanned(view.phase, view.minute);
  const instruction =
    view.stage === 'STAND_UP'
      ? t('standTest.standUpNow')
      : view.stage === 'DONE'
        ? t('standTest.doneHint')
        : plan && (plan.heartRate || plan.bloodPressure)
          ? t('standTest.measureNow', { what: t(plan.bloodPressure ? 'standTest.measureWhat.HR_BP' : 'standTest.measureWhat.HR') })
          : view.phase === 'STANDING'
            ? t('standTest.standingZero')
            : t('standTest.restQuietly');

  return (
    <Stack gap="lg" pb={80}>
      {hasAlarm(readings) && <AlarmBanner />}
      <Paper className="mcas-card" p="lg">
        <Group justify="space-between" align="flex-start" wrap="wrap">
          <Stack gap={4}>
            <Group gap="xs">
              <Badge size="lg" color={view.phase === 'SUPINE' ? 'indigo' : 'pink'} leftSection={view.phase === 'SUPINE' ? <IconBed size={14} /> : <IconWalk size={14} />}>
                {t(view.phase === 'SUPINE' ? 'standTest.phaseSupine' : 'standTest.phaseStanding')}
              </Badge>
              <Text size="sm" c="dimmed">
                {t(`standTest.protocols.${initial.protocol}`)}
              </Text>
              {wakeLock && (
                <Badge size="sm" variant="light" color="teal">
                  {t('standTest.wakeLockActive')}
                </Badge>
              )}
            </Group>
            <Text fz={56} fw={800} lh={1.1} style={{ fontVariantNumeric: 'tabular-nums' }} data-testid="stand-test-clock">
              {formatClock(Math.min(view.elapsed, PHASE_MINUTES * MINUTE))}
            </Text>
            <Text size="sm" c="dimmed">
              {t('standTest.minuteOf', { minute: view.minute, total: PHASE_MINUTES })}
              {next !== null && view.stage !== 'STAND_UP' && view.stage !== 'DONE' ? ` · ${t('standTest.nextMeasure', { time: formatClock(next * MINUTE) })}` : ''}
            </Text>
          </Stack>
          <Stack gap="xs" align="flex-end">
            {view.stage === 'STAND_UP' && (
              <Button size="lg" color="pink" leftSection={<IconWalk size={20} />} onClick={() => setTimes((old) => ({ ...old, standingAt: Date.now() }))}>
                {t('standTest.iAmStanding')}
              </Button>
            )}
            {view.stage === 'DONE' && (
              <Button size="lg" loading={save.isPending} onClick={() => void finish('COMPLETED')}>
                {t('standTest.finish')}
              </Button>
            )}
          </Stack>
        </Group>
        <Progress value={Math.min(100, (view.elapsed / (PHASE_MINUTES * MINUTE)) * 100)} mt="md" color={view.phase === 'SUPINE' ? 'indigo' : 'pink'} />
        <Text mt="md" fw={600} size="lg">
          {instruction}
        </Text>
        {view.stage === 'STAND_UP' && (
          <Text size="sm" c="dimmed">
            {t(`standTest.standUpHints.${initial.protocol}`)}
          </Text>
        )}
      </Paper>

      {current && (
        <Paper className="mcas-card" p="lg">
          <Group justify="space-between" mb="sm">
            <Title order={5}>
              {t(`standTest.phases.${current.phase}`)} · {t('standTest.minute')} {current.minute}
            </Title>
            {selected && (
              <Button size="compact-sm" variant="subtle" onClick={() => setSelected(null)}>
                {t('standTest.followClock')}
              </Button>
            )}
          </Group>
          <Group grow align="flex-start">
            <NumberInput
              size="lg"
              label={t('vitals.heartRate')}
              value={reading?.heartRate ?? ''}
              onChange={(value) => update({ heartRate: toNumber(value) })}
              min={20}
              max={250}
              allowDecimal={false}
              hideControls
              styles={plan?.heartRate ? { input: { borderColor: 'var(--mantine-color-teal-6)', borderWidth: 2 } } : undefined}
            />
            <NumberInput
              size="lg"
              label={t('vitals.systolic')}
              value={reading?.systolic ?? ''}
              onChange={(value) => update({ systolic: toNumber(value) })}
              min={50}
              max={260}
              allowDecimal={false}
              hideControls
              styles={plan?.bloodPressure ? { input: { borderColor: 'var(--mantine-color-teal-6)', borderWidth: 2 } } : undefined}
            />
            <NumberInput
              size="lg"
              label={t('vitals.diastolic')}
              value={reading?.diastolic ?? ''}
              onChange={(value) => update({ diastolic: toNumber(value) })}
              min={20}
              max={180}
              allowDecimal={false}
              hideControls
              styles={plan?.bloodPressure ? { input: { borderColor: 'var(--mantine-color-teal-6)', borderWidth: 2 } } : undefined}
            />
            <NumberInput
              size="lg"
              label={t('vitals.spo2')}
              value={reading?.spo2 ?? ''}
              onChange={(value) => update({ spo2: toNumber(value) })}
              min={50}
              max={100}
              allowDecimal={false}
              hideControls
            />
          </Group>
          {current.phase === 'STANDING' && (
            <Stack gap={6} mt="md">
              <Text size="sm" fw={500}>
                {t('standTest.symptomsLabel')}
              </Text>
              <SymptomChips value={reading?.symptoms ?? []} onChange={(symptoms) => update({ symptoms })} />
            </Stack>
          )}
        </Paper>
      )}

      <Paper className="mcas-card" p="md">
        <Title order={5} mb="xs">
          {t(view.phase === 'SUPINE' ? 'standTest.phaseSupine' : 'standTest.phaseStanding')}
        </Title>
        <Table verticalSpacing={4} highlightOnHover>
          <Table.Thead>
            <Table.Tr>
              <Table.Th>{t('standTest.minute')}</Table.Th>
              <Table.Th>{t('vitals.heartRate')}</Table.Th>
              <Table.Th>{t('vitals.bloodPressure')}</Table.Th>
              <Table.Th>{t('vitals.spo2')}</Table.Th>
              <Table.Th>{t('standTest.symptomsShort')}</Table.Th>
            </Table.Tr>
          </Table.Thead>
          <Table.Tbody>
            {allMinutes(view.phase).map((minute) => {
              const row = readingOf(readings, view.phase, minute);
              const rowPlan = planned(view.phase, minute);
              const isCurrent = current?.phase === view.phase && current.minute === minute;
              return (
                <Table.Tr
                  key={minute}
                  style={{ cursor: 'pointer' }}
                  bg={isCurrent ? 'var(--mantine-color-pink-light)' : undefined}
                  onClick={() => setSelected({ phase: view.phase, minute })}
                >
                  <Table.Td>
                    <Text size="sm" fw={rowPlan.heartRate || rowPlan.bloodPressure ? 700 : 400}>
                      {minute}
                      {rowPlan.bloodPressure ? ' · RR' : ''}
                    </Text>
                  </Table.Td>
                  <Table.Td>{row?.heartRate ?? ''}</Table.Td>
                  <Table.Td>{row?.systolic != null && row.diastolic != null ? `${row.systolic}/${row.diastolic}` : (row?.systolic ?? '')}</Table.Td>
                  <Table.Td>{row?.spo2 != null ? `${row.spo2} %` : ''}</Table.Td>
                  <Table.Td>{(row?.symptoms ?? []).map((code) => t(`standTest.symptoms.${code}`)).join(', ')}</Table.Td>
                </Table.Tr>
              );
            })}
          </Table.Tbody>
        </Table>
      </Paper>

      {view.stage === 'DONE' && <TextInput label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} />}

      <Paper
        p="sm"
        shadow="md"
        style={{ position: 'sticky', bottom: 12, zIndex: 5, border: '1px solid var(--mcas-outline-variant)' }}
      >
        <Group justify="space-between">
          <Text size="sm" c="dimmed">
            {t('standTest.stopShort')}
          </Text>
          <Button color="red" size="md" leftSection={<IconBed size={18} />} onClick={() => setAborting(true)}>
            {t('standTest.abort')}
          </Button>
        </Group>
      </Paper>

      <Modal opened={aborting} onClose={() => setAborting(false)} title={<Text fw={700}>{t('standTest.abortTitle')}</Text>} radius="lg">
        <Stack>
          <Alert color="red" icon={<IconBed size={18} />}>
            {t('standTest.lieDown')}
          </Alert>
          <Stack gap={4}>
            <Text size="sm" fw={500}>
              {t('standTest.abortQuestion')}
            </Text>
            <SegmentedControl
              value={abortReason}
              onChange={setAbortReason}
              data={(['SYMPTOMS', 'OTHER'] as const).map((value) => ({ value, label: t(`standTest.abortReasons.${value}`) }))}
            />
          </Stack>
          <Group justify="space-between">
            <Button variant="subtle" color="red" onClick={onDiscard}>
              {t('standTest.abortDiscard')}
            </Button>
            <Group gap="xs">
              <Button variant="default" onClick={() => setAborting(false)}>
                {t('standTest.continueTest')}
              </Button>
              <Button color="red" loading={save.isPending} onClick={() => void finish('ABORTED')}>
                {t('standTest.abortSave')}
              </Button>
            </Group>
          </Group>
        </Stack>
      </Modal>
    </Stack>
  );
}
