import { HttpClient, HttpHeaders } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { TranslationService } from './translation.service';

export interface PublicProfileStats {
  totalProjects: number;
  verifiedAttendances: number;
  totalVerifiedMinutes: number;
}

export interface PublicParticipationItem {
  eventId: string;
  title: string;
  description: string;
  category: string;
  startTime: string | null;
  location: string | null;
  enrollmentStatus: string;
  attendanceStatus: string;
  verifiedMinutes: number;
  shiftsCompleted: number;
  enrolledAt: string;
}

export interface PublicProfileResponse {
  id: string;
  firstName: string;
  lastName: string;
  role: string;
  primaryCategory: string | null;
  biography: string | null;
  memberSince: string;
  publicProfileVisible: boolean;
  stats: PublicProfileStats;
  projects: PublicParticipationItem[];
}

export interface ProfileVisibilityResponse {
  publicProfileVisible: boolean;
}

export function formatVerifiedMinutes(totalMinutes: number): string {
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

@Injectable({
  providedIn: 'root',
})
export class PublicProfileService {
  private readonly http = inject(HttpClient);
  private readonly translationService = inject(TranslationService);

  private langHeaders(): HttpHeaders {
    return new HttpHeaders({
      'Accept-Language': this.translationService.currentLang(),
    });
  }

  getPublicProfile(userId: string): Observable<PublicProfileResponse> {
    return this.http.get<PublicProfileResponse>(
      `${environment.apiUrl}/v1/public/profiles/${encodeURIComponent(userId)}`,
      { headers: this.langHeaders() }
    );
  }

  getPublicProfileProject(userId: string, eventId: string): Observable<PublicParticipationItem> {
    return this.http.get<PublicParticipationItem>(
      `${environment.apiUrl}/v1/public/profiles/${encodeURIComponent(userId)}/projects/${encodeURIComponent(eventId)}`,
      { headers: this.langHeaders() }
    );
  }

  getVisibility(): Observable<ProfileVisibilityResponse> {
    return this.http.get<ProfileVisibilityResponse>(`${environment.apiUrl}/v1/profile/visibility`);
  }

  updateVisibility(publicProfileVisible: boolean): Observable<ProfileVisibilityResponse> {
    return this.http.put<ProfileVisibilityResponse>(`${environment.apiUrl}/v1/profile/visibility`, {
      publicProfileVisible,
    });
  }
}
