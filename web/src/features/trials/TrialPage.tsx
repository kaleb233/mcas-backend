import { Alert, Anchor, Badge, Button, Center, Chip, Group, Loader, Modal, NumberInput, Paper, Stack, Text, Textarea, TextInput, Title } from '@mantine/core';
import { TimeInput } from '@mantine/dates';
import { IconArrowLeft, IconInfoCircle, IconPencil, IconRepeat, IconStethoscope } from '@tabler/icons-react';
import { useNavigate, useParams } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useApplyTrialVerdict, useCatalog, useDeleteTrial, useSaveTrial, useTrialReport, useTrialVerdict } from '../../api/hooks';
import type { CatalogDto, ChallengeSafetyDto, TrialDto, TrialGroupDto, TrialPartDto, TrialReportDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { TOLERANCE_COLORS } from '../../lib/colors';
import { formatDateShort, nowTime, shiftDate, today } from '../../lib/dates';
import { notifyError, notifySuccess } from '../../lib/notify';
import { cleanTimes } from '../../lib/standing';
import { currentOf, isOpen, lastDay, lengthOf, MAX_DAYS, ofMedication, overOf, toleranceOf, trialFacts, trialInput, trialName, VERDICT_COLORS, verdictsOf, type TrialKind } from '../../lib/trials';
import { useConfirmation } from '../../lib/useConfirmation';
import { useModalItem } from '../../lib/useModalItem';
import { DayInput, TimesInput } from '../catalog/PhaseForm';
import { reasonText } from '../challenges/parts';
import { DayStrips, HeldBadge, KindIcon, NumbersTable, ResultCard, safetyStage, StateBadge, TrialSafety, VerdictBadge } from './parts';
import { DropTrial, TrialDayActions } from './TrialDay';
import { TrialStart } from './TrialStart';

/** All trials of one thing: what they say together, the days of each, and the verdict of the person. */
export function TrialPage() {
  const { t } = useTranslation();
  const { trialId } = useParams({ strict: false }) as { trialId: string };
  const navigate = useNavigate();
  const report = useTrialReport(trialId);
  const catalog = useCatalog();
  if (report.error && isApiError(report.error, 'not_found')) {
    return (
      <Alert color="gray" icon={<IconInfoCircle size={18} />}>
        {t('errors.not_found')} <Anchor onClick={() => void navigate({ to: '/trials' })}>{t('trials.back')}</Anchor>
      </Alert>
    );
  }
  if (!report.data || !catalog.data) {
    return (
      <Center py="xl">
        <Loader />
      </Center>
    );
  }
  return <Detail report={report.data} catalog={catalog.data} />;
}

function Detail({ report, catalog }: { report: TrialReportDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const navigate = useNavigate();
  const [again, setAgain] = useState(false);
  const editing = useModalItem<TrialDto>();
  const { group, parts } = report;
  const trial = currentOf(group);
  const running = group.state === 'RUNNING';
  const over = group.state === 'WAITING' || group.state === 'OVER';
  const byId = new Map(parts.map((part) => [part.trialId, part]));
  return (
    <>
      <Anchor size="sm" onClick={() => void navigate({ to: '/trials' })} mb="xs" style={{ display: 'inline-flex', gap: 4, alignItems: 'center' }}>
        <IconArrowLeft size={14} /> {t('trials.back')}
      </Anchor>
      <PageHeader
        title={
          <Group gap="sm" component="span">
            <KindIcon kind={trial.kind} size={36} />
            {trialName(trial, catalog, t, locale)}
          </Group>
        }
        subtitle={
          <Group gap="xs" component="span">
            <StateBadge group={group} />
            <span>
              {[running ? t('trials.dayOf', { day: group.day, days: group.days }) : '', t('trials.count', { count: group.trials.length })].filter(Boolean).join(' · ')}
            </span>
          </Group>
        }
        // After a severe reaction nothing here invites to do it again; whoever does starts a trial and confirms.
        right={
          !over ? (
            <TrialDayActions trial={trial} date={running ? today() : null} />
          ) : group.safety.required ? undefined : (
            <Button variant="default" leftSection={<IconRepeat size={18} />} onClick={() => setAgain(true)}>
              {t('trials.again')}
            </Button>
          )
        }
      />
      <Stack gap="lg">
        <TrialSafety safety={group.safety} catalog={catalog} stage={safetyStage(group, trial)} />
        {parts.length > 0 && <ResultCard group={group} />}
        <VerdictCard group={group} catalog={catalog} />
        {group.trials.map((item, index) => (
          <Part
            key={item.id}
            trial={item}
            number={group.trials.length - index}
            part={byId.get(item.id)}
            group={group}
            catalog={catalog}
            onEdit={() => editing.open(item)}
          />
        ))}
      </Stack>
      <TrialStart opened={again} preset={{ kind: trial.kind as TrialKind, trial }} onClose={() => setAgain(false)} />
      <Modal opened={editing.opened} onClose={editing.close} onExitTransitionEnd={editing.onExitTransitionEnd} title={<Text fw={700}>{t('trials.edit.title')}</Text>} radius="lg">
        {editing.item && (
          <EditForm
            trial={editing.item}
            catalog={catalog}
            unit={catalog.medications.find((item) => item.id === trial.medicationDefId)?.unit ?? ''}
            onClose={(gone) => {
              editing.close();
              if (!gone) return;
              const other = group.trials.find((item) => item.id !== editing.item?.id);
              void (other ? navigate({ to: '/trials/$trialId', params: { trialId: other.id }, replace: true }) : navigate({ to: '/trials' }));
            }}
          />
        )}
      </Modal>
    </>
  );
}

function Part({
  trial,
  number,
  part,
  group,
  catalog,
  onEdit,
}: {
  trial: TrialDto;
  number: number;
  part: TrialPartDto | undefined;
  group: TrialGroupDto;
  catalog: CatalogDto;
  onEdit: () => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const names = new Map([...catalog.medications, ...catalog.foods].map((item) => [item.id, item.name]));
  const { held } = trial;
  // The one the page is about; another one that is still to come is called off on its own card, which says why it does not begin.
  const current = currentOf(group);
  const told = current.held || isOpen(group);
  return (
    <Paper className="mcas-card" p="lg" data-testid="trial-part">
      <Stack gap="md">
        <Group justify="space-between" wrap="nowrap" align="flex-start">
          <Stack gap={2} style={{ minWidth: 0 }}>
            <Group gap="xs">
              <Title order={4}>{t('trials.nth', { n: number })}</Title>
              {trial.verdict && <VerdictBadge verdict={trial.verdict} />}
              {held && <HeldBadge />}
              {!part && !held && (
                <Badge color="gray" variant="light">
                  {t('trials.states.PLANNED')}
                </Badge>
              )}
            </Group>
            <Text size="sm" c="var(--mcas-on-surface-variant)">
              {[trialFacts(trial, t, locale), trial.skippedDates.length > 0 ? t('trials.skipped', { count: trial.skippedDates.length }) : ''].filter(Boolean).join(' · ')}
            </Text>
          </Stack>
          <Group gap="xs" style={{ flexShrink: 0 }}>
            {!part && trial.id !== current.id && <DropTrial trial={trial} stay={current.id} />}
            <Button variant="subtle" size="compact-sm" leftSection={<IconPencil size={14} />} onClick={onEdit}>
              {t('common.edit')}
            </Button>
          </Group>
        </Group>
        {held && trial.id !== current.id && <TrialSafety safety={group.safety} catalog={catalog} stage="held" brief={told} />}
        {part?.critical.map((reason) => (
          <Group key={`${reason.kind}-${reason.time}`} gap={6} wrap="nowrap" c="red">
            <IconStethoscope size={16} style={{ flexShrink: 0 }} />
            <Text size="sm" fw={600}>
              {reasonText({ ...reason, kind: (reason.grade ?? 0) >= 3 ? 'SEVERE_REACTION' : 'CRITICAL_SYMPTOM', delayMin: null }, t, locale)}
            </Text>
          </Group>
        ))}
        {part && <DayStrips trial={trial} part={part} />}
        {part && <NumbersTable part={part} result={group.result} />}
        {part && (part.alike ?? 0) > 0 && (
          <Text size="sm">
            {t(`trials.alike.${trial.kind}`, { count: part.alike })} {t('trials.alikeHint')}
          </Text>
        )}
        {part && part.others.length > 0 && (
          <Text size="sm">
            {t('trials.others')}{' '}
            {part.others
              .map((other) => t(`trials.otherKinds.${other.kind}`, { name: other.trial ? trialName(other.trial, catalog, t, locale) : (names.get(other.refId) ?? '?'), date: formatDateShort(other.date, locale) }))
              .join(', ')}
          </Text>
        )}
        {trial.comment && (
          <Text size="sm" style={{ whiteSpace: 'pre-wrap' }}>
            {trial.comment}
          </Text>
        )}
      </Stack>
    </Paper>
  );
}

/** Only the person judges, after the last trial that is over; the catalogue changes only when they take it over. */
function VerdictCard({ group, catalog }: { group: TrialGroupDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const save = useTrialVerdict();
  const apply = useApplyTrialVerdict();
  const [trial, ...before] = overOf(group, today());
  if (!trial) return null;
  const earlier = before.find((item) => item.verdict !== null);
  const food = catalog.foods.find((item) => item.id === trial.foodItemId);
  const tolerance = toleranceOf(trial.verdict);
  // With more than one it has to be said which is meant: the next may be going on already.
  const heading = group.trials.length > 1 ? t('trials.verdictOf', { n: group.trials.length - group.trials.indexOf(trial) }) : t('trials.verdict');
  return (
    <Paper className="mcas-card" p="lg" component="section" aria-label={heading}>
      <Stack gap="sm">
        <Title order={4}>{heading}</Title>
        <Group gap="xs">
          {verdictsOf(trial.kind).map((verdict) => (
            <Chip
              key={verdict}
              checked={trial.verdict === verdict}
              color={VERDICT_COLORS[verdict]}
              variant="light"
              disabled={save.isPending}
              onChange={(checked) => save.mutate({ id: trial.id, input: { verdict: checked ? verdict : null, baseRev: trial.rev } }, { onError: notifyError })}
            >
              {t(`trials.verdicts.${verdict}`)}
            </Chip>
          ))}
        </Group>
        <Text size="sm" c="var(--mcas-on-surface-variant)">
          {!trial.verdict && earlier && `${t('trials.verdictBefore', { n: group.trials.length - group.trials.indexOf(earlier), verdict: t(`trials.verdicts.${earlier.verdict}`) })} `}
          {t(trial.kind === 'FOOD' ? 'trials.verdictHintFood' : 'trials.verdictHint')}
        </Text>
        {food && tolerance && (
          <Group gap="xs">
            <Text size="sm">{t('trials.inCatalog')}</Text>
            <Badge variant="light" color={TOLERANCE_COLORS[food.tolerance] ?? 'gray'}>
              {t(`tolerance.${food.tolerance}`, { defaultValue: food.tolerance })}
            </Badge>
            {food.tolerance !== tolerance && (
              <Button
                size="compact-sm"
                variant="light"
                loading={apply.isPending}
                onClick={() => apply.mutate({ id: trial.id, input: { foodBaseRev: food.rev } }, { onError: notifyError, onSuccess: () => notifySuccess(t('challenges.detail.applied')) })}
              >
                {t('challenges.detail.apply', { tolerance: t(`tolerance.${tolerance}`) })}
              </Button>
            )}
          </Group>
        )}
      </Stack>
    </Paper>
  );
}

const DELETE_HINTS: Record<string, string> = { MEDICATION: 'deleteNew', DOSE: 'deleteWithPlan', OMIT: 'deleteWithPlan' };

/** Corrects what was written down, for all days of the trial. */
function EditForm({
  trial,
  catalog,
  unit,
  onClose,
}: {
  trial: TrialDto;
  catalog: CatalogDto;
  unit: string;
  onClose: (gone: boolean) => void;
}) {
  const { t } = useTranslation();
  const save = useSaveTrial();
  const remove = useDeleteTrial();
  const [title, setTitle] = useState(trial.title ?? '');
  const [amount, setAmount] = useState(trial.amount ?? '');
  const [time, setTime] = useState(trial.time ?? '');
  const [dose, setDose] = useState<number | string>(trial.dose ?? '');
  const [times, setTimes] = useState(trial.times);
  const [everyDays, setEveryDays] = useState<number | string>(trial.everyDays);
  const [start, setStart] = useState(trial.startDate);
  const [end, setEnd] = useState(trial.endDate);
  const [comment, setComment] = useState(trial.comment ?? '');
  const [deleting, setDeleting] = useState(false);
  // The correction lets it go on or begin after all, or makes it about something else: what a doctor has to know then.
  const [asked, setAsked] = useState<ChallengeSafetyDto | null>(null);
  const confirmation = useConfirmation(asked);
  const dosed = trial.kind === 'MEDICATION' || trial.kind === 'DOSE';
  const cleaned = cleanTimes(times);
  const missing = trial.kind === 'MEDICATION' && cleaned.length === 0;
  const complete = (trial.kind !== 'HABIT' || title.trim() !== '') && (!dosed || (Number(dose) > 0 && !missing));
  // One that has yet to begin is moved with all of its days; whoever plans one anew that did not begin has nothing to say about days that are over.
  const ahead = trial.held || trial.startDate > today();
  const begin = (day: string) => {
    if (ahead) setEnd(lastDay(day, lengthOf(start, end)));
    setStart(day);
  };
  // As in the form that starts one: what is over on its first day is not left open.
  const moved = start !== trial.startDate;
  const eaten = trial.kind === 'FOOD' && time !== '' && time <= nowTime() && (moved || time !== trial.time);
  // Begun before, it counts from the morning of its first day on; only one that had not begun begins now.
  const now = ofMedication(trial.kind) && (trial.startDate > start || (moved && trial.held));
  const already = start !== today() ? null : eaten ? t('trials.start.alreadyEaten', { time }) : now ? t('trials.start.fromNow') : null;
  const submit = async () => {
    try {
      await save.mutateAsync({
        id: trial.id,
        input: trialInput(trial, {
          title: trial.kind === 'HABIT' ? title.trim() : null,
          dose: dosed ? Number(dose) : null,
          times: dosed ? cleaned : null,
          everyDays: trial.kind === 'MEDICATION' ? Number(everyDays) || 1 : null,
          amount: trial.kind === 'FOOD' ? amount.trim() || null : null,
          time: trial.kind === 'FOOD' ? time || null : null,
          startDate: start,
          endDate: end,
          comment: comment.trim() || null,
          start: confirmation.confirmed ? confirmation.input : null,
        }),
      });
      onClose(false);
    } catch (error) {
      if (isApiError(error, 'safety_confirmation_required')) {
        setAsked(error.details as ChallengeSafetyDto);
        confirmation.onChange(false);
      }
      notifyError(error);
    }
  };
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        if (complete) void submit();
      }}
    >
      <Stack>
        {trial.kind === 'HABIT' && (
          <TextInput
            label={t('trials.start.what')}
            value={title}
            onChange={(event) => {
              setTitle(event.currentTarget.value);
              // What was asked and confirmed was about something else.
              setAsked(null);
              confirmation.onChange(false);
            }}
            required
            maxLength={100}
          />
        )}
        {dosed && (
          <Group grow align="flex-start">
            <NumberInput
              label={t(trial.kind === 'DOSE' ? 'trials.start.triedDose' : 'therapy.dose')}
              value={dose}
              onChange={setDose}
              min={0}
              decimalScale={3}
              rightSection={<Text size="xs">{unit}</Text>}
              rightSectionWidth={48}
              required
            />
            {trial.kind === 'MEDICATION' && <NumberInput label={t('therapy.rhythm')} value={everyDays} onChange={setEveryDays} min={1} max={365} allowDecimal={false} />}
          </Group>
        )}
        {dosed && (
          <Stack gap={4}>
            <TimesInput value={times} onChange={setTimes} missing={missing} attempted={missing} label={trial.kind === 'DOSE' ? t('trials.start.otherTimes') : undefined} />
            <Text size="sm" c="var(--mcas-on-surface-variant)">
              {t('trials.edit.allDays')}
            </Text>
          </Stack>
        )}
        <Group grow>
          <DayInput
            label={t('trials.start.from')}
            value={start}
            onChange={(value) => value && begin(value)}
            min={trial.held ? today() : ahead ? undefined : shiftDate(end, 1 - MAX_DAYS)}
            max={ahead ? undefined : end}
          />
          <DayInput label={t('trials.start.lastDay')} value={end} onChange={(value) => value && setEnd(value)} min={start} max={lastDay(start, MAX_DAYS)} />
        </Group>
        {trial.kind === 'FOOD' && (
          <Group grow>
            <TextInput label={t('trials.start.howMuch')} value={amount} onChange={(event) => setAmount(event.currentTarget.value)} maxLength={100} />
            <TimeInput label={t('trials.start.when')} value={time} onChange={(event) => setTime(event.currentTarget.value)} />
          </Group>
        )}
        {already && (
          <Text size="sm" c="var(--mcas-on-surface-variant)">
            {already}
          </Text>
        )}
        <Textarea label={t('common.comment')} value={comment} onChange={(event) => setComment(event.currentTarget.value)} autosize minRows={2} />
        {asked && <TrialSafety safety={asked} catalog={catalog} confirmation={confirmation} />}
        {deleting && <Text size="sm">{t(`trials.edit.${DELETE_HINTS[trial.kind] ?? 'deleteHint'}`)}</Text>}
        <Group justify="space-between">
          <Button
            variant={deleting ? 'filled' : 'subtle'}
            color="red"
            loading={remove.isPending}
            onClick={async () => {
              if (!deleting) return setDeleting(true);
              try {
                await remove.mutateAsync({ id: trial.id, rev: trial.rev });
                onClose(true);
              } catch (error) {
                notifyError(error);
                setDeleting(false);
              }
            }}
          >
            {deleting ? t('common.reallyDelete') : t('common.delete')}
          </Button>
          <Group gap="sm">
            <Button variant="default" onClick={() => onClose(false)}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" loading={save.isPending} disabled={!complete}>
              {t('common.save')}
            </Button>
          </Group>
        </Group>
      </Stack>
    </form>
  );
}
