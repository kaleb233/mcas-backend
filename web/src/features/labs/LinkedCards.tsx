import { ActionIcon, Badge, Button, Group, Paper, Stack, Text, Title } from '@mantine/core';
import { IconEdit, IconLink, IconPlus } from '@tabler/icons-react';
import { useState, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useAttachments, useCatalog, useLabReport, useLabResults, useSaveAttachment, useSaveLabResult } from '../../api/hooks';
import type { AttachmentDto, ChallengeDto, DayDetailDto, EpisodeDto, LabResultDto, LabTestDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { displayName } from '../../lib/attachments';
import { nowTime, shiftDate, timeOf, today } from '../../lib/dates';
import { CONTEXT_COLORS, flagOf, formatLabValue, labTestName, resultTime } from '../../lib/labs';
import { notifyError } from '../../lib/notify';
import { useModalItem } from '../../lib/useModalItem';
import { AttachmentGrid, UploadButton } from './AttachmentParts';
import { LabValueModal, type LabTarget } from './LabForms';
import { TryptaseRuleItem } from './TryptaseCard';

const HOUR = 60 * 60 * 1000;

function LabValueRow({ result, test, onEdit, extra }: { result: LabResultDto; test?: LabTestDto; onEdit?: () => void; extra?: ReactNode }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const flag = flagOf(result);
  return (
    <Group justify="space-between" wrap="nowrap" gap="xs">
      <Stack gap={0} style={{ minWidth: 0 }}>
        <Text size="sm" fw={600} truncate>
          {labTestName(test, t)}: {formatLabValue(result, locale)} {result.unit ?? ''}
          {flag === 'HIGH' ? ' ↑' : flag === 'LOW' ? ' ↓' : ''}
        </Text>
        <Group gap={4}>
          <Badge size="xs" variant="light" color={CONTEXT_COLORS[result.context] ?? 'gray'}>
            {t(`labs.contexts.${result.context}`)}
          </Badge>
          {result.timestamp && (
            <Text size="xs" c="dimmed">
              {timeOf(result.timestamp)}
            </Text>
          )}
        </Group>
      </Stack>
      <Group gap={4} wrap="nowrap">
        {extra}
        {onEdit && (
          <ActionIcon variant="subtle" onClick={onEdit} aria-label={t('common.edit')}>
            <IconEdit size={16} />
          </ActionIcon>
        )}
      </Group>
    </Group>
  );
}

function labInput(result: LabResultDto, changes: Partial<LabResultDto>) {
  const next = { ...result, ...changes };
  return {
    labTestId: next.labTestId,
    date: next.date,
    timestamp: next.timestamp,
    value: next.value,
    comparator: next.comparator,
    valueText: next.valueText,
    unit: next.unit,
    refLow: next.refLow,
    refHigh: next.refHigh,
    refText: next.refText,
    context: next.context,
    episodeId: next.episodeId,
    attachmentId: next.attachmentId,
    comment: next.comment,
    baseRev: result.rev,
  };
}

function attachmentInput(attachment: AttachmentDto, changes: Partial<AttachmentDto>) {
  const next = { ...attachment, ...changes };
  return {
    kind: next.kind,
    title: next.title,
    docType: next.docType,
    date: next.date,
    timestamp: next.timestamp,
    episodeId: next.episodeId,
    challengeId: next.challengeId,
    comment: next.comment,
    baseRev: attachment.rev,
  };
}

/** Reaction detail: linked lab values (with the tryptase rule) and files, plus unlinked ones from the same time. */
export function ReactionLabsCard({ episode }: { episode: EpisodeDto }) {
  const { t } = useTranslation();
  const catalog = useCatalog();
  const report = useLabReport();
  const linked = useLabResults({ episodeId: episode.id });
  const nearbyValues = useLabResults({ from: shiftDate(episode.date, -1), to: shiftDate(episode.date, 1) });
  const files = useAttachments({ episodeId: episode.id });
  const sameDay = useAttachments({ date: episode.date });
  const saveValue = useSaveLabResult();
  const saveFile = useSaveAttachment();
  const value = useModalItem<LabTarget>();
  const [editRequest, setEditRequest] = useState<AttachmentDto | null>(null);
  const tests = new Map((catalog.data?.labTests ?? []).map((test) => [test.id, test]));
  const tryptaseId = catalog.data?.labTests.find((test) => test.seedKey === 'tryptase')?.id;
  const rules = new Map((report.data?.tryptase ?? []).map((rule) => [rule.resultId, rule]));

  const start = episode.startTime;
  const end = episode.endTime ?? start + 6 * HOUR;
  const suggestedValues = (nearbyValues.data ?? []).filter(
    (result) => !result.episodeId && result.context !== 'BASELINE' && resultTime(result) >= start - HOUR && resultTime(result) <= start + 24 * HOUR,
  );
  const suggestedFiles = (sameDay.data ?? []).filter(
    (attachment) => !attachment.episodeId && (attachment.timestamp === null || (attachment.timestamp >= start - HOUR && attachment.timestamp <= end + 6 * HOUR)),
  );

  const link = async (action: () => Promise<unknown>) => {
    try {
      await action();
    } catch (error) {
      notifyError(error);
    }
  };

  const linkedValues = linked.data ?? [];
  const linkedFiles = files.data ?? [];
  return (
    <Paper className="mcas-card" p="lg">
      <Group justify="space-between" mb="sm" wrap="wrap">
        <Title order={5}>{t('linked.title')}</Title>
        <Group gap="xs">
          <Button
            size="xs"
            variant="light"
            leftSection={<IconPlus size={14} />}
            onClick={() =>
              value.open({
                preset: {
                  date: episode.date,
                  time: episode.date === today() ? nowTime() : '',
                  context: 'ACUTE',
                  episodeId: episode.id,
                  testId: tryptaseId,
                },
              })
            }
          >
            {t('linked.addLab')}
          </Button>
          <UploadButton
            context={{ episodeId: episode.id, date: episode.date }}
            label={t('linked.addFile')}
            onUploaded={(created) => created.length === 1 && setEditRequest(created[0])}
          />
        </Group>
      </Group>
      <Stack gap="sm">
        {linkedValues.length === 0 && linkedFiles.length === 0 && (
          <Text size="sm" c="dimmed">
            {t('linked.empty')}
          </Text>
        )}
        {linkedValues.map((result) => {
          const rule = rules.get(result.id);
          return (
            <Stack key={result.id} gap={4}>
              <LabValueRow result={result} test={tests.get(result.labTestId)} onEdit={() => value.open({ entry: result })} />
              {rule && (
                <Paper withBorder p="xs" radius="md">
                  <TryptaseRuleItem rule={rule} showReactionLink={false} />
                </Paper>
              )}
            </Stack>
          );
        })}
        <AttachmentGrid
          attachments={linkedFiles}
          cols={{ base: 3, sm: 4 }}
          editRequest={editRequest}
          onEditRequestHandled={() => setEditRequest(null)}
        />
        {(suggestedValues.length > 0 || suggestedFiles.length > 0) && (
          <Stack gap={6}>
            <Text size="xs" fw={700} c="dimmed" tt="uppercase">
              {t('linked.suggestions')}
            </Text>
            {suggestedValues.map((result) => (
              <LabValueRow
                key={result.id}
                result={result}
                test={tests.get(result.labTestId)}
                extra={
                  <Button
                    size="compact-xs"
                    variant="light"
                    leftSection={<IconLink size={12} />}
                    onClick={() => void link(() => saveValue.mutateAsync({ id: result.id, input: labInput(result, { episodeId: episode.id }) }))}
                  >
                    {t('linked.link')}
                  </Button>
                }
              />
            ))}
            {suggestedFiles.map((attachment) => (
              <Group key={attachment.id} justify="space-between" wrap="nowrap">
                <Text size="sm" truncate>
                  {displayName(attachment)}
                  {attachment.timestamp ? ` · ${timeOf(attachment.timestamp)}` : ''}
                </Text>
                <Button
                  size="compact-xs"
                  variant="light"
                  leftSection={<IconLink size={12} />}
                  onClick={() => void link(() => saveFile.mutateAsync({ id: attachment.id, input: attachmentInput(attachment, { episodeId: episode.id }) }))}
                >
                  {t('linked.link')}
                </Button>
              </Group>
            ))}
          </Stack>
        )}
      </Stack>
      <LabValueModal target={value.item} opened={value.opened} onClose={value.close} onExitTransitionEnd={value.onExitTransitionEnd} />
    </Paper>
  );
}

/** Challenge detail: photos and documents taken during the challenge. */
export function ChallengeFilesCard({ challenge }: { challenge: ChallengeDto }) {
  const { t } = useTranslation();
  const files = useAttachments({ challengeId: challenge.id });
  const [editRequest, setEditRequest] = useState<AttachmentDto | null>(null);
  return (
    <Paper className="mcas-card" p="lg">
      <Group justify="space-between" mb="sm">
        <Title order={5}>{t('linked.challengeTitle')}</Title>
        <UploadButton context={{ challengeId: challenge.id }} onUploaded={(created) => created.length === 1 && setEditRequest(created[0])} />
      </Group>
      <AttachmentGrid
        attachments={files.data ?? []}
        cols={{ base: 3, sm: 4, md: 6 }}
        editRequest={editRequest}
        onEditRequestHandled={() => setEditRequest(null)}
        empty={
          <Text size="sm" c="dimmed">
            {t('linked.challengeEmpty')}
          </Text>
        }
      />
    </Paper>
  );
}

/** Journal: the day's lab values and files (only shown when there are any). */
export function DayLabsCard({ day }: { day: DayDetailDto }) {
  const { t } = useTranslation();
  const catalog = useCatalog();
  const value = useModalItem<LabTarget>();
  const tests = new Map((catalog.data?.labTests ?? []).map((test) => [test.id, test]));
  if (day.labResults.length === 0 && day.attachments.length === 0) return null;
  return (
    <Paper className="mcas-card" p="lg">
      <Title order={5} mb="sm">
        {t('linked.title')}
      </Title>
      <Stack gap="sm">
        {day.labResults.map((result) => (
          <LabValueRow key={result.id} result={result} test={tests.get(result.labTestId)} onEdit={() => value.open({ entry: result })} />
        ))}
        <AttachmentGrid attachments={day.attachments} cols={{ base: 3, sm: 4, lg: 6 }} />
      </Stack>
      <LabValueModal target={value.item} opened={value.opened} onClose={value.close} onExitTransitionEnd={value.onExitTransitionEnd} />
    </Paper>
  );
}
