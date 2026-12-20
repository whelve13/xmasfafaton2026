import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { TranslatePipe } from '../../../common/pipes/translate-pipe';
import { TranslationService } from '../../../service/translation.service';
import { ShiftSwapService, SwapList, SwapView } from './swap.service';

export type SwapMode = 'volunteer' | 'operator';

export function swapErrorMessage(err: unknown, fallback: string): string {
  if (err instanceof HttpErrorResponse) {
    const body = err.error as { message?: string } | null;
    if (body && typeof body.message === 'string' && body.message.trim()) {
      return body.message;
    }
  }
  return fallback;
}

export function swapStatusLabel(swap: SwapView): string {
  switch (swap.status) {
    case 'OPEN':
      return 'Open';
    case 'CLAIMED':
      return swap.claimedBy ? `Claimed by ${swap.claimedBy}` : 'Claimed';
    case 'DONE':
      return swap.takenBy ? `Taken by ${swap.takenBy}` : 'Done';
    default:
      return 'Cancelled';
  }
}

@Component({
  selector: 'app-swap-panel',
  standalone: true,
  imports: [TranslatePipe],
  template: `
    @if (!hidden()) {
      <section class="swap-panel" [attr.aria-label]="'COORDINATOR.SWAPS.TITLE' | translate">
        <header class="swap-head">
          <h3>{{ 'COORDINATOR.SWAPS.TITLE' | translate }}</h3>
          @if (canConfigure()) {
            <label class="approval-toggle">
              <input
                type="checkbox"
                [checked]="requireApproval()"
                [disabled]="busyId() !== null"
                (change)="toggleApproval($any($event.target).checked)"
              />
              {{ 'COORDINATOR.SWAPS.APPROVAL_TOGGLE' | translate }}
            </label>
          }
        </header>

        @if (error(); as err) {
          <p class="swap-error" role="alert">{{ err }}</p>
        }
        @if (notice(); as note) {
          <p class="swap-notice" role="status">{{ note }}</p>
        }

        @if (loading()) {
          <p class="swap-empty">{{ 'COORDINATOR.SWAPS.LOADING' | translate }}</p>
        } @else if (active().length === 0) {
          <p class="swap-empty">{{ 'COORDINATOR.SWAPS.EMPTY' | translate }}</p>
        } @else {
          <ul class="swap-list">
            @for (swap of active(); track swap.id) {
              <li class="swap-item">
                <div class="swap-info">
                  <strong>{{ swap.shift.post }}</strong>
                  <span>{{ dayName(swap.shift.day) }}, {{ swap.shift.start }}–{{ swap.shift.end }}</span>
                  <span class="swap-meta">
                    {{ 'COORDINATOR.SWAPS.OFFERED_BY' | translate: { name: swap.mine ? ('COORDINATOR.SWAPS.YOU' | translate) : swap.offeredBy } }} ·
                    <span class="swap-status" [attr.data-status]="swap.status">{{ localizedStatus(swap) }}</span>
                  </span>
                </div>
                <div class="swap-actions">
                  @if (mode() === 'volunteer') {
                    @if (swap.canTake) {
                      <button type="button" class="swap-btn primary" [disabled]="busyId() !== null" (click)="take(swap)">
                        {{ 'COORDINATOR.SWAPS.TAKE' | translate }}
                      </button>
                    }
                    @if (swap.mine) {
                      <button type="button" class="swap-btn" [disabled]="busyId() !== null" (click)="cancel(swap)">
                        {{ 'COORDINATOR.SWAPS.CANCEL_OFFER' | translate }}
                      </button>
                    }
                  } @else {
                    @if (swap.status === 'CLAIMED') {
                      <button type="button" class="swap-btn primary" [disabled]="busyId() !== null" (click)="approve(swap)">
                        {{ 'COORDINATOR.SWAPS.APPROVE' | translate }}
                      </button>
                      <button type="button" class="swap-btn" [disabled]="busyId() !== null" (click)="reject(swap)">
                        {{ 'COORDINATOR.SWAPS.REJECT' | translate }}
                      </button>
                    }
                    <button type="button" class="swap-btn" [disabled]="busyId() !== null" (click)="cancel(swap)">
                      {{ 'COORDINATOR.SWAPS.CANCEL' | translate }}
                    </button>
                  }
                </div>
              </li>
            }
          </ul>
        }
      </section>
    }
  `,
  styles: `
    .swap-panel {
      margin-top: 1rem;
      padding: 0.9rem 1rem;
      border: 1px solid var(--color-subtle-edge, #e0e0e1);
      border-radius: 12px;
      background: var(--color-warm-canvas, #f5f7fa);
    }
    .swap-head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0.5rem;
    }
    .swap-head h3 {
      margin: 0;
      font-size: 1rem;
      color: var(--color-ink, #0b1641);
    }
    .approval-toggle {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      font-size: 0.84rem;
      font-weight: 600;
    }
    .swap-list {
      list-style: none;
      margin: 0.7rem 0 0;
      padding: 0;
      display: grid;
      gap: 0.6rem;
    }
    .swap-item {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0.6rem;
      padding: 0.65rem 0.8rem;
      border-radius: 10px;
      background: #fff;
      border: 1px solid var(--color-subtle-edge, #e0e0e1);
    }
    .swap-info {
      display: grid;
      gap: 0.1rem;
      font-size: 0.86rem;
    }
    .swap-meta {
      color: var(--color-muted, #4b4c52);
      font-size: 0.8rem;
    }
    .swap-status[data-status='CLAIMED'] {
      color: #8a5a00;
      font-weight: 700;
    }
    .swap-actions {
      display: flex;
      gap: 0.4rem;
      flex-wrap: wrap;
    }
    .swap-btn {
      min-height: 40px;
      padding: 0 0.9rem;
      border-radius: 8px;
      border: 1px solid var(--color-blue, #0067cc);
      background: #fff;
      color: var(--color-blue, #0067cc);
      font-weight: 700;
      font-size: 0.84rem;
      cursor: pointer;
    }
    .swap-btn.primary {
      background: var(--color-blue, #0067cc);
      color: #fff;
    }
    .swap-btn:disabled {
      opacity: 0.55;
      cursor: not-allowed;
    }
    .swap-empty {
      margin: 0.6rem 0 0;
      font-size: 0.86rem;
      color: var(--color-muted, #4b4c52);
    }
    .swap-error {
      margin: 0.6rem 0 0;
      color: #b00020;
      font-size: 0.86rem;
    }
    .swap-notice {
      margin: 0.6rem 0 0;
      color: #1b6e3c;
      font-size: 0.86rem;
    }
  `,
})
export class SwapPanelComponent {
  private readonly api = inject(ShiftSwapService);
  private readonly i18n = inject(TranslationService);

  readonly eventId = input.required<string>();
  readonly mode = input<SwapMode>('volunteer');
  readonly canConfigure = input<boolean>(false);
  /** Change this value to make the panel reload (for example after offering a shift). */
  readonly refreshKey = input<number>(0);

  readonly loading = signal(true);
  readonly hidden = signal(false);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);
  readonly busyId = signal<string | null>(null);
  readonly data = signal<SwapList>({ requireApproval: false, swaps: [] });

  readonly requireApproval = computed(() => this.data().requireApproval);
  readonly active = computed(() =>
    this.data().swaps.filter((s) => s.status === 'OPEN' || s.status === 'CLAIMED')
  );

  readonly label = swapStatusLabel;

  constructor() {
    effect(() => {
      const id = this.eventId();
      this.refreshKey();
      if (id) {
        void this.reload(id);
      }
    });
  }

  dayName(day: string): string {
    const key = `COORDINATOR.DAY.${day.toUpperCase()}`;
    const label = this.i18n.translate(key);
    return label === key ? day : label;
  }

  localizedStatus(swap: SwapView): string {
    switch (swap.status) {
      case 'OPEN':
        return this.i18n.translate('COORDINATOR.SWAPS.STATUS_OPEN');
      case 'CLAIMED':
        return swap.claimedBy
          ? this.i18n.translate('COORDINATOR.SWAPS.STATUS_CLAIMED_BY', { name: swap.claimedBy })
          : this.i18n.translate('COORDINATOR.SWAPS.STATUS_CLAIMED');
      case 'DONE':
        return swap.takenBy
          ? this.i18n.translate('COORDINATOR.SWAPS.STATUS_TAKEN_BY', { name: swap.takenBy })
          : this.i18n.translate('COORDINATOR.SWAPS.STATUS_DONE');
      default:
        return this.i18n.translate('COORDINATOR.SWAPS.STATUS_CANCELLED');
    }
  }

  async reload(eventId = this.eventId()): Promise<void> {
    try {
      this.data.set(await firstValueFrom(this.api.list(eventId)));
      this.hidden.set(false);
    } catch (err) {
      // Not a participant or coordinator of this event: nothing to show.
      if (err instanceof HttpErrorResponse && (err.status === 403 || err.status === 404)) {
        this.hidden.set(true);
      } else {
        this.error.set(swapErrorMessage(err, this.i18n.translate('COORDINATOR.SWAPS.ERR_LOAD')));
      }
    } finally {
      this.loading.set(false);
    }
  }

  take(swap: SwapView): Promise<void> {
    return this.run(swap.id, () => this.api.take(this.eventId(), swap.id), this.i18n.translate('COORDINATOR.SWAPS.NOTICE_TAKEN'));
  }

  approve(swap: SwapView): Promise<void> {
    return this.run(swap.id, () => this.api.approve(this.eventId(), swap.id), this.i18n.translate('COORDINATOR.SWAPS.NOTICE_APPROVED'));
  }

  reject(swap: SwapView): Promise<void> {
    return this.run(swap.id, () => this.api.reject(this.eventId(), swap.id), this.i18n.translate('COORDINATOR.SWAPS.NOTICE_REJECTED'));
  }

  cancel(swap: SwapView): Promise<void> {
    return this.run(swap.id, () => this.api.cancel(this.eventId(), swap.id), this.i18n.translate('COORDINATOR.SWAPS.NOTICE_CANCELLED'));
  }

  toggleApproval(value: boolean): Promise<void> {
    return this.run('settings', () => this.api.setApproval(this.eventId(), value), this.i18n.translate('COORDINATOR.SWAPS.NOTICE_SETTING'));
  }

  private async run(busy: string, call: () => ReturnType<ShiftSwapService['cancel']>, done: string): Promise<void> {
    if (this.busyId()) {
      return;
    }
    this.busyId.set(busy);
    this.error.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(call());
      this.notice.set(done);
    } catch (err) {
      this.error.set(swapErrorMessage(err, this.i18n.translate('COORDINATOR.SWAPS.ERR_UPDATE')));
    } finally {
      this.busyId.set(null);
      await this.reload();
    }
  }
}
