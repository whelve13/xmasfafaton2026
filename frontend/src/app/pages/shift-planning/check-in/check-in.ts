import { CommonModule, isPlatformBrowser } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, OnDestroy, OnInit, PLATFORM_ID, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { TranslatePipe } from '../../../common/pipes/translate-pipe';
import { TranslationService } from '../../../service/translation.service';
import { scopeLabel } from '../coordinator-events/coordinator-events';
import { ShiftWorkflowNavComponent } from '../shift-workflow-nav.component';
import { SwapPanelComponent } from '../swaps/swap-panel';
import {
  AttendanceStatus,
  CheckInService,
  EventCapabilities,
  HoursView,
  LiveCoverage,
  ReplacementCandidate,
  RosterEntry,
  RosterRow,
  RosterView,
} from './check-in.service';

/** The absent volunteer whose seat is being filled. */
export interface ReplaceTarget {
  shiftId: string;
  personId: string;
  label: string;
}

/** Server codes after which the absence or the candidate list changed: reload, then say why. */
const REPLACE_CONFLICTS: Record<string, string> = {
  VACANCY_ALREADY_FILLED: 'COORDINATOR.REPLACE.ALREADY_COVERED',
  NOT_ABSENT: 'COORDINATOR.REPLACE.NOT_ABSENT',
  NO_REPLACEMENT_NEEDED: 'COORDINATOR.REPLACE.FULL',
  CAPACITY_EXCEEDED_WITH_REPLACEMENT: 'COORDINATOR.REPLACE.FULL',
  NOT_ELIGIBLE: 'COORDINATOR.REPLACE.NOT_ELIGIBLE',
  NOT_AVAILABLE: 'COORDINATOR.REPLACE.NOT_ELIGIBLE',
  ALREADY_ASSIGNED: 'COORDINATOR.REPLACE.NOT_ELIGIBLE',
  ALREADY_REPLACING: 'COORDINATOR.REPLACE.NOT_ELIGIBLE',
  MARKED_ABSENT: 'COORDINATOR.REPLACE.NOT_ELIGIBLE',
  STALE_PLAN: 'COORDINATOR.REPLACE.STALE',
  STALE_REVISION: 'COORDINATOR.REPLACE.STALE',
};

/** Codes that close the panel: the absence itself is no longer open. */
const ABSENCE_CLOSED = new Set([
  'VACANCY_ALREADY_FILLED',
  'NOT_ABSENT',
  'NO_REPLACEMENT_NEEDED',
  'CAPACITY_EXCEEDED_WITH_REPLACEMENT',
]);

function errorCode(err: unknown): string | undefined {
  if (err instanceof HttpErrorResponse) {
    const body = err.error as { code?: string } | null;
    return body && typeof body === 'object' ? body.code : undefined;
  }
  return undefined;
}

function isForbidden(err: unknown): boolean {
  return err instanceof HttpErrorResponse && err.status === 403;
}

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
  imports: [
    CommonModule,
    FormsModule,
    RouterLink,
    TranslatePipe,
    ShiftWorkflowNavComponent,
    SwapPanelComponent,
  ],
  templateUrl: './check-in.html',
  styleUrl: './check-in.scss',
})
export class CheckInComponent implements OnInit, OnDestroy {
  private readonly route = inject(ActivatedRoute);
  private readonly api = inject(CheckInService);
  private readonly platformId = inject(PLATFORM_ID);
  private readonly i18n = inject(TranslationService);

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
  readonly manualEntryOpen = signal<boolean>(false);
  readonly scannerStatus = signal<string | null>(null);
  readonly manualCode = signal<string>('');
  readonly scanBusy = signal<boolean>(false);
  private scanner: { stop(): Promise<void>; clear(): void; isScanning: boolean } | null = null;
  private lastScan: { code: string; at: number } | null = null;

  /** What the server lets this person do here; organizer tools stay hidden until it says so. */
  readonly capabilities = signal<EventCapabilities | null>(null);
  /** Set when the server refuses access: the coordinator grant was revoked or never existed. */
  readonly accessEnded = signal<'revoked' | 'none' | null>(null);
  readonly coverage = signal<LiveCoverage | null>(null);

  readonly replaceTarget = signal<ReplaceTarget | null>(null);
  readonly loadingReplacements = signal<boolean>(false);
  readonly replacements = signal<ReplacementCandidate[]>([]);
  readonly coveringId = signal<string | null>(null);
  private replaceRequest = 0;

  readonly coordinatorMode = computed(() => this.capabilities()?.role === 'COORDINATOR');
  readonly scopeText = computed(() => {
    const caps = this.capabilities();
    if (!caps) return '';
    const { key, params } = scopeLabel(caps);
    return this.i18n.translate(key, params);
  });
  readonly missingCheckIns = computed(() =>
    Math.max(0, (this.coverage()?.minRequired ?? 0) - this.checkedInCount())
  );
  readonly checkedInCount = computed(() => {
    const cov = this.coverage();
    if (!cov) return 0;
    return cov.actualAttendanceCount ?? cov.presentCount + cov.lateCount;
  });
  readonly pendingArrivalsCount = computed(() => {
    const cov = this.coverage();
    if (!cov) return 0;
    return cov.pendingCount + (cov.replacementsAwaitingCheckIn ?? 0);
  });
  readonly understaffed = computed(() => (this.coverage()?.remainingReplacementNeed ?? 0) > 0);

  statusText(status: string): string {
    return this.i18n.translate(`COORDINATOR.CHECKIN.STATUS_${status.toUpperCase()}`);
  }

  tabCheckedInLabel(entry: RosterEntry): string {
    return this.i18n.translate('COORDINATOR.CHECKIN.TAB_CHECKED_IN', {
      present: entry.counts.present + entry.counts.late,
      total: entry.expectedStaffing ?? entry.assigned,
    });
  }

  understaffedText(count: number): string {
    return this.i18n.translate(
      count === 1 ? 'COORDINATOR.CHECKIN.UNDERSTAFFED_ONE' : 'COORDINATOR.CHECKIN.UNDERSTAFFED_OTHER',
      { count }
    );
  }

  uncoveredText(count: number): string {
    return this.i18n.translate(
      count === 1 ? 'COORDINATOR.CHECKIN.UNCOVERED_ONE' : 'COORDINATOR.CHECKIN.UNCOVERED_OTHER',
      { count }
    );
  }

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
      this.errorMessage.set(this.i18n.translate('COORDINATOR.CHECKIN.ERR_MISSING_EVENT'));
    }
  }

  async loadInitialData(eventId: string): Promise<void> {
    this.loadingShifts.set(true);
    this.errorMessage.set(null);
    try {
      const caps = await firstValueFrom(this.api.getCapabilities(eventId));
      this.capabilities.set(caps);
      if (!caps.recordAttendance) {
        this.endAccess('none');
        return;
      }
    } catch (err) {
      if (isForbidden(err)) {
        this.endAccess('none');
        this.loadingShifts.set(false);
        return;
      }
      // Unknown rights: keep check-in, leave every organizer tool hidden.
      this.capabilities.set(null);
    }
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
      if (!this.lostAccess(err)) {
        this.errorMessage.set(this.extractError(err, this.i18n.translate('COORDINATOR.CHECKIN.ERR_LOAD_SHIFTS')));
      }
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
    this.closeReplacements();
    this.coverage.set(null);
    this.loadingRoster.set(true);
    this.errorMessage.set(null);
    try {
      const view = await firstValueFrom(this.api.getShiftRoster(id, shiftId));
      this.applyRosterUpdate(view);
      void this.refreshCoverage(shiftId);
    } catch (err) {
      if (!this.lostAccess(err)) {
        this.errorMessage.set(this.extractError(err, this.i18n.translate('COORDINATOR.CHECKIN.ERR_LOAD_ROSTER')));
      }
    } finally {
      this.loadingRoster.set(false);
    }
  }

  /** Reloads the roster and coverage of the open shift without the loading state. */
  async refreshShift(shiftId: string): Promise<void> {
    const id = this.eventId();
    if (!id || this.selectedShiftId() !== shiftId) return;
    try {
      const view = await firstValueFrom(this.api.getShiftRoster(id, shiftId));
      if (this.selectedShiftId() === shiftId) this.applyRosterUpdate(view);
    } catch (err) {
      this.lostAccess(err);
    }
    await this.refreshCoverage(shiftId);
  }

  async refreshCoverage(shiftId: string): Promise<void> {
    const id = this.eventId();
    if (!id) return;
    try {
      const view = await firstValueFrom(this.api.getLiveCoverage(id, shiftId));
      if (this.selectedShiftId() === shiftId) this.coverage.set(view);
    } catch (err) {
      if (!this.lostAccess(err) && this.selectedShiftId() === shiftId) this.coverage.set(null);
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
      this.errorMessage.set(this.i18n.translate('COORDINATOR.CHECKIN.ERR_INVALID_TIME'));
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
      this.noticeMessage.set(
        value
          ? this.i18n.translate('COORDINATOR.CHECKIN.DEPARTURE_SAVED', { time: value, name: row.label })
          : this.i18n.translate('COORDINATOR.CHECKIN.DEPARTURE_CLEARED', { name: row.label })
      );
      void this.refreshEventHours(id);
    } catch (err) {
      if (this.lostAccess(err)) {
        return;
      } else if (err instanceof HttpErrorResponse && err.status === 409) {
        this.noticeMessage.set(this.i18n.translate('COORDINATOR.CHECKIN.CONFLICT_RELOADED'));
        await this.selectShift(shiftId);
      } else {
        this.errorMessage.set(this.extractError(err, this.i18n.translate('COORDINATOR.CHECKIN.ERR_SAVE_DEPARTURE')));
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
    this.scannerStatus.set(this.i18n.translate('COORDINATOR.CHECKIN.SCANNER_STARTING'));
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
      this.scannerStatus.set(this.i18n.translate('COORDINATOR.CHECKIN.SCANNER_HINT'));
    } catch {
      this.scanner = null;
      this.scannerStatus.set(this.i18n.translate('COORDINATOR.CHECKIN.SCANNER_UNAVAILABLE'));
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
      this.noticeMessage.set(
        this.i18n.translate('COORDINATOR.CHECKIN.SCANNER_OK', {
          name: row.label,
          status: this.statusText(row.status),
        })
      );
      void this.refreshEventHours(id);
      void this.refreshCoverage(shiftId);
      return true;
    } catch (err) {
      if (!this.lostAccess(err)) {
        this.errorMessage.set(this.extractError(err, this.i18n.translate('COORDINATOR.CHECKIN.ERR_SCAN')));
      }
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
      this.errorMessage.set(this.i18n.translate('COORDINATOR.CHECKIN.ERR_INVALID_LATE'));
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
      // The person being replaced came back: their absence is no longer open.
      if (this.replaceTarget()?.personId === row.personId && status !== 'ABSENT') {
        this.closeReplacements();
      }
      void this.refreshEventHours(id);
      // Absences and replacements change who covers whom on other rows: read them back.
      if (row.replacing || row.coveredBy || status === 'ABSENT' || row.status === 'ABSENT') {
        void this.refreshShift(shiftId);
      } else {
        void this.refreshCoverage(shiftId);
      }
    } catch (err) {
      if (this.lostAccess(err)) {
        return;
      }
      if (err instanceof HttpErrorResponse && err.status === 409) {
        this.noticeMessage.set(this.i18n.translate('COORDINATOR.CHECKIN.CONFLICT_RELOADED'));
        await this.selectShift(shiftId);
      } else {
        this.errorMessage.set(this.extractError(err, this.i18n.translate('COORDINATOR.CHECKIN.ERR_UPDATE')));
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

  /** Opens the ranked list for one absent volunteer. Several absences are handled one at a time. */
  async openReplacements(absent: { personId: string; label: string }): Promise<void> {
    const id = this.eventId();
    const shiftId = this.selectedShiftId();
    if (!id || !shiftId || this.coveringId()) {
      return;
    }
    const request = ++this.replaceRequest;
    this.replaceTarget.set({ shiftId, personId: absent.personId, label: absent.label });
    this.replacements.set([]);
    this.loadingReplacements.set(true);
    this.errorMessage.set(null);
    try {
      const list = await firstValueFrom(this.api.getReplacements(id, shiftId, absent.personId));
      if (request === this.replaceRequest) {
        // Kept in the server's order: it is the ranking, not an alphabetical list.
        this.replacements.set(list);
      }
    } catch (err) {
      if (request === this.replaceRequest) await this.replacementFailed(err, shiftId);
    } finally {
      if (request === this.replaceRequest) this.loadingReplacements.set(false);
    }
  }

  /** The understaffed banner opens the first absence that still has no replacement. */
  async findFirstReplacement(): Promise<void> {
    const first = this.coverage()?.uncoveredAbsentVolunteers[0];
    if (!first) return;
    this.statusFilter.set('ALL');
    this.searchQuery.set('');
    await this.openReplacements(first);
    if (isPlatformBrowser(this.platformId)) {
      document.getElementById(`row-${first.personId}`)?.scrollIntoView({ block: 'center' });
    }
  }

  closeReplacements(): void {
    this.replaceRequest++;
    this.replaceTarget.set(null);
    this.replacements.set([]);
    this.loadingReplacements.set(false);
  }

  async assignReplacement(candidate: ReplacementCandidate): Promise<void> {
    const id = this.eventId();
    const target = this.replaceTarget();
    if (!id || !target || this.coveringId()) {
      return;
    }
    this.coveringId.set(candidate.personId);
    this.errorMessage.set(null);
    try {
      const updated = await firstValueFrom(
        this.api.coverAbsence(id, target.shiftId, candidate.personId, target.personId)
      );
      if (this.selectedShiftId() === target.shiftId) this.applyRosterUpdate(updated);
      this.closeReplacements();
      this.noticeMessage.set(
        this.i18n.translate('COORDINATOR.REPLACE.DONE', { name: candidate.label, absent: target.label })
      );
      void this.refreshEventHours(id);
      void this.refreshCoverage(target.shiftId);
    } catch (err) {
      this.coveringId.set(null);
      await this.replacementFailed(err, target.shiftId);
    } finally {
      this.coveringId.set(null);
    }
  }

  private async replacementFailed(err: unknown, shiftId: string): Promise<void> {
    if (this.lostAccess(err)) return;
    const code = errorCode(err);
    const key = code ? REPLACE_CONFLICTS[code] : undefined;
    if (!key) {
      this.errorMessage.set(this.extractError(err, this.i18n.translate('COORDINATOR.REPLACE.FAILED')));
      return;
    }
    this.noticeMessage.set(this.i18n.translate(key));
    const target = this.replaceTarget();
    if (code && ABSENCE_CLOSED.has(code)) {
      this.closeReplacements();
      await this.refreshShift(shiftId);
    } else {
      await this.refreshShift(shiftId);
      if (target) await this.openReplacements(target);
    }
  }

  dayName(day: string): string {
    const key = `COORDINATOR.DAY.${day}`;
    const label = this.i18n.translate(key);
    return label === key ? day : label;
  }

  reasonKey(code: string): string {
    return `COORDINATOR.REPLACE.REASON.${code}`;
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
      this.errorMessage.set(this.extractError(err, this.i18n.translate('COORDINATOR.CHECKIN.ERR_EXPORT')));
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
    const cov = this.coverage();
    this.shifts.update((entries) =>
      entries.map((entry) =>
        entry.shift.shiftId === view.shift.shiftId
          ? {
              ...entry,
              assigned: view.rows.length,
              counts: view.counts,
              expectedStaffing: cov?.expectedEffectiveStaffing ?? entry.expectedStaffing,
              replacements: cov?.confirmedReplacements ?? entry.replacements,
              remainingNeed: cov?.remainingReplacementNeed ?? entry.remainingNeed,
            }
          : entry
      )
    );
  }

  private async refreshEventHours(eventId: string): Promise<void> {
    if (!this.capabilities()?.eventHours) {
      this.eventHours.set(null);
      return;
    }
    try {
      const hours = await firstValueFrom(this.api.getHours(eventId));
      this.eventHours.set(hours);
    } catch {
      this.eventHours.set(null);
    }
  }

  /** A 403 means the grant is gone: drop everything shown and say so. Returns true when it was one. */
  private lostAccess(err: unknown): boolean {
    if (!isForbidden(err)) return false;
    this.endAccess(this.capabilities()?.role === 'COORDINATOR' ? 'revoked' : 'none');
    return true;
  }

  private endAccess(reason: 'revoked' | 'none'): void {
    this.accessEnded.set(reason);
    this.closeReplacements();
    this.shifts.set([]);
    this.roster.set(null);
    this.coverage.set(null);
    this.eventHours.set(null);
    this.undoAction.set(null);
    this.selectedShiftId.set(null);
    this.errorMessage.set(null);
    this.noticeMessage.set(null);
    this.loadingShifts.set(false);
    this.loadingRoster.set(false);
    if (this.scannerOpen()) {
      this.scannerOpen.set(false);
      void this.stopScanner();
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
