import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { PwaInstallService } from './pwa-install.service';

describe('PwaInstallService', () => {
  it('captures beforeinstallprompt and prompts native installation when accepted', async () => {
    TestBed.resetTestingModule();
    const service = TestBed.runInInjectionContext(() => new PwaInstallService());

    const promptMock = vi.fn().mockResolvedValue(undefined);
    const event = new Event('beforeinstallprompt') as Event & {
      prompt: () => Promise<void>;
      userChoice: Promise<{ outcome: 'accepted' | 'dismissed'; platform: string }>;
    };
    event.prompt = promptMock;
    event.userChoice = Promise.resolve({ outcome: 'accepted', platform: 'android' });

    window.dispatchEvent(event);
    expect(service.canPromptInstall()).toBe(true);

    const result = await service.install();
    expect(promptMock).toHaveBeenCalledTimes(1);
    expect(result).toBe('prompted-accepted');
    expect(service.isInstalled()).toBe(true);
    expect(service.canPromptInstall()).toBe(false);
  });

  it('opens the install guide modal when native beforeinstallprompt is unavailable (e.g. iOS)', async () => {
    TestBed.resetTestingModule();
    const service = TestBed.runInInjectionContext(() => new PwaInstallService());

    expect(service.canPromptInstall()).toBe(false);
    expect(service.showGuide()).toBe(false);

    const result = await service.install();
    expect(result).toBe('guide');
    expect(service.showGuide()).toBe(true);

    service.closeGuide();
    expect(service.showGuide()).toBe(false);
  });
});
