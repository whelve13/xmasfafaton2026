import { Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

export type ShiftWorkflowStep = 'import' | 'shifts' | 'check-in';

@Component({
  selector: 'app-shift-workflow-nav',
  standalone: true,
  imports: [RouterLink],
  template: `
    @if (eventId()) {
      <nav class="workflow-nav" aria-label="Event shift workflow">
        <a
          class="workflow-tab"
          [class.active]="active() === 'import'"
          [attr.aria-current]="active() === 'import' ? 'page' : null"
          [routerLink]="['/events', eventId(), 'import']"
        >
          1. Import CSV
        </a>
        <a
          class="workflow-tab"
          [class.active]="active() === 'shifts'"
          [attr.aria-current]="active() === 'shifts' ? 'page' : null"
          [routerLink]="['/events', eventId(), 'shifts']"
        >
          2. Assign Shifts
        </a>
        <a
          class="workflow-tab"
          [class.active]="active() === 'check-in'"
          [attr.aria-current]="active() === 'check-in' ? 'page' : null"
          [routerLink]="['/events', eventId(), 'check-in']"
        >
          3. Check-In & Hours
        </a>
      </nav>
    }
  `,
  styles: `
    .workflow-nav {
      display: inline-flex;
      flex-wrap: wrap;
      gap: 0.4rem;
      padding: 0.35rem;
      margin-bottom: 1.25rem;
      background: var(--color-warm-canvas, #f5f7fa);
      border: 1px solid var(--color-subtle-edge, #e0e0e1);
      border-radius: 12px;
    }

    .workflow-tab {
      display: inline-flex;
      align-items: center;
      min-height: 38px;
      padding: 0.4rem 0.95rem;
      border-radius: 8px;
      font-size: 0.86rem;
      font-weight: 700;
      color: var(--color-muted, #4b4c52);
      text-decoration: none;
      transition: background 0.15s ease, color 0.15s ease, box-shadow 0.15s ease;

      &:hover {
        color: var(--color-ink, #0b1641);
        background: rgba(255, 255, 255, 0.7);
      }

      &.active {
        background: var(--color-white, #ffffff);
        color: var(--color-blue, #0067cc);
        box-shadow: 0 2px 6px rgba(11, 22, 65, 0.08);
      }
    }
  `,
})
export class ShiftWorkflowNavComponent {
  readonly eventId = input.required<string>();
  readonly active = input.required<ShiftWorkflowStep>();
}
