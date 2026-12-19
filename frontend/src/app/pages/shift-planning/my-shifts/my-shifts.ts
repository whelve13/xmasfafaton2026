import { CommonModule, isPlatformBrowser } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Component, computed, inject, OnInit, PLATFORM_ID, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../../../environments/environment';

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
  imports: [CommonModule, RouterLink, MatIconModule],
  templateUrl: './my-shifts.html',
  styleUrl: './my-shifts.scss',
})
export class MyShiftsComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly platformId = inject(PLATFORM_ID);

  readonly loading = signal<boolean>(true);
  readonly errorMessage = signal<string | null>(null);
  readonly events = signal<MyEventItem[]>([]);
  readonly copiedCode = signal<string | null>(null);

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
    } catch {
      this.errorMessage.set('Could not load your assigned shifts right now. Please try again.');
    } finally {
      this.loading.set(false);
    }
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
