import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import qrcode from 'qrcode-generator';

const QUIET_ZONE = 2;

export interface QrGrid {
  size: number;
  path: string;
}

// Builds one SVG path for all dark modules. Empty value gives an empty grid.
export function buildQrGrid(value: string): QrGrid {
  if (!value) {
    return { size: 0, path: '' };
  }
  const qr = qrcode(0, 'M');
  qr.addData(value, 'Byte');
  qr.make();
  const count = qr.getModuleCount();
  let path = '';
  for (let row = 0; row < count; row++) {
    for (let col = 0; col < count; col++) {
      if (qr.isDark(row, col)) {
        path += `M${col + QUIET_ZONE} ${row + QUIET_ZONE}h1v1h-1z`;
      }
    }
  }
  return { size: count + QUIET_ZONE * 2, path };
}

@Component({
  selector: 'app-qr-code',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (grid(); as g) {
      @if (g.size > 0) {
        <svg
          class="qr-svg"
          role="img"
          [attr.aria-label]="label()"
          [attr.viewBox]="'0 0 ' + g.size + ' ' + g.size"
          [style.width.px]="size()"
          [style.height.px]="size()"
          shape-rendering="crispEdges"
        >
          <rect [attr.width]="g.size" [attr.height]="g.size" fill="#fff" />
          <path [attr.d]="g.path" fill="#000" />
        </svg>
      }
    }
  `,
  styles: `
    :host {
      display: inline-block;
      line-height: 0;
    }
    .qr-svg {
      border-radius: 8px;
      border: 1px solid #e0e0e1;
      background: #fff;
    }
  `,
})
export class QrCodeComponent {
  readonly value = input.required<string>();
  readonly size = input<number>(160);
  readonly label = input<string>('QR code');

  protected readonly grid = computed(() => buildQrGrid(this.value()));
}
