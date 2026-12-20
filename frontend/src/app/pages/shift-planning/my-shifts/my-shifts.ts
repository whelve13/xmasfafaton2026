import { CommonModule, isPlatformBrowser } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Component, computed, inject, OnInit, PLATFORM_ID, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { QrCodeComponent } from '../../../common/components/qr-code/qr-code';
import { CertificatePreviewModalComponent } from '../../../common/components/certificate-preview-modal/certificate-preview-modal.component';
import { CertificateRenderInput } from '../../../core/utils/certificate-renderer';
import { CertificateBuilderService } from '../../../service/certificate-builder.service';
import { TranslatePipe } from '../../../common/pipes/translate-pipe';
import { TranslationService } from '../../../service/translation.service';
import {
  CoordinatedEvent,
  CoordinatorEventsComponent,
} from '../coordinator-events/coordinator-events';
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
  startDate?: string | null;
  location?: string | null;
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
  imports: [
    CommonModule,
    RouterLink,
    MatIconModule,
    QrCodeComponent,
    CertificatePreviewModalComponent,
    TranslatePipe,
    CoordinatorEventsComponent,
  ],
  templateUrl: './my-shifts.html',
  styleUrl: './my-shifts.scss',
})
export class MyShiftsComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly platformId = inject(PLATFORM_ID);
  private readonly swapsApi = inject(SwapsService);
  private readonly certificateBuilder = inject(CertificateBuilderService);
  private readonly i18n = inject(TranslationService);

  readonly loading = signal<boolean>(true);
  readonly errorMessage = signal<string | null>(null);
  readonly events = signal<MyEventItem[]>([]);
  readonly certificateModalData = signal<CertificateRenderInput | null>(null);
  readonly copiedCode = signal<string | null>(null);
  readonly swaps = signal<Record<string, SwapItem[]>>({});
  readonly swapRequiresApproval = signal<Record<string, boolean>>({});
  readonly swapBusy = signal<string | null>(null);
  readonly swapMessage = signal<string | null>(null);
  /** Events this person coordinates; the tabs appear only when there is at least one. */
  readonly coordinated = signal<CoordinatedEvent[]>([]);
  readonly tab = signal<'personal' | 'coordinating'>('personal');

  readonly totalEvents = computed(() => this.events().length);
  readonly totalShifts = computed(() =>
    this.events().reduce((sum, ev) => sum + ev.shifts.length, 0)
  );
  readonly totalMinutesAll = computed(() =>
    this.events().reduce((sum, ev) => sum + ev.totalMinutes, 0)
  );
  readonly totalHoursLabel = computed(() => formatTotalMinutes(this.totalMinutesAll()));

  readonly formatDuration = formatTotalMinutes;

  openCertificate(ev: MyEventItem): void {
    const hasPresent = ev.shifts.some((s) => s.status === 'PRESENT');
    const hasLate = ev.shifts.some((s) => s.status === 'LATE');
    const attendanceStatus = hasPresent ? 'PRESENT' : hasLate ? 'LATE' : 'PENDING';
    const input = this.certificateBuilder.buildInput({
      eventId: ev.eventId,
      title: ev.title?.trim() || this.i18n.translate('COORDINATOR.DASHBOARD.UNTITLED'),
      startTime: ev.startDate ?? null,
      location: ev.location ?? null,
      attendanceStatus,
      verifiedMinutes: ev.totalMinutes,
    });
    if (input) {
      this.certificateModalData.set(input);
    }
  }

  closeCertificate(): void {
    this.certificateModalData.set(null);
  }

  ngOnInit(): void {
    void this.loadMyShifts();
    void this.loadCoordinated();
  }

  /** Optional: a failure here leaves the personal view as it was, without tabs. */
  async loadCoordinated(): Promise<void> {
    try {
      const data = await firstValueFrom(
        this.http.get<CoordinatedEvent[]>(`${environment.apiUrl}/v1/shifts/coordinated`)
      );
      this.coordinated.set(data ?? []);
    } catch {
      this.coordinated.set([]);
    }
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
      this.errorMessage.set(this.i18n.translate('COORDINATOR.MY_SHIFTS.ERR_LOAD'));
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
      this.swapMessage.set(body?.message ?? this.i18n.translate('COORDINATOR.MY_SHIFTS.SWAP_ERR'));
      await this.loadSwaps();
    } finally {
      this.swapBusy.set(null);
    }
  }

  offerSeat(eventId: string, shiftId: string): Promise<void> {
    return this.runSwap(
      `offer:${shiftId}`,
      () => firstValueFrom(this.swapsApi.offer(eventId, shiftId)),
      this.i18n.translate('COORDINATOR.MY_SHIFTS.SWAP_OFFERED')
    );
  }

  withdrawOffer(eventId: string, swapId: string): Promise<void> {
    return this.runSwap(
      `cancel:${swapId}`,
      () => firstValueFrom(this.swapsApi.cancel(eventId, swapId)),
      this.i18n.translate('COORDINATOR.MY_SHIFTS.SWAP_WITHDRAWN')
    );
  }

  takeSeat(eventId: string, swap: SwapItem): Promise<void> {
    const approval = this.swapRequiresApproval()[eventId];
    return this.runSwap(
      `take:${swap.id}`,
      () => firstValueFrom(this.swapsApi.take(eventId, swap.id)),
      this.i18n.translate(
        approval ? 'COORDINATOR.MY_SHIFTS.SWAP_CLAIMED' : 'COORDINATOR.MY_SHIFTS.SWAP_TAKEN'
      )
    );
  }

  shiftCountLabel(count: number): string {
    return this.i18n.translate(
      count === 1 ? 'COORDINATOR.MY_SHIFTS.SHIFT_COUNT_ONE' : 'COORDINATOR.MY_SHIFTS.SHIFT_COUNT_OTHER',
      { count }
    );
  }

  formatDay(day: string): string {
    const clean = day.trim().toUpperCase();
    if (!clean) {
      return '';
    }
    const key = `COORDINATOR.DAY.${clean}`;
    const label = this.i18n.translate(key);
    return label === key ? clean.charAt(0) + clean.slice(1).toLowerCase() : label;
  }

  statusLabel(status: string): string {
    switch (status.toUpperCase()) {
      case 'PRESENT':
        return this.i18n.translate('COORDINATOR.MY_SHIFTS.STATUS_PRESENT');
      case 'LATE':
        return this.i18n.translate('COORDINATOR.MY_SHIFTS.STATUS_LATE');
      case 'ABSENT':
        return this.i18n.translate('COORDINATOR.MY_SHIFTS.STATUS_ABSENT');
      default:
        return this.i18n.translate('COORDINATOR.MY_SHIFTS.STATUS_SCHEDULED');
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
