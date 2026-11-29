import { ApiError } from '../api/client';
import type { AttachmentDto } from '../api/types.gen';

/** What the server accepts; HEIC is stored but browsers cannot show it. */
export const ACCEPT = 'image/jpeg,image/png,image/webp,image/heic,image/heif,application/pdf,.heic,.heif';

export const DOC_TYPES = ['LETTER', 'LAB_REPORT', 'FINDING', 'PRESCRIPTION', 'OTHER'] as const;

export type Preview = 'thumbnail' | 'original' | 'icon';

/** JPEG/PNG have server thumbnails, WebP is shown scaled by the browser, HEIC and PDF get an icon. */
export function previewOf(attachment: Pick<AttachmentDto, 'mime' | 'available'>): Preview {
  if (attachment.available === false) return 'icon';
  if (attachment.mime === 'image/jpeg' || attachment.mime === 'image/png') return 'thumbnail';
  if (attachment.mime === 'image/webp') return 'original';
  return 'icon';
}

/** Images the browser can display in the photo viewer. */
export function viewable(attachment: Pick<AttachmentDto, 'mime' | 'available'>): boolean {
  return attachment.available !== false && ['image/jpeg', 'image/png', 'image/webp'].includes(attachment.mime);
}

export function isPdf(attachment: Pick<AttachmentDto, 'mime'>): boolean {
  return attachment.mime === 'application/pdf';
}

export function contentUrl(id: string, download = false): string {
  return `/api/attachments/${encodeURIComponent(id)}/content${download ? '?download=true' : ''}`;
}

export function thumbnailUrl(id: string): string {
  return `/api/attachments/${encodeURIComponent(id)}/thumbnail`;
}

export function displayName(attachment: Pick<AttachmentDto, 'title' | 'fileName'>): string {
  return attachment.title?.trim() || attachment.fileName;
}

export function formatBytes(bytes: number, locale: string): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toLocaleString(locale, { maximumFractionDigits: 0 })} kB`;
  return `${(bytes / 1024 / 1024).toLocaleString(locale, { maximumFractionDigits: 1 })} MB`;
}

export function isHeic(file: Pick<File, 'name' | 'type'>): boolean {
  return /image\/hei[cf]/i.test(file.type) || /\.(heic|heif)$/i.test(file.name);
}

export interface UploadContext {
  date?: string;
  timestamp?: number | null;
  episodeId?: string | null;
  challengeId?: string | null;
  kind?: 'PHOTO' | 'DOCUMENT';
  docType?: string | null;
}

export function uploadPath(fileName: string, context: UploadContext = {}): string {
  const params = new URLSearchParams({ fileName });
  if (context.date) params.set('date', context.date);
  if (context.timestamp !== null && context.timestamp !== undefined) params.set('timestamp', String(context.timestamp));
  if (context.episodeId) params.set('episodeId', context.episodeId);
  if (context.challengeId) params.set('challengeId', context.challengeId);
  if (context.kind) params.set('kind', context.kind);
  if (context.docType) params.set('docType', context.docType);
  return `/attachments?${params.toString()}`;
}

/** Turns a failed upload into an ApiError; a proxy's HTML "413" becomes the server's own code. */
export function uploadError(status: number, body: string): ApiError {
  let data: { error?: string; message?: string | null; details?: unknown } | undefined;
  try {
    data = body ? JSON.parse(body) : undefined;
  } catch {
    data = undefined;
  }
  const code = data?.error ?? (status === 413 ? 'file_too_large' : `http_${status}`);
  return new ApiError(status, code, data?.message, data?.details);
}

/** Uploads one file with progress (fetch cannot report upload progress). */
export function uploadAttachment(file: File, context: UploadContext = {}, onProgress?: (fraction: number) => void): Promise<AttachmentDto> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('POST', `/api${uploadPath(file.name, context)}`);
    xhr.setRequestHeader('X-Requested-With', 'mcas');
    xhr.setRequestHeader('Accept', 'application/json');
    xhr.setRequestHeader('Content-Type', 'application/octet-stream');
    xhr.upload.onprogress = (event) => {
      if (event.lengthComputable) onProgress?.(event.loaded / event.total);
    };
    xhr.onload = () => {
      if (xhr.status >= 200 && xhr.status < 300) resolve(JSON.parse(xhr.responseText) as AttachmentDto);
      else reject(uploadError(xhr.status, xhr.responseText));
    };
    xhr.onerror = () => reject(new ApiError(0, 'network'));
    xhr.send(file);
  });
}
