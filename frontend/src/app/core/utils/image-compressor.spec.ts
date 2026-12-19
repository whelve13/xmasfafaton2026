import { describe, expect, it } from 'vitest';
import {
  compressImageFile,
  computeTargetDimensions,
  isCompressibleImage,
  replaceExtensionWithWebp,
} from './image-compressor';

describe('image-compressor', () => {
  it('detects compressible raster images and skips documents, SVGs, and GIFs', () => {
    expect(isCompressibleImage(new File(['x'], 'photo.jpg', { type: 'image/jpeg' }))).toBe(true);
    expect(isCompressibleImage(new File(['x'], 'banner.png', { type: 'image/png' }))).toBe(true);
    expect(isCompressibleImage(new File(['x'], 'logo.svg', { type: 'image/svg+xml' }))).toBe(false);
    expect(isCompressibleImage(new File(['x'], 'anim.gif', { type: 'image/gif' }))).toBe(false);
    expect(isCompressibleImage(new File(['x'], 'rules.pdf', { type: 'application/pdf' }))).toBe(false);
  });

  it('scales down large dimensions proportionally without upscaling small images', () => {
    expect(computeTargetDimensions(2400, 1200, 1200, 1200)).toEqual({ width: 1200, height: 600 });
    expect(computeTargetDimensions(800, 600, 1200, 1200)).toEqual({ width: 800, height: 600 });
  });

  it('replaces file extension with .webp cleanly', () => {
    expect(replaceExtensionWithWebp('event-cover.png')).toBe('event-cover.webp');
    expect(replaceExtensionWithWebp('photo.final.JPG')).toBe('photo.final.webp');
    expect(replaceExtensionWithWebp('noext')).toBe('noext.webp');
  });

  it('returns non-image files untouched', async () => {
    const pdf = new File(['%PDF'], 'guide.pdf', { type: 'application/pdf' });
    const out = await compressImageFile(pdf);
    expect(out).toBe(pdf);
  });
});
