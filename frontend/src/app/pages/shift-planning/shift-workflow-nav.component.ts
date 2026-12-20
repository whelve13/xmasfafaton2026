import { Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '../../common/pipes/translate-pipe';

export type ShiftWorkflowStep = 'import' | 'shifts' | 'check-in';

@Component({
  selector: 'app-shift-workflow-nav',
  standalone: true,
  imports: [RouterLink, TranslatePipe],
  template: `
    @if (eventId()) {
      <nav class="workflow-nav" aria-label="Event shift workflow">
        <a
          class="workflow-tab"
          [class.active]="active() === 'import'"
          [attr.aria-current]="active() === 'import' ? 'page' : null"
          [routerLink]="['/events', eventId(), 'shifts', 'import']"
        >
          {{ 'SHIFT_UI.TAB_IMPORT' | translate }}
        </a>
        <a
          class="workflow-tab"
          [class.active]="active() === 'shifts'"
          [attr.aria-current]="active() === 'shifts' ? 'page' : null"
          [routerLink]="['/events', eventId(), 'shifts']"
        >
          {{ 'SHIFT_UI.TAB_SHIFTS' | translate }}
        </a>
        <a
          class="workflow-tab"
          [class.active]="active() === 'check-in'"
          [attr.aria-current]="active() === 'check-in' ? 'page' : null"
          [routerLink]="['/events', eventId(), 'check-in']"
        >
          {{ 'SHIFT_UI.TAB_CHECK_IN' | translate }}
        </a>
      </nav>
    }
  `,
  styles: `
    .workflow-nav {
      display: inline-flex;
      flex-wrap: wrap;
      gap: 0.25rem;
      padding: 0.25rem;
      margin-bottom: 1.5rem;
      background: var(--color-white, #ffffff);
      border: 1px solid var(--color-subtle-edge, #e0e0e1);
      border-radius: 8px;
      box-shadow: 0 2px 8px rgba(11, 22, 65, 0.03);
    }

    .workflow-tab {
      display: inline-flex;
      align-items: center;
      min-height: 38px;
      padding: 0 1rem;
      border-radius: 6px;
      font-family: var(--font-family-base, 'Inter', sans-serif);
      font-size: 0.85rem;
      font-weight: 600;
      color: var(--color-muted, #4b4c52);
      text-decoration: none;
      transition: background-color 0.15s ease, color 0.15s ease;

      &:hover {
        color: var(--color-ink, #0b1641);
        background: var(--color-selector-wash, #f2f6fa);
      }

      &.active {
        background: var(--color-ink, #0b1641);
        color: #ffffff;
      }
    }

    @media (max-width: 480px) {
      .workflow-nav {
        display: flex;
        flex-wrap: nowrap;
        overflow-x: auto;
        gap: 0.2rem;
      }

      .workflow-tab {
        flex: 1 0 auto;
        justify-content: center;
        padding: 0.45rem 0.6rem;
        font-size: 0.8rem;
        white-space: nowrap;
      }
    }
  `,
})
export class ShiftWorkflowNavComponent {
  readonly eventId = input.required<string>();
  readonly active = input.required<ShiftWorkflowStep>();
}
