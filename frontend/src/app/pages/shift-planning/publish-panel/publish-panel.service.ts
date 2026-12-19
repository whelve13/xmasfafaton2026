import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';

export type PublicationChangeKind =
  | 'SHIFT_ADDED'
  | 'SHIFT_REMOVED'
  | 'TIME'
  | 'POST'
  | 'LIMITS'
  | 'VOLUNTEER_ADDED'
  | 'VOLUNTEER_REMOVED';

export interface PublicationChange {
  shiftId: string;
  kind: PublicationChangeKind;
  detail: string;
}

export interface Publication {
  published: boolean;
  active: boolean;
  publicId: string | null;
  path: string | null;
  version: number;
  publishedAt: number | null;
  unpublishedChanges: boolean;
  changes?: PublicationChange[];
}

@Injectable({ providedIn: 'root' })
export class PublishPanelService {
  private readonly http = inject(HttpClient);

  private url(eventId: string): string {
    return `${environment.apiUrl}/v1/events/${encodeURIComponent(eventId)}/shifts/publication`;
  }

  get(eventId: string): Observable<Publication> {
    return this.http.get<Publication>(this.url(eventId));
  }

  publish(eventId: string): Observable<Publication> {
    return this.http.post<Publication>(this.url(eventId), {});
  }

  withdraw(eventId: string): Observable<Publication> {
    return this.http.delete<Publication>(this.url(eventId));
  }
}
