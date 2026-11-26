import { Button, Group } from '@mantine/core';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useDeleteCatalogItem, type CatalogKind } from '../../api/hooks';
import { notifyError } from '../../lib/notify';

/** Save/cancel row with a two-step delete that explains "archive instead" when the item is in use. */
export function CatalogActions({
  kind,
  item,
  busy,
  onClose,
}: {
  kind: CatalogKind;
  item?: { id: string; rev: number };
  busy: boolean;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  const remove = useDeleteCatalogItem(kind);
  const [confirming, setConfirming] = useState(false);
  return (
    <Group justify="space-between" mt="md">
      {item ? (
        <Button
          variant={confirming ? 'filled' : 'subtle'}
          color="red"
          loading={remove.isPending}
          onClick={async () => {
            if (!confirming) return setConfirming(true);
            try {
              await remove.mutateAsync({ id: item.id, rev: item.rev });
              onClose();
            } catch (error) {
              notifyError(error);
              if (!isApiError(error, 'in_use')) onClose();
              setConfirming(false);
            }
          }}
        >
          {confirming ? t('common.reallyDelete') : t('common.delete')}
        </Button>
      ) : (
        <span />
      )}
      <Group gap="sm">
        <Button variant="default" onClick={onClose}>
          {t('common.cancel')}
        </Button>
        <Button type="submit" loading={busy}>
          {t('common.save')}
        </Button>
      </Group>
    </Group>
  );
}

export async function runSave(action: () => Promise<unknown>, onClose: () => void) {
  try {
    await action();
    onClose();
  } catch (error) {
    notifyError(error);
    if (isApiError(error, 'stale')) onClose();
  }
}
