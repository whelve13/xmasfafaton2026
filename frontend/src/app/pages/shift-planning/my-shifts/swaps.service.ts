import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { VolunteerShiftInfo } from './my-shifts';

export type SwapStatus = 'OPEN' | 'CLAIMED' | 'DONE' | 'CANCELLED';

export interface SwapItem {
  id: string;
  status: SwapStatus;
  shift: VolunteerShiftInfo;
  offeredBy: string;
  claimedBy: string | null;
  takenBy: string | null;
  mine: boolean;
  canTake: boolean;
  createdAt: number;
}

export interface SwapList {
  requireApproval: boolean;
  swaps: SwapItem[];
}

@Injectable({ providedIn: 'root' })
export class SwapsService {
  private readonly http = inject(HttpClient);

  private url(eventId: string): string {
    return `${environment.apiUrl}/v1/events/${encodeURIComponent(eventId)}/shifts/swaps`;
  }

  list(eventId: string): Observable<SwapList> {
    return this.http.get<SwapList>(this.url(eventId));
  }

  offer(eventId: string, shiftId: string): Observable<SwapItem> {
    return this.http.post<SwapItem>(this.url(eventId), { shiftId });
  }

  take(eventId: string, swapId: string): Observable<SwapItem> {
    return this.http.post<SwapItem>(`${this.url(eventId)}/${encodeURIComponent(swapId)}/take`, {});
  }

  cancel(eventId: string, swapId: string): Observable<SwapItem> {
    return this.http.delete<SwapItem>(`${this.url(eventId)}/${encodeURIComponent(swapId)}`);
  }
}
