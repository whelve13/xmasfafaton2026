import { Component, computed, inject, input, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { PersonRecord, Shift } from '../shifts/shift-plan.service';
import { AccessView, OrganizerConsoleService, organizerError } from './organizer-console.service';

/**
 * Organizer-only access control: coordinators (optionally limited to some shifts)
 * and the link between an imported volunteer and a signed-up account. Usage:
 * <app-access-panel [eventId]="eventId()" [shifts]="shifts" [people]="people()" />
 */
@Component({
  selector: 'app-access-panel',
  standalone: true,
  templateUrl: './access-panel.html',
  styleUrl: './console-panel.scss',
})
export class AccessPanelComponent {
  private readonly api = inject(OrganizerConsoleService);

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
  readonly allShifts = signal(true);
  readonly chosenShifts = signal<ReadonlySet<string>>(new Set());
  readonly linkPersonId = signal('');
  readonly linkEmail = signal('');

  private readonly shiftLabels = computed(
    () => new Map(this.shifts().map((s) => [s.shiftId, `${s.post} ${s.day} ${s.start}`])),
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
      this.error.set(organizerError(err, 'Could not load who has access.').message);
    } finally {
      this.loading.set(false);
    }
  }

  scopeLabel(shiftIds: string[], allShifts: boolean): string {
    if (allShifts) return 'All shifts';
    return shiftIds.map((id) => this.shiftLabels().get(id) ?? id).join(', ') || 'No shifts';
  }

  setAllShifts(all: boolean): void {
    this.allShifts.set(all);
  }

  toggleShift(shiftId: string, event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    this.chosenShifts.update((prev) => {
      const next = new Set(prev);
      if (checked) {
        next.add(shiftId);
      } else {
        next.delete(shiftId);
      }
      return next;
    });
  }

  inputValue(target: { set: (v: string) => void }, event: Event): void {
    target.set((event.target as HTMLInputElement | HTMLSelectElement).value);
  }

  async grant(): Promise<void> {
    const email = this.coordinatorEmail().trim();
    if (!email) {
      this.error.set('Enter the email of the coordinator account.');
      return;
    }
    const shiftIds = [...this.chosenShifts()];
    if (!this.allShifts() && shiftIds.length === 0) {
      this.error.set('Choose at least one shift, or select all shifts.');
      return;
    }
    await this.run(async () => {
      const granted = await firstValueFrom(
        this.api.grant(
          this.eventId(),
          this.allShifts() ? { email, allShifts: true } : { email, shiftIds },
        ),
      );
      this.coordinatorEmail.set('');
      this.chosenShifts.set(new Set());
      this.notice.set(`${granted.name ?? email} can now check people in.`);
    });
  }

  async revoke(userId: string): Promise<void> {
    await this.run(async () => {
      await firstValueFrom(this.api.revoke(this.eventId(), userId));
      this.notice.set('Coordinator access removed.');
    });
  }

  async link(): Promise<void> {
    const personId = this.linkPersonId();
    const email = this.linkEmail().trim();
    if (!personId || !email) {
      this.error.set('Choose a volunteer and enter the email of their account.');
      return;
    }
    await this.run(async () => {
      const linked = await firstValueFrom(this.api.link(this.eventId(), personId, email));
      this.linkPersonId.set('');
      this.linkEmail.set('');
      this.notice.set(`${linked.name} is linked and can now see their shifts.`);
    });
  }

  async unlink(personId: string): Promise<void> {
    await this.run(async () => {
      await firstValueFrom(this.api.unlink(this.eventId(), personId));
      this.notice.set('Volunteer account unlinked.');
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
      this.error.set(organizerError(err, 'Could not save the change. Please try again.').message);
    } finally {
      this.busy.set(false);
    }
  }
}
