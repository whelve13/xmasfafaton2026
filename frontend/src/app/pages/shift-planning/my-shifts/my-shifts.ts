import { CommonModule, isPlatformBrowser } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Component, computed, inject, OnInit, PLATFORM_ID, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { QrCodeComponent } from '../../../common/components/qr-code/qr-code';
import { SwapItem, SwapsService } from './swaps.service';

export interface VolunteerShiftInfo {
  shiftId: string;
  day: string;
  start: string;
  end: string;
  post: string;
  min: number;
  max: number;
}

export interface MyShiftItem {
  shift: VolunteerShiftInfo;
  status: string;
  minutes: number;
  checkInCode: string | null;
}

export interface MyEventItem {
  eventId: string;
  title: string | null;
  shifts: MyShiftItem[];
  totalMinutes: number;
  total: string;
}

function formatTotalMinutes(totalMinutes: number): string {
  const safe = Math.max(0, Math.round(totalMinutes));
  const hours = Math.floor(safe / 60);
  const mins = safe % 60;
  if (hours === 0) {
    return `${mins} min`;
  }
  if (mins === 0) {
    return `${hours} h`;
  }
  return `${hours} h ${mins} min`;
}

@Component({
  selector: 'app-my-shifts',
  standalone: true,
  imports: [CommonModule, RouterLink, MatIconModule, QrCodeComponent],
  templateUrl: './my-shifts.html',
  styleUrl: './my-shifts.scss',
})
export class MyShiftsComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly platformId = inject(PLATFORM_ID);
  private readonly swapsApi = inject(SwapsService);

  readonly loading = signal<boolean>(true);
  readonly errorMessage = signal<string | null>(null);
  readonly events = signal<MyEventItem[]>([]);
  readonly copiedCode = signal<string | null>(null);
  readonly swaps = signal<Record<string, SwapItem[]>>({});
  readonly swapRequiresApproval = signal<Record<string, boolean>>({});
  readonly swapBusy = signal<string | null>(null);
  readonly swapMessage = signal<string | null>(null);

  readonly totalEvents = computed(() => this.events().length);
  readonly totalShifts = computed(() =>
    this.events().reduce((sum, ev) => sum + ev.shifts.length, 0)
  );
  readonly totalMinutesAll = computed(() =>
    this.events().reduce((sum, ev) => sum + ev.totalMinutes, 0)
  );
  readonly totalHoursLabel = computed(() => formatTotalMinutes(this.totalMinutesAll()));

  readonly formatDuration = formatTotalMinutes;

  ngOnInit(): void {
    void this.loadMyShifts();
  }

  async loadMyShifts(): Promise<void> {
    this.loading.set(true);
    this.errorMessage.set(null);
    try {
      const data = await firstValueFrom(
        this.http.get<MyEventItem[]>(`${environment.apiUrl}/v1/shifts/mine`)
      );
      this.events.set(data ?? []);
      await this.loadSwaps();
    } catch {
      this.errorMessage.set('Could not load your assigned shifts right now. Please try again.');
    } finally {
      this.loading.set(false);
    }
  }

  /** Swaps are optional: a failure here must never hide the volunteer's own shifts. */
  async loadSwaps(): Promise<void> {
    const byEvent: Record<string, SwapItem[]> = {};
    const approval: Record<string, boolean> = {};
    await Promise.all(
      this.events().map(async (ev) => {
        try {
          const list = await firstValueFrom(this.swapsApi.list(ev.eventId));
          byEvent[ev.eventId] = list.swaps.filter((s) => s.status === 'OPEN' || s.status === 'CLAIMED');
          approval[ev.eventId] = list.requireApproval;
        } catch {
          byEvent[ev.eventId] = [];
        }
      })
    );
    this.swaps.set(byEvent);
    this.swapRequiresApproval.set(approval);
  }

  eventSwaps(eventId: string): SwapItem[] {
    return this.swaps()[eventId] ?? [];
  }

  /** Seats other volunteers gave up that this volunteer could take. */
  takeable(eventId: string): SwapItem[] {
    return this.eventSwaps(eventId).filter((s) => !s.mine && s.canTake && s.status === 'OPEN');
  }

  myOffer(eventId: string, shiftId: string): SwapItem | undefined {
    return this.eventSwaps(eventId).find((s) => s.mine && s.shift.shiftId === shiftId);
  }

  canOffer(item: MyShiftItem): boolean {
    return !['PRESENT', 'LATE', 'ABSENT'].includes(item.status.toUpperCase());
  }

  private async runSwap(key: string, action: () => Promise<unknown>, done: string): Promise<void> {
    if (this.swapBusy()) {
      return;
    }
    this.swapBusy.set(key);
    this.swapMessage.set(null);
    try {
      await action();
      this.swapMessage.set(done);
      await this.loadMyShifts();
    } catch (error) {
      const body = (error as { error?: { message?: string } })?.error;
      this.swapMessage.set(body?.message ?? 'That swap could not be completed. Please refresh and try again.');
      await this.loadSwaps();
    } finally {
      this.swapBusy.set(null);
    }
  }

  offerSeat(eventId: string, shiftId: string): Promise<void> {
    return this.runSwap(
      `offer:${shiftId}`,
      () => firstValueFrom(this.swapsApi.offer(eventId, shiftId)),
      'Your seat is offered. It stays yours until someone takes it.'
    );
  }

  withdrawOffer(eventId: string, swapId: string): Promise<void> {
    return this.runSwap(
      `cancel:${swapId}`,
      () => firstValueFrom(this.swapsApi.cancel(eventId, swapId)),
      'Offer withdrawn.'
    );
  }

  takeSeat(eventId: string, swap: SwapItem): Promise<void> {
    const approval = this.swapRequiresApproval()[eventId];
    return this.runSwap(
      `take:${swap.id}`,
      () => firstValueFrom(this.swapsApi.take(eventId, swap.id)),
      approval ? 'Requested. A coordinator still has to approve it.' : 'The shift is yours now.'
    );
  }

  formatDay(day: string): string {
    const clean = day.trim();
    if (!clean) {
      return '';
    }
    return clean.charAt(0).toUpperCase() + clean.slice(1).toLowerCase();
  }

  statusLabel(status: string): string {
    switch (status.toUpperCase()) {
      case 'PRESENT':
        return 'Present';
      case 'LATE':
        return 'Late';
      case 'ABSENT':
        return 'Absent';
      default:
        return 'Scheduled';
    }
  }

  async copyCode(code: string): Promise<void> {
    if (!isPlatformBrowser(this.platformId)) {
      return;
    }
    try {
      await navigator.clipboard.writeText(code);
      this.copiedCode.set(code);
      setTimeout(() => {
        if (this.copiedCode() === code) {
          this.copiedCode.set(null);
        }
      }, 2000);
    } catch {
      this.copiedCode.set(null);
    }
  }
}
