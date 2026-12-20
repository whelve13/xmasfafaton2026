import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TranslationService } from '../../../service/translation.service';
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
        provideRouter([]),
        { provide: TranslationService, useValue: { translate: (key: string) => key } },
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

  function loadRoster() {
    const request = http.expectOne(path + '/roster-data');
    expect(request.request.method).toBe('GET');
    request.flush([]);
  }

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
    loadRoster();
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
    expect(page.ready()).toBe(0);
    page.setSlot(page.people()[0], 0, { day: 'SAT', start: '09:00', end: '12:00' });
    expect(page.ready()).toBe(1);
    page.save();
    page.save();
    const req = http.expectOne(path + '/import');
    expect(req.request.body.expectedRevision).toBe(3);
    expect(req.request.body.corrections[0].windows[0].start).toBe('09:00');
    req.flush({ revision: 4, imported: 1, added: 1, skipped: 0, shifts: 1 });
    loadRoster();
    expect(revisions).toEqual([4]);
    expect(page.preview()).toBeNull();
  });

  it('keeps the draft on conflict and refuses backwards windows', () => {
    const page = preview().componentInstance;
    page.addSlot(page.people()[0]);
    page.setSlot(page.people()[0], 0, { day: 'SAT', start: '09:00', end: '08:00' });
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

  it('downloads the import issues as a blob from the preview endpoint', () => {
    const fixture = preview();
    const create = vi.fn(() => 'blob:x');
    const revoke = vi.fn();
    Object.assign(URL, { createObjectURL: create, revokeObjectURL: revoke });
    fixture.componentInstance.downloadIssues();
    const req = http.expectOne(path + '/preview/abc/issues.csv');
    expect(req.request.method).toBe('GET');
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['file,row,message']));
    expect(create).toHaveBeenCalled();
    expect(revoke).toHaveBeenCalled();
  });

  function loadRichPreview(previouslySkipped: string[] = []) {
    const fixture = TestBed.createComponent(IntakePage);
    const page = fixture.componentInstance;
    page.files.set({ volunteers: new File(['v'], 'v.csv'), shifts: new File(['s'], 's.csv') });
    page.load();
    http.expectOne(path + '/preview').flush({
      previewId: 'rich',
      revision: 1,
      previouslySkipped,
      issues: [],
      counts: { rows: 6, identities: 4, merged: 2, shifts: 2, review: 3 },
      shifts: [
        { shiftId: 'S1', day: 'SAT', start: '09:00', end: '12:00', post: 'Info', min: 1, max: 2 },
        { shiftId: 'S2', day: 'SUN', start: '12:00', end: '16:00', post: 'Logistica', min: 1, max: 2 },
      ],
      people: [
        {
          personId: 'p_ready',
          displayName: 'Ana Clean',
          email: 'ana@example.invalid',
          phone: '',
          availability: 'sat 09-12',
          preferredPost: 'Info',
          windows: [{ day: 'SAT', start: '09:00', end: '12:00' }],
          warnings: [],
          matches: [],
          sources: [{ row: 2, timestamp: '', name: 'Ana Clean', availability: 'sat 09-12', email: 'ana@example.invalid', phone: '', age: '22', preferredPost: 'Info', shirt: 'M', notes: '' }],
        },
        {
          personId: 'p_warn',
          displayName: 'Bogdan Merged',
          email: 'bogdan@example.invalid',
          phone: '+37369123456',
          availability: 'sun 12-16',
          preferredPost: '',
          windows: [{ day: 'SUN', start: '12:00', end: '16:00' }],
          warnings: ['Disponibilitate modificată. Verificați ultima valoare.'],
          matches: ['telefon'],
          sources: [
            { row: 3, timestamp: '', name: 'Bogdan Merged', availability: 'sun 12-16', email: 'bogdan@example.invalid', phone: '+37369123456', age: '25', preferredPost: '', shirt: 'L', notes: '' },
            { row: 4, timestamp: '', name: 'Bogdan Merged', availability: 'sat 09-12', email: '', phone: '069123456', age: '25', preferredPost: '', shirt: 'L', notes: '' },
          ],
        },
        {
          personId: 'p_block_only',
          displayName: 'Clara Missing',
          email: 'clara@example.invalid',
          phone: '',
          availability: 'depinde',
          preferredPost: '',
          windows: [],
          warnings: ['Precizați ziua și orele disponibile.'],
          matches: [],
          sources: [{ row: 5, timestamp: '', name: 'Clara Missing', availability: 'depinde', email: 'clara@example.invalid', phone: '', age: '20', preferredPost: '', shirt: 'S', notes: '' }],
        },
        {
          personId: 'p_both',
          displayName: 'Dan Both',
          email: 'dan@example.invalid',
          phone: '+37369111222',
          availability: 'vineri seara',
          preferredPost: '',
          windows: [],
          warnings: [
            'Precizați ziua și orele disponibile.',
            'Disponibilitate modificată. Verificați ultima valoare.',
          ],
          matches: ['email'],
          sources: [
            { row: 6, timestamp: '', name: 'Dan Both', availability: 'vineri seara', email: 'dan@example.invalid', phone: '+37369111222', age: '29', preferredPost: '', shirt: 'M', notes: '' },
            { row: 7, timestamp: '', name: 'Dan Both', availability: 'sat 09-12', email: 'dan@example.invalid', phone: '', age: '29', preferredPost: '', shirt: 'M', notes: '' },
          ],
        },
      ],
    });
    fixture.detectChanges();
    loadRoster();
    return fixture;
  }

  it('displays all seven dynamic summary cards and distinguishes blocking vs non-blocking counts', () => {
    const fixture = loadRichPreview();
    const page = fixture.componentInstance;
    expect(page.totalRowsCount()).toBe(6);
    expect(page.uniqueCount()).toBe(4);
    expect(page.mergedCount()).toBe(2);
    expect(page.ready()).toBe(2);
    expect(page.needsCorrectionCount()).toBe(2);
    expect(page.nonBlockingWarningsCount()).toBe(1);
    expect(page.validShiftsCount()).toBe(2);

    const cards = Array.from(
      fixture.nativeElement.querySelectorAll('.stat-card') as NodeListOf<HTMLElement>,
    ).map((el) => [
      el.querySelector('b')?.textContent?.trim(),
      el.querySelector('span')?.textContent?.trim(),
    ]);
    expect(cards).toEqual([
      ['6', 'Înscrieri totale'],
      ['4', 'Voluntari unici'],
      ['2', 'Duplicate unite'],
      ['2', 'Disponibili pentru programare'],
      ['2', 'Necesită corectare'],
      ['1', 'Cu avertismente neblocante'],
      ['2', 'Ture valide'],
    ]);

    expect(fixture.nativeElement.querySelectorAll('.badge-ready').length).toBeGreaterThan(0);
    expect(fixture.nativeElement.querySelectorAll('.badge-blocking').length).toBeGreaterThan(0);
    expect(fixture.nativeElement.querySelectorAll('.badge-warning').length).toBeGreaterThan(0);
  });

  it('applies all six filters separately and combines them with search', () => {
    const fixture = loadRichPreview();
    const page = fixture.componentInstance;

    const names = () => page.shown().map((p) => p.displayName);
    expect(names()).toEqual(['Ana Clean', 'Bogdan Merged', 'Clara Missing', 'Dan Both']);

    page.filter.set('ready');
    expect(names()).toEqual(['Ana Clean', 'Bogdan Merged']);

    page.filter.set('blocking');
    expect(names()).toEqual(['Clara Missing', 'Dan Both']);

    page.filter.set('warnings');
    expect(names()).toEqual(['Bogdan Merged']);

    page.filter.set('merged');
    expect(names()).toEqual(['Bogdan Merged', 'Dan Both']);

    page.filter.set('skipped');
    expect(names()).toEqual([]);

    page.filter.set('all');
    page.search.set('dan both');
    expect(names()).toEqual(['Dan Both']);

    fixture.detectChanges();
    const activeBtn = fixture.nativeElement.querySelector('.filter-pill[aria-pressed="true"]');
    expect(activeBtn?.textContent).toContain('Toți voluntarii');
  });

  it('recalculates counters live on name, contact, window, and manual skip edits', () => {
    const fixture = loadRichPreview();
    const page = fixture.componentInstance;
    const find = (id: string) => page.people().find((p) => p.personId === id)!;

    // Fix Dan (who had both a blocking error and a non-blocking warning)
    page.addSlot(find('p_both'));
    expect(page.ready()).toBe(2);
    expect(page.invalid()).toBe(true);
    page.setSlot(find('p_both'), 0, { day: 'SAT', start: '09:00', end: '12:00' });
    expect(page.ready()).toBe(3);
    expect(page.needsCorrectionCount()).toBe(1);
    expect(page.nonBlockingWarningsCount()).toBe(2);

    // Invalid time interval removes Dan from ready immediately and marks invalid
    page.setSlot(find('p_both'), 0, { start: '15:00', end: '12:00' });
    expect(page.ready()).toBe(2);
    expect(page.needsCorrectionCount()).toBe(2);
    expect(page.invalid()).toBe(true);
    page.save();
    http.expectNone(path + '/import');

    // Restore valid slot
    page.setSlot(find('p_both'), 0, { start: '09:00', end: '12:00' });
    expect(page.ready()).toBe(3);
    expect(page.invalid()).toBe(false);

    // Invalid email moves Ana from ready to blocking
    page.edit(find('p_ready'), { email: 'bad-email' });
    expect(page.ready()).toBe(2);
    expect(page.needsCorrectionCount()).toBe(2);
    expect(page.invalid()).toBe(true);
    page.edit(find('p_ready'), { email: 'ana@example.invalid' });
    expect(page.ready()).toBe(3);
    expect(page.invalid()).toBe(false);

    // Clearing name moves Ana from ready to blocking
    page.edit(find('p_ready'), { displayName: '   ' });
    expect(page.ready()).toBe(2);
    expect(page.needsCorrectionCount()).toBe(2);
    page.edit(find('p_ready'), { displayName: 'Ana Clean' });
    expect(page.ready()).toBe(3);

    // Manual skip moves Bogdan out of ready and non-blocking warnings into skipped
    page.edit(find('p_warn'), { skip: true });
    expect(page.ready()).toBe(2);
    expect(page.nonBlockingWarningsCount()).toBe(1);
    expect(page.manualSkippedCount()).toBe(1);
    page.filter.set('skipped');
    expect(page.shown().map((p) => p.personId)).toEqual(['p_warn']);

    // Unskip restores Bogdan
    page.edit(find('p_warn'), { skip: false });
    expect(page.ready()).toBe(3);
    expect(page.manualSkippedCount()).toBe(0);
    expect(page.nonBlockingWarningsCount()).toBe(2);
    page.filter.set('blocking');
    fixture.detectChanges();
    expect(page.shown().map((p) => p.personId)).toEqual(['p_block_only']);
    expect(fixture.nativeElement.querySelectorAll('[role="alert"]').length).toBeGreaterThan(0);
  });

  it('restores previouslySkipped as manual exclusions and sanitizes skipped invalid edits', () => {
    const fixture = loadRichPreview(['p_ready']);
    const page = fixture.componentInstance;
    expect(page.manualSkippedCount()).toBe(1);
    expect(page.ready()).toBe(1);
    expect(page.needsCorrectionCount()).toBe(2);

    // Skipping a volunteer with a half-edited invalid email omits the invalid email in payload
    const clara = page.people().find((p) => p.personId === 'p_block_only')!;
    page.edit(clara, { email: 'not-valid', skip: true });
    expect(page.invalid()).toBe(false);
    page.save();
    const req = http.expectOne(path + '/import');
    const claraEdit = req.request.body.corrections.find(
      (c: { personId: string }) => c.personId === 'p_block_only',
    );
    expect(claraEdit.skip).toBe(true);
    expect(claraEdit.email).toBeUndefined();
    req.flush({ revision: 1, imported: 1, added: 0, skipped: 3, shifts: 2 });
    loadRoster();
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('0 noi');
    expect(fixture.nativeElement.textContent).toContain('1 voluntari disponibili');
  });

  it('addSlot creates an empty interval and never counts incomplete intervals as schedulable', () => {
    const fixture = loadRichPreview();
    const page = fixture.componentInstance;
    const find = (id: string) => page.people().find((p) => p.personId === id)!;

    // Adding a slot to a blocked volunteer does not copy S1 (SAT 09:00–12:00)
    page.addSlot(find('p_block_only'));
    expect(find('p_block_only').windows).toEqual([{ day: '', start: '', end: '' }]);
    expect(page.ready()).toBe(2);
    expect(page.needsCorrectionCount()).toBe(2);
    expect(page.invalid()).toBe(true);
    expect(page.invalidMessage()).toBe(page.labels.errors.incompleteWindows);
    page.save();
    http.expectNone(path + '/import');

    // Partially filling day and start still keeps the interval non-schedulable
    page.setSlot(find('p_block_only'), 0, { day: 'SAT' });
    expect(page.ready()).toBe(2);
    expect(page.invalid()).toBe(true);
    page.setSlot(find('p_block_only'), 0, { start: '10:00' });
    expect(page.ready()).toBe(2);
    expect(page.invalid()).toBe(true);
    page.save();
    http.expectNone(path + '/import');

    // Completing end makes the volunteer ready and saves exact user values
    page.setSlot(find('p_block_only'), 0, { end: '14:00' });
    expect(page.ready()).toBe(3);
    expect(page.needsCorrectionCount()).toBe(1);
    expect(page.invalid()).toBe(false);

    // Adding an empty slot to an already-ready volunteer removes them from ready until completed or deleted
    page.addSlot(find('p_ready'));
    expect(page.ready()).toBe(2);
    expect(page.needsCorrectionCount()).toBe(2);
    expect(page.invalid()).toBe(true);
    page.setSlot(find('p_ready'), 1, null);
    expect(page.ready()).toBe(3);
    expect(page.invalid()).toBe(false);

    page.save();
    const req = http.expectOne(path + '/import');
    const claraEdit = req.request.body.corrections.find(
      (c: { personId: string }) => c.personId === 'p_block_only',
    );
    expect(claraEdit.windows).toEqual([{ day: 'SAT', start: '10:00', end: '14:00' }]);
    req.flush({ revision: 2, imported: 3, added: 1, skipped: 1, shifts: 2 });
    loadRoster();
  });

  it('keeps edited volunteer visible under an active filter until editing is finished or card closed', () => {
    const fixture = loadRichPreview();
    const page = fixture.componentInstance;
    const find = (id: string) => page.people().find((p) => p.personId === id)!;

    // Fix Clara while filtering by blocking — counters update, card stays pinned and open
    page.setFilter('blocking');
    expect(page.shown().map((p) => p.personId)).toEqual(['p_block_only', 'p_both']);
    page.addSlot(find('p_block_only'));
    page.setSlot(find('p_block_only'), 0, { day: 'SAT', start: '09:00', end: '12:00' });
    expect(page.ready()).toBe(3);
    expect(page.needsCorrectionCount()).toBe(1);
    expect(page.shown().map((p) => p.personId)).toEqual(['p_block_only', 'p_both']);
    expect(page.isOpen('p_block_only')).toBe(true);
    expect(page.isPinnedOutsideFilter(find('p_block_only'))).toBe(true);

    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain(page.labels.actions.finishEditing);
    expect(fixture.nativeElement.textContent).toContain(page.labels.headings.pinnedNotice);

    // Explicit finish removes Clara from the blocking view and closes the card
    page.finishEditing('p_block_only');
    expect(page.isOpen('p_block_only')).toBe(false);
    expect(page.shown().map((p) => p.personId)).toEqual(['p_both']);

    // Closing the card via toggle also releases the pin
    page.setFilter('ready');
    expect(page.shown().map((p) => p.personId)).toEqual(['p_ready', 'p_warn', 'p_block_only']);
    page.edit(find('p_ready'), { email: 'invalid-email' });
    expect(page.ready()).toBe(2);
    expect(page.shown().map((p) => p.personId)).toContain('p_ready');
    page.onCardToggle('p_ready', false);
    expect(page.shown().map((p) => p.personId)).not.toContain('p_ready');

    // Switching filters clears any active pin
    page.setFilter('blocking');
    page.edit(find('p_both'), { skip: true });
    expect(page.shown().map((p) => p.personId)).toContain('p_both');
    page.setFilter('ready');
    expect(page.shown().map((p) => p.personId)).not.toContain('p_both');
  });

  it('requests AI availability suggestions, applies windows, and submits them on commit', () => {
    const fixture = loadRichPreview();
    const page = fixture.componentInstance;
    expect(page.aiCandidateCount()).toBe(2);

    page.analyzeWithAi();
    const req = http.expectOne(path + '/preview/rich/ai-suggest');
    expect(req.request.method).toBe('POST');
    req.flush({
      model: 'qwen/qwen3-1.7b',
      analyzedCount: 2,
      suggestions: [
        {
          personId: 'p_block_only',
          status: 'OK',
          windows: [{ day: 'SAT', start: '09:00', end: '12:00' }],
          reason: 'Sâmbătă dimineața',
        },
        {
          personId: 'p_both',
          status: 'AMBIGUOUS_REVIEW',
          windows: [],
          reason: 'Vineri este în afara zilelor evenimentului.',
        },
      ],
    });
    fixture.detectChanges();

    const clara = page.people().find((p) => p.personId === 'p_block_only')!;
    const dan = page.people().find((p) => p.personId === 'p_both')!;
    expect(clara.windows).toEqual([{ day: 'SAT', start: '09:00', end: '12:00' }]);
    expect(clara.edited).toBe(true);
    expect(clara.aiNote).toBe('Sâmbătă dimineața');
    expect(dan.windows).toEqual([]);
    expect(dan.edited).toBe(false);
    expect(dan.aiNote).toBe('Vineri este în afara zilelor evenimentului.');
    expect(page.ready()).toBe(3);
    expect(page.aiMessage()).toContain('AI a analizat 2 voluntari');

    page.save();
    const commitReq = http.expectOne(path + '/import');
    expect(commitReq.request.body.corrections).toEqual([
      {
        personId: 'p_block_only',
        skip: false,
        displayName: 'Clara Missing',
        email: 'clara@example.invalid',
        phone: '',
        windows: [{ day: 'SAT', start: '09:00', end: '12:00' }],
      },
    ]);
    commitReq.flush({ revision: 2, imported: 3, added: 1, skipped: 1, shifts: 2 });
    loadRoster();
  });
});
