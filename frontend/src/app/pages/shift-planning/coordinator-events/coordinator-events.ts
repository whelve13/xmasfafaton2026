import { CommonModule } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Component, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../../../environments/environment';

export interface CoordinatedEvent {
  eventId: string;
  title: string | null;
  allShifts: boolean;
  shiftIds: string[];
}

export function scopeLabel(event: CoordinatedEvent): string {
  if (event.allShifts) {
    return 'All shifts';
  }
  const count = event.shiftIds.length;
  return `${count} ${count === 1 ? 'shift' : 'shifts'}`;
}

@Component({
  selector: 'app-coordinator-events',
  standalone: true,
  imports: [CommonModule, RouterLink, MatIconModule],
  template: `
    <main class="coord-page">
      <header class="coord-hero">
        <span class="eyebrow">Coordinator</span>
        <h1>Events I coordinate</h1>
        <p>Open an event to check volunteers in on your phone, scan their QR codes and record hours.</p>
      </header>

      @if (errorMessage(); as err) {
        <div class="coord-banner" role="alert">
          <span>{{ err }}</span>
          <button type="button" (click)="load()">Retry</button>
        </div>
      }

      @if (loading()) {
        <div class="coord-empty" aria-busy="true">Loading your events...</div>
      } @else if (!errorMessage() && events().length === 0) {
        <section class="coord-empty">
          <mat-icon>how_to_reg</mat-icon>
          <h2>No events yet</h2>
          <p>When an organizer makes you a coordinator, the event appears here.</p>
        </section>
      } @else {
        <ul class="coord-list">
          @for (ev of events(); track ev.eventId) {
            <li class="coord-card">
              <div>
                <h2>{{ ev.title || 'Event ' + ev.eventId }}</h2>
                <span class="coord-scope">{{ scope(ev) }}</span>
              </div>
              <a class="coord-open" [routerLink]="['/events', ev.eventId, 'check-in']">
                <mat-icon>how_to_reg</mat-icon>
                <span>Open check-in</span>
              </a>
            </li>
          }
        </ul>
      }
    </main>
  `,
  styles: `
    .coord-page {
      max-width: 760px;
      margin: 0 auto;
      padding: 2rem 1.25rem 4rem;
      color: var(--color-ink, #0b1641);
    }
    .eyebrow {
      font-size: 0.75rem;
      font-weight: 700;
      letter-spacing: 0.06em;
      text-transform: uppercase;
      color: var(--color-blue, #0067cc);
    }
    h1 {
      margin: 0.3rem 0 0.4rem;
      font-size: 1.7rem;
    }
    .coord-hero p {
      margin: 0 0 1.4rem;
      color: var(--color-muted, #4b4c52);
    }
    .coord-list {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: 0.8rem;
    }
    .coord-card {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0.8rem;
      padding: 1rem 1.1rem;
      border: 1px solid var(--color-subtle-edge, #e0e0e1);
      border-radius: 14px;
      background: #fff;
    }
    .coord-card h2 {
      margin: 0 0 0.2rem;
      font-size: 1.1rem;
    }
    .coord-scope {
      font-size: 0.82rem;
      color: var(--color-muted, #4b4c52);
    }
    .coord-open {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      min-height: 48px;
      padding: 0 1.1rem;
      border-radius: 10px;
      background: var(--color-blue, #0067cc);
      color: #fff;
      font-weight: 700;
      text-decoration: none;
    }
    .coord-empty {
      padding: 2rem 1rem;
      text-align: center;
      border: 1px dashed var(--color-subtle-edge, #e0e0e1);
      border-radius: 14px;
      color: var(--color-muted, #4b4c52);
    }
    .coord-banner {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 1rem;
      padding: 0.7rem 1rem;
      margin-bottom: 1rem;
      border-radius: 10px;
      background: #fdecea;
      color: #b00020;
    }
  `,
})
export class CoordinatorEventsComponent implements OnInit {
  private readonly http = inject(HttpClient);

  readonly loading = signal(true);
  readonly errorMessage = signal<string | null>(null);
  readonly events = signal<CoordinatedEvent[]>([]);

  readonly scope = scopeLabel;

  ngOnInit(): void {
    void this.load();
  }

  async load(): Promise<void> {
    this.loading.set(true);
    this.errorMessage.set(null);
    try {
      const data = await firstValueFrom(
        this.http.get<CoordinatedEvent[]>(`${environment.apiUrl}/v1/shifts/coordinated`)
      );
      this.events.set(data ?? []);
    } catch {
      this.errorMessage.set('Could not load your coordinated events right now.');
    } finally {
      this.loading.set(false);
    }
  }
}
