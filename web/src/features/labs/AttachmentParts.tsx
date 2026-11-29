import {
  ActionIcon,
  Alert,
  AspectRatio,
  Badge,
  Button,
  Center,
  FileButton,
  Group,
  Modal,
  Paper,
  Progress,
  SegmentedControl,
  Select,
  SimpleGrid,
  Stack,
  Text,
  TextInput,
  Textarea,
  Title,
  UnstyledButton,
} from '@mantine/core';
import { DatePickerInput, TimeInput } from '@mantine/dates';
import { useHotkeys } from '@mantine/hooks';
import {
  IconCalendar,
  IconChevronLeft,
  IconChevronRight,
  IconCloudUpload,
  IconDownload,
  IconEdit,
  IconExternalLink,
  IconFileText,
  IconFileTypePdf,
  IconPhoto,
  IconPhotoOff,
  IconUpload,
} from '@tabler/icons-react';
import { useNavigate } from '@tanstack/react-router';
import dayjs from 'dayjs';
import { useEffect, useState, type DragEvent, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useCatalog, useChallenges, useDeleteAttachment, useEpisodes, useInfo, useInvalidateFiles, useSaveAttachment } from '../../api/hooks';
import type { AttachmentDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import {
  ACCEPT,
  contentUrl,
  displayName,
  DOC_TYPES,
  formatBytes,
  isHeic,
  isPdf,
  previewOf,
  thumbnailUrl,
  uploadAttachment,
  viewable,
  type UploadContext,
} from '../../lib/attachments';
import { formatDateShort, ISO, shiftDate, timeOf, timestampAt } from '../../lib/dates';
import { notifyError, notifySuccess } from '../../lib/notify';
import { notifications } from '@mantine/notifications';

// ---- Preview ----------------------------------------------------------------------------------

function FileIcon({ attachment }: { attachment: AttachmentDto }) {
  const { t } = useTranslation();
  const missing = attachment.available === false;
  const Icon = missing ? IconPhotoOff : isPdf(attachment) ? IconFileTypePdf : attachment.kind === 'PHOTO' ? IconPhoto : IconFileText;
  const label = missing
    ? t('files.missing')
    : attachment.docType
      ? t(`files.docTypes.${attachment.docType}`)
      : attachment.mime.split('/')[1]?.toUpperCase();
  return (
    <Center h="100%" style={{ background: 'var(--mantine-color-default-hover)' }}>
      <Stack gap={4} align="center" px="xs">
        <Icon size={36} stroke={1.4} color={missing ? 'var(--mantine-color-dimmed)' : undefined} />
        <Text size="xs" c="dimmed" ta="center" lineClamp={2}>
          {label}
        </Text>
      </Stack>
    </Center>
  );
}

/** Server thumbnail → the original (WebP, or an image the server could not shrink) → an icon. */
export function AttachmentPreview({ attachment }: { attachment: AttachmentDto }) {
  const preview = previewOf(attachment);
  const [step, setStep] = useState(0);
  if (preview === 'icon' || step >= 2) return <FileIcon attachment={attachment} />;
  const src = preview === 'thumbnail' && step === 0 ? thumbnailUrl(attachment.id) : contentUrl(attachment.id);
  return (
    <img
      src={src}
      alt={displayName(attachment)}
      loading="lazy"
      style={{ width: '100%', height: '100%', objectFit: 'cover', display: 'block' }}
      onError={() => setStep((current) => (preview === 'thumbnail' && current === 0 ? 1 : 2))}
    />
  );
}

export function AttachmentTile({ attachment, onOpen, onEdit }: { attachment: AttachmentDto; onOpen: () => void; onEdit: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  return (
    <Paper className="mcas-card" p={0} style={{ overflow: 'hidden' }}>
      <UnstyledButton onClick={onOpen} w="100%" aria-label={displayName(attachment)}>
        <AspectRatio ratio={1}>
          <AttachmentPreview attachment={attachment} />
        </AspectRatio>
      </UnstyledButton>
      <Group p="xs" gap={4} justify="space-between" wrap="nowrap">
        <Stack gap={0} style={{ minWidth: 0 }}>
          <Text size="sm" fw={600} truncate>
            {displayName(attachment)}
          </Text>
          <Text size="xs" c="dimmed">
            {formatDateShort(attachment.date, locale)}
            {attachment.timestamp ? ` · ${timeOf(attachment.timestamp)}` : ''}
          </Text>
        </Stack>
        <ActionIcon variant="subtle" onClick={onEdit} aria-label={t('files.edit')}>
          <IconEdit size={16} />
        </ActionIcon>
      </Group>
    </Paper>
  );
}

// ---- Upload -----------------------------------------------------------------------------------

interface Progressing {
  name: string;
  progress: number;
}

/** Uploads files one after another; returns the created attachments. */
function useUpload(context: UploadContext) {
  const { t } = useTranslation();
  const invalidate = useInvalidateFiles();
  const [items, setItems] = useState<Progressing[]>([]);
  const upload = async (files: File[]): Promise<AttachmentDto[]> => {
    if (files.length === 0) return [];
    setItems(files.map((file) => ({ name: file.name, progress: 0 })));
    const created: AttachmentDto[] = [];
    for (const [index, file] of files.entries()) {
      try {
        created.push(
          await uploadAttachment(file, context, (progress) =>
            setItems((current) => current.map((item, i) => (i === index ? { ...item, progress } : item))),
          ),
        );
      } catch (error) {
        notifyError(error);
      }
    }
    setItems([]);
    invalidate();
    if (created.length > 0) notifySuccess(t('files.uploaded', { n: created.length }));
    if (files.some(isHeic)) notifications.show({ color: 'yellow', message: t('files.heicHint'), autoClose: 9000 });
    return created;
  };
  return { upload, items, busy: items.length > 0 };
}

function UploadProgress({ items }: { items: Progressing[] }) {
  if (items.length === 0) return null;
  return (
    <Stack gap={6}>
      {items.map((item) => (
        <Stack key={item.name} gap={2}>
          <Text size="xs" truncate>
            {item.name}
          </Text>
          <Progress value={item.progress * 100} size="sm" animated={item.progress < 1} />
        </Stack>
      ))}
    </Stack>
  );
}

/** Drop zone plus file picker. */
export function UploadArea({ context, onUploaded }: { context: UploadContext; onUploaded?: (created: AttachmentDto[]) => void }) {
  const { t } = useTranslation();
  const info = useInfo();
  const { upload, items, busy } = useUpload(context);
  const [over, setOver] = useState(false);
  const run = async (files: File[]) => onUploaded?.(await upload(files));
  const mb = Math.round((info.data?.maxFileBytes ?? 25 * 1024 * 1024) / 1024 / 1024);
  return (
    <Paper
      className="mcas-card"
      p="lg"
      style={{ borderStyle: 'dashed', borderWidth: 2, borderColor: over ? 'var(--mantine-primary-color-filled)' : undefined }}
      onDragOver={(event: DragEvent) => {
        event.preventDefault();
        setOver(true);
      }}
      onDragLeave={() => setOver(false)}
      onDrop={(event: DragEvent) => {
        event.preventDefault();
        setOver(false);
        void run([...event.dataTransfer.files]);
      }}
    >
      <Group justify="space-between" wrap="wrap" gap="md">
        <Group gap="md" wrap="nowrap">
          <IconCloudUpload size={32} stroke={1.4} />
          <Stack gap={0}>
            <Text fw={600}>{t('files.dropHint')}</Text>
            <Text size="xs" c="dimmed">
              {t('files.dropDetails', { mb })}
            </Text>
          </Stack>
        </Group>
        <FileButton multiple accept={ACCEPT} onChange={(files) => void run(files)}>
          {(props) => (
            <Button leftSection={<IconUpload size={16} />} loading={busy} {...props}>
              {t('files.choose')}
            </Button>
          )}
        </FileButton>
      </Group>
      {items.length > 0 && (
        <Stack mt="md">
          <UploadProgress items={items} />
        </Stack>
      )}
    </Paper>
  );
}

/** Compact upload for cards (reaction, challenge, day). */
export function UploadButton({ context, onUploaded, label }: { context: UploadContext; onUploaded?: (created: AttachmentDto[]) => void; label?: string }) {
  const { t } = useTranslation();
  const { upload, busy } = useUpload(context);
  return (
    <FileButton multiple accept={ACCEPT} onChange={async (files) => onUploaded?.(await upload(files))}>
      {(props) => (
        <Button size="xs" variant="light" leftSection={<IconUpload size={14} />} loading={busy} {...props}>
          {label ?? t('files.add')}
        </Button>
      )}
    </FileButton>
  );
}

// ---- Viewing and editing ------------------------------------------------------------------------

/** Photos open in the viewer; PDFs and HEIC in a new tab (the browser's viewer or a download). */
export function openAttachment(attachment: AttachmentDto, view: () => void) {
  if (viewable(attachment)) view();
  else if (attachment.available !== false) window.open(contentUrl(attachment.id), '_blank', 'noopener');
}

/** Tiles with viewer and edit dialog; optionally grouped by month. */
export function AttachmentGrid({
  attachments,
  grouped = false,
  cols = { base: 2, sm: 3, md: 4, lg: 5 },
  empty,
  editRequest,
  onEditRequestHandled,
}: {
  attachments: AttachmentDto[];
  grouped?: boolean;
  cols?: Record<string, number>;
  empty?: ReactNode;
  /** Opens the edit dialog for this attachment, e.g. right after an upload. */
  editRequest?: AttachmentDto | null;
  onEditRequestHandled?: () => void;
}) {
  const locale = currentLocale();
  const [viewing, setViewing] = useState<string | null>(null);
  const [editing, setEditing] = useState<AttachmentDto | null>(null);
  const [editOpened, setEditOpened] = useState(false);
  const photos = attachments.filter(viewable);
  const edit = (attachment: AttachmentDto) => {
    setEditing(attachment);
    setEditOpened(true);
  };
  useEffect(() => {
    if (!editRequest) return;
    setEditing(editRequest);
    setEditOpened(true);
    onEditRequestHandled?.();
  }, [editRequest, onEditRequestHandled]);
  const tile = (attachment: AttachmentDto) => (
    <AttachmentTile
      key={attachment.id}
      attachment={attachment}
      onOpen={() => openAttachment(attachment, () => setViewing(attachment.id))}
      onEdit={() => edit(attachment)}
    />
  );
  const groups: [string, AttachmentDto[]][] = [];
  for (const attachment of attachments) {
    const key = grouped ? attachment.date.slice(0, 7) : '';
    const last = groups[groups.length - 1];
    if (last && last[0] === key) last[1].push(attachment);
    else groups.push([key, [attachment]]);
  }
  return (
    <>
      {attachments.length === 0 ? (
        empty
      ) : (
        <Stack gap="lg">
          {groups.map(([month, items]) => (
            <Stack key={month} gap="xs">
              {month && (
                <Title order={5} c="dimmed">
                  {new Intl.DateTimeFormat(locale, { month: 'long', year: 'numeric' }).format(dayjs(`${month}-01`).toDate())}
                </Title>
              )}
              <SimpleGrid cols={cols} spacing="sm">
                {items.map(tile)}
              </SimpleGrid>
            </Stack>
          ))}
        </Stack>
      )}
      <PhotoViewer
        photos={photos}
        currentId={viewing}
        onNavigate={setViewing}
        onClose={() => setViewing(null)}
        onEdit={(attachment) => {
          setViewing(null);
          edit(attachment);
        }}
      />
      <AttachmentEditModal
        attachment={editing}
        opened={editOpened}
        onClose={() => setEditOpened(false)}
        onExitTransitionEnd={() => setEditing(null)}
      />
    </>
  );
}

function PhotoViewer({
  photos,
  currentId,
  onNavigate,
  onClose,
  onEdit,
}: {
  photos: AttachmentDto[];
  currentId: string | null;
  onNavigate: (id: string) => void;
  onClose: () => void;
  onEdit: (attachment: AttachmentDto) => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const index = photos.findIndex((photo) => photo.id === currentId);
  const photo = index >= 0 ? photos[index] : null;
  const step = (delta: number) => {
    if (photos.length === 0 || index < 0) return;
    onNavigate(photos[(index + delta + photos.length) % photos.length].id);
  };
  useHotkeys(photo ? [['ArrowLeft', () => step(-1)], ['ArrowRight', () => step(1)]] : []);
  return (
    <Modal opened={photo !== null} onClose={onClose} size="xl" title={<Text fw={700}>{photo ? displayName(photo) : ''}</Text>}>
      {photo && (
        <Stack>
          <Center>
            <img src={contentUrl(photo.id)} alt={displayName(photo)} style={{ maxWidth: '100%', maxHeight: '65vh', objectFit: 'contain' }} />
          </Center>
          <Group justify="space-between" wrap="wrap">
            <Stack gap={2}>
              <Text size="sm">
                {formatDateShort(photo.date, locale)}
                {photo.timestamp ? ` · ${timeOf(photo.timestamp)}` : ''} · {formatBytes(photo.sizeBytes, locale)}
              </Text>
              {photo.comment && (
                <Text size="sm" c="dimmed">
                  {photo.comment}
                </Text>
              )}
              <LinkBadges attachment={photo} />
            </Stack>
            <Group gap="xs">
              <ActionIcon variant="default" onClick={() => step(-1)} aria-label={t('files.previous')} disabled={photos.length < 2}>
                <IconChevronLeft size={16} />
              </ActionIcon>
              <ActionIcon variant="default" onClick={() => step(1)} aria-label={t('files.next')} disabled={photos.length < 2}>
                <IconChevronRight size={16} />
              </ActionIcon>
              <Button component="a" href={contentUrl(photo.id)} target="_blank" rel="noopener" size="xs" variant="default" leftSection={<IconExternalLink size={14} />}>
                {t('files.open')}
              </Button>
              <Button component="a" href={contentUrl(photo.id, true)} size="xs" variant="default" leftSection={<IconDownload size={14} />}>
                {t('files.download')}
              </Button>
              <Button size="xs" variant="light" leftSection={<IconEdit size={14} />} onClick={() => onEdit(photo)}>
                {t('common.edit')}
              </Button>
            </Group>
          </Group>
        </Stack>
      )}
    </Modal>
  );
}

export function LinkBadges({ attachment }: { attachment: AttachmentDto }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const episodeId = attachment.episodeId;
  const challengeId = attachment.challengeId;
  return (
    <Group gap={4}>
      {attachment.docType && (
        <Badge size="sm" variant="light">
          {t(`files.docTypes.${attachment.docType}`)}
        </Badge>
      )}
      {episodeId && (
        <Badge size="sm" variant="light" color="red" style={{ cursor: 'pointer' }} onClick={() => void navigate({ to: '/reactions', search: { episode: episodeId } })}>
          {t('labs.reaction')}
        </Badge>
      )}
      {challengeId && (
        <Badge
          size="sm"
          variant="light"
          color="grape"
          style={{ cursor: 'pointer' }}
          onClick={() => void navigate({ to: '/challenges/$challengeId', params: { challengeId } })}
        >
          {t('files.challenge')}
        </Badge>
      )}
    </Group>
  );
}

export function AttachmentEditModal({
  attachment,
  opened,
  onClose,
  onExitTransitionEnd,
}: {
  attachment: AttachmentDto | null;
  opened: boolean;
  onClose: () => void;
  onExitTransitionEnd: () => void;
}) {
  const { t } = useTranslation();
  return (
    <Modal opened={opened} onClose={onClose} onExitTransitionEnd={onExitTransitionEnd} title={<Text fw={700}>{t('files.edit')}</Text>} size="lg">
      {attachment && <AttachmentForm attachment={attachment} onClose={onClose} />}
    </Modal>
  );
}

function AttachmentForm({ attachment, onClose }: { attachment: AttachmentDto; onClose: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const save = useSaveAttachment();
  const remove = useDeleteAttachment();
  const challenges = useChallenges();
  const catalog = useCatalog();
  const foods = new Map((catalog.data?.foods ?? []).map((food) => [food.id, food.name]));
  const [title, setTitle] = useState(attachment.title ?? '');
  const [kind, setKind] = useState(attachment.kind);
  const [docType, setDocType] = useState<string | null>(attachment.docType ?? null);
  const [date, setDate] = useState(attachment.date);
  const [time, setTime] = useState(timeOf(attachment.timestamp));
  const [episodeId, setEpisodeId] = useState<string | null>(attachment.episodeId ?? null);
  const [challengeId, setChallengeId] = useState<string | null>(attachment.challengeId ?? null);
  const [comment, setComment] = useState(attachment.comment ?? '');
  const [confirming, setConfirming] = useState(false);
  const episodes = useEpisodes(shiftDate(date, -3), shiftDate(date, 1));
  const episodeOptions = (episodes.data ?? []).map(({ episode }) => ({
    value: episode.id,
    label: `${formatDateShort(episode.date, locale)} ${timeOf(episode.startTime)} · ${t(`reaction.grades.${episode.grade}`)}`,
  }));
  if (episodeId && !episodeOptions.some((option) => option.value === episodeId)) episodeOptions.push({ value: episodeId, label: t('labs.reaction') });
  const challengeOptions = (challenges.data ?? []).map((challenge) => ({
    value: challenge.id,
    label: `${foods.get(challenge.foodItemId) ?? '?'} · ${formatDateShort(challenge.startDate, locale)} · ${t(`challenges.statuses.${challenge.status}`)}`,
  }));

  return (
    <form
      onSubmit={async (event) => {
        event.preventDefault();
        try {
          await save.mutateAsync({
            id: attachment.id,
            input: {
              kind,
              title: title.trim() || null,
              docType: kind === 'DOCUMENT' ? docType : null,
              date,
              timestamp: time ? timestampAt(date, time) : null,
              episodeId,
              challengeId,
              comment: comment.trim() || null,
              baseRev: attachment.rev,
            },
          });
          onClose();
        } catch (error) {
          notifyError(error);
          if (isApiError(error, 'stale')) onClose();
        }
      }}
    >
      <Stack>
        <Text size="sm" c="dimmed">
          {attachment.fileName} · {formatBytes(attachment.sizeBytes, locale)}
        </Text>
        {attachment.available === false && (
          <Alert color="yellow" variant="light" title={t('files.missing')}>
            {t('files.missingHint')}
          </Alert>
        )}
        <TextInput label={t('files.titleLabel')} placeholder={attachment.fileName} value={title} onChange={(e) => setTitle(e.currentTarget.value)} data-autofocus />
        <Group grow align="flex-start">
          <Stack gap={4}>
            <Text size="sm" fw={500}>
              {t('files.kind')}
            </Text>
            <SegmentedControl value={kind} onChange={setKind} data={['PHOTO', 'DOCUMENT'].map((value) => ({ value, label: t(`files.kinds.${value}`) }))} />
          </Stack>
          {kind === 'DOCUMENT' && (
            <Select
              label={t('files.docType')}
              data={DOC_TYPES.map((value) => ({ value, label: t(`files.docTypes.${value}`) }))}
              value={docType}
              onChange={setDocType}
              clearable
              comboboxProps={{ withinPortal: true }}
            />
          )}
        </Group>
        <Group grow align="flex-start">
          <DatePickerInput
            label={t('common.date')}
            value={date}
            onChange={(next) => next && setDate(dayjs(next).format(ISO))}
            valueFormatter={({ date: value }) => (value ? formatDateShort(dayjs(value as string).format(ISO), locale) : '')}
            leftSection={<IconCalendar size={16} />}
          />
          <TimeInput label={t('common.time')} value={time} onChange={(e) => setTime(e.currentTarget.value)} />
        </Group>
        <Group grow align="flex-start">
          <Select label={t('labs.reaction')} placeholder={t('labs.none')} data={episodeOptions} value={episodeId} onChange={setEpisodeId} clearable comboboxProps={{ withinPortal: true }} />
          <Select
            label={t('files.challenge')}
            placeholder={t('labs.none')}
            data={challengeOptions}
            value={challengeId}
            onChange={setChallengeId}
            clearable
            comboboxProps={{ withinPortal: true }}
          />
        </Group>
        <Textarea label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} autosize minRows={1} />
        <Text size="xs" c="dimmed">
          {t('files.metadataHint')}
        </Text>
        {confirming && (
          <Alert color="red" variant="light">
            {t('files.deleteHint')}
          </Alert>
        )}
        <Group justify="space-between" mt="md">
          <Button
            variant={confirming ? 'filled' : 'subtle'}
            color="red"
            loading={remove.isPending}
            onClick={async () => {
              if (!confirming) return setConfirming(true);
              try {
                await remove.mutateAsync({ id: attachment.id, rev: attachment.rev });
                onClose();
              } catch (error) {
                notifyError(error);
                onClose();
              }
            }}
          >
            {confirming ? t('common.reallyDelete') : t('common.delete')}
          </Button>
          <Group gap="sm">
            <Button variant="default" onClick={onClose}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" loading={save.isPending}>
              {t('common.save')}
            </Button>
          </Group>
        </Group>
      </Stack>
    </form>
  );
}
