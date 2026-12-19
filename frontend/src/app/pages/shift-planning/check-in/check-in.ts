import { CommonModule, isPlatformBrowser } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, OnDestroy, OnInit, PLATFORM_ID, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ShiftWorkflowNavComponent } from '../shift-workflow-nav.component';
import { SwapPanelComponent } from '../swaps/swap-panel';
import {
  AttendanceStatus,
  CheckInService,
  HoursView,
  ReplacementCandidate,
  RosterEntry,
  RosterRow,
  RosterView,
} from './check-in.service';

export type StatusFilter = 'ALL' | AttendanceStatus;

interface UndoAction {
  shiftId: string;
  personId: string;
  label: string;
  previousStatus: AttendanceStatus;
  previousArrival: string | null;
  previousDeparture: string | null;
}

export function formatDuration(totalMinutes: number): string {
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

export function suggestLateTime(shiftStart: string): string {
  const match = /^(\d{2}):(\d{2})$/.exec(shiftStart.trim());
  if (!match) {
    return '09:15';
  }
  const total = Number(match[1]) * 60 + Number(match[2]) + 15;
  const h = Math.floor(total / 60) % 24;
  const m = total % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

@Component({
  selector: 'app-check-in',
  standalone: true,
  imports: [CommonModule, FormsModule, ShiftWorkflowNavComponent, SwapPanelComponent],
  templateUrl: './check-in.html',
  styleUrl: './check-in.scss',
})
export class CheckInComponent implements OnInit, OnDestroy {
  private readonly route = inject(ActivatedRoute);
  private readonly api = inject(CheckInService);
  private readonly platformId = inject(PLATFORM_ID);

  readonly eventId = signal<string>('');
  readonly loadingShifts = signal<boolean>(true);
  readonly loadingRoster = signal<boolean>(false);
  readonly errorMessage = signal<string | null>(null);
  readonly noticeMessage = signal<string | null>(null);

  readonly shifts = signal<RosterEntry[]>([]);
  readonly selectedShiftId = signal<string | null>(null);
  readonly roster = signal<RosterView | null>(null);
  readonly eventHours = signal<HoursView | null>(null);

  readonly searchQuery = signal<string>('');
  readonly statusFilter = signal<StatusFilter>('ALL');
  readonly savingIds = signal<ReadonlySet<string>>(new Set());

  readonly latePickerPersonId = signal<string | null>(null);
  readonly lateTimeInput = signal<string>('');

  readonly undoAction = signal<UndoAction | null>(null);

  readonly departurePickerPersonId = signal<string | null>(null);
  readonly departureInput = signal<string>('');

  readonly scannerOpen = signal<boolean>(false);
  readonly scannerStatus = signal<string | null>(null);
  readonly manualCode = signal<string>('');
  readonly scanBusy = signal<boolean>(false);
  private scanner: { stop(): Promise<void>; clear(): void; isScanning: boolean } | null = null;
  private lastScan: { code: string; at: number } | null = null;

  readonly replacementsShiftId = signal<string | null>(null);
  readonly loadingReplacements = signal<boolean>(false);
  readonly replacements = signal<ReplacementCandidate[]>([]);
  readonly coveringId = signal<string | null>(null);

  readonly filteredRows = computed(() => {
    const view = this.roster();
    if (!view) {
      return [];
    }
    const q = this.searchQuery().trim().toLowerCase();
    const filter = this.statusFilter();
    return view.rows.filter((row) => {
      if (filter !== 'ALL' && row.status !== filter) {
        return false;
      }
      if (q && !row.label.toLowerCase().includes(q)) {
        return false;
      }
      return true;
    });
  });

  readonly shiftTotalMinutes = computed(() => {
    const view = this.roster();
    if (!view) {
      return 0;
    }
    return view.rows.reduce((sum, row) => sum + row.minutes, 0);
  });

  readonly shiftTotalLabel = computed(() => formatDuration(this.shiftTotalMinutes()));

  readonly formatMinutes = formatDuration;

  ngOnInit(): void {
    const id = this.route.snapshot.paramMap.get('id') ?? this.route.snapshot.paramMap.get('eventId') ?? '';
    this.eventId.set(id);
    if (id) {
      void this.loadInitialData(id);
    } else {
      this.loadingShifts.set(false);
      this.errorMessage.set('Missing event ID in route.');
    }
  }

  async loadInitialData(eventId: string): Promise<void> {
    this.loadingShifts.set(true);
    this.errorMessage.set(null);
    try {
      const entries = await firstValueFrom(this.api.getRoster(eventId));
      this.shifts.set(entries);
      void this.refreshEventHours(eventId);
      if (entries.length > 0) {
        await this.selectShift(entries[0].shift.shiftId);
      } else {
        this.roster.set(null);
      }
    } catch (err) {
      this.errorMessage.set(this.extractError(err, 'Could not load shifts for check-in.'));
    } finally {
      this.loadingShifts.set(false);
    }
  }

  async selectShift(shiftId: string): Promise<void> {
    const id = this.eventId();
    if (!id) {
      return;
    }
    this.selectedShiftId.set(shiftId);
    this.latePickerPersonId.set(null);
    this.replacementsShiftId.set(null);
    this.replacements.set([]);
    this.loadingRoster.set(true);
    this.errorMessage.set(null);
    try {
      const view = await firstValueFrom(this.api.getShiftRoster(id, shiftId));
      this.applyRosterUpdate(view);
    } catch (err) {
      this.errorMessage.set(this.extractError(err, 'Could not load shift roster.'));
    } finally {
      this.loadingRoster.set(false);
    }
  }

  ngOnDestroy(): void {
    void this.stopScanner();
  }

  openDeparturePicker(row: RosterRow): void {
    this.departurePickerPersonId.set(row.personId);
    this.departureInput.set(row.departure ?? this.roster()?.shift.end ?? '');
    this.errorMessage.set(null);
  }

  cancelDeparturePicker(): void {
    this.departurePickerPersonId.set(null);
  }

  async saveDeparture(row: RosterRow, departure: string | null): Promise<void> {
    const id = this.eventId();
    const shiftId = this.selectedShiftId();
    if (!id || !shiftId || this.isSaving(row.personId)) {
      return;
    }
    const value = (departure ?? '').trim();
    if (value && !/^\d{2}:\d{2}$/.test(value)) {
      this.errorMessage.set('Please enter a valid departure time (HH:mm).');
      return;
    }
    this.setRowSaving(row.personId, true);
    this.errorMessage.set(null);
    try {
      const updatedRow = await firstValueFrom(
        this.api.markAttendance(id, {
          shiftId,
          personId: row.personId,
          status: row.status,
          arrival: row.arrival,
          departure: value || null,
          expectedRev: row.rev,
        })
      );
      this.applyRowUpdate(updatedRow);
      this.departurePickerPersonId.set(null);
      this.noticeMessage.set(value ? `Saved departure ${value} for ${row.label}.` : `Cleared departure for ${row.label}.`);
      void this.refreshEventHours(id);
    } catch (err) {
      if (err instanceof HttpErrorResponse && err.status === 409) {
        this.noticeMessage.set('This row was updated elsewhere. Reloaded latest attendance.');
        await this.selectShift(shiftId);
      } else {
        this.errorMessage.set(this.extractError(err, 'Could not save departure time.'));
      }
    } finally {
      this.setRowSaving(row.personId, false);
    }
  }

  async toggleScanner(): Promise<void> {
    if (this.scannerOpen()) {
      await this.stopScanner();
      this.scannerOpen.set(false);
      return;
    }
    this.scannerOpen.set(true);
    this.scannerStatus.set('Starting camera...');
    if (!isPlatformBrowser(this.platformId)) {
      return;
    }
    // Wait for the reader element to render.
    await new Promise<void>((resolve) => setTimeout(resolve, 0));
    try {
      const { Html5Qrcode } = await import('html5-qrcode');
      const reader = new Html5Qrcode('checkin-qr-reader');
      this.scanner = reader;
      await reader.start(
        { facingMode: 'environment' },
        { fps: 10, qrbox: 240 },
        (text) => void this.submitCode(text),
        () => undefined
      );
      this.scannerStatus.set('Point the camera at the volunteer QR code.');
    } catch {
      this.scanner = null;
      this.scannerStatus.set('Camera is not available. Enter the code below instead (HTTPS is needed for the camera).');
    }
  }

  async submitManualCode(): Promise<void> {
    const code = this.manualCode().trim();
    if (!code) {
      return;
    }
    const done = await this.submitCode(code);
    if (done) {
      this.manualCode.set('');
    }
  }

  async submitCode(raw: string): Promise<boolean> {
    const code = raw.trim();
    const id = this.eventId();
    const shiftId = this.selectedShiftId();
    const now = Date.now();
    if (!code || !id || !shiftId || this.scanBusy()) {
      return false;
    }
    if (this.lastScan && this.lastScan.code === code && now - this.lastScan.at < 4000) {
      return false;
    }
    this.lastScan = { code, at: now };
    this.scanBusy.set(true);
    this.errorMessage.set(null);
    try {
      const row = await firstValueFrom(this.api.scanCode(id, shiftId, code));
      this.applyRowUpdate(row);
      this.noticeMessage.set(`${row.label} is checked in (${row.status.toLowerCase()}).`);
      void this.refreshEventHours(id);
      return true;
    } catch (err) {
      this.errorMessage.set(this.extractError(err, 'Could not check in with this code.'));
      return false;
    } finally {
      this.scanBusy.set(false);
    }
  }

  private async stopScanner(): Promise<void> {
    const current = this.scanner;
    this.scanner = null;
    if (!current) {
      return;
    }
    try {
      if (current.isScanning) {
        await current.stop();
      }
      current.clear();
    } catch {
      // Camera already released.
    }
  }

  isSaving(personId: string): boolean {
    return this.savingIds().has(personId);
  }

  openLatePicker(row: RosterRow): void {
    const shiftStart = this.roster()?.shift.start ?? '09:00';
    this.latePickerPersonId.set(row.personId);
    this.lateTimeInput.set(row.arrival ?? suggestLateTime(shiftStart));
    this.errorMessage.set(null);
  }

  cancelLatePicker(): void {
    this.latePickerPersonId.set(null);
  }

  async markStatus(row: RosterRow, status: AttendanceStatus, arrival?: string | null): Promise<void> {
    const id = this.eventId();
    const shiftId = this.selectedShiftId();
    if (!id || !shiftId || this.isSaving(row.personId)) {
      return;
    }

    if (status === 'LATE' && (!arrival || !/^\d{2}:\d{2}$/.test(arrival.trim()))) {
      this.errorMessage.set('Please enter a valid arrival time (HH:mm) for a late check-in.');
      return;
    }

    this.setRowSaving(row.personId, true);
    this.errorMessage.set(null);
    this.noticeMessage.set(null);

    const previous: UndoAction = {
      shiftId,
      personId: row.personId,
      label: row.label,
      previousStatus: row.status,
      previousArrival: row.arrival,
      previousDeparture: row.departure,
    };

    try {
      const updatedRow = await firstValueFrom(
        this.api.markAttendance(id, {
          shiftId,
          personId: row.personId,
          status,
          arrival: status === 'LATE' ? arrival?.trim() : null,
          expectedRev: row.rev,
        })
      );
      this.applyRowUpdate(updatedRow);
      this.latePickerPersonId.set(null);
      if (status !== 'PENDING') {
        this.undoAction.set(previous);
      }
      void this.refreshEventHours(id);
    } catch (err) {
      if (err instanceof HttpErrorResponse && err.status === 409) {
        this.noticeMessage.set('This row was updated elsewhere. Reloaded latest attendance.');
        await this.selectShift(shiftId);
      } else {
        this.errorMessage.set(this.extractError(err, 'Could not update attendance.'));
      }
    } finally {
      this.setRowSaving(row.personId, false);
    }
  }

  async undoLastAction(): Promise<void> {
    const action = this.undoAction();
    const view = this.roster();
    if (!action || !view || action.shiftId !== view.shift.shiftId) {
      this.undoAction.set(null);
      return;
    }
    const currentRow = view.rows.find((r) => r.personId === action.personId);
    if (!currentRow) {
      this.undoAction.set(null);
      return;
    }
    this.undoAction.set(null);
    await this.markStatus(currentRow, action.previousStatus, action.previousArrival);
  }

  async openReplacements(): Promise<void> {
    const id = this.eventId();
    const shiftId = this.selectedShiftId();
    if (!id || !shiftId) {
      return;
    }
    this.replacementsShiftId.set(shiftId);
    this.loadingReplacements.set(true);
    this.errorMessage.set(null);
    try {
      const list = await firstValueFrom(this.api.getReplacements(id, shiftId));
      this.replacements.set(list);
    } catch (err) {
      this.errorMessage.set(this.extractError(err, 'Could not load eligible replacements.'));
    } finally {
      this.loadingReplacements.set(false);
    }
  }

  closeReplacements(): void {
    this.replacementsShiftId.set(null);
  }

  async assignReplacement(candidate: ReplacementCandidate): Promise<void> {
    const id = this.eventId();
    const shiftId = this.selectedShiftId();
    if (!id || !shiftId || this.coveringId()) {
      return;
    }
    this.coveringId.set(candidate.personId);
    this.errorMessage.set(null);
    try {
      const updated = await firstValueFrom(this.api.coverAbsence(id, shiftId, candidate.personId));
      this.applyRosterUpdate(updated);
      this.replacementsShiftId.set(null);
      this.noticeMessage.set(`Added ${candidate.name ?? candidate.label ?? 'volunteer'} to cover this shift.`);
      void this.refreshEventHours(id);
    } catch (err) {
      this.errorMessage.set(this.extractError(err, 'Could not assign replacement.'));
    } finally {
      this.coveringId.set(null);
    }
  }

  async downloadHoursCsv(): Promise<void> {
    const id = this.eventId();
    if (!id || !isPlatformBrowser(this.platformId)) {
      return;
    }
    this.errorMessage.set(null);
    try {
      const blob = await firstValueFrom(this.api.exportHoursCsv(id));
      const url = URL.createObjectURL(blob);
      const anchor = document.createElement('a');
      anchor.href = url;
      anchor.download = `hours-${id}.csv`;
      anchor.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      this.errorMessage.set(this.extractError(err, 'Could not export hours CSV.'));
    }
  }

  private applyRowUpdate(updatedRow: RosterRow): void {
    const current = this.roster();
    if (!current) {
      return;
    }
    const rows = current.rows.map((r) => (r.personId === updatedRow.personId ? updatedRow : r));
    const counts = {
      pending: rows.filter((r) => r.status === 'PENDING').length,
      present: rows.filter((r) => r.status === 'PRESENT').length,
      late: rows.filter((r) => r.status === 'LATE').length,
      absent: rows.filter((r) => r.status === 'ABSENT').length,
    };
    this.applyRosterUpdate({ ...current, rows, counts });
  }

  private applyRosterUpdate(view: RosterView): void {
    this.roster.set(view);
    this.shifts.update((entries) =>
      entries.map((entry) =>
        entry.shift.shiftId === view.shift.shiftId
          ? { ...entry, assigned: view.rows.length, counts: view.counts }
          : entry
      )
    );
  }

  private async refreshEventHours(eventId: string): Promise<void> {
    try {
      const hours = await firstValueFrom(this.api.getHours(eventId));
      this.eventHours.set(hours);
    } catch {
      this.eventHours.set(null);
    }
  }

  private setRowSaving(personId: string, saving: boolean): void {
    this.savingIds.update((prev) => {
      const next = new Set(prev);
      if (saving) {
        next.add(personId);
      } else {
        next.delete(personId);
      }
      return next;
    });
  }

  private extractError(err: unknown, fallback: string): string {
    if (err instanceof HttpErrorResponse) {
      const body = err.error as { message?: string } | null;
      if (body && typeof body.message === 'string' && body.message.trim().length > 0) {
        return body.message;
      }
    }
    return fallback;
  }
}
