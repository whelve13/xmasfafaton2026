import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';

export interface PublicShift {
  shiftId: string;
  day: string;
  start: string;
  end: string;
  post: string;
  min: number;
  max: number;
  assigned: number;
  missing: number;
  covered: boolean;
  volunteers: string[];
}

export interface PublicTotals {
  shifts: number;
  requiredSeats: number;
  assignedSeats: number;
  missingSeats: number;
  workedMinutes: number;
  workedLabel: string;
}

export interface PublicSchedule {
  publicId: string;
  title: string | null;
  version: number;
  publishedAt: number;
  shifts: PublicShift[];
  totals: PublicTotals;
}

@Injectable({
  providedIn: 'root',
})
export class PublicScheduleService {
  private readonly http = inject(HttpClient);

  getSchedule(publicId: string): Observable<PublicSchedule> {
    return this.http.get<PublicSchedule>(
      `${environment.apiUrl}/v1/public/schedule/${encodeURIComponent(publicId.trim())}`
    );
  }
}
