import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';

export type EnrollmentAttendanceStatus = 'PENDING' | 'PRESENT' | 'LATE' | 'ABSENT';
export type EnrollmentSource = 'PORTAL' | 'CSV' | 'BOTH';

export interface EnrolledVolunteerView {
  enrollmentId: string;
  userId: string | null;
  fullName: string;
  source: EnrollmentSource;
  status: EnrollmentAttendanceStatus;
  checkedInAt: string | null;
  email?: string;
}

export interface EnrollmentImportSummary {
  totalRows: number;
  duplicatesMerged: number;
  newlyEnrolled: number;
  alreadyEnrolled: number;
  emailsSent: number;
  emailsFailed: number;
  warnings: string[];
}

@Injectable({
  providedIn: 'root',
})
export class EnrolledVolunteersService {
  private readonly http = inject(HttpClient);

  private baseUrl(eventId: string): string {
    return `${environment.apiUrl}/v1/events/${encodeURIComponent(eventId)}/enrollments`;
  }

  getEnrolledVolunteers(eventId: string): Observable<EnrolledVolunteerView[]> {
    return this.http.get<EnrolledVolunteerView[]>(this.baseUrl(eventId));
  }

  importCsv(eventId: string, file: File): Observable<EnrollmentImportSummary> {
    const formData = new FormData();
    formData.append('file', file);
    return this.http.post<EnrollmentImportSummary>(`${this.baseUrl(eventId)}/import`, formData);
  }
}
