import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { TranslatePipe } from '../../../common/pipes/translate-pipe';
import { Publication, PublishPanelService } from './publish-panel.service';

const KIND_LABELS: Record<string, string> = {
  SHIFT_ADDED: 'Shift added',
  SHIFT_REMOVED: 'Shift removed',
  TIME: 'Time changed',
  POST: 'Post changed',
  LIMITS: 'Limits changed',
  VOLUNTEER_ADDED: 'Volunteer added',
  VOLUNTEER_REMOVED: 'Volunteer removed',
};

/**
 * Standalone publish / republish / withdraw controls for an event's public schedule.
 * Usage: <app-publish-panel [eventId]="eventId()" (publicationChange)="..." />
 */
@Component({
  selector: 'app-publish-panel',
  standalone: true,
  imports: [TranslatePipe],
  templateUrl: './publish-panel.html',
  styleUrl: './publish-panel.scss',
})
export class PublishPanelComponent {
  private readonly api = inject(PublishPanelService);

  readonly eventId = input.required<string>();
  /** Bump this value (any change) to make the panel reload, e.g. after saving the plan. */
  readonly refreshKey = input<unknown>(null);
  readonly publicationChange = output<Publication>();

  readonly publication = signal<Publication | null>(null);
  readonly loading = signal(false);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly copied = signal(false);
  readonly confirmingWithdraw = signal(false);
  readonly changesExpanded = signal(false);

  readonly changes = computed(() => this.publication()?.changes ?? []);
  readonly isActive = computed(() => !!this.publication()?.active && !!this.publication()?.publicId);

  readonly link = computed(() => {
    const id = this.publication()?.publicId;
    return this.isActive() && id ? `${window.location.origin}/schedule/${encodeURIComponent(id)}` : '';
  });

  readonly publishedLabel = computed(() => {
    const ts = this.publication()?.publishedAt;
    return ts ? new Date(ts).toLocaleString() : '';
  });

  readonly kindLabel = (kind: string): string => KIND_LABELS[kind] ?? kind;

  constructor() {
    effect(() => {
      const id = this.eventId();
      this.refreshKey();
      if (id) {
        void this.load();
      }
    });
  }

  async load(): Promise<void> {
    this.loading.set(true);
    this.error.set('');
    try {
      this.apply(await firstValueFrom(this.api.get(this.eventId())));
    } catch (err) {
      this.error.set(this.message(err, 'Could not load the publication status.'));
    } finally {
      this.loading.set(false);
    }
  }

  async publish(): Promise<void> {
    await this.run(() => this.api.publish(this.eventId()), 'Could not publish the schedule.');
  }

  async withdraw(): Promise<void> {
    this.confirmingWithdraw.set(false);
    await this.run(() => this.api.withdraw(this.eventId()), 'Could not withdraw the schedule.');
  }

  async copyLink(): Promise<void> {
    const link = this.link();
    if (!link) {
      return;
    }
    try {
      await navigator.clipboard.writeText(link);
      this.copied.set(true);
      setTimeout(() => this.copied.set(false), 2000);
    } catch {
      this.copied.set(false);
    }
  }

  private async run(call: () => ReturnType<PublishPanelService['publish']>, fallback: string): Promise<void> {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set('');
    try {
      this.apply(await firstValueFrom(call()));
      // Re-read so the change list reflects the new baseline.
      this.apply(await firstValueFrom(this.api.get(this.eventId())));
    } catch (err) {
      this.error.set(this.message(err, fallback));
    } finally {
      this.busy.set(false);
    }
  }

  private apply(pub: Publication): void {
    this.publication.set(pub);
    this.publicationChange.emit(pub);
  }

  private message(err: unknown, fallback: string): string {
    if (err instanceof HttpErrorResponse) {
      if (err.status === 404 && err.error?.code === 'NO_PLAN') {
        return 'Import volunteers first.';
      }
      if (err.status === 403) {
        return 'Only the event organizer can publish the schedule.';
      }
      if (err.status === 409 && err.error?.message) {
        return err.error.message;
      }
      if (err.status >= 500) {
        return 'Server error. Please try again.';
      }
    }
    return fallback;
  }
}
