import {
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { TranslatePipe } from '../../../common/pipes/translate-pipe';
import { TranslationService } from '../../../service/translation.service';
import {
  CoordinatorEntry,
  CoordinatorGrant,
  OrganizerConsoleService,
  organizerError,
  ScopeShift,
} from './organizer-console.service';

/** Who the dialog is about. userId when picked from the enrolled list, email from the access panel. */
export interface GrantTarget {
  name: string;
  userId?: string;
  email?: string;
}

export interface ShiftDayGroup {
  day: string;
  shifts: ScopeShift[];
}

const DAY_ORDER = ['SAT', 'SUN'];

/** Shifts grouped by day (Saturday first), each day sorted by start time, then post. */
export function groupShiftsByDay(shifts: readonly ScopeShift[]): ShiftDayGroup[] {
  const byDay = new Map<string, ScopeShift[]>();
  for (const shift of shifts) {
    byDay.set(shift.day, [...(byDay.get(shift.day) ?? []), shift]);
  }
  const rank = (day: string) => {
    const index = DAY_ORDER.indexOf(day);
    return index < 0 ? DAY_ORDER.length : index;
  };
  return [...byDay.entries()]
    .sort(([a], [b]) => rank(a) - rank(b) || a.localeCompare(b))
    .map(([day, list]) => ({
      day,
      shifts: [...list].sort(
        (a, b) => a.start.localeCompare(b.start) || a.post.localeCompare(b.post),
      ),
    }));
}

const KNOWN_ERRORS = new Set([
  'NOT_ENROLLED',
  'NOT_VOLUNTEER',
  'ACCOUNT_NOT_ACTIVE',
  'NO_ACCOUNT',
  'SELF_GRANT',
  'SCOPE_REQUIRED',
  'INVALID_SCOPE',
  'NO_PLAN',
]);

/** Translation key for a failed grant or revoke, from the planner's `{code}` and HTTP status. */
export function grantErrorKey(status: number, code?: string): string {
  if (code && KNOWN_ERRORS.has(code)) return `COORDINATOR.ERROR.${code}`;
  if (status === 404 && code === 'NOT_FOUND') return 'COORDINATOR.ERROR.INVALID_SCOPE';
  if (status === 403) return 'COORDINATOR.ERROR.FORBIDDEN';
  if (status === 409) return 'COORDINATOR.ERROR.CONFLICT';
  return 'COORDINATOR.ERROR.GENERIC';
}

/** Translation key and params describing a coordinator's scope, such as "All shifts" or "3 shifts". */
export function scopeKey(entry: Pick<CoordinatorEntry, 'allShifts' | 'shiftIds'>): {
  key: string;
  params?: Record<string, number>;
} {
  if (entry.allShifts) return { key: 'COORDINATOR.SCOPE.ALL' };
  const count = entry.shiftIds.length;
  return count === 1
    ? { key: 'COORDINATOR.SCOPE.ONE' }
    : { key: 'COORDINATOR.SCOPE.MANY', params: { count } };
}

/**
 * Grant, change or revoke one person's coordinator access. Shared by the enrolled volunteers page
 * and the organizer access panel so both follow the same rules: the scope is all shifts or a
 * non-empty list, a revoke asks first, and a second click while saving does nothing. The server
 * still decides; its error code is shown in the user's language. Usage:
 * <app-coordinator-grant-dialog [eventId]="id" [target]="t" [shifts]="s" [existing]="grant"
 *   (saved)="..." (revoked)="..." (closed)="..." />
 */
@Component({
  selector: 'app-coordinator-grant-dialog',
  standalone: true,
  imports: [TranslatePipe],
  templateUrl: './coordinator-grant-dialog.html',
  styleUrl: './coordinator-grant-dialog.scss',
  host: { '(document:keydown.escape)': 'close()' },
})
export class CoordinatorGrantDialogComponent {
  private readonly api = inject(OrganizerConsoleService);
  private readonly i18n = inject(TranslationService);

  readonly eventId = input.required<string>();
  readonly target = input.required<GrantTarget>();
  readonly shifts = input<ScopeShift[]>([]);
  readonly existing = input<CoordinatorEntry | null>(null);
  /** Open straight on the revoke confirmation. */
  readonly startWithRevoke = input(false);

  readonly saved = output<CoordinatorEntry>();
  readonly revoked = output<string>();
  readonly closed = output<void>();

  readonly allShifts = signal(true);
  readonly chosen = signal<ReadonlySet<string>>(new Set());
  readonly confirmingRevoke = signal(false);
  readonly busy = signal(false);
  readonly errorKey = signal('');
  readonly errorText = signal('');

  private readonly firstControl = viewChild<ElementRef<HTMLElement>>('firstControl');

  readonly groups = computed(() => groupShiftsByDay(this.shifts()));
  readonly managing = computed(() => {
    const grant = this.existing();
    return grant !== null && grant.active !== false;
  });
  readonly canSubmit = computed(
    () => !this.busy() && (this.allShifts() || this.chosen().size > 0),
  );

  constructor() {
    effect(() => {
      const grant = this.existing();
      const revoke = this.startWithRevoke();
      untracked(() => {
        const known = new Set(this.shifts().map((s) => s.shiftId));
        this.allShifts.set(grant ? grant.allShifts : true);
        this.chosen.set(new Set((grant?.shiftIds ?? []).filter((id) => known.has(id))));
        this.confirmingRevoke.set(revoke && grant !== null);
        this.errorKey.set('');
        this.errorText.set('');
      });
    });
    effect(() => this.firstControl()?.nativeElement.focus());
  }

  title(): string {
    const name = this.target().name;
    if (this.confirmingRevoke()) return this.i18n.translate('COORDINATOR.DIALOG.TITLE_REVOKE', { name });
    return this.i18n.translate(
      this.managing() ? 'COORDINATOR.DIALOG.TITLE_MANAGE' : 'COORDINATOR.DIALOG.TITLE_GRANT',
      { name },
    );
  }

  setAll(all: boolean): void {
    this.allShifts.set(all);
    this.errorKey.set('');
  }

  toggle(shiftId: string, event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    this.chosen.update((prev) => {
      const next = new Set(prev);
      if (checked) next.add(shiftId);
      else next.delete(shiftId);
      return next;
    });
    this.errorKey.set('');
  }

  async submit(): Promise<void> {
    if (this.busy()) return;
    if (!this.allShifts() && this.chosen().size === 0) {
      this.errorKey.set('COORDINATOR.ERROR.SCOPE_REQUIRED');
      return;
    }
    const target = this.target();
    const who: CoordinatorGrant = target.userId ? { userId: target.userId } : { email: target.email };
    const request: CoordinatorGrant = this.allShifts()
      ? { ...who, allShifts: true }
      : { ...who, shiftIds: [...this.chosen()] };
    await this.run(async () => {
      const granted = await firstValueFrom(this.api.grant(this.eventId(), request));
      this.saved.emit(granted);
    });
  }

  askRevoke(): void {
    this.confirmingRevoke.set(true);
    this.errorKey.set('');
  }

  async revoke(): Promise<void> {
    const grant = this.existing();
    if (!grant || this.busy()) return;
    await this.run(async () => {
      await firstValueFrom(this.api.revoke(this.eventId(), grant.userId));
      this.revoked.emit(grant.userId);
    });
  }

  close(): void {
    if (!this.busy()) this.closed.emit();
  }

  dayLabel(day: string): string {
    const key = `COORDINATOR.DAY.${day}`;
    const label = this.i18n.translate(key);
    return label === key ? day : label;
  }

  private async run(action: () => Promise<void>): Promise<void> {
    this.busy.set(true);
    this.errorKey.set('');
    this.errorText.set('');
    try {
      await action();
    } catch (err) {
      const problem = organizerError(err, '');
      const key = grantErrorKey(problem.status, problem.code);
      this.errorKey.set(key);
      // An unknown code still shows what the server said, next to the generic text.
      if (key === 'COORDINATOR.ERROR.GENERIC' && problem.message) this.errorText.set(problem.message);
    } finally {
      this.busy.set(false);
    }
  }
}
