import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { extractIcsFileName, MyShiftsService } from './my-shifts.service';

describe('MyShiftsService', () => {
  let service: MyShiftsService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), MyShiftsService],
    });
    service = TestBed.inject(MyShiftsService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('requests all shifts as a blob .ics file', () => {
    const blob = new Blob(['BEGIN:VCALENDAR\r\nEND:VCALENDAR\r\n'], { type: 'text/calendar' });
    let resultType: string | undefined;

    service.downloadIcs().subscribe((res) => {
      resultType = res.body?.type;
    });

    const req = httpMock.expectOne('/api/v1/shifts/mine.ics');
    expect(req.request.method).toBe('GET');
    expect(req.request.responseType).toBe('blob');
    req.flush(blob);
    expect(resultType).toBe('text/calendar');
  });

  it('encodes eventId and shiftId for scoped .ics downloads', () => {
    service.downloadIcs('E 1', 'S/1').subscribe();
    const req = httpMock.expectOne('/api/v1/shifts/mine/E%201/S%2F1.ics');
    expect(req.request.method).toBe('GET');
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['ok']));

    service.downloadIcs('E 1').subscribe();
    const eventReq = httpMock.expectOne('/api/v1/shifts/mine/E%201.ics');
    expect(eventReq.request.method).toBe('GET');
    eventReq.flush(new Blob(['ok']));
  });

  it('requests coordinated events from /api/v1/shifts/coordinated', () => {
    let titles: Array<string | null> = [];
    service.getCoordinated().subscribe((items) => {
      titles = items.map((i) => i.title);
    });
    const req = httpMock.expectOne('/api/v1/shifts/coordinated');
    expect(req.request.method).toBe('GET');
    req.flush([{ eventId: 'E1', title: 'Festival', shiftIds: ['S1'], startDate: '2026-12-18', location: 'Center' }]);
    expect(titles).toEqual(['Festival']);
  });

  it('extracts filenames from Content-Disposition headers safely', () => {
    expect(extractIcsFileName('attachment; filename="festival-s1.ics"')).toBe('festival-s1.ics');
    expect(extractIcsFileName("attachment; filename*=UTF-8''my%20shifts.ics")).toBe('my shifts.ics');
    expect(extractIcsFileName(null, 'fallback.ics')).toBe('fallback.ics');
  });
});
