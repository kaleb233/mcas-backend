import dayjs from 'dayjs';

export const ISO = 'YYYY-MM-DD';

export function today(): string {
  return dayjs().format(ISO);
}

export function shiftDate(date: string, days: number): string {
  return dayjs(date).add(days, 'day').format(ISO);
}

export function isFuture(date: string): boolean {
  return dayjs(date).isAfter(dayjs(), 'day');
}

/** Epoch millis for a local wall-clock time ("HH:mm") on [date]. */
export function timestampAt(date: string, time: string): number {
  return dayjs(`${date}T${time}`).valueOf();
}

/** The day of a moment in the browser's time zone. */
export function dateOf(timestamp: number): string {
  return dayjs(timestamp).format(ISO);
}

/** "HH:mm" in the browser's time zone. */
export function timeOf(timestamp: number | null | undefined): string {
  return timestamp === null || timestamp === undefined ? '' : dayjs(timestamp).format('HH:mm');
}

export function nowTime(): string {
  return dayjs().format('HH:mm');
}

/**
 * Night entries belong to the evening's date; a wake-up between 00:00 and 11:59
 * happens on the following calendar day.
 */
export function nightTimestamp(nightDate: string, time: string): number {
  const hour = Number(time.split(':')[0]);
  const date = hour < 12 ? shiftDate(nightDate, 1) : nightDate;
  return timestampAt(date, time);
}

/** Inclusive list of ISO dates from [from] to [to]. */
export function dateRange(from: string, to: string): string[] {
  const out: string[] = [];
  let cursor = dayjs(from);
  const end = dayjs(to);
  while (!cursor.isAfter(end, 'day')) {
    out.push(cursor.format(ISO));
    cursor = cursor.add(1, 'day');
  }
  return out;
}

export function formatDateLong(date: string, locale: string): string {
  return new Intl.DateTimeFormat(locale, { weekday: 'short', day: 'numeric', month: 'long', year: 'numeric' }).format(
    dayjs(date).toDate(),
  );
}

export function formatDateShort(date: string, locale: string): string {
  return new Intl.DateTimeFormat(locale, { weekday: 'short', day: '2-digit', month: '2-digit', year: '2-digit' }).format(
    dayjs(date).toDate(),
  );
}

export function formatDateTime(timestamp: number, locale: string): string {
  return new Intl.DateTimeFormat(locale, { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(timestamp));
}
