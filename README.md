# Loop Assistant

Android app (local-first) that helps interrupt unproductive "loops" by capturing quick voice/text notes and classifying them with Claude into an intervention level (Execution / Structure / Existence).

See [docs/architecture.md](docs/architecture.md) for the full architecture, [docs/loop-framework.md](docs/loop-framework.md) for the loop framework definition, and [docs/analytics.md](docs/analytics.md) for what the captured data can and cannot support analytically.

## Status

Giai đoạn 1 (Phase 1): Android client only, calls the Claude API directly with a user-supplied key. No backend/sync yet.

## Quickstart

```bash
cd android
cp local.properties.example local.properties
# edit local.properties: set sdk.dir and ANTHROPIC_API_KEY
./gradlew build
```

## Repo layout

- `android/` — Kotlin + Jetpack Compose client (Room DB, Hilt DI, Retrofit)
- `shared/schema/` — JSON Schema contracts for `LoopEntry` and the classifier response
- `docs/` — architecture and framework docs
- `.github/workflows/` — CI
