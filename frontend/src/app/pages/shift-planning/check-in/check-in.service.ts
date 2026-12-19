import { HttpClient } from '@angular/common/http';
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
}

export interface RosterRow {
  personId: string;
  label: string;
  status: AttendanceStatus;
  arrival: string | null;
  departure: string | null;
  minutes: number;
  rev: number;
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

export interface ReplacementCandidate {
  personId: string;
  name?: string;
  label?: string;
}

@Injectable({
  providedIn: 'root',
})
export class CheckInService {
  private readonly http = inject(HttpClient);

  private base(eventId: string): string {
    return `${environment.apiUrl}/v1/events/${encodeURIComponent(eventId)}/shifts`;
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

  getReplacements(eventId: string, shiftId: string): Observable<ReplacementCandidate[]> {
    return this.http.get<ReplacementCandidate[]>(
      `${this.base(eventId)}/roster/${encodeURIComponent(shiftId)}/replacements`
    );
  }

  coverAbsence(eventId: string, shiftId: string, personId: string): Observable<RosterView> {
    return this.http.post<RosterView>(
      `${this.base(eventId)}/roster/${encodeURIComponent(shiftId)}/cover`,
      { personId }
    );
  }

  scanCode(eventId: string, shiftId: string, code: string): Observable<RosterRow> {
    return this.http.post<RosterRow>(
      `${this.base(eventId)}/roster/${encodeURIComponent(shiftId)}/scan`,
      { code }
    );
  }
}
