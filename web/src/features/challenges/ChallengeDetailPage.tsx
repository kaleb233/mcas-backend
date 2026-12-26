import {
  Alert,
  Anchor,
  Badge,
  Button,
  Center,
  Grid,
  Group,
  Loader,
  Paper,
  SegmentedControl,
  Select,
  Stack,
  Text,
  Textarea,
  TextInput,
  Title,
  Tooltip,
} from '@mantine/core';
import { TimeInput } from '@mantine/dates';
import { IconAlertTriangle, IconArrowLeft, IconInfoCircle, IconPlayerPlay, IconToolsKitchen2 } from '@tabler/icons-react';
import { useNavigate, useParams } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useApplyVerdict, useCatalog, useChallengeEvaluation, useDeleteChallenge, useSaveChallenge } from '../../api/hooks';
import type { CatalogDto, ChallengeEvaluationDto, ChallengeInput, ChallengeStepDto, ChallengeStepEvalDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { formatMinutes, formatPercent } from '../../lib/analysis';
import { canApply, challengeInput, OUTCOMES, stepDate, toleranceForVerdict, VERDICTS } from '../../lib/challenges';
import { TOLERANCE_COLORS } from '../../lib/colors';
import { formatDateShort, formatDateTime, timeOf, timestampAt, today } from '../../lib/dates';
import { notifyError, notifySuccess } from '../../lib/notify';
import { EntryModal } from '../journal/EntryModal';
import { GradeBadge, LabChecklist } from '../journal/SymptomForms';
import { ChallengeFilesCard } from '../labs/LinkedCards';
import { useConfirmation } from '../../lib/useConfirmation';
import { CheckList, ConfounderList, EmergencyHint, OutcomeBadge, SafetyAlert, StatusBadge, useRefNames, VerdictBadge } from './parts';

export function ChallengeDetailPage() {
  const { t } = useTranslation();
  const { challengeId } = useParams({ strict: false }) as { challengeId: string };
  const evaluation = useChallengeEvaluation(challengeId);
  const catalog = useCatalog();
  const navigate = useNavigate();
  if (evaluation.error && isApiError(evaluation.error, 'not_found')) {
    return (
      <Alert color="gray" icon={<IconInfoCircle size={18} />}>
        {t('errors.not_found')}{' '}
        <Anchor onClick={() => void navigate({ to: '/challenges' })}>{t('challenges.detail.back')}</Anchor>
      </Alert>
    );
  }
  if (!evaluation.data || !catalog.data) {
    return (
      <Center py="xl">
        <Loader />
      </Center>
    );
  }
  const { challenge } = evaluation.data;
  return <ChallengeDetail key={`${challenge.id}-${challenge.rev}`} data={evaluation.data} catalog={catalog.data} />;
}

function ChallengeDetail({ data, catalog }: { data: ChallengeEvaluationDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const navigate = useNavigate();
  const save = useSaveChallenge();
  const remove = useDeleteChallenge();
  const apply = useApplyVerdict();
  const { challenge } = data;
  const food = catalog.foods.find((item) => item.id === challenge.foodItemId);
  // Sent only when it is said, right now: whatever else is saved says nothing about what has happened since.
  const confirmation = useConfirmation(data.safety);
  const confirmed = data.safety.confirmed || confirmation.confirmed;
  const [verdict, setVerdict] = useState<string>(challenge.verdict ?? data.suggestedVerdict ?? '');
  const [comment, setComment] = useState(challenge.comment ?? '');
  const [deleting, setDeleting] = useState(false);
  const [applying, setApplying] = useState(false);
  const [logDate, setLogDate] = useState<string | null>(null);
  const finished = challenge.status === 'DONE' || challenge.status === 'ABORTED';
  const tolerance = toleranceForVerdict(challenge.verdict);

  const put = async (changes: Partial<ChallengeInput>) => {
    try {
      await save.mutateAsync({ id: challenge.id, input: challengeInput(challenge, { ...confirmation.input, ...changes }) });
    } catch (error) {
      notifyError(error);
    }
  };

  const saveStep = (index: number, change: Partial<ChallengeStepDto>) =>
    put({ steps: challenge.steps.map((step, i) => (i === index ? { ...step, ...change } : step)) });

  const severeReaction = data.steps.some((step) => step.reactions.some((reaction) => (reaction.grade ?? 0) >= 3));

  return (
    <>
      <Anchor size="sm" onClick={() => void navigate({ to: '/challenges' })} mb="xs" style={{ display: 'inline-flex', gap: 4, alignItems: 'center' }}>
        <IconArrowLeft size={14} /> {t('challenges.detail.back')}
      </Anchor>
      <PageHeader
        title={food?.name ?? '?'}
        subtitle={
          <Group gap="xs" component="span">
            <StatusBadge status={challenge.status} />
            <Badge variant="outline" color="gray" tt="none">
              {t(`challenges.stages.${data.stage}`)}
            </Badge>
            <span>
              {t('challenges.startDate')}: {formatDateShort(challenge.startDate, locale)}
              {data.observationEnd && ` · ${t('challenges.observationUntil', { date: formatDateTime(data.observationEnd, locale) })}`}
            </span>
          </Group>
        }
        right={
          <Group gap="xs">
            {challenge.status === 'PLANNED' && (
              <Button
                leftSection={<IconPlayerPlay size={16} />}
                onClick={() => put({ status: 'ACTIVE' })}
                loading={save.isPending}
                disabled={data.safety.required && !confirmed}
              >
                {t('challenges.detail.startTest')}
              </Button>
            )}
            {(challenge.status === 'PLANNED' || finished) && (
              <Button
                variant={deleting ? 'filled' : 'subtle'}
                color="red"
                loading={remove.isPending}
                onClick={async () => {
                  if (!deleting) return setDeleting(true);
                  try {
                    await remove.mutateAsync({ id: challenge.id, rev: challenge.rev });
                    void navigate({ to: '/challenges' });
                  } catch (error) {
                    notifyError(error);
                    setDeleting(false);
                  }
                }}
              >
                {deleting ? t('common.reallyDelete') : t('challenges.detail.deleteTest')}
              </Button>
            )}
          </Group>
        }
      />

      <Stack gap="md" mb="md">
        <SafetyAlert
          safety={data.safety}
          catalog={catalog}
          confirmable={challenge.status === 'PLANNED'}
          confirmed={confirmed}
          onConfirm={confirmation.onChange}
          confirmedAt={challenge.safetyConfirmedAt}
        />
        {data.abortRecommended && challenge.status === 'ACTIVE' && (
          <Alert color="red" variant="filled" icon={<IconAlertTriangle size={20} />} title={t('challenges.abort.title')}>
            {t('challenges.abort.text')}
          </Alert>
        )}
        {severeReaction && <LabChecklist />}
      </Stack>

      <Grid gap="lg">
        <Grid.Col span={{ base: 12, lg: 8 }}>
          <Stack gap="md">
            {data.steps.map((step) => (
              <StepCard
                key={`${step.index}-${step.mealId}-${step.proposal}`}
                evaluation={step}
                step={challenge.steps[step.index]}
                data={data}
                catalog={catalog}
                editable={challenge.status !== 'PLANNED'}
                busy={save.isPending}
                onSave={(change) => saveStep(step.index, change)}
                onLogMeal={() => setLogDate(step.plannedDate > today() ? today() : step.plannedDate)}
              />
            ))}

            <ChallengeFilesCard challenge={challenge} />

            {challenge.status !== 'PLANNED' && (
              <Paper className="mcas-card" p="md">
                <Title order={4} mb="xs">
                  {t('challenges.detail.finish')}
                </Title>
                <Stack gap="sm">
                  {data.suggestedVerdict ? (
                    <Group gap="xs">
                      <Text size="sm">{t('challenges.detail.suggestion', { verdict: t(`challenges.verdicts.${data.suggestedVerdict}`) })}</Text>
                      <Text size="xs" c="dimmed">
                        {data.suggestionReasons.map((reason) => t(`challenges.suggestionReasons.${reason}`, { defaultValue: reason })).join(' · ')}
                      </Text>
                    </Group>
                  ) : (
                    <Text size="sm" c="dimmed">
                      {data.suggestionReasons.length > 0
                        ? data.suggestionReasons.map((reason) => t(`challenges.suggestionReasons.${reason}`, { defaultValue: reason })).join(' · ')
                        : t('challenges.detail.noSuggestion')}
                    </Text>
                  )}
                  <Text size="xs" c="dimmed">
                    {t('challenges.detail.suggestionHint')}
                  </Text>
                  <Stack gap={4}>
                    <Text size="sm" fw={500}>
                      {t('challenges.detail.verdict')}
                    </Text>
                    <SegmentedControl
                      value={verdict}
                      onChange={setVerdict}
                      data={[
                        { value: '', label: t('challenges.detail.verdictNone') },
                        ...VERDICTS.map((value) => ({ value, label: t(`challenges.verdicts.${value}`) })),
                      ]}
                    />
                  </Stack>
                  <Textarea label={t('challenges.detail.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} autosize minRows={2} />
                  <Group justify="flex-end" gap="sm">
                    <Button
                      variant="light"
                      color="orange"
                      loading={save.isPending}
                      onClick={() => put({ status: 'ABORTED', verdict: verdict || null, comment: comment.trim() || null })}
                    >
                      {t('challenges.detail.abortTest')}
                    </Button>
                    <Button
                      loading={save.isPending}
                      disabled={!verdict}
                      onClick={() => put({ status: 'DONE', verdict, comment: comment.trim() || null })}
                    >
                      {t('challenges.detail.complete')}
                    </Button>
                  </Group>
                </Stack>
              </Paper>
            )}

            {finished && food && (
              <Paper className="mcas-card" p="md">
                <Title order={4} mb="xs">
                  {t('challenges.detail.applyTitle')}
                </Title>
                <Stack gap="xs">
                  <Group gap="xs">
                    <Text size="sm">{t('challenges.detail.current', { tolerance: t(`tolerance.${food.tolerance}`) })}</Text>
                    <Badge size="sm" variant="light" color={TOLERANCE_COLORS[food.tolerance] ?? 'gray'}>
                      {t(`tolerance.${food.tolerance}`)}
                    </Badge>
                    <VerdictBadge verdict={challenge.verdict} />
                  </Group>
                  {!tolerance && <Text size="sm" c="dimmed">{t('challenges.detail.applyUnclear')}</Text>}
                  {tolerance && !canApply(challenge, food.tolerance) && (
                    <Text size="sm" c="teal">
                      {t('challenges.detail.applied')}
                    </Text>
                  )}
                  {canApply(challenge, food.tolerance) && tolerance && (
                    <Group>
                      <Button
                        variant={applying ? 'filled' : 'light'}
                        loading={apply.isPending}
                        onClick={async () => {
                          if (!applying) return setApplying(true);
                          try {
                            await apply.mutateAsync({ id: challenge.id, input: { foodBaseRev: food.rev } });
                            notifySuccess(t('challenges.detail.applied'));
                          } catch (error) {
                            notifyError(error);
                          }
                          setApplying(false);
                        }}
                      >
                        {applying
                          ? t('challenges.detail.applyConfirm', { tolerance: t(`tolerance.${tolerance}`) })
                          : t('challenges.detail.apply', { tolerance: t(`tolerance.${tolerance}`) })}
                      </Button>
                    </Group>
                  )}
                </Stack>
              </Paper>
            )}
          </Stack>
        </Grid.Col>
        <Grid.Col span={{ base: 12, lg: 4 }}>
          <Stack gap="md">
            {challenge.status === 'ACTIVE' && (
              <Paper className="mcas-card" p="md">
                <EmergencyHint catalog={catalog} />
              </Paper>
            )}
            <Paper className="mcas-card" p="md">
              <Title order={5} mb="xs">
                {t('challenges.checks.title')}
              </Title>
              <CheckList checks={data.preconditions} catalog={catalog} />
            </Paper>
            <Paper className="mcas-card" p="md">
              <Title order={5} mb="xs">
                {t('challenges.detail.confounders')} · {t('challenges.whole')}
              </Title>
              <ConfounderList confounders={data.confounders.filter((item) => item.stepIndex === null)} catalog={catalog} />
            </Paper>
          </Stack>
        </Grid.Col>
      </Grid>
      <EntryModal
        date={logDate ?? today()}
        target={logDate ? { kind: 'meal', foodIds: [challenge.foodItemId] } : null}
        onClose={() => setLogDate(null)}
      />
    </>
  );
}

function StepCard({
  evaluation,
  step,
  data,
  catalog,
  editable,
  busy,
  onSave,
  onLogMeal,
}: {
  evaluation: ChallengeStepEvalDto;
  step: ChallengeStepDto;
  data: ChallengeEvaluationDto;
  catalog: CatalogDto;
  editable: boolean;
  busy: boolean;
  onSave: (change: Partial<ChallengeStepDto>) => void;
  onLogMeal: () => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const name = useRefNames(catalog);
  const definite = (OUTCOMES as readonly string[]).includes(evaluation.proposal) ? evaluation.proposal : null;
  const [outcome, setOutcome] = useState<string>(step.outcome ?? definite ?? '');
  const [note, setNote] = useState(step.note ?? '');
  const [mealId, setMealId] = useState<string | null>(step.mealEntryId ?? evaluation.mealId);
  const [manualTime, setManualTime] = useState(step.mealEntryId === null && step.time !== null ? timeOf(step.time) : '');
  const plannedDate = stepDate(data.challenge.startDate, step);
  const meals = data.foodMeals.map((meal) => ({
    value: meal.id,
    label: `${formatDateShort(meal.date, locale)} ${timeOf(meal.time)} · ${meal.foodIds.map(name).join(', ')}`,
  }));
  const stepConfounders = data.confounders.filter((item) => item.stepIndex === evaluation.index);

  const submit = () => {
    const meal = data.foodMeals.find((item) => item.id === mealId);
    onSave({
      mealEntryId: meal ? meal.id : null,
      time: meal ? meal.time : manualTime ? timestampAt(plannedDate, manualTime) : null,
      outcome: outcome || null,
      note: note.trim() || null,
    });
  };

  return (
    <Paper className="mcas-card" p="md">
      <Stack gap="xs">
        <Group justify="space-between" wrap="wrap">
          <Group gap="xs">
            <Title order={5}>{t('challenges.step', { n: evaluation.index + 1 })}</Title>
            <Text fw={600}>{step.amount}</Text>
            <Text size="sm" c="dimmed">
              {t('challenges.detail.planned', { date: formatDateShort(plannedDate, locale) })}
            </Text>
          </Group>
          <Group gap={6}>
            {step.outcome && (
              <Tooltip label={t('challenges.detail.confirmed')} withArrow>
                <span>
                  <OutcomeBadge outcome={step.outcome} />
                </span>
              </Tooltip>
            )}
            <Tooltip label={t('challenges.detail.proposal')} withArrow>
              <span>
                <OutcomeBadge outcome={evaluation.proposal} suggested />
              </span>
            </Tooltip>
          </Group>
        </Group>

        {evaluation.exposureTime !== null && (
          <Text size="sm">
            {t('challenges.detail.exposure', { time: formatDateTime(evaluation.exposureTime, locale) })}
            {evaluation.exposureSource && (
              <Badge ml={6} size="xs" variant="light" color={evaluation.exposureSource === 'LINKED' ? 'teal' : 'gray'}>
                {t(`challenges.sources.${evaluation.exposureSource}`)}
              </Badge>
            )}
            {evaluation.windowEnd !== null && (
              <Text span size="xs" c="dimmed">
                {' · '}
                {t('challenges.detail.windowUntil', { time: formatDateTime(evaluation.windowEnd, locale) })}
              </Text>
            )}
          </Text>
        )}
        {evaluation.linkProblem && (
          <Text size="sm" c="orange">
            {t(`challenges.linkProblems.${evaluation.linkProblem}`)}
          </Text>
        )}
        {evaluation.reason && (
          <Text size="sm" c="dimmed">
            {t(`challenges.reasons.${evaluation.reason}`, {
              dates: evaluation.reasonDates.map((date) => formatDateShort(date, locale)).join(', '),
            })}
          </Text>
        )}
        {evaluation.reactions.map((reaction) => (
          <Stack key={reaction.start} gap={2}>
            <Group gap={6}>
              <IconAlertTriangle size={14} color={reaction.critical ? 'var(--mantine-color-red-7)' : 'var(--mantine-color-orange-6)'} />
              <Text size="sm" fw={500}>
                {t('challenges.detail.reactionAfter', { delay: formatMinutes(reaction.delayMin), band: t(`challenges.bands.${reaction.band}`) })}
              </Text>
              {reaction.grade !== null && <GradeBadge grade={reaction.grade} />}
              {reaction.organSystems.map((organ) => (
                <Badge key={organ} size="xs" variant="light" color={organ === 'RESPIRATORY' || organ === 'CARDIO' ? 'red' : 'gray'}>
                  {t(`organ.${organ}`, { defaultValue: organ })}
                </Badge>
              ))}
            </Group>
            {reaction.competing.length > 0 && (
              <Text size="xs" c="dimmed">
                {t('challenges.detail.competing', { names: reaction.competing.map((item) => name(item.refId)).join(', ') })}
              </Text>
            )}
          </Stack>
        ))}
        {evaluation.mildSymptoms > 0 && <Text size="sm">{t('challenges.detail.mildSymptoms', { value: evaluation.mildSymptoms })}</Text>}
        {evaluation.chance8h !== null && (
          <Tooltip label={t('challenges.detail.chanceHint')} multiline w={300} withArrow>
            <Text size="xs" c="dimmed" style={{ cursor: 'help', alignSelf: 'flex-start' }}>
              {t('challenges.detail.chance', { h8: formatPercent(evaluation.chance8h, locale), window: formatPercent(evaluation.chanceWindow, locale) })}
            </Text>
          </Tooltip>
        )}
        {evaluation.confirmedDiffers && (
          <Text size="sm" c="orange">
            {t('challenges.detail.differs')}
          </Text>
        )}
        {stepConfounders.length > 0 && <ConfounderList confounders={stepConfounders} catalog={catalog} />}

        {editable && (
          <Stack gap="xs" mt="xs">
            <Group align="flex-end" gap="sm" wrap="wrap">
              <Select
                label={t('challenges.detail.linkMeal')}
                data={meals}
                value={mealId}
                onChange={setMealId}
                clearable
                placeholder={meals.length === 0 ? t('challenges.detail.noMeal') : undefined}
                style={{ flex: 1, minWidth: 240 }}
              />
              <Button variant="light" leftSection={<IconToolsKitchen2 size={16} />} onClick={onLogMeal}>
                {t('challenges.detail.logMeal')}
              </Button>
              {!mealId && (
                <TimeInput label={t('challenges.detail.manualTime')} value={manualTime} onChange={(e) => setManualTime(e.currentTarget.value)} w={150} />
              )}
            </Group>
            <Stack gap={4}>
              <Text size="sm" fw={500}>
                {t('challenges.detail.outcome')}
              </Text>
              <SegmentedControl
                value={outcome}
                onChange={setOutcome}
                data={[{ value: '', label: '–' }, ...OUTCOMES.map((value) => ({ value, label: t(`challenges.outcomes.${value}`) }))]}
              />
            </Stack>
            <Group align="flex-end" gap="sm">
              <TextInput label={t('challenges.detail.note')} value={note} onChange={(e) => setNote(e.currentTarget.value)} style={{ flex: 1 }} />
              <Button onClick={submit} loading={busy}>
                {t('challenges.detail.saveStep')}
              </Button>
            </Group>
          </Stack>
        )}
      </Stack>
    </Paper>
  );
}
