import {
  ActionIcon,
  Alert,
  Badge,
  Button,
  Group,
  Modal,
  NumberInput,
  Paper,
  SegmentedControl,
  Select,
  Stack,
  Stepper,
  Table,
  Text,
  TextInput,
  UnstyledButton,
} from '@mantine/core';
import { DatePickerInput } from '@mantine/dates';
import { IconCalendar, IconInfoCircle, IconPlus, IconTrash } from '@tabler/icons-react';
import { useNavigate } from '@tanstack/react-router';
import dayjs from 'dayjs';
import { useEffect, useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useCatalog, useChallengePrecheck, useFoodStats, useSaveChallenge } from '../../api/hooks';
import type { ChallengeStepDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { emptyStep, MAX_STEPS, stepDate, stepsValid, TEMPLATE_KEYS, templateSteps, type TemplateKey } from '../../lib/challenges';
import { formatDateShort, ISO, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { useConfirmation } from '../../lib/useConfirmation';
import { EvidenceBadge, SevereBadge } from '../analysis/parts';
import { CheckList, SafetyAlert } from './parts';

export function ChallengeWizard({ opened, initialFoodId, onClose }: { opened: boolean; initialFoodId?: string; onClose: () => void }) {
  const { t } = useTranslation();
  return (
    <Modal opened={opened} onClose={onClose} title={<Text fw={700}>{t('challenges.wizard.title')}</Text>} size="xl" radius="lg">
      {opened && <WizardContent initialFoodId={initialFoodId} onClose={onClose} />}
    </Modal>
  );
}

function WizardContent({ initialFoodId, onClose }: { initialFoodId?: string; onClose: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const navigate = useNavigate();
  const catalog = useCatalog();
  const stats = useFoodStats();
  const save = useSaveChallenge();
  const [active, setActive] = useState(initialFoodId ? 1 : 0);
  const [foodId, setFoodId] = useState<string | null>(initialFoodId ?? null);
  const [template, setTemplate] = useState<TemplateKey>('standard');
  const amountLabel = (amount: string) => t(`challenges.templates.amounts.${amount}`);
  const [steps, setSteps] = useState<ChallengeStepDto[]>(() => templateSteps('standard', amountLabel));
  const [startDate, setStartDate] = useState(today());
  const [hours, setHours] = useState<number | string>(72);
  const precheck = useChallengePrecheck(active === 2 ? foodId : null, startDate);
  const confirmation = useConfirmation(precheck.data?.safety);
  const { confirmed, onChange: setConfirmed } = confirmation;

  useEffect(() => setConfirmed(false), [foodId]);

  const foods = useMemo(() => new Map((catalog.data?.foods ?? []).map((food) => [food.id, food])), [catalog.data]);
  const candidates = useMemo(
    () =>
      (stats.data?.foods ?? [])
        .filter((stat) => (stat.category === 'SUSPICIOUS' || stat.category === 'WATCH') && foods.get(stat.foodId)?.isActive)
        .sort((a, b) => (a.category === b.category ? (b.ratio ?? 0) - (a.ratio ?? 0) : a.category === 'SUSPICIOUS' ? -1 : 1)),
    [stats.data, foods],
  );
  const foodOptions = useMemo(
    () => (catalog.data?.foods ?? []).filter((food) => food.isActive).map((food) => ({ value: food.id, label: food.name })),
    [catalog.data],
  );

  const observation = Number(hours);
  const planValid = stepsValid(steps) && Number.isInteger(observation) && observation >= 24 && observation <= 168;
  const safetyRequired = precheck.data?.safety.required ?? false;
  const activeExists = !!precheck.data?.activeChallengeId;

  const updateStep = (index: number, change: Partial<ChallengeStepDto>) =>
    setSteps((list) => list.map((step, i) => (i === index ? { ...step, ...change } : step)));

  const submit = async (status: 'PLANNED' | 'ACTIVE') => {
    if (!foodId) return;
    try {
      const challenge = await save.mutateAsync({
        input: {
          foodItemId: foodId,
          startDate,
          status,
          observationHours: observation,
          steps: steps.map((step) => ({ ...step, amount: step.amount.trim() })),
          verdict: null,
          ...confirmation.input,
          comment: null,
          baseRev: null,
        },
      });
      onClose();
      void navigate({ to: '/challenges/$challengeId', params: { challengeId: challenge.id } });
    } catch (error) {
      if (isApiError(error, 'safety_confirmation_required')) void precheck.refetch();
      notifyError(error);
    }
  };

  return (
    <Stack>
      <Stepper active={active} onStepClick={(step) => (step === 0 || foodId) && setActive(step)} size="sm">
        <Stepper.Step label={t('challenges.wizard.stepFood')} description={foodId ? foods.get(foodId)?.name : undefined}>
          <Stack mt="md">
            <Select
              label={t('challenges.wizard.pickFood')}
              data={foodOptions}
              value={foodId}
              onChange={setFoodId}
              searchable
              nothingFoundMessage="–"
              description={t('challenges.wizard.anyFood')}
              data-autofocus
            />
            <Text size="sm" fw={600}>
              {t('challenges.wizard.candidates')}
            </Text>
            {candidates.length === 0 && (
              <Text size="sm" c="dimmed">
                {t('challenges.wizard.noCandidates')}
              </Text>
            )}
            <Stack gap={6}>
              {candidates.map((stat) => (
                <UnstyledButton key={stat.foodId} onClick={() => setFoodId(stat.foodId)}>
                  <Paper
                    withBorder
                    p="xs"
                    radius="md"
                    style={{ borderColor: stat.foodId === foodId ? 'var(--mantine-primary-color-filled)' : undefined }}
                  >
                    <Group justify="space-between" wrap="nowrap">
                      <Text fw={600}>{foods.get(stat.foodId)?.name ?? '?'}</Text>
                      <Group gap={6}>
                        <EvidenceBadge category={stat.category} size="xs" />
                        {stat.severe && <SevereBadge />}
                      </Group>
                    </Group>
                  </Paper>
                </UnstyledButton>
              ))}
            </Stack>
          </Stack>
        </Stepper.Step>

        <Stepper.Step label={t('challenges.wizard.stepPlan')}>
          <Stack mt="md">
            <Text size="sm" c="dimmed">
              {t('challenges.wizard.planHint')}
            </Text>
            <Stack gap={4}>
              <Text size="sm" fw={500}>
                {t('challenges.templates.title')}
              </Text>
              <SegmentedControl
                value={template}
                onChange={(value) => {
                  setTemplate(value as TemplateKey);
                  setSteps(templateSteps(value as TemplateKey, amountLabel));
                }}
                data={TEMPLATE_KEYS.map((key) => ({ value: key, label: t(`challenges.templates.${key}`) }))}
              />
            </Stack>
            <Group grow align="flex-start">
              <DatePickerInput
                label={t('challenges.startDate')}
                value={startDate}
                onChange={(value) => value && setStartDate(dayjs(value).format(ISO))}
                valueFormatter={({ date }) => (date ? formatDateShort(dayjs(date as string).format(ISO), locale) : '')}
                leftSection={<IconCalendar size={16} />}
              />
              <NumberInput label={t('challenges.observation')} value={hours} onChange={setHours} min={24} max={168} step={12} />
            </Group>
            <Table verticalSpacing={4}>
              <Table.Thead>
                <Table.Tr>
                  <Table.Th w={70}>#</Table.Th>
                  <Table.Th w={90}>{t('challenges.day')}</Table.Th>
                  <Table.Th w={130}>{t('common.date')}</Table.Th>
                  <Table.Th>{t('challenges.amount')}</Table.Th>
                  <Table.Th w={40} />
                </Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {steps.map((step, index) => (
                  <Table.Tr key={index}>
                    <Table.Td>{t('challenges.step', { n: index + 1 })}</Table.Td>
                    <Table.Td>
                      <NumberInput
                        size="xs"
                        value={step.dayOffset}
                        min={0}
                        max={90}
                        onChange={(value) => updateStep(index, { dayOffset: Number(value) || 0 })}
                        aria-label={`${t('challenges.day')} ${index + 1}`}
                      />
                    </Table.Td>
                    <Table.Td>
                      <Text size="sm">{formatDateShort(stepDate(startDate, step), locale)}</Text>
                    </Table.Td>
                    <Table.Td>
                      <TextInput
                        size="xs"
                        value={step.amount}
                        onChange={(e) => updateStep(index, { amount: e.currentTarget.value })}
                        aria-label={`${t('challenges.amount')} ${index + 1}`}
                      />
                    </Table.Td>
                    <Table.Td>
                      <ActionIcon
                        variant="subtle"
                        color="red"
                        disabled={steps.length === 1}
                        onClick={() => setSteps((list) => list.filter((_, i) => i !== index))}
                        aria-label={t('challenges.removeStep')}
                      >
                        <IconTrash size={16} />
                      </ActionIcon>
                    </Table.Td>
                  </Table.Tr>
                ))}
              </Table.Tbody>
            </Table>
            <Group>
              <Button
                size="xs"
                variant="light"
                leftSection={<IconPlus size={14} />}
                disabled={steps.length >= MAX_STEPS}
                onClick={() => setSteps((list) => [...list, emptyStep((list[list.length - 1]?.dayOffset ?? -2) + 2, '')])}
              >
                {t('challenges.addStep')}
              </Button>
            </Group>
          </Stack>
        </Stepper.Step>

        <Stepper.Step label={t('challenges.wizard.stepCheck')}>
          <Stack mt="md">
            {precheck.data ? (
              <>
                <Paper withBorder p="sm" radius="md">
                  <Text fw={600} mb="xs">
                    {t('challenges.checks.title')}
                  </Text>
                  <CheckList checks={precheck.data.preconditions} catalog={catalog.data} />
                </Paper>
                <Alert color="teal" variant="light" icon={<IconInfoCircle size={18} />}>
                  {t('challenges.wizard.onlyKnown')}
                </Alert>
                <SafetyAlert safety={precheck.data.safety} catalog={catalog.data} confirmable confirmed={confirmed} onConfirm={setConfirmed} />
                {activeExists && (
                  <Alert color="orange" variant="light">
                    {t('challenges.wizard.activeExists')}
                  </Alert>
                )}
              </>
            ) : (
              <Text c="dimmed">{t('common.loading')}</Text>
            )}
          </Stack>
        </Stepper.Step>
      </Stepper>

      <Group justify="space-between">
        <Button variant="default" onClick={() => (active === 0 ? onClose() : setActive(active - 1))}>
          {active === 0 ? t('common.cancel') : t('challenges.wizard.back')}
        </Button>
        {active < 2 ? (
          <Button onClick={() => setActive(active + 1)} disabled={active === 0 ? !foodId : !planValid}>
            {t('challenges.wizard.next')}
          </Button>
        ) : (
          <Group gap="sm">
            {safetyRequired && !confirmed && (
              <Badge color="red" variant="light">
                {t('challenges.safety.title')}
              </Badge>
            )}
            <Button variant="light" onClick={() => submit('PLANNED')} loading={save.isPending} disabled={!precheck.data || !planValid}>
              {t('challenges.wizard.plan')}
            </Button>
            <Button
              onClick={() => submit('ACTIVE')}
              loading={save.isPending}
              disabled={!precheck.data || !planValid || activeExists || (safetyRequired && !confirmed)}
            >
              {t('challenges.wizard.startNow')}
            </Button>
          </Group>
        )}
      </Group>
    </Stack>
  );
}
