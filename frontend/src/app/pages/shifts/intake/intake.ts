import { Component, computed, DestroyRef, inject, OnInit, output, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute } from '@angular/router';
import { environment } from '../../../../environments/environment';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { INTAKE_RO } from './labels.ro';
import { ShiftWorkflowNavComponent } from '../../shift-planning/shift-workflow-nav.component';
import { TranslatePipe } from '../../../common/pipes/translate-pipe';

export type IntakeFilter = 'all' | 'ready' | 'blocking' | 'warnings' | 'merged' | 'skipped';
export type VolunteerStatus = 'ready' | 'warning' | 'blocking' | 'skipped';

type Day = 'SAT' | 'SUN';
type EditableDay = Day | '';
interface Slot {
  day: EditableDay;
  start: string;
  end: string;
}
interface Shift {
  day: Day;
  start: string;
  end: string;
  shiftId: string;
  post: string;
  min: number;
  max: number;
}
interface Signup {
  row: number;
  timestamp: string;
  name: string;
  availability: string;
  email: string;
  phone: string;
  age: string;
  preferredPost: string;
  shirt: string;
  notes: string;
}
interface Review {
  personId: string;
  displayName: string;
  email: string;
  phone: string;
  availability: string;
  preferredPost: string;
  windows: Slot[];
  warnings: string[];
  matches: string[];
  sources: Signup[];
}
interface Preview {
  revision: number;
  previewId: string;
  people: Review[];
  shifts: Shift[];
  previouslySkipped: string[];
  counts: { rows: number; identities: number; merged: number; shifts?: number; review: number };
  issues: { file: string; row: number; message: string }[];
}
interface Editable extends Review {
  skip: boolean;
  edited: boolean;
  aiNote?: string;
}
interface AiSuggestion {
  personId: string;
  status: 'OK' | 'INFERRED_REVIEW' | 'AMBIGUOUS_REVIEW';
  windows: Slot[];
  reason: string;
}
interface AiSuggestResponse {
  suggestions: AiSuggestion[];
  analyzedCount: number;
  model: string;
}
interface Result {
  revision: number;
  imported: number;
  added: number;
  shifts: number;
  skipped: number;
}
interface CorrectionPayload {
  personId: string;
  displayName?: string;
  email?: string;
  phone?: string;
  windows?: Slot[];
  skip: boolean;
}

const MAX_NAME = 200;
const MAX_EMAIL = 320;
const MAX_PHONE = 80;
const EMAIL_PATTERN = /^[^\s@]+@[^\s@.]+(?:\.[^\s@.]+)+$/;
const LOCAL_PHONE_PATTERN = /^0[1-9]\d{7}$/;
const MD_PHONE_PATTERN = /^\+?373[1-9]\d{7}$/;
const INTL_PHONE_PATTERN = /^\+[1-9]\d{7,14}$/;
const TIME_PATTERN = /^([01]\d|2[0-3]):[0-5]\d$/;
const BLOCKING_SERVER_WARNINGS = new Set([
  'Completați numele.',
  'Adăugați un email sau telefon valid.',
  'Precizați ziua și orele disponibile.',
]);

@Component({
  selector: 'app-intake',
  standalone: true,
  imports: [CommonModule, FormsModule, ShiftWorkflowNavComponent, TranslatePipe],
  templateUrl: './intake.html',
  styleUrl: './intake.scss',
})
export class IntakePage implements OnInit {
  readonly labels = INTAKE_RO;
  private readonly http = inject(HttpClient);
  private readonly destroy = inject(DestroyRef);
  private readonly route = inject(ActivatedRoute);
  readonly currentEventId = computed(() =>
    [...this.route.snapshot.pathFromRoot]
      .reverse()
      .map((s) => s.paramMap.get('id') || s.paramMap.get('eventId'))
      .find(Boolean) ?? ''
  );
  readonly committed = output<number>();
  readonly files = signal<{ volunteers?: File; shifts?: File }>({});
  readonly preview = signal<Preview | null>(null);
  readonly people = signal<Editable[]>([]);
  readonly result = signal<Result | null>(null);
  readonly busy = signal(false);
  readonly aiBusy = signal(false);
  readonly aiMessage = signal('');
  readonly error = signal('');
  readonly filter = signal<IntakeFilter>('all');
  readonly search = signal('');
  readonly openIds = signal<ReadonlySet<string>>(new Set());
  readonly pinnedEdits = signal<Readonly<Record<string, { filter: IntakeFilter; search: string }>>>(
    {},
  );
  readonly savedRoster = signal<
    Array<{
      personId?: string;
      displayName: string;
      email: string;
      phone: string;
      preferredPost: string;
      shirtSize: string;
      notes: string;
    }>
  >([]);
  readonly rosterLoading = signal(false);
  readonly rosterSaving = signal(false);
  readonly rosterMessage = signal('');
  readonly savedShifts = signal<Shift[]>([]);
  readonly savedTab = signal<'volunteers' | 'shifts'>('volunteers');
  readonly rosterSearch = signal('');
  readonly rosterPage = signal(0);
  readonly rosterShowAll = signal(false);
  readonly rosterPageSize = 25;

  readonly filteredRosterRows = computed(() => {
    const query = this.rosterSearch().trim().toLowerCase();
    return this.savedRoster()
      .map((row, originalIndex) => ({ row, originalIndex }))
      .filter(({ row }) => {
        if (!query) return true;
        return (
          row.displayName.toLowerCase().includes(query) ||
          row.email.toLowerCase().includes(query) ||
          row.phone.toLowerCase().includes(query) ||
          row.preferredPost.toLowerCase().includes(query)
        );
      });
  });

  readonly rosterTotalPages = computed(() =>
    Math.max(1, Math.ceil(this.filteredRosterRows().length / this.rosterPageSize)),
  );

  readonly pagedRosterRows = computed(() => {
    const rows = this.filteredRosterRows();
    if (this.rosterShowAll()) return rows;
    const page = Math.min(this.rosterPage(), Math.max(0, this.rosterTotalPages() - 1));
    const start = page * this.rosterPageSize;
    return rows.slice(start, start + this.rosterPageSize);
  });

  setRosterSearch(value: string): void {
    this.rosterSearch.set(value);
    this.rosterPage.set(0);
  }

  prevRosterPage(): void {
    this.rosterPage.update((p) => Math.max(0, p - 1));
  }

  nextRosterPage(): void {
    this.rosterPage.update((p) => Math.min(this.rosterTotalPages() - 1, p + 1));
  }

  toggleRosterShowAll(): void {
    this.rosterShowAll.update((v) => !v);
    this.rosterPage.set(0);
  }

  ngOnInit(): void {
    this.loadSavedRoster();
    this.loadSavedShifts();
  }

  loadSavedShifts(): void {
    const base = this.base();
    if (!base) return;
    this.http
      .get<Shift[]>(base + '/imported-shifts')
      .pipe(takeUntilDestroyed(this.destroy))
      .subscribe({
        next: (list) => {
          this.savedShifts.set(list ?? []);
        },
        error: () => {
          this.http
            .get<{ shifts?: Array<{ shift: Shift }> }>(base + '/plan')
            .pipe(takeUntilDestroyed(this.destroy))
            .subscribe({
              next: (plan) => {
                this.savedShifts.set((plan?.shifts ?? []).map((sv) => sv.shift));
              },
              error: () => {
                this.savedShifts.set([]);
              },
            });
        },
      });
  }

  loadSavedRoster(): void {
    const base = this.base();
    if (!base) return;
    this.rosterLoading.set(true);
    this.http
      .get<
        Array<{
          personId: string;
          displayName: string;
          email?: string | null;
          phone?: string | null;
          preferredPost?: string | null;
          shirtSize?: string | null;
          notes?: string | null;
        }>
      >(base + '/roster-data')
      .pipe(takeUntilDestroyed(this.destroy))
      .subscribe({
        next: (list) => {
          this.rosterLoading.set(false);
          this.savedRoster.set(
            (list ?? []).map((p) => ({
              personId: p.personId,
              displayName: p.displayName ?? '',
              email: p.email ?? '',
              phone: p.phone ?? '',
              preferredPost: p.preferredPost ?? '',
              shirtSize: p.shirtSize ?? '',
              notes: p.notes ?? '',
            }))
          );
        },
        error: () => {
          this.rosterLoading.set(false);
        },
      });
  }

  addManualVolunteer(): void {
    this.rosterMessage.set('');
    this.savedRoster.update((rows) => [
      {
        displayName: '',
        email: '',
        phone: '',
        preferredPost: '',
        shirtSize: '',
        notes: '',
      },
      ...rows,
    ]);
    this.rosterPage.set(0);
  }

  removeManualVolunteer(index: number): void {
    this.rosterMessage.set('');
    this.savedRoster.update((rows) => rows.filter((_, i) => i !== index));
  }

  updateRosterField(
    index: number,
    field: 'displayName' | 'email' | 'phone' | 'preferredPost' | 'shirtSize' | 'notes',
    value: string
  ): void {
    this.savedRoster.update((rows) =>
      rows.map((r, i) => (i === index ? { ...r, [field]: value } : r))
    );
  }

  saveManualRoster(): void {
    const base = this.base();
    if (!base || this.rosterSaving()) return;
    this.rosterSaving.set(true);
    this.error.set('');
    this.rosterMessage.set('');
    this.http
      .put<
        Array<{
          personId: string;
          displayName: string;
          email?: string | null;
          phone?: string | null;
          preferredPost?: string | null;
          shirtSize?: string | null;
          notes?: string | null;
        }>
      >(base + '/roster-data', { people: this.savedRoster() })
      .pipe(takeUntilDestroyed(this.destroy))
      .subscribe({
        next: (saved) => {
          this.rosterSaving.set(false);
          this.savedRoster.set(
            (saved ?? []).map((p) => ({
              personId: p.personId,
              displayName: p.displayName ?? '',
              email: p.email ?? '',
              phone: p.phone ?? '',
              preferredPost: p.preferredPost ?? '',
              shirtSize: p.shirtSize ?? '',
              notes: p.notes ?? '',
            }))
          );
          this.rosterMessage.set('UPDATED');
        },
        error: (e) => {
          this.rosterSaving.set(false);
          this.failed(e);
        },
      });
  }

  readonly totalRowsCount = computed(() => this.preview()?.counts.rows ?? 0);
  readonly uniqueCount = computed(() => this.people().length);
  readonly mergedCount = computed(() => this.preview()?.counts.merged ?? 0);
  readonly validShiftsCount = computed(() => this.preview()?.shifts.length ?? 0);
  readonly ready = computed(() => this.people().filter((p) => this.included(p)).length);
  readonly needsCorrectionCount = computed(
    () => this.people().filter((p) => !p.skip && this.hasBlockingIssues(p)).length,
  );
  readonly nonBlockingWarningsCount = computed(
    () => this.people().filter((p) => this.hasNonBlockingWarnings(p)).length,
  );
  readonly mergedPeopleCount = computed(
    () => this.people().filter((p) => p.sources.length > 1).length,
  );
  readonly manualSkippedCount = computed(() => this.people().filter((p) => p.skip).length);
  readonly aiCandidateCount = computed(
    () =>
      this.people().filter(
        (p) =>
          !p.skip &&
          (p.availability ?? '').trim().length > 0 &&
          (p.windows.length === 0 || p.warnings.some((w) => w.includes('Disponibilitate dedusă'))),
      ).length,
  );

  readonly filterOptions = computed(() => [
    { id: 'all' as const, label: this.labels.filters.all, count: this.uniqueCount() },
    { id: 'ready' as const, label: this.labels.filters.ready, count: this.ready() },
    {
      id: 'blocking' as const,
      label: this.labels.filters.blocking,
      count: this.needsCorrectionCount(),
    },
    {
      id: 'warnings' as const,
      label: this.labels.filters.warnings,
      count: this.nonBlockingWarningsCount(),
    },
    { id: 'merged' as const, label: this.labels.filters.merged, count: this.mergedPeopleCount() },
    {
      id: 'skipped' as const,
      label: this.labels.filters.skipped,
      count: this.manualSkippedCount(),
    },
  ]);

  readonly shown = computed(() => {
    const query = this.search().trim().toLowerCase();
    const active = this.filter();
    return this.people().filter((p) => {
      const pinned = this.isPinned(p.personId);
      const matchesTab = pinned || this.matchesFilter(p, active);
      const matchesQuery = !query || pinned || p.displayName.toLowerCase().includes(query);
      return matchesTab && matchesQuery;
    });
  });

  readonly invalid = computed(() =>
    this.people().some(
      (p) =>
        !p.skip &&
        (this.hasInvalidWindows(p) ||
          this.hasInvalidEmail(p) ||
          this.hasInvalidPhone(p) ||
          this.isNameTooLong(p)),
    ),
  );

  readonly invalidMessage = computed(() => {
    const active = this.people().filter((p) => !p.skip);
    if (active.some((p) => this.hasIncompleteWindows(p))) {
      return this.labels.errors.incompleteWindows;
    }
    if (active.some((p) => this.hasMalformedWindows(p))) return this.labels.errors.fixWindows;
    if (active.some((p) => this.hasInvalidEmail(p) || this.hasInvalidPhone(p))) {
      return this.labels.errors.fixContacts;
    }
    if (active.some((p) => this.isNameTooLong(p))) return this.labels.errors.fixNames;
    return '';
  });

  private base(): string | null {
    const id = [...this.route.snapshot.pathFromRoot]
      .reverse()
      .map((s) => s.paramMap.get('id') || s.paramMap.get('eventId'))
      .find(Boolean);
    if (!id) {
      this.error.set(this.labels.invalidEvent);
      return null;
    }
    return `${environment.apiUrl}/v1/events/${encodeURIComponent(id)}/shifts`;
  }

  isValidEmail(value: string): boolean {
    const trimmed = value.trim();
    return trimmed.length <= MAX_EMAIL && EMAIL_PATTERN.test(trimmed.toLowerCase());
  }

  isValidPhone(value: string): boolean {
    const trimmed = value.trim();
    if (trimmed.length > MAX_PHONE) return false;
    const normalized = trimmed.replace(/[\s\u00a0().-]/g, '');
    if (LOCAL_PHONE_PATTERN.test(normalized) || MD_PHONE_PATTERN.test(normalized)) return true;
    if (normalized.startsWith('+373')) return false;
    return INTL_PHONE_PATTERN.test(normalized);
  }

  isValidTime(value: string): boolean {
    return TIME_PATTERN.test(value);
  }

  isIncompleteWindow(w: Slot): boolean {
    return !w.day || !w.start || !w.end;
  }

  isValidWindow(w: Slot): boolean {
    return (
      (w.day === 'SAT' || w.day === 'SUN') &&
      this.isValidTime(w.start) &&
      this.isValidTime(w.end) &&
      w.start < w.end
    );
  }

  windowError(w: Slot): string {
    if (this.isValidWindow(w)) return '';
    return this.isIncompleteWindow(w)
      ? this.labels.errors.incompleteWindow
      : this.labels.errors.invalidWindow;
  }

  isNameTooLong(p: Editable): boolean {
    return p.displayName.trim().length > MAX_NAME;
  }

  hasInvalidEmail(p: Editable): boolean {
    return p.email.trim() !== '' && !this.isValidEmail(p.email);
  }

  hasInvalidPhone(p: Editable): boolean {
    return p.phone.trim() !== '' && !this.isValidPhone(p.phone);
  }

  hasIncompleteWindows(p: Editable): boolean {
    return p.windows.some((w) => this.isIncompleteWindow(w));
  }

  hasMalformedWindows(p: Editable): boolean {
    return p.windows.some((w) => !this.isIncompleteWindow(w) && !this.isValidWindow(w));
  }

  hasInvalidWindows(p: Editable): boolean {
    return p.windows.some((w) => !this.isValidWindow(w));
  }

  blockingIssues(p: Editable): string[] {
    const issues: string[] = [];
    if (!p.displayName.trim()) issues.push(this.labels.errors.missingName);
    else if (this.isNameTooLong(p)) issues.push(this.labels.errors.nameTooLong);
    if (this.hasInvalidEmail(p)) issues.push(this.labels.errors.invalidEmail);
    if (this.hasInvalidPhone(p)) issues.push(this.labels.errors.invalidPhone);
    if (!this.isValidEmail(p.email) && !this.isValidPhone(p.phone)) {
      issues.push(this.labels.errors.missingContact);
    }
    if (p.windows.length === 0) issues.push(this.labels.errors.missingWindow);
    else {
      if (this.hasIncompleteWindows(p)) issues.push(this.labels.errors.incompleteWindows);
      if (this.hasMalformedWindows(p)) issues.push(this.labels.errors.invalidWindow);
    }
    return issues;
  }

  infoWarnings(p: Editable): string[] {
    return p.warnings.filter((w) => !BLOCKING_SERVER_WARNINGS.has(w));
  }

  hasBlockingIssues(p: Editable): boolean {
    return this.blockingIssues(p).length > 0;
  }

  included(p: Editable): boolean {
    return !p.skip && !this.hasBlockingIssues(p);
  }

  hasNonBlockingWarnings(p: Editable): boolean {
    return this.included(p) && this.infoWarnings(p).length > 0;
  }

  statusOf(p: Editable): VolunteerStatus {
    if (p.skip) return 'skipped';
    if (this.hasBlockingIssues(p)) return 'blocking';
    if (this.infoWarnings(p).length > 0) return 'warning';
    return 'ready';
  }

  private matchesFilter(p: Editable, filter: IntakeFilter): boolean {
    switch (filter) {
      case 'ready':
        return this.included(p);
      case 'blocking':
        return !p.skip && this.hasBlockingIssues(p);
      case 'warnings':
        return this.hasNonBlockingWarnings(p);
      case 'merged':
        return p.sources.length > 1;
      case 'skipped':
        return p.skip;
      default:
        return true;
    }
  }

  isOpen(personId: string): boolean {
    return this.openIds().has(personId);
  }

  isPinned(personId: string): boolean {
    const pin = this.pinnedEdits()[personId];
    return !!pin && pin.filter === this.filter() && pin.search === this.search();
  }

  isPinnedOutsideFilter(p: Editable): boolean {
    return this.isPinned(p.personId) && !this.matchesFilter(p, this.filter());
  }

  setFilter(next: IntakeFilter) {
    this.pinnedEdits.set({});
    this.filter.set(next);
  }

  onCardToggle(personId: string, open: boolean) {
    this.openIds.update((prev) => {
      if (prev.has(personId) === open) return prev;
      const next = new Set(prev);
      if (open) next.add(personId);
      else next.delete(personId);
      return next;
    });
    if (!open) {
      this.unpin(personId);
    }
  }

  finishEditing(personId: string) {
    this.unpin(personId);
    this.openIds.update((prev) => {
      if (!prev.has(personId)) return prev;
      const next = new Set(prev);
      next.delete(personId);
      return next;
    });
  }

  private unpin(personId: string) {
    this.pinnedEdits.update((prev) => {
      if (!(personId in prev)) return prev;
      const next = { ...prev };
      delete next[personId];
      return next;
    });
  }

  pick(key: 'volunteers' | 'shifts', input: HTMLInputElement) {
    const file = input.files?.[0];
    this.files.update((files) => ({
      ...files,
      [key]: file && file.size <= 1048576 ? file : undefined,
    }));
    this.error.set(file && file.size > 1048576 ? this.labels.tooLarge : '');
  }

  load() {
    const { volunteers, shifts } = this.files();
    const base = this.base();
    if (!base || this.busy() || !volunteers || !shifts) return;
    const body = new FormData();
    body.append('volunteers', volunteers);
    body.append('shifts', shifts);
    this.busy.set(true);
    this.error.set('');
    this.http
      .post<Preview>(base + '/preview', body)
      .pipe(takeUntilDestroyed(this.destroy))
      .subscribe({
        next: (preview) => {
          this.preview.set(preview);
          this.people.set(
            preview.people.map((p) => ({
              ...p,
              edited: false,
              skip: preview.previouslySkipped.includes(p.personId),
            })),
          );
          this.filter.set('all');
          this.search.set('');
          this.openIds.set(new Set());
          this.pinnedEdits.set({});
          this.aiMessage.set('');
          this.busy.set(false);
        },
        error: (e) => this.failed(e),
      });
  }

  edit(p: Editable, patch: Partial<Editable>) {
    this.pinnedEdits.update((prev) => ({
      ...prev,
      [p.personId]: { filter: this.filter(), search: this.search() },
    }));
    this.openIds.update((prev) => {
      if (prev.has(p.personId)) return prev;
      const next = new Set(prev);
      next.add(p.personId);
      return next;
    });
    this.people.update((rows) =>
      rows.map((row) => (row.personId === p.personId ? { ...row, ...patch, edited: true } : row)),
    );
  }

  setSlot(p: Editable, index: number, patch: Partial<Slot> | null) {
    const windows = p.windows.slice();
    if (patch === null) windows.splice(index, 1);
    else windows[index] = { ...windows[index], ...patch };
    this.edit(p, { windows });
  }

  addSlot(p: Editable) {
    this.edit(p, { windows: [...p.windows, { day: '', start: '', end: '' }] });
  }

  private toCorrection(p: Editable): CorrectionPayload {
    const payload: CorrectionPayload = {
      personId: p.personId,
      skip: p.skip,
    };
    if (!p.skip || !this.isNameTooLong(p)) payload.displayName = p.displayName;
    if (!p.skip || !this.hasInvalidEmail(p)) payload.email = p.email;
    if (!p.skip || !this.hasInvalidPhone(p)) payload.phone = p.phone;
    payload.windows = p.skip ? p.windows.filter((w) => this.isValidWindow(w)) : p.windows;
    return payload;
  }

  save() {
    const d = this.preview();
    const base = this.base();
    if (!base || !d || !this.ready() || this.invalid() || this.busy()) return;
    const corrections = this.people()
      .filter((p) => p.edited)
      .map((p) => this.toCorrection(p));
    this.busy.set(true);
    this.error.set('');
    this.http
      .post<Result>(base + '/import', {
        previewId: d.previewId,
        expectedRevision: d.revision,
        corrections,
      })
      .pipe(takeUntilDestroyed(this.destroy))
      .subscribe({
        next: (result) => {
          this.busy.set(false);
          this.reset();
          this.result.set(result);
          this.committed.emit(result.revision);
          this.loadSavedRoster();
          this.loadSavedShifts();
        },
        error: (e) => this.failed(e),
      });
  }

  analyzeWithAi() {
    const d = this.preview();
    const base = this.base();
    if (!base || !d || this.busy() || this.aiBusy() || !this.aiCandidateCount()) return;
    this.aiBusy.set(true);
    this.aiMessage.set('');
    this.error.set('');
    this.http
      .post<AiSuggestResponse>(`${base}/preview/${encodeURIComponent(d.previewId)}/ai-suggest`, {})
      .pipe(takeUntilDestroyed(this.destroy))
      .subscribe({
        next: (res) => {
          const byId = new Map((res.suggestions ?? []).map((s) => [s.personId, s]));
          let applied = 0;
          let clarify = 0;
          this.people.update((rows) =>
            rows.map((row) => {
              const s = byId.get(row.personId);
              if (!s) return row;
              if (s.windows && s.windows.length > 0) {
                applied += 1;
                return { ...row, windows: s.windows, edited: true, aiNote: s.reason || s.status };
              }
              clarify += 1;
              return { ...row, aiNote: s.reason || 'Necesită clarificare.' };
            }),
          );
          this.aiBusy.set(false);
          this.aiMessage.set(
            `AI a analizat ${res.analyzedCount} voluntari: ${applied} intervale sugerate, ${clarify} necesită clarificare.`,
          );
        },
        error: (e) => {
          this.aiBusy.set(false);
          this.failed(e);
        },
      });
  }

  downloadIssues() {
    const d = this.preview();
    const base = this.base();
    if (!base || !d || this.busy()) return;
    this.http
      .get(`${base}/preview/${encodeURIComponent(d.previewId)}/issues.csv`, { responseType: 'blob' })
      .pipe(takeUntilDestroyed(this.destroy))
      .subscribe({
        next: (blob) => {
          const url = URL.createObjectURL(blob);
          const a = document.createElement('a');
          a.href = url;
          a.download = 'import-issues.csv';
          a.click();
          URL.revokeObjectURL(url);
        },
        error: (e) => this.failed(e),
      });
  }

  private failed(e: HttpErrorResponse) {
    this.busy.set(false);
    this.error.set(e.error?.message || (e.status === 403 ? this.labels.denied : this.labels.retry));
  }

  reset() {
    this.files.set({});
    this.error.set('');
    this.aiMessage.set('');
    this.aiBusy.set(false);
    this.people.set([]);
    this.preview.set(null);
    this.result.set(null);
    this.filter.set('all');
    this.search.set('');
    this.openIds.set(new Set());
    this.pinnedEdits.set({});
  }
}
