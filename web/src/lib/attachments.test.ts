import { describe, expect, it } from 'vitest';
import { displayName, formatBytes, isHeic, previewOf, uploadError, uploadPath, viewable } from './attachments';

describe('attachments', () => {
  it('chooses a preview the browser can show', () => {
    expect(previewOf({ mime: 'image/jpeg', available: true })).toBe('thumbnail');
    expect(previewOf({ mime: 'image/png', available: true })).toBe('thumbnail');
    expect(previewOf({ mime: 'image/webp', available: true })).toBe('original');
    expect(previewOf({ mime: 'image/heic', available: true })).toBe('icon');
    expect(previewOf({ mime: 'application/pdf', available: true })).toBe('icon');
    expect(previewOf({ mime: 'image/jpeg', available: false })).toBe('icon');
    expect(viewable({ mime: 'image/heic', available: true })).toBe(false);
    expect(viewable({ mime: 'image/webp', available: true })).toBe(true);
  });

  it('builds the upload path with the context', () => {
    expect(uploadPath('Arztbrief März.pdf', { date: '2026-11-02', episodeId: 'e1', timestamp: 0 })).toBe(
      '/attachments?fileName=Arztbrief+M%C3%A4rz.pdf&date=2026-11-02&timestamp=0&episodeId=e1',
    );
    expect(uploadPath('a.jpg')).toBe('/attachments?fileName=a.jpg');
  });

  it('turns a proxy error page into the size error', () => {
    expect(uploadError(413, '<html>Request Entity Too Large</html>').code).toBe('file_too_large');
    expect(uploadError(415, '{"error":"unsupported_file_type"}').code).toBe('unsupported_file_type');
    expect(uploadError(500, '').code).toBe('http_500');
  });

  it('formats sizes and names', () => {
    expect(formatBytes(512, 'de')).toBe('512 B');
    expect(formatBytes(2048, 'de')).toBe('2 kB');
    expect(formatBytes(1.5 * 1024 * 1024, 'de')).toBe('1,5 MB');
    expect(displayName({ title: '  ', fileName: 'scan.pdf' })).toBe('scan.pdf');
    expect(displayName({ title: 'Arztbrief', fileName: 'scan.pdf' })).toBe('Arztbrief');
    expect(isHeic({ name: 'IMG_0001.HEIC', type: '' })).toBe(true);
    expect(isHeic({ name: 'photo.jpg', type: 'image/jpeg' })).toBe(false);
  });
});
