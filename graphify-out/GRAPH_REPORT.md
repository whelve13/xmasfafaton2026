# Graph Report - xmasfafaton2026  (2026-12-19)

## Corpus Check
- 187 files · ~67,550 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 88 file(s) not represented in the graph (top: .scss 26, (none) 15, .properties 11)
- WARNING: 88 of 320 files seen (28%) have no supported extractor and are missing from this graph entirely. It may look complete while representing only part of the codebase.

## Summary
- 2789 nodes · 4581 edges · 264 communities (142 shown, 122 thin omitted)
- Extraction: 99% EXTRACTED · 1% INFERRED · 0% AMBIGUOUS · INFERRED: 62 edges (avg confidence: 0.83)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `c36cdd86`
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
- CurrentUserLoaderService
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
- exceptions
- comments
- empty-blocks
- FormAttributes
- mail
- EnrollmentServiceImpl.kt
- AuthService
- EnrollmentGraphQlController.kt
- UserRoleApi
- VolunteerUserStorageProvider
- TwoFactoryAuthenticator.kt
- complexity
- scripts
- AddEvent
- LoginFormAuthenticator.kt
- potential-bugs
- EventFileController.kt
- EventFileType
- EnrollGQL
- StorageServiceImpl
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
- coroutines
- performance
- EventCategoryApi
- volunteerio
- schematics
- NgoFilterToolbarComponent
- SignupComponent
- VolunteerUserStorageProviderFactory
- WakeServer.kt
- Enrollment
- server.ts
- angular.json
- my-projects-vol.ts
- VelocityConfig.kt
- @graphql-codegen/cli
- FooterComponent
- QrScannerComponent
- OtpConfirmationComponent
- local
- CreateUserRoleApi
- EditPersonalDetails
- TermsComponent
- serve
- development
- LanguageApi
- steps
- event/Extension.kt
- EmailSubject
- EventFileType
- ProfileComponent
- TwoFactorServiceImpl
- users/Extensions.kt
- ErrorCode
- Local development (Windows)
- EmailServiceImpl.kt
- environment.prod.ts
- environment.test.ts
- Principal
- GoogleDriveConfiguration.kt
- style
- toEventDetails
- instant
- StorageController.kt
- TooManyFunctions
- event/Model.kt
- EventFile
- naming
- detekt.yml
- home-auth.ts
- services
- spring
- backend
- ModeratorDashboardComponent
- healthcheck
- CyclomaticComplexMethod
- xmasfafaton2026 · Volunteer · local development
- application.yml
- keycloak
- frontend
- EmailLog
- LongParameterList
- IgnoredReturnValue
- Volunteerio
- Git rules
- management
- ApplicationTests.kt
- environment
- allowBuilds
- ComplexInterface
- EventReminderScheduler
- DoubleNegativeLambda
- FunctionNaming
- ObjectPropertyNaming
- VariableNaming
- UnnamedParameterUse
- MessageResolver
- mail
- smtp
- Agent instructions
- annotations
- NamedArguments
- ConstructorParameterNaming
- InvalidPackageDeclaration
- TopLevelPropertyNaming
- credentials
- resourceserver
- mongodb
- graphiql
- UserRole
- BracesOnIfStatements
- BracesOnWhenStatements
- ClassNaming
- NestedScopeFunctions
- StorageService
- DataClassContainsFunctions
- Deprecation
- DoubleMutabilityForCollection
- EnumNaming
- FunctionNameMaxLength
- FunctionNameMinLength
- FunctionParameterNaming
- ImplicitUnitReturnType
- LateinitUsage
- MatchingDeclarationName
- PackageNaming
- multipart
- AvoidReferentialEquality
- CascadingCallWrapping
- CastNullableToNonNullableType
- LabeledExpression
- MethodOverloading
- NestedBlockDepth
- DestructuringDeclarationWithTooManyEntries
- ElseCaseInsteadOfExhaustiveWhen
- ExpressionBodySyntax
- ForbiddenClassName
- LambdaParameterNaming
- MissingPackageDeclaration
- MissingSuperCall
- MissingUseCall
- VariableMaxLength
- VariableMinLength
- UnsafeCallOnNullableType
- UnsafeCast
- mongodb
- AbstractClassCanBeInterface
- AlsoCouldBeApply
- CanBeNonNullable
- CastToNullableType
- DoubleNegativeExpression
- EqualsNullCall
- EqualsOnSignatureLine
- EqualsWithHashCodeExist
- ExplicitCollectionElementAccessMethod
- HasPlatformType
- InvalidRange
- IteratorNotThrowingNoSuchElementException
- MapGetWithNotNullAssertionOperator
- NullCheckOnMutableProperty
- PropertyUsedBeforeDeclaration
- UnconditionalJumpStatementInLoop
- UnnecessaryNotNullCheck
- UnnecessarySafeCall
- UnreachableCode
- UnusedUnaryOperator
- UselessPostfixExpression
- WrongEqualsTypeParameter
- COORDINATION.md

## God Nodes (most connected - your core abstractions)
1. `LanguageApi` - 69 edges
2. `EventCategory` - 50 edges
3. `EventCategoryApi` - 46 edges
4. `@angular/core` - 43 edges
5. `potential-bugs` - 41 edges
6. `EventCategory` - 39 edges
7. `UserApi` - 34 edges
8. `AuthService` - 30 edges
9. `@angular/common` - 29 edges
10. `HomeAuthComponent` - 29 edges

## Surprising Connections (you probably didn't know these)
- `resendRegistrationOtp()` --references--> `LanguageApi`  [EXTRACTED]
  backend/src/main/kotlin/com/project/volunteer/users/service/UserServiceImpl.kt → backend/src/main/kotlin/com/project/volunteer/config/LanguageApi.kt
- `TwoFactorAlreadyEnabledException` --inherits--> `BusinessException`  [EXTRACTED]
  backend/src/main/kotlin/com/project/volunteer/twoFactor/Exceptions.kt → backend/src/main/kotlin/com/project/volunteer/BusinessException.kt
- `TwoFactorNotEnabledException` --inherits--> `BusinessException`  [EXTRACTED]
  backend/src/main/kotlin/com/project/volunteer/twoFactor/Exceptions.kt → backend/src/main/kotlin/com/project/volunteer/BusinessException.kt
- `User` --references--> `LanguageApi`  [EXTRACTED]
  backend/src/main/kotlin/com/project/volunteer/users/Entity.kt → backend/src/main/kotlin/com/project/volunteer/config/LanguageApi.kt
- `toLanguageApi()` --references--> `LanguageApi`  [EXTRACTED]
  backend/src/main/kotlin/com/project/volunteer/users/Extensions.kt → backend/src/main/kotlin/com/project/volunteer/config/LanguageApi.kt

## Import Cycles
- None detected.

## Communities (264 total, 122 thin omitted)

### Community 0 - "services.private.ts"
Cohesion: 0.03
Nodes (68): ApproveEventDocument, ApproveEventMutation, ApproveEventMutationVariables, ConfirmEnrollmentDocument, ConfirmEnrollmentMutation, ConfirmEnrollmentMutationVariables, ConfirmTwoFactorDocument, ConfirmTwoFactorMutation (+60 more)

### Community 1 - "Injectable"
Cohesion: 0.09
Nodes (11): ApproveEventGQL, ConfirmEnrollmentGQL, ConfirmTwoFactorGQL, CreateEventGQL, DeleteUserGQL, GetAllUsersGQL, GetCurrentUserEnrollmentsGQL, GetCurrentUserGQL (+3 more)

### Community 2 - "HomeAuthComponent"
Cohesion: 0.11
Nodes (3): GetFilteredEventsQueryVariables, EventFilterInput, HomeAuthComponent

### Community 5 - "types.ts"
Cohesion: 0.05
Nodes (34): UpdateUserPreferencesGQL, ConfirmEnrollmentInput, CreateEnrollmentInput, CreateEventDetailsInput, CreateUserInput, CreateUserRole, Moderator, Ngo (+26 more)

### Community 6 - "EventServiceImpl.kt"
Cohesion: 0.13
Nodes (16): Event, EventStatus, APPLICATIONS_CLOSED, CANCELLED, COMPLETED, DRAFT, FULL, IN_PROGRESS (+8 more)

### Community 7 - "services.public.ts"
Cohesion: 0.06
Nodes (27): CreateUserDocument, CreateUserGQL, CreateUserMutation, CreateUserMutationVariables, Exact, GetEventFilesDocument, GetEventFilesGQL, GetEventFilesQuery (+19 more)

### Community 8 - "@angular/common"
Cohesion: 0.26
Nodes (9): APP_ROUTES, AppRoute, ROUTE_HELPERS, authGuard(), guestGuard(), roleGuard(), AccountRole, @angular/forms (+1 more)

### Community 12 - "EventCategory"
Cohesion: 0.06
Nodes (35): EventCategory, AddictionRecovery, Agriculture, AnimalCare, Business, ChildrenAndYouth, Construction, Culture (+27 more)

### Community 13 - "User"
Cohesion: 0.09
Nodes (18): LocalUsers, ErrorResponse, User, UserRole, ADMIN, MODERATOR, NGO, VOLUNTEER (+10 more)

### Community 14 - "@angular/core"
Cohesion: 0.08
Nodes (22): TranslatePipe, GetEventsCreatedByCurrentUserQuery, AboutComponent, ImpactStat, ValueCard, NgoEvent, NgoEventCardComponent, NgoEvent (+14 more)

### Community 15 - "EventFilterApi"
Cohesion: 0.22
Nodes (4): EventRepositoryCustom, EventRepositoryCustomImpl, EventAggregationResult, EventCount

### Community 16 - "package.json"
Cohesion: 0.05
Nodes (62): dependencies, @angular/animations@^21.2.22, @angular/cdk@^21.2.14, @angular/common@^21.2.0, @angular/compiler@^21.2.0, @angular/core@^21.2.0, @angular/forms@^21.2.0, @angular/material@^21.2.14 (+54 more)

### Community 18 - "UserServiceImpl.kt"
Cohesion: 0.11
Nodes (29): CreateUserApi, LoginResponseApi, LoginUserApi, ResetPasswordApi, UpdatePasswordApi, UpdateUserApi, UserApi, UserLoginTwoFactorEvent (+21 more)

### Community 24 - "MyProjectsVolComponent"
Cohesion: 0.10
Nodes (5): EnrollmentStatus, Completed, Confirmed, Enrolled, MyProjectsVolComponent

### Community 26 - "smoke.py"
Cohesion: 0.12
Nodes (4): QrServiceImpl, graphql(), login(), main()

### Community 27 - "app.config.ts"
Cohesion: 0.12
Nodes (14): routes, authInterceptor(), graphqlProvider, CreateEventInput, EventDressCode, Casual, Costume, Formal (+6 more)

### Community 28 - "VolunteerUserAdapter"
Cohesion: 0.09
Nodes (6): LoginRequest, UserStatus, ACTIVE, INACTIVE, SUSPENDED, VolunteerUserAdapter

### Community 29 - "EventCategory"
Cohesion: 0.06
Nodes (35): EventCategory, ADDICTION_RECOVERY, AGRICULTURE, ANIMAL_CARE, BUSINESS, CHILDREN_AND_YOUTH, CONSTRUCTION, CULTURE (+27 more)

### Community 30 - "EditEvent"
Cohesion: 0.11
Nodes (6): UpdateEventStatus, Draft, PendingApproval, Published, Rejected, EditEvent

### Community 32 - "auth.service.ts"
Cohesion: 0.13
Nodes (9): NavbarComponent, AppUserRole, EVENT_MANAGEMENT_ROLES, USER_ROLES, GenericStatus, Nok, Ok, SupportedLanguage (+1 more)

### Community 33 - "exceptions"
Cohesion: 0.05
Nodes (43): active, active, methodNames, exceptions, active, ErrorUsageWithThrowable, ExceptionRaisedInUnexpectedLocation, InstanceOfCheckForException (+35 more)

### Community 34 - "comments"
Cohesion: 0.05
Nodes (41): active, licenseTemplate, licenseTemplateIsRegex, comments, AbsentOrWrongFileLicense, active, DeprecatedBlockTag, DocumentationOverPrivateFunction (+33 more)

### Community 35 - "empty-blocks"
Cohesion: 0.06
Nodes (34): empty-blocks, active, EmptyCatchBlock, EmptyClassBlock, EmptyDefaultConstructor, EmptyDoWhileBlock, EmptyElseBlock, EmptyFinallyBlock (+26 more)

### Community 36 - "FormAttributes"
Cohesion: 0.25
Nodes (7): CommonModels, FormAttributes, CONFIRM_PASSWORD, NEW_PASSWORD, OLD_PASSWORD, OTP_CODE, USERNAME

### Community 37 - "mail"
Cohesion: 0.07
Nodes (26): password, roles, username, issuer-uri, jwk-set-uri, host, password, port (+18 more)

### Community 38 - "EnrollmentServiceImpl.kt"
Cohesion: 0.14
Nodes (9): EnrollmentNotFoundException, toEnrollmentResponseApi(), CreateEnrollmentApi, EnrollmentResponseApi, GenericStatusApi, NOK, OK, EnrollmentService (+1 more)

### Community 40 - "EnrollmentGraphQlController.kt"
Cohesion: 0.14
Nodes (5): EnrollmentGraphQlController, toCreateEnrollmentApi(), toEnrollmentGql(), toEntity(), toGenericPayloadGQL()

### Community 41 - "UserRoleApi"
Cohesion: 0.40
Nodes (5): UserRoleApi, ADMIN, MODERATOR, NGO, VOLUNTEER

### Community 44 - "complexity"
Cohesion: 0.09
Nodes (23): active, allowedComplexity, active, allowedConditions, complexity, active, CognitiveComplexMethod, ComplexCondition (+15 more)

### Community 45 - "scripts"
Cohesion: 0.11
Nodes (18): scripts, api, build, build:prod, build:test, codegen, codegen:private, codegen:public (+10 more)

### Community 46 - "AddEvent"
Cohesion: 0.14
Nodes (4): CreateEventStatus, Draft, PendingApproval, AddEvent

### Community 48 - "potential-bugs"
Cohesion: 0.09
Nodes (22): active, active, active, active, active, active, active, active (+14 more)

### Community 49 - "EventFileController.kt"
Cohesion: 0.14
Nodes (6): EventFileController, EventFileType, ATTACHMENT, COVER, GALLERY, EventFileService

### Community 50 - "EventFileType"
Cohesion: 0.50
Nodes (4): EventFileType, ATTACHMENT, COVER, GALLERY

### Community 53 - "StorageServiceImpl"
Cohesion: 0.07
Nodes (5): toFileReference(), FileReference, PlaceholderStorage, LocalStorageService, StorageServiceImpl

### Community 60 - "BusinessException"
Cohesion: 0.23
Nodes (6): BusinessException, EmailNotFoundException, TwoFactorAlreadyEnabledException, TwoFactorInvalidOtpStateException, TwoFactorNotEnabledException, UserNotFoundException

### Community 63 - "app.config.server.ts"
Cohesion: 0.14
Nodes (12): @angular/platform-browser@^21.2.0, @angular/ssr@^21.2.23, zone.js@^0.16.3, App, appConfig, config, serverConfig, serverRoutes (+4 more)

### Community 68 - "production"
Cohesion: 0.17
Nodes (13): build, builder, configurations, defaultConfiguration, production, test, budgets, buildTarget (+5 more)

### Community 70 - "options"
Cohesion: 0.17
Nodes (12): options, assets, browser, outputMode, outputPath, security, server, ssr (+4 more)

### Community 71 - "coroutines"
Cohesion: 0.09
Nodes (22): active, coroutines, active, CoroutineLaunchedInTestWithoutRunTest, GlobalCoroutineUsage, InjectDispatcher, RedundantSuspendModifier, SleepInsteadOfDelay (+14 more)

### Community 73 - "performance"
Cohesion: 0.10
Nodes (21): active, active, allowedOperations, active, excludes, performance, active, ArrayPrimitive (+13 more)

### Community 74 - "EventCategoryApi"
Cohesion: 0.06
Nodes (35): EventCategoryApi, ADDICTION_RECOVERY, AGRICULTURE, ANIMAL_CARE, BUSINESS, CHILDREN_AND_YOUTH, CONSTRUCTION, CULTURE (+27 more)

### Community 75 - "volunteerio"
Cohesion: 0.20
Nodes (10): test, include, volunteerio, builder, options, architect, prefix, projectType (+2 more)

### Community 76 - "schematics"
Cohesion: 0.20
Nodes (10): skipTests, style, skipTests, skipTests, skipTests, @schematics/angular:component, @schematics/angular:guard, @schematics/angular:pipe (+2 more)

### Community 84 - "Enrollment"
Cohesion: 0.20
Nodes (7): Enrollment, EnrollmentStatus, COMPLETED, CONFIRMED, ENROLLED, EnrollmentStatusHistory, EnrollmentRepository

### Community 85 - "server.ts"
Cohesion: 0.20
Nodes (7): express@^5.1.0, app, angularApp, app, browserDistFolder, reqHandler, express

### Community 86 - "angular.json"
Cohesion: 0.25
Nodes (7): cli, analytics, packageManager, newProjectRoot, projects, $schema, version

### Community 87 - "my-projects-vol.ts"
Cohesion: 0.15
Nodes (7): rxjs@~7.8.0, GetEventByIdGQL, EnrolledEventItem, PAGE_SIZE, VolEvent, InitialLoadingService, rxjs

### Community 91 - "@graphql-codegen/cli"
Cohesion: 0.25
Nodes (5): config, config, config, @graphql-codegen/cli@^7.4.2, @graphql-codegen/cli

### Community 95 - "local"
Cohesion: 0.33
Nodes (6): local, optimization, outputHashing, outputMode, server, ssr

### Community 96 - "CreateUserRoleApi"
Cohesion: 0.50
Nodes (4): CreateUserRoleApi, MODERATOR, NGO, VOLUNTEER

### Community 103 - "serve"
Cohesion: 0.40
Nodes (5): serve, proxyConfig, builder, defaultConfiguration, options

### Community 104 - "development"
Cohesion: 0.40
Nodes (5): development, buildTarget, extractLicenses, optimization, sourceMap

### Community 106 - "LanguageApi"
Cohesion: 0.12
Nodes (13): LanguageApi, EN, RO, RU, toLanguageApi(), EventNotFoundException, toEventApi(), toEventDetailsApi() (+5 more)

### Community 107 - "steps"
Cohesion: 0.09
Nodes (18): name, runs-on, steps, jobs, build, name, on, pull_request (+10 more)

### Community 110 - "event/Extension.kt"
Cohesion: 0.10
Nodes (20): toCreateEventApi(), toCreateEventDetailsApi(), toEventCategoryApi(), toEventCategoryGql(), toEventDescriptionApi(), toEventDetailsGql(), toEventDressCodeApi(), toEventDressCodeGql() (+12 more)

### Community 111 - "EmailSubject"
Cohesion: 0.08
Nodes (23): EmailSubject, ENROLLMENT_CONFIRMATION, EVENT_REMINDER, PASSWORD_RESET, REGISTRATION, TWO_FACTOR_AUTH, TemplateKeys, APP_LOGO (+15 more)

### Community 112 - "EventFileType"
Cohesion: 0.50
Nodes (4): EventFileType, ATTACHMENT, COVER, GALLERY

### Community 117 - "TwoFactorServiceImpl"
Cohesion: 0.06
Nodes (9): OtpGenerator, TwoFactorController, TwoFactorGraphQlController, ConfirmTwoFactorApi, DisableTwoFactorApi, TwoFactorRepository, TwoFactorService, TwoFactorServiceImpl (+1 more)

### Community 118 - "users/Extensions.kt"
Cohesion: 0.16
Nodes (13): toCreateUserApi(), toCreateUserRoleApi(), toLanguageApi(), toLanguageGql(), toUpdateUserApi(), toUser(), toUserApi(), toUserGql() (+5 more)

### Community 119 - "ErrorCode"
Cohesion: 0.12
Nodes (17): ErrorCode, E400_001, E400_002, E400_003, E400_004, E400_005, E400_006, E404_001 (+9 more)

### Community 120 - "Local development (Windows)"
Cohesion: 0.10
Nodes (20): 1. Build the JAR, 2. Install the JAR and theme into Keycloak, 3. Start Keycloak, 4. Set up the realm (first time only), 5. Test, Change environment variables or secrets, Check what is inside the running image, Configuration (+12 more)

### Community 123 - "EmailServiceImpl.kt"
Cohesion: 0.11
Nodes (3): EmailService, EmailServiceImpl, QrService

### Community 140 - "style"
Cohesion: 0.14
Nodes (14): active, active, active, active, active, active, style, AbstractClassCanBeConcreteClass (+6 more)

### Community 142 - "toEventDetails"
Cohesion: 0.15
Nodes (15): EventDescription, EventDetails, EventDressCode, CASUAL, COSTUME, FORMAL, EventTitle, toEntity() (+7 more)

### Community 152 - "TooManyFunctions"
Cohesion: 0.15
Nodes (13): TooManyFunctions, active, allowedFunctionsPerClass, allowedFunctionsPerEnum, allowedFunctionsPerFile, allowedFunctionsPerInterface, allowedFunctionsPerObject, excludes (+5 more)

### Community 153 - "event/Model.kt"
Cohesion: 0.12
Nodes (29): CreateEventApi, CreateEventDetailsApi, EventDescriptionApi, EventDetailsApi, EventDressCodeApi, CASUAL, COSTUME, FORMAL (+21 more)

### Community 155 - "naming"
Cohesion: 0.17
Nodes (12): active, allowedPattern, active, ignoreOverridden, naming, active, BooleanPropertyNaming, MemberNameEqualsClassName (+4 more)

### Community 156 - "detekt.yml"
Cohesion: 0.17
Nodes (11): config, checkExhaustiveness, excludes, validation, warningsAsErrors, console-reports, active, exclude (+3 more)

### Community 157 - "home-auth.ts"
Cohesion: 0.10
Nodes (21): GetFilteredEventsGQL, GetFilteredEventsQuery, EventFileType, Attachment, Cover, Gallery, EventStatus, ApplicationsClosed (+13 more)

### Community 158 - "services"
Cohesion: 0.17
Nodes (11): image, ports, image, volumes, name, services, mailpit, mongo (+3 more)

### Community 159 - "spring"
Cohesion: 0.18
Nodes (11): name, enabled, graphiql, basename, encoding, active, spring, application (+3 more)

### Community 160 - "backend"
Cohesion: 0.18
Nodes (11): build, depends_on, environment, volumes, mailpit, mongo, KC_SERVICE_PASSWORD, SPRING_PROFILES_ACTIVE (+3 more)

### Community 162 - "healthcheck"
Cohesion: 0.50
Nodes (9): healthcheck, healthcheck, interval, retries, start_period, test, timeout, healthcheck (+1 more)

### Community 164 - "CyclomaticComplexMethod"
Cohesion: 0.25
Nodes (8): CyclomaticComplexMethod, active, allowedComplexity, ignoreLocalFunctions, ignoreNestingFunctions, ignoreSimpleWhenEntries, ignoreSingleWhenExpression, nestingFunctions

### Community 166 - "xmasfafaton2026 · Volunteer · local development"
Cohesion: 0.22
Nodes (8): Five-minute demo, Hackathon scope, How the services connect, Rehearsal with fixtures/signup.csv, Source snapshots, Technical acceptance plan, Verify and operate, xmasfafaton2026 · Volunteer · local development

### Community 167 - "application.yml"
Cohesion: 0.25
Nodes (7): application-name, credentials-path, tokens-path, google, drive, server, port

### Community 168 - "keycloak"
Cohesion: 0.25
Nodes (8): condition, backend, build, command, depends_on, ports, volumes, keycloak

### Community 169 - "frontend"
Cohesion: 0.25
Nodes (8): context, dockerfile, keycloak, build, depends_on, ports, condition, frontend

### Community 170 - "EmailLog"
Cohesion: 0.29
Nodes (5): EmailLog, EmailStatus, FAILED, SENT, EmailLogRepository

### Community 171 - "LongParameterList"
Cohesion: 0.29
Nodes (7): LongParameterList, active, allowedConstructorParameters, allowedFunctionParameters, ignoreAnnotatedParameter, ignoreDataClasses, ignoreDefaultParameters

### Community 172 - "IgnoredReturnValue"
Cohesion: 0.29
Nodes (7): active, ignoreFunctionCall, ignoreReturnValueAnnotations, restrictToConfig, returnValueAnnotations, returnValueTypes, IgnoredReturnValue

### Community 173 - "Volunteerio"
Cohesion: 0.25
Nodes (7): Additional Resources, Building, Code scaffolding, Development server, Running end-to-end tests, Running unit tests, Volunteerio

### Community 174 - "Git rules"
Cohesion: 0.29
Nodes (6): Blocked on the main branch, Branches, Commits, Daily flow, Git rules, Pull requests

### Community 175 - "management"
Cohesion: 0.29
Nodes (7): health, mail, show-details, enabled, management, endpoint, health

### Community 177 - "environment"
Cohesion: 0.29
Nodes (7): KC_BACKEND_PASSWORD, KC_BACKEND_URL, KC_BACKEND_USER, KC_DB, KC_HEALTH_ENABLED, KC_HOSTNAME, environment

### Community 178 - "allowBuilds"
Cohesion: 0.29
Nodes (6): allowBuilds, esbuild, lmdb, msgpackr-extract, @parcel/watcher, packages

### Community 179 - "ComplexInterface"
Cohesion: 0.33
Nodes (6): active, allowedDefinitions, ignoreOverloaded, includePrivateDeclarations, includeStaticDeclarations, ComplexInterface

### Community 181 - "DoubleNegativeLambda"
Cohesion: 0.33
Nodes (6): active, negativeFunctionNameParts, negativeFunctions, reason, value, DoubleNegativeLambda

### Community 182 - "FunctionNaming"
Cohesion: 0.33
Nodes (6): active, aliases, excludeClassPattern, excludes, functionPattern, FunctionNaming

### Community 183 - "ObjectPropertyNaming"
Cohesion: 0.33
Nodes (6): ObjectPropertyNaming, active, aliases, constantPattern, privatePropertyPattern, propertyPattern

### Community 184 - "VariableNaming"
Cohesion: 0.33
Nodes (6): VariableNaming, active, aliases, excludeClassPattern, privateVariablePattern, variablePattern

### Community 185 - "UnnamedParameterUse"
Cohesion: 0.33
Nodes (6): UnnamedParameterUse, active, allowAdjacentDifferentTypeParams, allowSingleParamUse, ignoreArgumentsMatchingNames, ignoreFunctionCall

### Community 187 - "mail"
Cohesion: 0.33
Nodes (6): host, password, port, sender, username, mail

### Community 188 - "smtp"
Cohesion: 0.33
Nodes (6): properties, smtp, mail, auth, starttls, enable

### Community 189 - "Agent instructions"
Cohesion: 0.33
Nodes (4): Agent instructions, graphify, Working together, GEMINI.md (Gemini CLI / Antigravity)

### Community 190 - "annotations"
Cohesion: 0.40
Nodes (5): reason, value, active, annotations, ForbiddenAnnotation

### Community 191 - "NamedArguments"
Cohesion: 0.40
Nodes (5): NamedArguments, active, allowedArguments, ignoreArgumentsMatchingNames, ignoreMethods

### Community 192 - "ConstructorParameterNaming"
Cohesion: 0.40
Nodes (5): active, excludeClassPattern, parameterPattern, privateParameterPattern, ConstructorParameterNaming

### Community 193 - "InvalidPackageDeclaration"
Cohesion: 0.40
Nodes (5): active, aliases, requireRootInDeclaration, rootPackage, InvalidPackageDeclaration

### Community 194 - "TopLevelPropertyNaming"
Cohesion: 0.40
Nodes (5): TopLevelPropertyNaming, active, constantPattern, privatePropertyPattern, propertyPattern

### Community 195 - "credentials"
Cohesion: 0.40
Nodes (5): password, roles, username, users, credentials

### Community 196 - "resourceserver"
Cohesion: 0.40
Nodes (5): issuer-uri, resourceserver, jwt, oauth2, security

### Community 197 - "mongodb"
Cohesion: 0.40
Nodes (5): database, password, uri, username, mongodb

### Community 198 - "graphiql"
Cohesion: 0.40
Nodes (4): enabled, graphiql, spring, graphql

### Community 199 - "UserRole"
Cohesion: 0.40
Nodes (5): UserRole, Admin, Moderator, Ngo, Volunteer

### Community 200 - "BracesOnIfStatements"
Cohesion: 0.50
Nodes (4): active, multiLine, singleLine, BracesOnIfStatements

### Community 201 - "BracesOnWhenStatements"
Cohesion: 0.50
Nodes (4): active, multiLine, singleLine, BracesOnWhenStatements

### Community 202 - "ClassNaming"
Cohesion: 0.50
Nodes (4): active, aliases, classPattern, ClassNaming

### Community 203 - "NestedScopeFunctions"
Cohesion: 0.50
Nodes (4): NestedScopeFunctions, active, allowedDepth, functions

### Community 204 - "StorageService"
Cohesion: 0.21
Nodes (3): EventFileServiceImpl, StorageNotFoundException, StorageService

### Community 206 - "DataClassContainsFunctions"
Cohesion: 0.50
Nodes (4): active, allowOperators, conversionFunctionPrefix, DataClassContainsFunctions

### Community 207 - "Deprecation"
Cohesion: 0.50
Nodes (4): active, aliases, excludeImportStatements, Deprecation

### Community 208 - "DoubleMutabilityForCollection"
Cohesion: 0.50
Nodes (4): active, aliases, mutableTypes, DoubleMutabilityForCollection

### Community 209 - "EnumNaming"
Cohesion: 0.50
Nodes (4): active, aliases, enumEntryPattern, EnumNaming

### Community 210 - "FunctionNameMaxLength"
Cohesion: 0.50
Nodes (4): active, aliases, maximumFunctionNameLength, FunctionNameMaxLength

### Community 211 - "FunctionNameMinLength"
Cohesion: 0.50
Nodes (4): active, aliases, minimumFunctionNameLength, FunctionNameMinLength

### Community 212 - "FunctionParameterNaming"
Cohesion: 0.50
Nodes (4): active, excludeClassPattern, parameterPattern, FunctionParameterNaming

### Community 213 - "ImplicitUnitReturnType"
Cohesion: 0.50
Nodes (4): active, allowExplicitReturnType, ignoreAnnotated, ImplicitUnitReturnType

### Community 214 - "LateinitUsage"
Cohesion: 0.50
Nodes (4): active, excludes, ignoreOnClassesPattern, LateinitUsage

### Community 215 - "MatchingDeclarationName"
Cohesion: 0.50
Nodes (4): active, multiplatformTargets, mustBeFirst, MatchingDeclarationName

### Community 216 - "PackageNaming"
Cohesion: 0.50
Nodes (4): PackageNaming, active, aliases, packagePattern

### Community 217 - "multipart"
Cohesion: 0.50
Nodes (4): max-file-size, max-request-size, multipart, servlet

### Community 218 - "AvoidReferentialEquality"
Cohesion: 0.67
Nodes (3): active, forbiddenTypePatterns, AvoidReferentialEquality

### Community 219 - "CascadingCallWrapping"
Cohesion: 0.67
Nodes (3): active, includeElvis, CascadingCallWrapping

### Community 220 - "CastNullableToNonNullableType"
Cohesion: 0.67
Nodes (3): active, ignorePlatformTypes, CastNullableToNonNullableType

### Community 221 - "LabeledExpression"
Cohesion: 0.67
Nodes (3): LabeledExpression, active, ignoredLabels

### Community 222 - "MethodOverloading"
Cohesion: 0.67
Nodes (3): MethodOverloading, active, allowedOverloads

### Community 223 - "NestedBlockDepth"
Cohesion: 0.67
Nodes (3): NestedBlockDepth, active, allowedDepth

### Community 224 - "DestructuringDeclarationWithTooManyEntries"
Cohesion: 0.67
Nodes (3): active, maxDestructuringEntries, DestructuringDeclarationWithTooManyEntries

### Community 225 - "ElseCaseInsteadOfExhaustiveWhen"
Cohesion: 0.67
Nodes (3): active, ignoredSubjectTypes, ElseCaseInsteadOfExhaustiveWhen

### Community 226 - "ExpressionBodySyntax"
Cohesion: 0.67
Nodes (3): active, includeLineWrapping, ExpressionBodySyntax

### Community 227 - "ForbiddenClassName"
Cohesion: 0.67
Nodes (3): active, forbiddenName, ForbiddenClassName

### Community 228 - "LambdaParameterNaming"
Cohesion: 0.67
Nodes (3): active, parameterPattern, LambdaParameterNaming

### Community 229 - "MissingPackageDeclaration"
Cohesion: 0.67
Nodes (3): active, excludes, MissingPackageDeclaration

### Community 230 - "MissingSuperCall"
Cohesion: 0.67
Nodes (3): active, mustInvokeSuperAnnotations, MissingSuperCall

### Community 231 - "MissingUseCall"
Cohesion: 0.67
Nodes (3): active, ignoreClass, MissingUseCall

### Community 232 - "VariableMaxLength"
Cohesion: 0.67
Nodes (3): VariableMaxLength, active, maximumVariableNameLength

### Community 233 - "VariableMinLength"
Cohesion: 0.67
Nodes (3): VariableMinLength, active, minimumVariableNameLength

### Community 234 - "UnsafeCallOnNullableType"
Cohesion: 0.67
Nodes (3): UnsafeCallOnNullableType, active, excludes

### Community 235 - "UnsafeCast"
Cohesion: 0.67
Nodes (3): UnsafeCast, active, aliases

### Community 236 - "mongodb"
Cohesion: 0.67
Nodes (3): mongodb, auto-index-creation, data

## Knowledge Gaps
- **251 isolated node(s):** `E400_001`, `E400_002`, `E400_003`, `E400_004`, `E400_005` (+246 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 1291 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **122 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `LanguageApi` connect `LanguageApi` to `User`, `UserServiceImpl.kt`, `EnrollmentServiceImpl.kt`, `EventFileController.kt`, `event/Extension.kt`, `users/Extensions.kt`, `EmailServiceImpl.kt`, `toEventDetails`, `EventFile`, `EventReminderScheduler`, `StorageService`?**
  _High betweenness centrality (0.043) - this node is a cross-community bridge._
- **What connects `E400_001`, `E400_002`, `E400_003` to the rest of the system?**
  _251 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `services.private.ts` be split into smaller, more focused modules?**
  _Cohesion score 0.028985507246376812 - nodes in this community are weakly interconnected._
- **Why does `BackendRepository` connect `BackendRepository` to `ResetCredentialsAuthenticatorFactory`, `TwoFactoryAuthenticatorFactory`, `ForgotPasswordAuthenticator.kt`, `ForgotPasswordAuthenticatorFactory`, `VolunteerUserStorageProvider`, `TwoFactoryAuthenticator.kt`, `ResetCredentialsAuthenticator.kt`, `VolunteerUserStorageProviderFactory`?**
  _High betweenness centrality (0.030) - this node is a cross-community bridge._
- **Should `Injectable` be split into smaller, more focused modules?**
  _Cohesion score 0.08695652173913043 - nodes in this community are weakly interconnected._
- **Why does `EventCategoryApi` connect `EventCategoryApi` to `UserServiceImpl.kt`, `LanguageApi`, `event/Extension.kt`, `users/Extensions.kt`, `event/Model.kt`?**
  _High betweenness centrality (0.024) - this node is a cross-community bridge._
- **Should `HomeAuthComponent` be split into smaller, more focused modules?**
  _Cohesion score 0.10837438423645321 - nodes in this community are weakly interconnected._