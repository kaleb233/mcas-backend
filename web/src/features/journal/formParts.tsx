import { Button, Group } from '@mantine/core';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useDeleteEntry, type EntryKind } from '../../api/hooks';
import { nowTime, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';

/** Now for today, noon for back-dated entries. */
export function defaultTime(date: string): string {
  return date === today() ? nowTime() : '12:00';
}

/** Runs a save; on a stale-row conflict the dialog closes because the data has been reloaded. */
export function useSubmit(onDone: () => void) {
  return async (action: () => Promise<unknown>) => {
    try {
      await action();
      onDone();
    } catch (error) {
      notifyError(error);
      if (isApiError(error, 'stale')) onDone();
    }
  };
}

export function FormActions({
  kind,
  entry,
  busy,
  onDone,
}: {
  kind: EntryKind;
  entry?: { id: string; rev: number };
  busy: boolean;
  onDone: () => void;
}) {
  const { t } = useTranslation();
  const remove = useDeleteEntry();
  const [confirming, setConfirming] = useState(false);
  const submit = useSubmit(onDone);
  return (
    <Group justify="space-between" mt="md">
      {entry ? (
        <Button
          variant={confirming ? 'filled' : 'subtle'}
          color="red"
          loading={remove.isPending}
          onClick={() => {
            if (!confirming) return setConfirming(true);
            void submit(() => remove.mutateAsync({ kind, id: entry.id, rev: entry.rev }));
          }}
        >
          {confirming ? t('common.reallyDelete') : t('common.delete')}
        </Button>
      ) : (
        <span />
      )}
      <Group gap="sm">
        <Button variant="default" onClick={onDone}>
          {t('common.cancel')}
        </Button>
        <Button type="submit" loading={busy}>
          {t('common.save')}
        </Button>
      </Group>
    </Group>
  );
}
