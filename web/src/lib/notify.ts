import { notifications } from '@mantine/notifications';
import i18n from '../i18n';
import { ApiError } from '../api/client';

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    const key = `errors.${error.code}`;
    if (i18n.exists(key)) return i18n.t(key, { message: error.message ?? '' });
    return error.message || i18n.t('errors.generic');
  }
  return i18n.t('errors.generic');
}

export function notifyError(error: unknown) {
  notifications.show({ color: 'red', message: errorMessage(error), autoClose: 6000 });
}

/** An error the app found itself (e.g. an incomplete form), already translated. */
export function notifyProblem(message: string) {
  notifications.show({ color: 'red', message, autoClose: 6000 });
}

export function notifySuccess(message: string) {
  notifications.show({ color: 'teal', message, autoClose: 2500 });
}
