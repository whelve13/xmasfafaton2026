import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';

export type AssignmentSource = 'AUTO' | 'MANUAL';

export interface ShiftWindow {
  day: string;
  start: string;
  end: string;
}

export interface Shift {
  shiftId: string;
  day: string;
  start: string;
  end: string;
  post: string;
  min: number;
  max: number;
}

export interface Seat {
  personId: string;
  name: string;
  source: AssignmentSource;
  attendanceRecorded: boolean;
}

export interface Candidate {
  personId: string;
  name: string;
}

export interface ShiftView {
  shift: Shift;
  assigned: number;
  missing: number;
  open: number;
  covered: boolean;
  eligible: number;
  note: string | null;
  volunteers: Seat[];
  candidates: Candidate[];
}

export interface PlanSummary {
  shifts: number;
  requiredSeats: number;
  assignedSeats: number;
  missingSeats: number;
  uncovered: string[];
}

export interface PlanView {
  eventId: string;
  version: number;
  revision: number;
  saved: boolean;
  shifts: ShiftView[];
  unassigned: Candidate[];
  summary: PlanSummary;
}

export interface ReviewFlag {
  code: string;
  message: string;
  field?: string | null;
}

export interface PersonRecord {
  personId: string;
  displayName: string;
  preferredPost?: string | null;
  windows: ShiftWindow[];
  email?: string | null;
  phone?: string | null;
  age?: number | null;
  notes?: string | null;
  shirtSize?: string | null;
  sourceRows?: number[];
  review?: ReviewFlag[];
}

export interface GenerateRequest {
  preview?: boolean;
  keepManual?: boolean;
  fillOptional?: boolean;
  expectedVersion?: number;
}

export interface SeatRequest {
  shiftId: string;
  personId: string;
  expectedVersion?: number;
}

export interface MoveRequest {
  personId: string;
  fromShiftId: string;
  toShiftId: string;
  expectedVersion?: number;
}

export interface ApiErrorBody {
  code?: string;
  message?: string;
}

@Injectable({
  providedIn: 'root',
})
export class ShiftPlanService {
  private readonly http = inject(HttpClient);

  private baseUrl(eventId: string): string {
    return `${environment.apiUrl}/v1/events/${encodeURIComponent(eventId)}/shifts`;
  }

  getPlan(eventId: string): Observable<PlanView> {
    return this.http.get<PlanView>(`${this.baseUrl(eventId)}/plan`);
  }

  generatePlan(eventId: string, request: GenerateRequest = {}): Observable<PlanView> {
    return this.http.post<PlanView>(`${this.baseUrl(eventId)}/plan/generate`, request);
  }

  assign(eventId: string, request: SeatRequest): Observable<PlanView> {
    return this.http.post<PlanView>(`${this.baseUrl(eventId)}/plan/assignments`, request);
  }

  unassign(
    eventId: string,
    shiftId: string,
    personId: string,
    expectedVersion?: number,
  ): Observable<PlanView> {
    let params = new HttpParams();
    if (expectedVersion !== undefined) {
      params = params.set('expectedVersion', String(expectedVersion));
    }
    const url =
      `${this.baseUrl(eventId)}/plan/assignments/` +
      `${encodeURIComponent(shiftId)}/${encodeURIComponent(personId)}`;
    return this.http.delete<PlanView>(url, { params });
  }

  move(eventId: string, request: MoveRequest): Observable<PlanView> {
    return this.http.post<PlanView>(`${this.baseUrl(eventId)}/plan/assignments/move`, request);
  }

  getPeople(eventId: string): Observable<PersonRecord[]> {
    return this.http.get<PersonRecord[]>(`${this.baseUrl(eventId)}/people`);
  }

  getPublication(eventId: string): Observable<PublicationView> {
    return this.http.get<PublicationView>(`${this.baseUrl(eventId)}/publication`);
  }

  publishSchedule(eventId: string): Observable<PublicationView> {
    return this.http.post<PublicationView>(`${this.baseUrl(eventId)}/publication`, {});
  }

  withdrawPublication(eventId: string): Observable<PublicationView> {
    return this.http.delete<PublicationView>(`${this.baseUrl(eventId)}/publication`);
  }

  aiAssist(eventId: string, request: AiPlanRequest): Observable<AiPlanResult> {
    return this.http.post<AiPlanResult>(`${this.baseUrl(eventId)}/plan/ai-assist`, request);
  }
}

export interface AiPlanRequest {
  prompt: string;
  expectedVersion?: number;
}

export interface AiAppliedAction {
  type: string;
  detail: string;
}

export interface AiPlanResult {
  model: string;
  summary: string;
  actions: AiAppliedAction[];
  warnings: string[];
  plan: PlanView;
}

export interface PublicationView {
  published: boolean;
  active: boolean;
  publicId: string | null;
  path: string | null;
  version: number;
  publishedAt: number | null;
  unpublishedChanges: boolean;
}
