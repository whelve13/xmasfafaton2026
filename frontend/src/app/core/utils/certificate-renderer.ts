import qrcode from 'qrcode-generator';
import { formatVerifiedMinutes } from '../../service/public-profile.service';

export interface CertificateTextBundle {
  title: string;
  awardedTo: string;
  forProject: string;
  dateLabel: string;
  locationLabel: string;
  statusLabel: string;
  verifiedHoursLabel: string;
  statusText: string;
  qrCaption: string;
  issuedBy: string;
  issuedOnPrefix: string;
}

export interface CertificateRenderInput {
  userId: string;
  eventId: string;
  volunteerName: string;
  eventTitle: string;
  eventDate: string | null;
  location: string | null;
  verifiedMinutes: number;
  origin: string;
  locale: string;
  labels: CertificateTextBundle;
}

export interface RenderedCertificate {
  dataUrl: string;
  qrUrl: string;
  fileName: string;
}

const WIDTH = 1600;
const HEIGHT = 1130;

export function buildCertificateQrUrl(origin: string, userId: string, eventId: string): string {
  const cleanOrigin = origin.replace(/\/+$/, '');
  return `${cleanOrigin}/profil/${encodeURIComponent(userId)}?project=${encodeURIComponent(eventId)}`;
}

function wrapLines(
  ctx: CanvasRenderingContext2D,
  text: string,
  maxWidth: number,
  maxLines: number
): string[] {
  const words = text.trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) return [];
  const lines: string[] = [];
  let current = words[0];

  for (let i = 1; i < words.length; i++) {
    const candidate = `${current} ${words[i]}`;
    if (ctx.measureText(candidate).width <= maxWidth) {
      current = candidate;
    } else {
      lines.push(current);
      current = words[i];
      if (lines.length === maxLines - 1) {
        break;
      }
    }
  }
  lines.push(current);
  return lines.slice(0, maxLines);
}

function drawRoundedRect(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  w: number,
  h: number,
  r: number
): void {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.lineTo(x + w - r, y);
  ctx.quadraticCurveTo(x + w, y, x + w, y + r);
  ctx.lineTo(x + w, y + h - r);
  ctx.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
  ctx.lineTo(x + r, y + h);
  ctx.quadraticCurveTo(x, y + h, x, y + h - r);
  ctx.lineTo(x, y + r);
  ctx.quadraticCurveTo(x, y, x + r, y);
  ctx.closePath();
}

function drawQrOnCanvas(
  ctx: CanvasRenderingContext2D,
  url: string,
  x: number,
  y: number,
  boxSize: number
): void {
  const qr = qrcode(0, 'M');
  qr.addData(url, 'Byte');
  qr.make();

  const count = qr.getModuleCount();
  const quiet = 3;
  const totalModules = count + quiet * 2;
  const cell = Math.floor(boxSize / totalModules);
  const actualSize = cell * totalModules;
  const offsetX = x + Math.floor((boxSize - actualSize) / 2);
  const offsetY = y + Math.floor((boxSize - actualSize) / 2);

  // Crisp white quiet-zone container
  drawRoundedRect(ctx, x - 12, y - 12, boxSize + 24, boxSize + 24, 14);
  ctx.fillStyle = '#FFFFFF';
  ctx.fill();
  ctx.lineWidth = 2;
  ctx.strokeStyle = '#D5E3F3';
  ctx.stroke();

  ctx.fillStyle = '#0B1641';
  for (let row = 0; row < count; row++) {
    for (let col = 0; col < count; col++) {
      if (qr.isDark(row, col)) {
        ctx.fillRect(offsetX + (col + quiet) * cell, offsetY + (row + quiet) * cell, cell, cell);
      }
    }
  }
}

function slugifyFileName(title: string): string {
  const slug = title
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 48);
  return `cluster-certificate-${slug || 'volunteer'}.png`;
}

export function renderCertificatePng(input: CertificateRenderInput): RenderedCertificate {
  const canvas = document.createElement('canvas');
  canvas.width = WIDTH;
  canvas.height = HEIGHT;
  const ctx = canvas.getContext('2d');
  if (!ctx) {
    throw new Error('Canvas 2D context is unavailable.');
  }

  const qrUrl = buildCertificateQrUrl(input.origin, input.userId, input.eventId);

  // 1. Background & Deep Navy Outer Frame
  ctx.fillStyle = '#0B1641';
  ctx.fillRect(0, 0, WIDTH, HEIGHT);

  // White interior sheet
  drawRoundedRect(ctx, 32, 32, WIDTH - 64, HEIGHT - 64, 18);
  ctx.fillStyle = '#FFFFFF';
  ctx.fill();

  // Subtle top institutional wash
  const headerGrad = ctx.createLinearGradient(32, 32, WIDTH - 32, 260);
  headerGrad.addColorStop(0, '#F3F8FE');
  headerGrad.addColorStop(1, '#FFFFFF');
  drawRoundedRect(ctx, 32, 32, WIDTH - 64, 230, 18);
  ctx.fillStyle = headerGrad;
  ctx.fill();

  // Cluster Blue Inner Accent Border
  drawRoundedRect(ctx, 56, 56, WIDTH - 112, HEIGHT - 112, 12);
  ctx.lineWidth = 3;
  ctx.strokeStyle = '#0067CC';
  ctx.stroke();

  // Subtle inner hairline frame
  drawRoundedRect(ctx, 68, 68, WIDTH - 136, HEIGHT - 136, 8);
  ctx.lineWidth = 1;
  ctx.strokeStyle = '#DCECFA';
  ctx.stroke();

  // Geometric corner accents
  ctx.fillStyle = '#0067CC';
  ctx.fillRect(56, 56, 48, 8);
  ctx.fillRect(56, 56, 8, 48);
  ctx.fillRect(WIDTH - 104, 56, 48, 8);
  ctx.fillRect(WIDTH - 64, 56, 8, 48);
  ctx.fillRect(56, HEIGHT - 64, 48, 8);
  ctx.fillRect(56, HEIGHT - 104, 8, 48);

  // 2. Top Branding Row
  ctx.beginPath();
  ctx.arc(136, 134, 24, 0, Math.PI * 2);
  ctx.fillStyle = '#0B1641';
  ctx.fill();

  ctx.fillStyle = '#FFFFFF';
  ctx.font = '800 26px "Plus Jakarta Sans", "Inter", system-ui, sans-serif';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.fillText('C', 136, 136);

  ctx.textAlign = 'left';
  ctx.textBaseline = 'alphabetic';
  ctx.fillStyle = '#0B1641';
  ctx.font = '800 32px "Plus Jakarta Sans", "Inter", system-ui, sans-serif';
  ctx.fillText('CLUSTER', 176, 145);

  ctx.fillStyle = '#0067CC';
  ctx.font = '600 15px "Inter", system-ui, sans-serif';
  ctx.fillText(input.labels.issuedBy.toUpperCase(), 176, 168);

  // 3. Certificate Title
  ctx.textAlign = 'center';
  ctx.fillStyle = '#0B1641';
  ctx.font = '800 54px "Plus Jakarta Sans", "Inter", system-ui, sans-serif';
  ctx.fillText(input.labels.title.toUpperCase(), WIDTH / 2, 278);

  // Accent bar under title
  ctx.fillStyle = '#0067CC';
  ctx.fillRect(WIDTH / 2 - 70, 302, 140, 5);

  // 4. Volunteer Name
  ctx.fillStyle = '#4B4C52';
  ctx.font = '500 22px "Inter", system-ui, sans-serif';
  ctx.fillText(input.labels.awardedTo, WIDTH / 2, 368);

  ctx.fillStyle = '#0B1641';
  ctx.font = '800 56px "Plus Jakarta Sans", "Inter", system-ui, sans-serif';
  ctx.fillText(input.volunteerName || 'Volunteer', WIDTH / 2, 444);

  // Subtle rule under volunteer name
  ctx.fillStyle = '#E0E8F2';
  ctx.fillRect(WIDTH / 2 - 260, 468, 520, 2);

  // 5. Event / Project Title
  ctx.fillStyle = '#4B4C52';
  ctx.font = '500 22px "Inter", system-ui, sans-serif';
  ctx.fillText(input.labels.forProject, WIDTH / 2, 524);

  ctx.fillStyle = '#0067CC';
  ctx.font = '700 38px "Plus Jakarta Sans", "Inter", system-ui, sans-serif';
  const titleLines = wrapLines(ctx, input.eventTitle, 1180, 2);
  titleLines.forEach((line, idx) => {
    ctx.fillText(line, WIDTH / 2, 582 + idx * 48);
  });

  // 6. Metadata Card Strip
  const metaY = titleLines.length > 1 ? 662 : 636;
  const metaWidth = 1140;
  const metaX = (WIDTH - metaWidth) / 2;
  drawRoundedRect(ctx, metaX, metaY, metaWidth, 116, 14);
  ctx.fillStyle = '#F5F8FC';
  ctx.fill();
  ctx.lineWidth = 1.5;
  ctx.strokeStyle = '#DCE6F2';
  ctx.stroke();

  const metaItems: Array<{ label: string; value: string; accent?: boolean }> = [];
  if (input.eventDate) {
    metaItems.push({ label: input.labels.dateLabel, value: input.eventDate });
  }
  if (input.location) {
    metaItems.push({ label: input.labels.locationLabel, value: input.location });
  }
  metaItems.push({ label: input.labels.statusLabel, value: input.labels.statusText, accent: true });
  if (input.verifiedMinutes > 0) {
    metaItems.push({
      label: input.labels.verifiedHoursLabel,
      value: formatVerifiedMinutes(input.verifiedMinutes),
      accent: true,
    });
  }

  const colW = metaWidth / Math.max(1, metaItems.length);
  metaItems.forEach((item, index) => {
    const cx = metaX + colW * index + colW / 2;
    if (index > 0) {
      ctx.fillStyle = '#DCE6F2';
      ctx.fillRect(metaX + colW * index, metaY + 24, 1.5, 68);
    }

    ctx.textAlign = 'center';
    ctx.fillStyle = '#6B7280';
    ctx.font = '700 14px "Inter", system-ui, sans-serif';
    ctx.fillText(item.label.toUpperCase(), cx, metaY + 46);

    ctx.fillStyle = item.accent ? '#0067CC' : '#0B1641';
    ctx.font = '700 22px "Inter", system-ui, sans-serif';
    const valLines = wrapLines(ctx, item.value, colW - 28, 1);
    ctx.fillText(valLines[0] ?? item.value, cx, metaY + 84);
  });

  // 7. Footer: Signature (Left) & Contextual QR Code (Right)
  const issuedDateStr = new Date().toLocaleDateString(input.locale || 'ro-RO', {
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  });

  ctx.textAlign = 'left';
  ctx.fillStyle = '#0B1641';
  ctx.font = '700 22px "Plus Jakarta Sans", "Inter", system-ui, sans-serif';
  ctx.fillText(input.labels.issuedBy, 120, 932);

  ctx.fillStyle = '#D5E3F3';
  ctx.fillRect(120, 948, 340, 2);

  ctx.fillStyle = '#6B7280';
  ctx.font = '500 18px "Inter", system-ui, sans-serif';
  ctx.fillText(`${input.labels.issuedOnPrefix}: ${issuedDateStr}`, 120, 982);

  // QR Code Box
  const qrSize = 188;
  const qrX = WIDTH - 120 - qrSize;
  const qrY = 816;
  drawQrOnCanvas(ctx, qrUrl, qrX, qrY, qrSize);

  ctx.textAlign = 'right';
  ctx.fillStyle = '#4B4C52';
  ctx.font = '600 15px "Inter", system-ui, sans-serif';
  const qrCaptionLines = wrapLines(ctx, input.labels.qrCaption, 420, 2);
  qrCaptionLines.forEach((line, idx) => {
    ctx.fillText(line, qrX - 28, qrY + 86 + idx * 24);
  });

  return {
    dataUrl: canvas.toDataURL('image/png'),
    qrUrl,
    fileName: slugifyFileName(input.eventTitle),
  };
}

export function triggerPngDownload(dataUrl: string, fileName: string): void {
  const link = document.createElement('a');
  link.href = dataUrl;
  link.download = fileName;
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
}
