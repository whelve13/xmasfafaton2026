import { Component, computed, DestroyRef, inject, output, signal } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { INTAKE_RO } from './labels.ro';

type Day = 'SAT' | 'SUN';
interface Slot {
  day: Day;
  start: string;
  end: string;
}
interface Shift extends Slot {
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
  counts: { rows: number; identities: number; merged: number; review: number };
  issues: { file: string; row: number; message: string }[];
}
interface Editable extends Review {
  skip: boolean;
  edited: boolean;
}
interface Result {
  revision: number;
  imported: number;
  added: number;
  shifts: number;
  skipped: number;
}

@Component({
  selector: 'app-intake',
  standalone: true,
  templateUrl: './intake.html',
  styleUrl: './intake.scss',
})
export class IntakePage {
  readonly labels = INTAKE_RO;
  private readonly http = inject(HttpClient);
  private readonly destroy = inject(DestroyRef);
  private readonly route = inject(ActivatedRoute);
  readonly committed = output<number>();
  readonly files = signal<{ volunteers?: File; shifts?: File }>({});
  readonly preview = signal<Preview | null>(null);
  readonly people = signal<Editable[]>([]);
  readonly result = signal<Result | null>(null);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly filter = signal('all');
  readonly search = signal('');
  readonly shown = computed(() =>
    this.people().filter(
      (p) =>
        (this.filter() === 'all' ||
          (this.filter() === 'skipped'
            ? !this.included(p)
            : this.filter() === 'review'
              ? p.warnings.length
              : p.sources.length > 1)) &&
        p.displayName.toLowerCase().includes(this.search().trim().toLowerCase()),
    ),
  );
  readonly ready = computed(() => this.people().filter((p) => this.included(p)).length);
  readonly invalid = computed(() =>
    this.people().some(
      (p) => !p.skip && p.windows.some((w) => !w.start || !w.end || w.start >= w.end),
    ),
  );

  private base(): string | null {
    const id = [...this.route.snapshot.pathFromRoot]
      .reverse()
      .map((s) => s.paramMap.get('id') || s.paramMap.get('eventId'))
      .find(Boolean);
    if (!id) {
      this.error.set(this.labels.invalidEvent);
      return null;
    }
    return '/api/v1/events/' + encodeURIComponent(id) + '/shifts';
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
          this.busy.set(false);
        },
        error: (e) => this.failed(e),
      });
  }

  included(p: Editable) {
    return (
      !p.skip &&
      !!p.displayName.trim() &&
      !!(p.email.trim() || p.phone.trim()) &&
      p.windows.length > 0
    );
  }

  edit(p: Editable, patch: Partial<Editable>) {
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
    const first = this.preview()?.shifts[0];
    if (first) {
      const { day, start, end } = first;
      this.edit(p, { windows: [...p.windows, { day, start, end }] });
    }
  }

  save() {
    const d = this.preview();
    const base = this.base();
    if (!base || !d || !this.ready() || this.invalid() || this.busy()) return;
    const corrections = this.people()
      .filter((p) => p.edited)
      .map(({ personId, displayName, email, phone, windows, skip }) => ({
        personId,
        displayName,
        email,
        phone,
        windows,
        skip,
      }));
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
    this.people.set([]);
    this.preview.set(null);
    this.result.set(null);
    this.filter.set('all');
    this.search.set('');
  }
}
