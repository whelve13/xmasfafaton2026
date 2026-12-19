import { Component, computed, inject, input, output, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { PlanView, Shift } from '../shifts/shift-plan.service';
import { OrganizerConsoleService, organizerError, ShiftDraft } from './organizer-console.service';

type PendingAction =
  | { kind: 'save'; shiftId: string; draft: ShiftDraft }
  | { kind: 'delete'; shiftId: string };

const EMPTY_DRAFT: ShiftDraft = { day: 'SAT', start: '09:00', end: '12:00', post: '', min: 2, max: 4 };

/**
 * Create, edit and delete shifts. Usage:
 * <app-shift-editor [eventId]="eventId()" [shifts]="shifts" (planChanged)="plan.set($event)" />
 */
@Component({
  selector: 'app-shift-editor',
  standalone: true,
  templateUrl: './shift-editor.html',
  styleUrl: './console-panel.scss',
})
export class ShiftEditorComponent {
  private readonly api = inject(OrganizerConsoleService);

  readonly eventId = input.required<string>();
  readonly shifts = input.required<Shift[]>();
  readonly planChanged = output<PlanView>();

  readonly open = signal(false);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly notice = signal('');
  /** Set while the organizer must confirm that seats would be dropped. */
  readonly confirmation = signal<{ message: string; action: PendingAction } | null>(null);
  readonly editingId = signal<string | null>(null);
  readonly draft = signal<ShiftDraft>({ ...EMPTY_DRAFT });
  readonly deletingId = signal<string | null>(null);

  readonly isNew = computed(() => this.editingId() === '');
  readonly showForm = computed(() => this.editingId() !== null);

  toggle(): void {
    this.open.update((v) => !v);
  }

  startCreate(): void {
    this.clearMessages();
    this.deletingId.set(null);
    this.draft.set({ ...EMPTY_DRAFT });
    this.editingId.set('');
  }

  startEdit(shift: Shift): void {
    this.clearMessages();
    this.deletingId.set(null);
    const { day, start, end, post, min, max } = shift;
    this.draft.set({ day, start, end, post, min, max });
    this.editingId.set(shift.shiftId);
  }

  cancelForm(): void {
    this.editingId.set(null);
    this.confirmation.set(null);
    this.error.set('');
  }

  set<K extends keyof ShiftDraft>(key: K, event: Event): void {
    const raw = (event.target as HTMLInputElement | HTMLSelectElement).value;
    const value = (key === 'min' || key === 'max' ? Number(raw) : raw) as ShiftDraft[K];
    this.draft.update((d) => ({ ...d, [key]: value }));
  }

  async submit(): Promise<void> {
    const id = this.editingId();
    if (id === null || this.busy()) {
      return;
    }
    const draft = this.draft();
    const problem = this.validate(draft);
    if (problem) {
      this.error.set(problem);
      return;
    }
    await this.run({ kind: 'save', shiftId: id || this.newShiftId(), draft }, false);
  }

  askDelete(shiftId: string): void {
    this.clearMessages();
    this.editingId.set(null);
    this.deletingId.set(shiftId);
  }

  cancelDelete(): void {
    this.deletingId.set(null);
    this.confirmation.set(null);
  }

  async confirmDelete(shiftId: string): Promise<void> {
    await this.run({ kind: 'delete', shiftId }, false);
  }

  async confirmDrop(): Promise<void> {
    const pending = this.confirmation();
    if (pending) {
      await this.run(pending.action, true);
    }
  }

  private async run(action: PendingAction, confirm: boolean): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      const plan = await firstValueFrom(
        action.kind === 'save'
          ? this.api.saveShift(this.eventId(), action.shiftId, action.draft, confirm)
          : this.api.deleteShift(this.eventId(), action.shiftId, confirm),
      );
      this.confirmation.set(null);
      this.editingId.set(null);
      this.deletingId.set(null);
      this.notice.set(
        action.kind === 'save' ? `Shift ${action.shiftId} saved.` : `Shift ${action.shiftId} deleted.`,
      );
      this.planChanged.emit(plan);
    } catch (err) {
      const failure = organizerError(err, 'Could not save the shift. Please try again.');
      if (failure.status === 409 && failure.code === 'WOULD_UNASSIGN') {
        this.confirmation.set({ message: failure.message, action });
      } else if (failure.status === 409 && failure.code === 'ATTENDANCE_RECORDED') {
        this.confirmation.set(null);
        this.error.set(
          'Attendance is already recorded for this shift, so it cannot be changed or deleted. Undo the check-ins first.',
        );
      } else {
        this.error.set(failure.message);
      }
    } finally {
      this.busy.set(false);
    }
  }

  private validate(d: ShiftDraft): string {
    if (!d.post.trim()) return 'Enter the post, for example Registration.';
    if (!d.start || !d.end || d.start >= d.end) return 'The start time must be before the end time.';
    if (!Number.isInteger(d.min) || !Number.isInteger(d.max) || d.min < 0 || d.max < 1 || d.min > d.max) {
      return 'Use whole numbers with 0 <= min <= max and max of at least 1.';
    }
    return '';
  }

  private newShiftId(): string {
    const taken = new Set(this.shifts().map((s) => s.shiftId));
    let n = taken.size + 1;
    while (taken.has(`X-${n}`)) {
      n += 1;
    }
    return `X-${n}`;
  }

  private clearMessages(): void {
    this.error.set('');
    this.notice.set('');
    this.confirmation.set(null);
  }
}
