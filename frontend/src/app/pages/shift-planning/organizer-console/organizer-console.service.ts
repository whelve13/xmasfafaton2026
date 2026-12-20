import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { PlanView, Shift } from '../shifts/shift-plan.service';

export interface ShiftDraft {
  day: string;
  start: string;
  end: string;
  post: string;
  min: number;
  max: number;
}

/** Why a stored grant gives no access right now; ACTIVE when it does. */
export type GrantState = 'ACTIVE' | 'NOT_ENROLLED' | 'ACCOUNT_NOT_ACTIVE' | 'REGRANT_REQUIRED';

export interface CoordinatorEntry {
  userId: string;
  name: string | null;
  allShifts: boolean;
  shiftIds: string[];
  state?: GrantState;
  active?: boolean;
}

export interface LinkEntry {
  personId: string;
  name: string;
  userId: string;
  account: string | null;
}

export interface AccessView {
  coordinators: CoordinatorEntry[];
  links: LinkEntry[];
}

/** Pick the person by userId (enrolled volunteers list) or by email (access panel), never both. */
export interface CoordinatorGrant {
  email?: string;
  userId?: string;
  allShifts?: boolean;
  shiftIds?: string[];
}

/** One shift as the organizer roster lists it; enough to choose a coordinator's scope. */
export interface ScopeShift {
  shiftId: string;
  day: string;
  start: string;
  end: string;
  post: string;
}

interface ShiftResult {
  shift: Shift | null;
  removedSeats: string[];
  plan: PlanView;
}

export interface OrganizerError {
  status: number;
  code?: string;
  message: string;
}

/** Reads the `{code, message}` body the planner answers with. */
export function organizerError(err: unknown, fallback: string): OrganizerError {
  if (err instanceof HttpErrorResponse) {
    const body = err.error as { code?: string; message?: string } | string | null;
    if (body && typeof body === 'object' && body.message) {
      return { status: err.status, code: body.code, message: body.message };
    }
    if (err.status === 403) {
      return { status: 403, message: 'Only the event organizer can do this.' };
    }
    return { status: err.status, message: fallback };
  }
  return { status: 0, message: fallback };
}

@Injectable({ providedIn: 'root' })
export class OrganizerConsoleService {
  private readonly http = inject(HttpClient);

  private base(eventId: string): string {
    return `${environment.apiUrl}/v1/events/${encodeURIComponent(eventId)}/shifts`;
  }

  saveShift(
    eventId: string,
    shiftId: string,
    draft: ShiftDraft,
    confirm = false,
  ): Observable<PlanView> {
    return this.http
      .put<ShiftResult>(`${this.base(eventId)}/shift/${encodeURIComponent(shiftId)}`, {
        ...draft,
        confirm,
      })
      .pipe(map((r) => r.plan));
  }

  deleteShift(eventId: string, shiftId: string, confirm = false): Observable<PlanView> {
    const params = new HttpParams().set('confirm', String(confirm));
    return this.http
      .delete<ShiftResult>(`${this.base(eventId)}/shift/${encodeURIComponent(shiftId)}`, {
        params,
      })
      .pipe(map((r) => r.plan));
  }

  /** Every shift of the event, from the organizer roster. */
  scopeShifts(eventId: string): Observable<ScopeShift[]> {
    return this.http
      .get<{ shift: ScopeShift }[]>(`${this.base(eventId)}/roster`)
      .pipe(map((entries) => entries.map((e) => e.shift)));
  }

  access(eventId: string): Observable<AccessView> {
    return this.http.get<AccessView>(`${this.base(eventId)}/access`);
  }

  grant(eventId: string, request: CoordinatorGrant): Observable<CoordinatorEntry> {
    return this.http.put<CoordinatorEntry>(`${this.base(eventId)}/coordinators`, request);
  }

  revoke(eventId: string, userId: string): Observable<unknown> {
    return this.http.delete(`${this.base(eventId)}/coordinators/${encodeURIComponent(userId)}`);
  }

  link(eventId: string, personId: string, email: string): Observable<LinkEntry> {
    return this.http.put<LinkEntry>(
      `${this.base(eventId)}/people/${encodeURIComponent(personId)}/account`,
      { email },
    );
  }

  unlink(eventId: string, personId: string): Observable<unknown> {
    return this.http.delete(`${this.base(eventId)}/people/${encodeURIComponent(personId)}/account`);
  }

  hoursCsv(eventId: string): Observable<Blob> {
    return this.http.get(`${this.base(eventId)}/hours.csv`, { responseType: 'blob' });
  }
}
