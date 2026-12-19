export const APP_ROUTES = {
  HOME: '',
  GUEST: 'guest',
  PROJECTS: 'proiecte',
  ORGANIZATIONS: 'organizatii',
  LOGIN: 'login',
  SIGNUP: 'inregistrare',
  ADD_EVENT: 'adauga-eveniment',
  EDIT_EVENT: 'editeaza-eveniment/:id',
  ADMIN_EVENT: 'administrare-eveniment/:id',
  ADMIN_EVENT_DEFAULT: 'administrare-eveniment',
  MANAGE_EVENTS: 'gestioneaza-evenimente',
  MODERATION: 'moderare',
  OTP: 'confirmare-otp',
  PROFILE: 'profil',
  SETTINGS: 'setari',
  TERMS: 'termeni',
  PRIVACY: 'confidentialitate',
  COOKIES: 'cookies',
  SCAN_QR: 'scanare-prezenta',
  CALENDAR: 'calendar',
  PUBLIC_SCHEDULE: 'schedule',
  EVENT_IMPORT: 'events/:id/import',
  EVENT_SHIFTS: 'events/:id/shifts',
  EVENT_SHIFT_IMPORT: 'events/:id/shifts/import',
  EVENT_VOLUNTEERS: 'events/:id/volunteers',
  EVENT_CHECK_IN: 'events/:id/check-in',
  NOT_FOUND: '**'
} as const;

export type AppRoute = typeof APP_ROUTES[keyof typeof APP_ROUTES];

/**
 * Centralized route helper methods to build paths and dynamic route params
 */
export const ROUTE_HELPERS = {
  homeAuth: () => '/',
  home: () => `/${APP_ROUTES.GUEST}`,
  guest: () => `/${APP_ROUTES.GUEST}`,
  projects: () => `/${APP_ROUTES.PROJECTS}`,
  organizations: () => `/${APP_ROUTES.ORGANIZATIONS}`,
  login: () => `/${APP_ROUTES.LOGIN}`,
  signup: () => `/${APP_ROUTES.SIGNUP}`,
  otp: () => `/${APP_ROUTES.OTP}`,
  profile: () => `/${APP_ROUTES.PROFILE}`,
  settings: () => `/${APP_ROUTES.SETTINGS}`,
  terms: () => `/${APP_ROUTES.TERMS}`,
  privacy: () => `/${APP_ROUTES.PRIVACY}`,
  cookies: () => `/${APP_ROUTES.COOKIES}`,
  addEvent: () => `/${APP_ROUTES.ADD_EVENT}`,
  moderation: () => `/${APP_ROUTES.MODERATION}`,
  editEvent: (id: string | number) => `/${APP_ROUTES.EDIT_EVENT.replace(':id', String(id))}`,
  adminEvent: (id?: string | number) =>
    id ? `/${APP_ROUTES.ADMIN_EVENT.replace(':id', String(id))}` : `/${APP_ROUTES.ADMIN_EVENT_DEFAULT}`,
  manageEvents: () => `/${APP_ROUTES.MANAGE_EVENTS}`,
  scanQr: () => `/${APP_ROUTES.SCAN_QR}`,
  calendar: () => `/${APP_ROUTES.CALENDAR}`,
  publicSchedule: () => `/${APP_ROUTES.PUBLIC_SCHEDULE}`,
  eventImport: (id: string | number) => `/${APP_ROUTES.EVENT_SHIFT_IMPORT.replace(':id', String(id))}`,
  eventShifts: (id: string | number) => `/${APP_ROUTES.EVENT_SHIFTS.replace(':id', String(id))}`,
  eventVolunteers: (id: string | number) => `/${APP_ROUTES.EVENT_VOLUNTEERS.replace(':id', String(id))}`,
  eventCheckIn: (id: string | number) => `/${APP_ROUTES.EVENT_CHECK_IN.replace(':id', String(id))}`,
} as const;
