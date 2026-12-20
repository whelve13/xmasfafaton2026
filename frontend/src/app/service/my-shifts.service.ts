import { HttpClient, HttpResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';

export interface MyShiftDetail {
  shiftId: string;
  day: string;
  start: string;
  end: string;
  post: string;
  min: number;
  max: number;
}

export interface MyShiftItem {
  shift: MyShiftDetail;
  status: string;
  minutes: number;
  checkInCode?: string | null;
  date?: string | null;
}

export interface MyEventShifts {
  eventId: string;
  title: string | null;
  shifts: MyShiftItem[];
  totalMinutes: number;
  total: string;
  startDate?: string | null;
  location?: string | null;
}

export interface CoordinatedShift {
  shiftId: string;
  day: string;
  start: string;
  end: string;
  post: string;
  min: number;
  max: number;
}

export interface CoordinatedCoverageSummary {
  shifts: number;
  understaffedShifts: number;
  missingPeople: number;
  assigned: number;
  present: number;
  late: number;
  absent: number;
  pending: number;
  expectedStaffing?: number;
  replacements?: number;
}

export interface CoordinatedNextShift {
  shift: CoordinatedShift;
  date: string | null;
  assigned: number;
  missing: number;
}

export interface CoordinatedEvent {
  eventId: string;
  title: string | null;
  allShifts?: boolean;
  shiftIds: string[];
  startDate?: string | null;
  location?: string | null;
  planReady?: boolean;
  shiftCount?: number;
  nextShift?: CoordinatedNextShift | null;
  coverage?: CoordinatedCoverageSummary | null;
}

export function extractIcsFileName(
  contentDisposition: string | null,
  fallback = 'volunteer-shifts.ics',
): string {
  if (!contentDisposition) {
    return fallback;
  }
  const utf8Match = /filename\*=UTF-8''([^;]+)/i.exec(contentDisposition);
  if (utf8Match?.[1]) {
    try {
      return decodeURIComponent(utf8Match[1].trim().replace(/^"|"$/g, ''));
    } catch {
      return utf8Match[1].trim().replace(/^"|"$/g, '');
    }
  }
  const basicMatch = /filename="?([^";]+)"?/i.exec(contentDisposition);
  return basicMatch?.[1]?.trim() || fallback;
}

export function saveBlobFile(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = fileName;
  link.rel = 'noopener';
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

@Injectable({
  providedIn: 'root',
})
export class MyShiftsService {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiUrl}/v1/shifts`;

  getMine(): Observable<MyEventShifts[]> {
    return this.http.get<MyEventShifts[]>(`${this.base}/mine`);
  }

  getCoordinated(): Observable<CoordinatedEvent[]> {
    return this.http.get<CoordinatedEvent[]>(`${this.base}/coordinated`);
  }

  downloadIcs(eventId?: string, shiftId?: string): Observable<HttpResponse<Blob>> {
    let url = `${this.base}/mine.ics`;
    if (eventId && shiftId) {
      url = `${this.base}/mine/${encodeURIComponent(eventId)}/${encodeURIComponent(shiftId)}.ics`;
    } else if (eventId) {
      url = `${this.base}/mine/${encodeURIComponent(eventId)}.ics`;
    }
    return this.http.get(url, { responseType: 'blob', observe: 'response' });
  }
}
