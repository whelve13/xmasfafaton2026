import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { IntakePage } from './intake';

describe('IntakePage', () => {
  const path = '/api/v1/events/demo/shifts';
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [IntakePage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              pathFromRoot: [{ paramMap: convertToParamMap({ id: 'demo' }) }],
            },
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function preview() {
    const fixture = TestBed.createComponent(IntakePage);
    const page = fixture.componentInstance;
    page.files.set({ volunteers: new File(['v'], 'v.csv'), shifts: new File(['s'], 's.csv') });
    page.load();
    const req = http.expectOne(path + '/preview');
    expect(req.request.method).toBe('POST');
    expect(req.request.body.get('volunteers').name).toBe('v.csv');
    expect(req.request.body.get('shifts').name).toBe('s.csv');
    req.flush({
      previewId: 'abc',
      revision: 3,
      previouslySkipped: [],
      issues: [],
      counts: { rows: 2, identities: 1, merged: 1, review: 1 },
      shifts: [{ day: 'SAT', start: '09:00', end: '12:00', shiftId: 'D01' }],
      people: [
        {
          personId: 'a',
          displayName: '<img src=x>',
          email: 'a@example.test',
          phone: '',
          windows: [],
          warnings: ['Zi?'],
          matches: ['email'],
          sources: [{ row: 2 }, { row: 3 }],
        },
      ],
    });
    fixture.detectChanges();
    return fixture;
  }

  it('renders CSV as text and cancels without a write', () => {
    const fixture = preview();
    expect(fixture.nativeElement.textContent).toContain('<img src=x>');
    expect(fixture.nativeElement.querySelector('img')).toBeNull();
    fixture.componentInstance.reset();
    expect(fixture.componentInstance.people()).toEqual([]);
    http.expectNone(path + '/import');
  });

  it('sends one correction and emits the committed revision once', () => {
    const page = preview().componentInstance;
    const revisions: number[] = [];
    page.committed.subscribe((v) => revisions.push(v));
    expect(page.ready()).toBe(0);
    page.addSlot(page.people()[0]);
    expect(page.ready()).toBe(1);
    page.save();
    page.save();
    const req = http.expectOne(path + '/import');
    expect(req.request.body.expectedRevision).toBe(3);
    expect(req.request.body.corrections[0].windows[0].start).toBe('09:00');
    req.flush({ revision: 4, imported: 1, added: 1, skipped: 0, shifts: 1 });
    expect(revisions).toEqual([4]);
    expect(page.preview()).toBeNull();
  });

  it('keeps the draft on conflict and refuses backwards windows', () => {
    const page = preview().componentInstance;
    page.addSlot(page.people()[0]);
    page.setSlot(page.people()[0], 0, { end: '08:00' });
    page.save();
    http.expectNone(path + '/import');
    page.setSlot(page.people()[0], 0, { end: '10:00' });
    page.save();
    http
      .expectOne(path + '/import')
      .flush({ message: 'Expirat' }, { status: 409, statusText: 'Conflict' });
    expect(page.error()).toBe('Expirat');
    expect(page.preview()).toBeTruthy();
  });
});
