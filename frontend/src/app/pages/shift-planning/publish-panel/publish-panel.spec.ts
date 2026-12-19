import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { describe, expect, it } from 'vitest';
import { PublishPanelComponent } from './publish-panel';

describe('PublishPanelComponent', () => {
  it('loads status and builds the copy link from the frontend origin', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(PublishPanelComponent);
    fixture.componentRef.setInput('eventId', 'E1');
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    const req = http.expectOne((r) => r.url.endsWith('/v1/events/E1/shifts/publication'));
    expect(req.request.method).toBe('GET');
    req.flush({
      published: true,
      active: true,
      publicId: 'abc',
      path: '/program/abc',
      version: 2,
      publishedAt: 1,
      unpublishedChanges: true,
      changes: [{ shiftId: 'S1', kind: 'TIME', detail: 'SAT 09:00-10:00 -> SAT 09:00-11:00' }],
    });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(fixture.componentInstance.link()).toBe(`${window.location.origin}/schedule/abc`);
    expect(fixture.nativeElement.textContent).toContain('1 change since last publish');
    expect(fixture.nativeElement.textContent).toContain('Republish (1)');
  });
});
