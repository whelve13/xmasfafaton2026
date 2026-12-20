import { Component, computed, inject, input, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { TranslatePipe } from '../../../common/pipes/translate-pipe';
import { TranslationService } from '../../../service/translation.service';
import { PersonRecord, Shift } from '../shifts/shift-plan.service';
import { CoordinatorGrantDialogComponent, GrantTarget, scopeKey } from './coordinator-grant-dialog';
import {
  AccessView,
  CoordinatorEntry,
  OrganizerConsoleService,
  organizerError,
} from './organizer-console.service';

interface DialogState {
  target: GrantTarget;
  existing: CoordinatorEntry | null;
  revoke: boolean;
}

/**
 * Organizer-only access control: coordinators (optionally limited to some shifts)
 * and the link between an imported volunteer and a signed-up account. Usage:
 * <app-access-panel [eventId]="eventId()" [shifts]="shifts" [people]="people()" />
 */
@Component({
  selector: 'app-access-panel',
  standalone: true,
  imports: [TranslatePipe, CoordinatorGrantDialogComponent],
  templateUrl: './access-panel.html',
  styleUrl: './console-panel.scss',
})
export class AccessPanelComponent {
  private readonly api = inject(OrganizerConsoleService);
  private readonly i18n = inject(TranslationService);

  readonly eventId = input.required<string>();
  readonly shifts = input.required<Shift[]>();
  readonly people = input<PersonRecord[]>([]);

  readonly open = signal(false);
  readonly loading = signal(false);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly notice = signal('');
  readonly access = signal<AccessView>({ coordinators: [], links: [] });

  readonly coordinatorEmail = signal('');
  /** The shared grant dialog; scope, revoke confirmation and errors live there. */
  readonly dialog = signal<DialogState | null>(null);
  readonly linkPersonId = signal('');
  readonly linkEmail = signal('');

  private readonly shiftLabels = computed(
    () => new Map(this.shifts().map((s) => [s.shiftId, `${s.post} ${s.day} ${s.start}`])),
  );

  /** Grants that currently give access first, paused ones after. */
  readonly coordinators = computed(() =>
    [...this.access().coordinators].sort(
      (a, b) => Number(a.active === false) - Number(b.active === false),
    ),
  );

  /** People not yet linked, sorted by name, for the link dropdown. */
  readonly unlinkedPeople = computed(() => {
    const linked = new Set(this.access().links.map((l) => l.personId));
    return this.people()
      .filter((p) => !linked.has(p.personId))
      .sort((a, b) => a.displayName.localeCompare(b.displayName));
  });

  async toggle(): Promise<void> {
    this.open.update((v) => !v);
    if (this.open() && !this.loading()) {
      await this.load();
    }
  }

  async load(): Promise<void> {
    this.loading.set(true);
    this.error.set('');
    try {
      this.access.set(await firstValueFrom(this.api.access(this.eventId())));
    } catch (err) {
      this.error.set(organizerError(err, this.i18n.translate('COORDINATOR.ACCESS.ERR_LOAD')).message);
    } finally {
      this.loading.set(false);
    }
  }

  scopeLabel(shiftIds: string[], allShifts: boolean): string {
    if (allShifts) return this.i18n.translate(scopeKey({ allShifts, shiftIds }).key);
    return shiftIds.map((id) => this.shiftLabels().get(id) ?? id).join(', ') || this.i18n.translate('COORDINATOR.ACCESS.NO_SHIFTS');
  }

  inputValue(target: { set: (v: string) => void }, event: Event): void {
    target.set((event.target as HTMLInputElement | HTMLSelectElement).value);
  }

  /** Opens the grant dialog for the account with this email. The server checks enrollment. */
  grant(): void {
    const email = this.coordinatorEmail().trim();
    if (!email) {
      this.error.set(this.i18n.translate('COORDINATOR.ACCESS.ERR_EMAIL'));
      return;
    }
    this.error.set('');
    this.notice.set('');
    this.dialog.set({ target: { name: email, email }, existing: null, revoke: false });
  }

  manage(entry: CoordinatorEntry, revoke = false): void {
    this.error.set('');
    this.notice.set('');
    this.dialog.set({
      target: { name: entry.name ?? entry.userId, userId: entry.userId },
      existing: entry,
      revoke,
    });
  }

  closeDialog(): void {
    this.dialog.set(null);
  }

  async onSaved(entry: CoordinatorEntry): Promise<void> {
    const name = entry.name ?? this.dialog()?.target.name ?? '';
    if (this.dialog()?.target.email) this.coordinatorEmail.set('');
    this.dialog.set(null);
    this.notice.set(this.i18n.translate('COORDINATOR.PAGE.UPDATED', { name }));
    await this.load();
  }

  async onRevoked(): Promise<void> {
    const name = this.dialog()?.target.name ?? '';
    this.dialog.set(null);
    this.notice.set(this.i18n.translate('COORDINATOR.PAGE.REVOKED', { name }));
    await this.load();
  }

  async link(): Promise<void> {
    const personId = this.linkPersonId();
    const email = this.linkEmail().trim();
    if (!personId || !email) {
      this.error.set(this.i18n.translate('COORDINATOR.ACCESS.ERR_LINK_FIELDS'));
      return;
    }
    await this.run(async () => {
      const linked = await firstValueFrom(this.api.link(this.eventId(), personId, email));
      this.linkPersonId.set('');
      this.linkEmail.set('');
      this.notice.set(this.i18n.translate('COORDINATOR.ACCESS.LINKED_OK', { name: linked.name }));
    });
  }

  async unlink(personId: string): Promise<void> {
    await this.run(async () => {
      await firstValueFrom(this.api.unlink(this.eventId(), personId));
      this.notice.set(this.i18n.translate('COORDINATOR.ACCESS.UNLINKED_OK'));
    });
  }

  private async run(action: () => Promise<void>): Promise<void> {
    if (this.busy()) return;
    this.busy.set(true);
    this.error.set('');
    this.notice.set('');
    try {
      await action();
      await this.load();
    } catch (err) {
      this.error.set(organizerError(err, this.i18n.translate('COORDINATOR.ACCESS.ERR_SAVE')).message);
    } finally {
      this.busy.set(false);
    }
  }
}
