import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';

export type AttendanceStatus = 'PENDING' | 'PRESENT' | 'LATE' | 'ABSENT';

export interface ShiftSummary {
  shiftId: string;
  day: string;
  start: string;
  end: string;
  post: string;
  min: number;
  max: number;
}

export interface RosterCounts {
  pending: number;
  present: number;
  late: number;
  absent: number;
}

export interface RosterEntry {
  shift: ShiftSummary;
  assigned: number;
  counts: RosterCounts;
  expectedStaffing?: number;
  replacements?: number;
  remainingNeed?: number;
}

export interface RosterRow {
  personId: string;
  label: string;
  status: AttendanceStatus;
  arrival: string | null;
  departure: string | null;
  minutes: number;
  rev: number;
  /** On a replacement's row: the first-name label of the absent volunteer they stand in for. */
  replacing?: string | null;
  /** On an absent row: who covers for them, while that replacement is not absent too. */
  coveredBy?: string | null;
}

export interface RosterView {
  shift: ShiftSummary;
  counts: RosterCounts;
  rows: RosterRow[];
}

export interface MarkAttendanceRequest {
  shiftId: string;
  personId: string;
  status: AttendanceStatus;
  arrival?: string | null;
  departure?: string | null;
  expectedRev?: number | null;
}

export interface HoursView {
  totalMinutes: number;
  totalLabel: string;
  pending: number;
  present: number;
  late: number;
  absent: number;
  provisional: boolean;
}

export type ReasonCode =
  | 'AVAILABLE_FULL_SHIFT'
  | 'PREFERRED_POST_MATCH'
  | 'NO_OVERLAPPING_SHIFTS'
  | 'NO_PRIOR_ASSIGNMENTS'
  | 'FEWER_ASSIGNED_HOURS';

/** One ranked suggestion, in the replacement engine's order. Safe label only. */
export interface ReplacementCandidate {
  personId: string;
  label: string;
  rank: number;
  bestMatch: boolean;
  preferredPostMatch: boolean;
  reasons: ReasonCode[];
}

export type EventRole = 'ORGANIZER' | 'COORDINATOR' | 'VOLUNTEER' | 'NONE';

/** What the signed-in person may do on this event, from the server's own checks. */
export interface EventCapabilities {
  eventId: string;
  title: string | null;
  role: EventRole;
  allShifts: boolean;
  shiftIds: string[];
  recordAttendance: boolean;
  scanCodes: boolean;
  coverAbsences: boolean;
  approveSwaps: boolean;
  eventHours: boolean;
  exportHours: boolean;
  manageAccess: boolean;
  publish: boolean;
  editShifts: boolean;
  configureSwaps: boolean;
}

/** Live staffing of one shift; absences and replacements included. */
export interface LiveCoverage {
  minRequired: number;
  maxAllowed: number;
  originallyAssigned: number;
  presentCount: number;
  lateCount: number;
  absentCount: number;
  pendingCount: number;
  confirmedReplacements: number;
  replacementsAwaitingCheckIn?: number;
  actualAttendanceCount?: number;
  expectedEffectiveStaffing: number;
  remainingReplacementNeed: number;
  uncoveredAbsentVolunteers: { personId: string; label: string }[];
}

@Injectable({
  providedIn: 'root',
})
export class CheckInService {
  private readonly http = inject(HttpClient);

  private base(eventId: string): string {
    return `${environment.apiUrl}/v1/events/${encodeURIComponent(eventId)}/shifts`;
  }

  getCapabilities(eventId: string): Observable<EventCapabilities> {
    return this.http.get<EventCapabilities>(`${this.base(eventId)}/access/me`);
  }

  getLiveCoverage(eventId: string, shiftId: string): Observable<LiveCoverage> {
    return this.http.get<LiveCoverage>(
      `${this.base(eventId)}/${encodeURIComponent(shiftId)}/live-coverage`
    );
  }

  getRoster(eventId: string): Observable<RosterEntry[]> {
    return this.http.get<RosterEntry[]>(`${this.base(eventId)}/roster`);
  }

  getShiftRoster(eventId: string, shiftId: string): Observable<RosterView> {
    return this.http.get<RosterView>(
      `${this.base(eventId)}/roster/${encodeURIComponent(shiftId)}`
    );
  }

  markAttendance(eventId: string, request: MarkAttendanceRequest): Observable<RosterRow> {
    return this.http.post<RosterRow>(`${this.base(eventId)}/attendance`, request);
  }

  exportHoursCsv(eventId: string): Observable<Blob> {
    return this.http.get(`${this.base(eventId)}/hours.csv`, { responseType: 'blob' });
  }

  getHours(eventId: string): Observable<HoursView> {
    return this.http.get<HoursView>(`${this.base(eventId)}/hours`);
  }

  /** Candidates to replace one absent volunteer, best first. */
  getReplacements(
    eventId: string,
    shiftId: string,
    absentPersonId: string
  ): Observable<ReplacementCandidate[]> {
    const params = new HttpParams().set('absentPersonId', absentPersonId);
    return this.http.get<ReplacementCandidate[]>(
      `${this.base(eventId)}/roster/${encodeURIComponent(shiftId)}/replacements`,
      { params }
    );
  }

  /** `personId` takes over the seat of `absentPersonId`; the server checks every rule again. */
  coverAbsence(
    eventId: string,
    shiftId: string,
    personId: string,
    absentPersonId: string
  ): Observable<RosterView> {
    return this.http.post<RosterView>(
      `${this.base(eventId)}/roster/${encodeURIComponent(shiftId)}/cover`,
      { personId, absentPersonId }
    );
  }

  scanCode(eventId: string, shiftId: string, code: string): Observable<RosterRow> {
    return this.http.post<RosterRow>(
      `${this.base(eventId)}/roster/${encodeURIComponent(shiftId)}/scan`,
      { code }
    );
  }
}
