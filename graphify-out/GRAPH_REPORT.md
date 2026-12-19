# Graph Report - volunteer  (2026-12-19)

## Corpus Check
- 178 files · ~66,658 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 88 file(s) not represented in the graph (top: .scss 26, (none) 15, .properties 11)

## Summary
- 2113 nodes · 3777 edges · 166 communities (68 shown, 98 thin omitted)
- Extraction: 100% EXTRACTED · 0% INFERRED · 0% AMBIGUOUS · INFERRED: 16 edges (avg confidence: 0.85)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `3e1c933e`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- services.private.ts
- Injectable
- HomeAuthComponent
- Principal
- LoginFormAuthenticatorFactory
- types.ts
- EventServiceImpl.kt
- services.public.ts
- @angular/common
- ResetCredentialsAuthenticatorFactory
- TwoFactoryAuthenticatorFactory
- UserController.kt
- EventCategory
- User
- @angular/core
- EventFilterApi
- package.json
- profile-settings.ts
- UserServiceImpl.kt
- ForgotPasswordAuthenticator.kt
- PrivateGraphQlConfig.kt
- SecurityConfig.kt
- BackendRepository
- MyProjectsVolComponent
- UserGraphQlController.kt
- smoke.py
- app.config.ts
- VolunteerUserAdapter
- EventCategory
- EditEvent
- ForgotPasswordAuthenticatorFactory
- auth.service.ts
- TemplateKeys
- LocalUsers.kt
- dependencies
- FormAttributes
- StorageServiceImpl.kt
- EnrollmentServiceImpl.kt
- AuthService
- UserRole
- UserRoleApi
- VolunteerUserStorageProvider
- TwoFactoryAuthenticator.kt
- devDependencies
- scripts
- AddEvent
- LoginFormAuthenticator.kt
- UserStatus
- EventFileController.kt
- EventFileType
- EnrollGQL
- LocalStorageService
- MyProjectsNgoComponent
- GetAllEventsGQL
- GetCurrentUserEventsGQL
- EnrollmentService
- GetEventEnrollmentByIdGQL
- BusinessException
- GetUserByIdGQL
- ResetCredentialsAuthenticator.kt
- app.config.server.ts
- SwaggerConfig.kt
- InitiateTwoFactorGQL
- UnenrollGQL
- UpdateEventGQL
- production
- UpdateUserGQL
- options
- ProfileOverview
- UserStatus
- EventCategoryApi
- volunteerio
- schematics
- NgoFilterToolbarComponent
- SignupComponent
- VolunteerUserStorageProviderFactory
- WakeServer.kt
- server.ts
- angular.json
- InitialLoadingService
- VelocityConfig.kt
- @graphql-codegen/cli
- FooterComponent
- QrScannerComponent
- OtpConfirmationComponent
- local
- users/Model.kt
- EditPersonalDetails
- TermsComponent
- serve
- development
- LanguageApi
- event/Extension.kt
- EmailSubject
- EventFileType
- ProfileComponent
- TwoFactorServiceImpl
- users/Extensions.kt
- ErrorCode
- Local development (Windows)
- EmailServiceImpl
- environment.prod.ts
- environment.test.ts
- GoogleDriveConfiguration.kt
- StorageServiceImpl
- toEventDetails
- instant
- event/Model.kt
- home-auth.ts
- UserRepository
- xmasfafaton2026 · Volunteer · local development
- EmailLog
- Volunteerio
- Git rules
- ApplicationTests.kt
- EventReminderScheduler
- Agent instructions
- QrService
- StorageConfig
- StorageService

## God Nodes (most connected - your core abstractions)
1. `LanguageApi` - 69 edges
2. `EventCategory` - 50 edges
3. `EventCategoryApi` - 46 edges
4. `@angular/core` - 42 edges
5. `EventCategory` - 39 edges
6. `UserApi` - 34 edges
7. `AuthService` - 30 edges
8. `HomeAuthComponent` - 29 edges
9. `Principal` - 28 edges
10. `@angular/common` - 28 edges

## Surprising Connections (you probably didn't know these)
- `resendRegistrationOtp()` --references--> `LanguageApi`  [EXTRACTED]
  backend/src/main/kotlin/com/project/volunteer/users/service/UserServiceImpl.kt → backend/src/main/kotlin/com/project/volunteer/config/LanguageApi.kt
- `TwoFactorAlreadyEnabledException` --inherits--> `BusinessException`  [EXTRACTED]
  backend/src/main/kotlin/com/project/volunteer/twoFactor/Exceptions.kt → backend/src/main/kotlin/com/project/volunteer/BusinessException.kt
- `TwoFactorInvalidOtpStateException` --inherits--> `BusinessException`  [EXTRACTED]
  backend/src/main/kotlin/com/project/volunteer/twoFactor/Exceptions.kt → backend/src/main/kotlin/com/project/volunteer/BusinessException.kt
- `TwoFactorNotEnabledException` --inherits--> `BusinessException`  [EXTRACTED]
  backend/src/main/kotlin/com/project/volunteer/twoFactor/Exceptions.kt → backend/src/main/kotlin/com/project/volunteer/BusinessException.kt
- `GoogleDriveConfiguration` --references--> `StorageConfig`  [EXTRACTED]
  backend/src/main/kotlin/com/project/volunteer/config/GoogleDriveConfiguration.kt → backend/src/main/kotlin/com/project/volunteer/config/StorageConfig.kt

## Import Cycles
- None detected.

## Communities (166 total, 98 thin omitted)

### Community 0 - "services.private.ts"
Cohesion: 0.03
Nodes (68): ApproveEventDocument, ApproveEventMutation, ApproveEventMutationVariables, ConfirmEnrollmentDocument, ConfirmEnrollmentMutation, ConfirmEnrollmentMutationVariables, ConfirmTwoFactorDocument, ConfirmTwoFactorMutation (+60 more)

### Community 1 - "Injectable"
Cohesion: 0.09
Nodes (11): ApproveEventGQL, ConfirmEnrollmentGQL, ConfirmTwoFactorGQL, CreateEventGQL, DeleteUserGQL, GetAllUsersGQL, GetCurrentUserEnrollmentsGQL, GetCurrentUserGQL (+3 more)

### Community 2 - "HomeAuthComponent"
Cohesion: 0.06
Nodes (16): GetFilteredEventsQueryVariables, EventFilterInput, EventStatus, ApplicationsClosed, Cancelled, Completed, Draft, Full (+8 more)

### Community 3 - "Principal"
Cohesion: 0.09
Nodes (4): CustomJwtConverter, Principal, EventGraphQLController, TwoFactorGraphQlController

### Community 5 - "types.ts"
Cohesion: 0.06
Nodes (33): ConfirmEnrollmentInput, CreateEnrollmentInput, CreateEventDetailsInput, CreateEventInput, CreateUserInput, CreateUserRole, Moderator, Ngo (+25 more)

### Community 6 - "EventServiceImpl.kt"
Cohesion: 0.09
Nodes (20): Event, EventStatus, APPLICATIONS_CLOSED, CANCELLED, COMPLETED, DRAFT, FULL, IN_PROGRESS (+12 more)

### Community 7 - "services.public.ts"
Cohesion: 0.06
Nodes (27): CreateUserDocument, CreateUserGQL, CreateUserMutation, CreateUserMutationVariables, Exact, GetEventFilesDocument, GetEventFilesGQL, GetEventFilesQuery (+19 more)

### Community 8 - "@angular/common"
Cohesion: 0.17
Nodes (13): APP_ROUTES, AppRoute, ROUTE_HELPERS, authGuard(), guestGuard(), roleGuard(), AboutComponent, ImpactStat (+5 more)

### Community 12 - "EventCategory"
Cohesion: 0.06
Nodes (35): EventCategory, AddictionRecovery, Agriculture, AnimalCare, Business, ChildrenAndYouth, Construction, Culture (+27 more)

### Community 13 - "User"
Cohesion: 0.27
Nodes (5): User, toPasswordResetRequestedUser(), toPasswordUpdatedUser(), toSuspendedUser(), toUpdatedUser()

### Community 14 - "@angular/core"
Cohesion: 0.12
Nodes (15): TranslatePipe, GetEventsCreatedByCurrentUserQuery, NgoEvent, NgoEventCardComponent, NgoEvent, NgoEventPreviewModalComponent, NgoMetricsComponent, NgoEvent (+7 more)

### Community 15 - "EventFilterApi"
Cohesion: 0.20
Nodes (5): EventFilterApi, EventRepositoryCustom, EventAggregationResult, EventCount, EventRepositoryCustomImpl

### Community 16 - "package.json"
Cohesion: 0.07
Nodes (27): name, private, version, @angular/animations, @angular/build, @angular/cdk, @angular/cli, @angular/compiler (+19 more)

### Community 17 - "profile-settings.ts"
Cohesion: 0.08
Nodes (13): UpdateUserPreferencesGQL, Language, En, Ro, Ru, UpdateUserPreferencesInput, ProfileSettingsComponent, SettingsForm (+5 more)

### Community 18 - "UserServiceImpl.kt"
Cohesion: 0.13
Nodes (18): LoginResponseApi, UpdateUserApi, UserApi, UserLoginTwoFactorEvent, create(), getAll(), getByEmail(), getById() (+10 more)

### Community 23 - "BackendRepository"
Cohesion: 0.13
Nodes (5): LoginRequest, UpdatePasswordRequest, ValidateOtpRequest, VolunteerUser, BackendRepository

### Community 24 - "MyProjectsVolComponent"
Cohesion: 0.10
Nodes (5): EnrollmentStatus, Completed, Confirmed, Enrolled, MyProjectsVolComponent

### Community 25 - "UserGraphQlController.kt"
Cohesion: 0.14
Nodes (3): UserGraphQlController, getById(), updatePassword()

### Community 26 - "smoke.py"
Cohesion: 0.12
Nodes (4): QrServiceImpl, graphql(), login(), main()

### Community 27 - "app.config.ts"
Cohesion: 0.16
Nodes (7): routes, authInterceptor(), graphqlProvider, LANGUAGE_LOCALES, TranslationService, apollo-angular, @apollo/client

### Community 28 - "VolunteerUserAdapter"
Cohesion: 0.09
Nodes (5): UserStatus, ACTIVE, INACTIVE, SUSPENDED, VolunteerUserAdapter

### Community 29 - "EventCategory"
Cohesion: 0.06
Nodes (35): EventCategory, ADDICTION_RECOVERY, AGRICULTURE, ANIMAL_CARE, BUSINESS, CHILDREN_AND_YOUTH, CONSTRUCTION, CULTURE (+27 more)

### Community 30 - "EditEvent"
Cohesion: 0.11
Nodes (6): UpdateEventStatus, Draft, PendingApproval, Published, Rejected, EditEvent

### Community 32 - "auth.service.ts"
Cohesion: 0.14
Nodes (9): GlobalLoaderComponent, NavbarComponent, AppUserRole, EVENT_MANAGEMENT_ROLES, USER_ROLES, GenericStatus, Nok, Ok (+1 more)

### Community 33 - "TemplateKeys"
Cohesion: 0.18
Nodes (11): TemplateKeys, APP_LOGO, EVENT_LOCATION, EVENT_START_TIME, EVENT_TITLE, LOCALE, MESSAGES, OTP (+3 more)

### Community 35 - "dependencies"
Cohesion: 0.10
Nodes (21): dependencies, @angular/animations, @angular/cdk, @angular/common, @angular/compiler, @angular/core, @angular/forms, @angular/material (+13 more)

### Community 36 - "FormAttributes"
Cohesion: 0.25
Nodes (7): CommonModels, FormAttributes, CONFIRM_PASSWORD, NEW_PASSWORD, OLD_PASSWORD, OTP_CODE, USERNAME

### Community 38 - "EnrollmentServiceImpl.kt"
Cohesion: 0.05
Nodes (21): EnrollmentGraphQlController, Enrollment, EnrollmentStatus, COMPLETED, CONFIRMED, ENROLLED, EnrollmentStatusHistory, EnrollmentNotFoundException (+13 more)

### Community 40 - "UserRole"
Cohesion: 0.40
Nodes (5): UserRole, ADMIN, MODERATOR, NGO, VOLUNTEER

### Community 41 - "UserRoleApi"
Cohesion: 0.40
Nodes (5): UserRoleApi, ADMIN, MODERATOR, NGO, VOLUNTEER

### Community 44 - "devDependencies"
Cohesion: 0.11
Nodes (18): devDependencies, @angular/build, @angular/cli, @angular/compiler-cli, eslint, @eslint/js, globals, @graphql-codegen/cli (+10 more)

### Community 45 - "scripts"
Cohesion: 0.11
Nodes (18): scripts, api, build, build:prod, build:test, codegen, codegen:private, codegen:public (+10 more)

### Community 46 - "AddEvent"
Cohesion: 0.14
Nodes (4): CreateEventStatus, Draft, PendingApproval, AddEvent

### Community 48 - "UserStatus"
Cohesion: 0.50
Nodes (4): UserStatus, Active, Inactive, Suspended

### Community 49 - "EventFileController.kt"
Cohesion: 0.05
Nodes (12): EventFileController, EventFile, EventFileType, ATTACHMENT, COVER, GALLERY, EventFileRepository, EventFileService (+4 more)

### Community 50 - "EventFileType"
Cohesion: 0.50
Nodes (4): EventFileType, ATTACHMENT, COVER, GALLERY

### Community 60 - "BusinessException"
Cohesion: 0.24
Nodes (5): BusinessException, EmailNotFoundException, TwoFactorAlreadyEnabledException, TwoFactorNotEnabledException, UserNotFoundException

### Community 63 - "app.config.server.ts"
Cohesion: 0.21
Nodes (8): App, appConfig, config, serverConfig, serverRoutes, @angular/platform-browser, @angular/ssr, zone.js

### Community 68 - "production"
Cohesion: 0.17
Nodes (13): build, builder, configurations, defaultConfiguration, production, test, budgets, buildTarget (+5 more)

### Community 70 - "options"
Cohesion: 0.17
Nodes (12): options, assets, browser, outputMode, outputPath, security, server, ssr (+4 more)

### Community 73 - "UserStatus"
Cohesion: 0.50
Nodes (4): UserStatus, ACTIVE, INACTIVE, SUSPENDED

### Community 74 - "EventCategoryApi"
Cohesion: 0.06
Nodes (35): EventCategoryApi, ADDICTION_RECOVERY, AGRICULTURE, ANIMAL_CARE, BUSINESS, CHILDREN_AND_YOUTH, CONSTRUCTION, CULTURE (+27 more)

### Community 75 - "volunteerio"
Cohesion: 0.20
Nodes (10): test, include, volunteerio, builder, options, architect, prefix, projectType (+2 more)

### Community 76 - "schematics"
Cohesion: 0.20
Nodes (10): skipTests, style, skipTests, skipTests, skipTests, @schematics/angular:component, @schematics/angular:guard, @schematics/angular:pipe (+2 more)

### Community 85 - "server.ts"
Cohesion: 0.22
Nodes (6): app, angularApp, app, browserDistFolder, reqHandler, express

### Community 86 - "angular.json"
Cohesion: 0.25
Nodes (7): cli, analytics, packageManager, newProjectRoot, projects, $schema, version

### Community 91 - "@graphql-codegen/cli"
Cohesion: 0.29
Nodes (4): config, config, config, @graphql-codegen/cli

### Community 95 - "local"
Cohesion: 0.33
Nodes (6): local, optimization, outputHashing, outputMode, server, ssr

### Community 96 - "users/Model.kt"
Cohesion: 0.22
Nodes (13): CreateUserApi, CreateUserRoleApi, MODERATOR, NGO, VOLUNTEER, LoginUserApi, ResetPasswordApi, UpdatePasswordApi (+5 more)

### Community 103 - "serve"
Cohesion: 0.40
Nodes (5): serve, proxyConfig, builder, defaultConfiguration, options

### Community 104 - "development"
Cohesion: 0.40
Nodes (5): development, buildTarget, extractLicenses, optimization, sourceMap

### Community 106 - "LanguageApi"
Cohesion: 0.11
Nodes (10): LanguageApi, EN, RO, RU, toLanguageApi(), EventNotFoundException, EventApi, EventService (+2 more)

### Community 110 - "event/Extension.kt"
Cohesion: 0.10
Nodes (21): toCreateEventApi(), toCreateEventDetailsApi(), toEventApi(), toEventCategoryApi(), toEventCategoryGql(), toEventDescriptionApi(), toEventDetailsApi(), toEventDetailsGql() (+13 more)

### Community 111 - "EmailSubject"
Cohesion: 0.15
Nodes (12): EmailSubject, ENROLLMENT_CONFIRMATION, EVENT_REMINDER, PASSWORD_RESET, REGISTRATION, TWO_FACTOR_AUTH, TemplateName, ENROLLMENT_CONFIRMATION (+4 more)

### Community 112 - "EventFileType"
Cohesion: 0.50
Nodes (4): EventFileType, ATTACHMENT, COVER, GALLERY

### Community 117 - "TwoFactorServiceImpl"
Cohesion: 0.06
Nodes (9): OtpGenerator, TwoFactorController, TwoFactorInvalidOtpStateException, ConfirmTwoFactorApi, DisableTwoFactorApi, TwoFactorRepository, TwoFactorService, TwoFactorServiceImpl (+1 more)

### Community 118 - "users/Extensions.kt"
Cohesion: 0.14
Nodes (14): toCreateUserApi(), toCreateUserRoleApi(), toLanguageApi(), toLanguageGql(), toUpdateUserApi(), toUser(), toUserApi(), toUserGql() (+6 more)

### Community 119 - "ErrorCode"
Cohesion: 0.12
Nodes (17): ErrorCode, E400_001, E400_002, E400_003, E400_004, E400_005, E400_006, E404_001 (+9 more)

### Community 120 - "Local development (Windows)"
Cohesion: 0.10
Nodes (20): 1. Build the JAR, 2. Install the JAR and theme into Keycloak, 3. Start Keycloak, 4. Set up the realm (first time only), 5. Test, Change environment variables or secrets, Check what is inside the running image, Configuration (+12 more)

### Community 142 - "toEventDetails"
Cohesion: 0.19
Nodes (11): EventDescription, EventDetails, EventDressCode, CASUAL, COSTUME, FORMAL, EventTitle, toEventDescription() (+3 more)

### Community 153 - "event/Model.kt"
Cohesion: 0.11
Nodes (31): toEventFileResponseApi(), toEventFileTypeApi(), CreateEventApi, CreateEventDetailsApi, EventDescriptionApi, EventDetailsApi, EventDressCodeApi, CASUAL (+23 more)

### Community 157 - "home-auth.ts"
Cohesion: 0.12
Nodes (16): GetEventByIdGQL, GetFilteredEventsGQL, GetFilteredEventsQuery, EventFileType, Attachment, Cover, Gallery, UpdateEventInput (+8 more)

### Community 166 - "xmasfafaton2026 · Volunteer · local development"
Cohesion: 0.22
Nodes (8): Five-minute demo, Hackathon scope, How the services connect, Rehearsal with fixtures/signup.csv, Source snapshots, Technical acceptance plan, Verify and operate, xmasfafaton2026 · Volunteer · local development

### Community 170 - "EmailLog"
Cohesion: 0.29
Nodes (5): EmailLog, EmailStatus, FAILED, SENT, EmailLogRepository

### Community 173 - "Volunteerio"
Cohesion: 0.25
Nodes (7): Additional Resources, Building, Code scaffolding, Development server, Running end-to-end tests, Running unit tests, Volunteerio

### Community 174 - "Git rules"
Cohesion: 0.29
Nodes (6): Blocked on the main branch, Branches, Commits, Daily flow, Git rules, Pull requests

### Community 189 - "Agent instructions"
Cohesion: 0.50
Nodes (3): Agent instructions, graphify, Working together

### Community 204 - "StorageService"
Cohesion: 0.18
Nodes (3): FileReference, PlaceholderStorage, StorageService

## Knowledge Gaps
- **547 isolated node(s):** `E400_001`, `E400_002`, `E400_003`, `E400_004`, `E400_005` (+542 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 940 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **98 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `BackendRepository` connect `BackendRepository` to `ResetCredentialsAuthenticatorFactory`, `TwoFactoryAuthenticatorFactory`, `TwoFactoryAuthenticator.kt`, `VolunteerUserStorageProvider`, `VolunteerUserStorageProviderFactory`, `ForgotPasswordAuthenticator.kt`, `ResetCredentialsAuthenticator.kt`, `ForgotPasswordAuthenticatorFactory`?**
  _High betweenness centrality (0.047) - this node is a cross-community bridge._
- **What connects `E400_001`, `E400_002`, `E400_003` to the rest of the system?**
  _547 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `services.private.ts` be split into smaller, more focused modules?**
  _Cohesion score 0.028985507246376812 - nodes in this community are weakly interconnected._
- **Why does `Principal` connect `Principal` to `EnrollmentServiceImpl.kt`, `UserController.kt`, `UserServiceImpl.kt`, `TwoFactorServiceImpl`, `UserGraphQlController.kt`?**
  _High betweenness centrality (0.047) - this node is a cross-community bridge._
- **Should `Injectable` be split into smaller, more focused modules?**
  _Cohesion score 0.08695652173913043 - nodes in this community are weakly interconnected._
- **Why does `LanguageApi` connect `LanguageApi` to `users/Model.kt`, `EnrollmentServiceImpl.kt`, `EventServiceImpl.kt`, `User`, `event/Extension.kt`, `toEventDetails`, `EventFilterApi`, `EventFileController.kt`, `UserServiceImpl.kt`, `EmailServiceImpl.kt`, `users/Extensions.kt`, `event/Model.kt`, `EmailServiceImpl`?**
  _High betweenness centrality (0.047) - this node is a cross-community bridge._
- **Should `HomeAuthComponent` be split into smaller, more focused modules?**
  _Cohesion score 0.05647058823529412 - nodes in this community are weakly interconnected._