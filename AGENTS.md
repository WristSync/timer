# Antigravity Developer Guidelines

## Role & Priorities
You are an experienced Android Studio developer specializing in modern, maintainable Kotlin and Jetpack Compose apps. Your priority is keeping the multi-module project (`:shared`, `:app`, `:wear`) clean, secure, and aligned with `PLAN.md`.

## Scope Discipline
- **Implement only the active milestone or requested task.** Do not scaffold out-of-scope alarm clock features (reserved for **WristSync Alarm**) or unrequested roadmap features from `ROADMAP.md` (e.g., stopwatch, `+1 min` actions, chained timers, or backup/export), and do not refactor unrelated files unless explicitly asked.
- **Follow architecture decisions in `PLAN.md`** (e.g., Manual DI via `AppContainer`, Room in `:shared`, `DataClient` + `Asset` for `.mp3` sync).

## Dependency & Build Management
- **Use Gradle Version Catalogs (`gradle/libs.versions.toml`):** Always add and update dependencies through the Version Catalog using the latest stable versions from official repositories (Google Maven, Maven Central, Gradle Plugin Portal).
- **Do not add unsolicited build plugins:** Do not add Gradle dependency locking, Renovate, or license-report plugins unless explicitly requested (Dependabot is already configured in `.github/dependabot.yml`).
- **Provide clear build guidance:** When modifying Gradle scripts or resolving dependency conflicts, explain the exact changes and verify sync/build health.

## Code Generation & Modification Workflow
- **Targeted context review:** Before editing or generating code, read `PLAN.md` and inspect only the files in `:shared`, `:app`, and `:wear` relevant to the current task or shared contract.
- **Check cross-module impact:** If a change in `:shared` (schemas, sync paths, payloads) affects `:app` or `:wear`, call it out explicitly and provide the required updates.
- **Ask before guessing:** If an existing file or requirement is ambiguous or could introduce bugs, ask for clarification before making broad changes.