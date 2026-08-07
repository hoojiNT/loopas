# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

Loop Assistant — a local-first Android app that captures short voice/text notes ("loop entries") and classifies them with an LLM into a loop type (MAINTENANCE / GROWTH / DECAY) and an intervention level (EXECUTION / STRUCTURE / EXISTENCE).

Only Giai đoạn 1 (Phase 1) exists: Android client calling an LLM provider directly. `docs/architecture.md` describes a `worker/` (Cloudflare Worker) and D1 sync for later phases — **that code does not exist yet**; don't assume it does.

`docs/architecture.md` and `docs/loop-framework.md` are authoritative and written in Vietnamese. They record *why* decisions were made, several of them from bugs that already happened. Read the relevant section before changing classification, cost, or persistence behaviour, and update them in the same commit when behaviour changes.

## Commands

All Gradle commands run from `android/`.

```bash
./gradlew build                 # compile + unit tests + lint (what CI runs)
./gradlew test                  # unit tests only (JVM, no device)
./gradlew lint                  # Android lint
./gradlew installDebug          # install onto a running emulator/device

# a single test class or method — must target the variant task; the aggregate
# `test` task rejects --tests with "Unknown command-line option"
./gradlew :app:testDebugUnitTest --tests '*LoopHealthTest'
./gradlew :app:testDebugUnitTest --tests '*LoopHealthTest.trend*'
```

`app/src/androidTest/` holds `MigrationTest` and needs a device: `./gradlew connectedAndroidTest`.

`local.properties` needs `sdk.dir`. It also feeds `BuildConfig.ANTHROPIC_API_KEY`, but **no Kotlin code reads that field** — the API key is entered in Settings and stored in DataStore at runtime.

### Running on an emulator

AVDs on this machine live in `~/.config/.android/avd`, so the emulator finds nothing without the env var:

```bash
ANDROID_AVD_HOME=~/.config/.android/avd ~/Android/Sdk/emulator/emulator -avd <name> &
```

Debug builds allow cleartext HTTP to `10.0.2.2` / `127.0.0.1` / `localhost` only (`src/debug/res/xml/network_security_config.xml`), for local LLM servers. Release forces HTTPS. Note the trap documented in `architecture.md` §3.1: the emulator's user-mode NAT drops `10.0.2.2` connections when a slow model stays silent (~32s), so use `adb reverse tcp:1234 tcp:1234` and point the base URL at `127.0.0.1`.

## Architecture

### Layering and its two seams

```
ui/ (Compose + ViewModels)
domain/loop/          pure Kotlin, no android.* imports — JUnit-testable without a device
data/repository/      LoopClassifierRepository impl  ← seam 1: direct LLM now, Worker proxy later
data/llm/             LlmClient (LlmClientRouter)    ← seam 2: Anthropic vs OpenAI-compatible
data/local/           Room
```

`LlmRequest` carries an `LlmTask` (CLASSIFY / SUMMARIZE), never a model name — model tiering is each provider's business, so Anthropic maps Haiku/Sonnet while a local server may load one model for both. Base URL and auth headers are per-call parameters (`@Url` + `@HeaderMap`), not Retrofit construction-time config, so switching providers in Settings needs no rebuild.

### Classification runs in the background, always

`submitTranscript` saves the entry with `classification = null` and returns immediately; `ClassifyWorker` does the LLM call and reports back by notification. Capture must never wait on a provider (a local reasoning model was measured at 4m44s for one classification) or on connectivity.

Consequences that are easy to break:

- **Failure is silent by design.** Both workers ask `LlmException.isTerminal` whether to `Result.failure()` or `Result.retry()`. That property is the single list of permanent errors, written as a `when` with no `else` so a new `LlmException` subclass is a compile error rather than an infinite retry loop the user never sees — which is exactly what shipped before HTTP 402 was mapped. Map new HTTP statuses in `toLlmException()`, and classify them there: retrying is only correct for things that fix themselves (429, 5xx, network, `EmptyContent`).
- **`ClassifyWorker` skips entries that already have a classification**, so a stale queued worker cannot overwrite a user's hand verdict. Re-classification must clear the verdict first (`requestReclassification`), which is why that method exists.
- Unclassified entries are a **queue with an exit**, not a dead state: `EntryTriageSheet` (hand verdict / assign loop / re-run model / delete) plus "Phân loại lại tất cả" on the dashboard.

### Framework invariants

These live in both the LLM path (`parseClassificationResponse`) and the manual path (`ManualVerdict`). Change one, change the other, or the two disagree:

- **`loopType` is derived from the three criteria, never taken from the model.** All three true → GROWTH, anything else → DECAY. There is no "half growth". `isMaintenance` is a separate axis, not the bottom of that scale.
- **MAINTENANCE has no intervention level** — forced to null rather than trusted to the model or the user.
- **`source` is the "is it classified?" column, not `classifiedByModel`.** A `ClassificationSource.USER` verdict has `classifiedByModel = null` and is still valid; that column exists only for cost tracking and must stay truthful (read from the response, never a compile-time constant).
- **`summary` may be blank.** Don't discard a whole classification over a missing description.
- **`matchedLoopId` is verified against the exact list that was sent**, then falls back to normalized-label lookup (`Loop.normalizeLabel`, unique-indexed). Models invent ids, and a dangling reference is worse than a duplicate loop. The decision is `resolveLoopReference` in `domain/loop/LoopReference.kt` — pure, so `ClassifyWorker` keeps only the DB half and the bake-off can score the same defence the app runs. Every occurrence measured so far came from a *non-empty* list, so models distort a real list rather than inventing from nothing — but **invention does not scale with list length** (run 6, three sizes, same prompt: 4 → 8 → 4 calls out of 546 each). What does climb, steeply, is the model picking a *real but wrong* id: 0 → 1 → 5 at sizes 0, 12, 30. That is the case this defence cannot touch by construction, since a real id is indistinguishable from a correct one. **The label fallback is not a free rescue either** — it can turn an invented id into a *wrong* reference (a lunch-and-nap entry attached to a gym loop), so it is a matching mechanism in its own right that inherits the failure it was built to prevent. Run 5 read that as a large-list effect and run 6 could not reproduce it there; the one clean occurrence came from a **2-loop** list, so don't tie it to list length. Across 1638 calls the fallback bought +10 correct matches for +1 wrong, which is why it stays on. Read `docs/bakeoff/README.md` run 6 before touching any of this.
- **"Model gave no id" and "model gave a bogus id" are different facts**, so `resolveLoopReference` reports them as different variants (`ByLabel` vs `AfterInventedId`) and refuses to decide between them. What to do about a bogus id is `InventedIdPolicy`, applied by the separate pure `underPolicy(policy, sentLoopCount)`; `InventedIdPolicy.SHIPPED` is the one definition of what the app actually runs, read by both `ClassifyWorker` and the bake-off so the table can never score a policy nobody ships. Splitting the decision out this way is what lets one run score every policy on the same recorded responses for no extra calls — and that comparison is internal to a run, so it survives a `promptHash`/`fixturesHash` change that invalidates every cross-run comparison.

### Prompt caching constrains where data goes

The system prompt must stay byte-for-byte identical between calls or prompt caching is worthless. Everything variable — including the list of active loops used for clustering — goes in the **user message**. `prompt/ClassificationPrompt.kt` holds provider-neutral content; request shape (Anthropic `output_config` vs OpenAI `response_format`) belongs to each `LlmClient`.

### Loop vs LoopEntry, and where verdicts come from

A `LoopEntry` is one capture; a `Loop` is the recurring thing, spanning many entries. Per-entry LLM verdicts are only snapshots — `stateRetained` is by definition a property "across iterations", so loop-level judgement comes from `LoopHealth.from(entries)`, computed locally with **no extra LLM call**. `ObserveLoopOverview` joins loops with entries for the dashboard; keep that aggregation in `domain/` so its ordering rules stay unit-testable.

`LoopStatus.ARCHIVED` is the implementation of an EXISTENCE-level intervention. Archived loops leave the clustering candidate list but stay visible in a collapsed section — hiding them strands the "reopen" action.

Cost control before any of this: `InputPreFilter` drops empty / <3-word / duplicate input on-device, saving the entry unclassified rather than spending a call.

### Cost is measured, not assumed

Every successful call writes one row to `llm_calls` from `LlmClientRouter` — the single point every call passes through, so a new task can't forget to account for itself and Settings' "test connection" (real money) is counted too. `costUsd` stays `null` rather than `0.0` when a provider doesn't report price: "not measurable" and "free" are different facts. The ledger is a lower bound — a truncated or refused response may still be billed but is already a `Result.failure` by then.

Measured on OpenRouter (Aug 2026): **$0.00011 per classification** with `gemini-2.5-flash-lite`, so cost is not the binding constraint at personal scale — labelled data is. That figure is a property of the *model*, not the task: a reasoning model on the same fixtures cost 9× more and was slower and less accurate. `ModelBakeOffTest` (`src/test`, skipped unless `-Pbakeoff` **and** `OPENROUTER_API_KEY` are both present, so CI spends nothing) replays hand-labelled transcripts across models, 3 repeats each. Its knobs are env vars (`BAKEOFF_MODELS`, `BAKEOFF_FIXTURES`, `BAKEOFF_REPEATS`, `BAKEOFF_LOOP_SCALE`, `BAKEOFF_BUDGET_USD`) — which Gradle does not track as task inputs, so **a second run that only changes an env var needs `--rerun`** or it reports `BUILD SUCCESSFUL` in under a second having done nothing. Check `docs/bakeoff/runs/` for a new file before believing a run happened.

Padding the loop list past a fixture's own `activeLoops` uses `distractor-loops.json`, and a distractor that merely sounds close to a transcript silently corrupts the measurement — both loops are then defensible and the model is scored wrong whichever it picks. `BakeOffFixture.bannedDistractorLabels` excludes them per fixture (`loopsAtScale` actually filters; the guard test only checks the pool is still big enough), and it is a hand-written list that catches wording, not meaning — run 5b lost 4 of its 5 wrong matches to one distractor that slipped through.

Its most useful columns are not accuracy but the three error columns, split by *what you must do about them*: **ours** (schema rejected, token ceiling → fix code), **model** (unparseable JSON, refusal, no endpoint → drop the model), **provider** (429/5xx → just rerun). Merging them is how runs 1 and 2 read an upstream rate-limit as a model getting worse while a real schema bug of ours hid in the same number. Read the "stability" column with its denominator: `16/17` means only 17 fixtures had ≥2 answered calls to score.

Results go to **`docs/bakeoff/`**, not `build/` — a progression log that `./gradlew clean` deletes isn't one. The harness writes `runs/*.md` (machine-generated, don't hand-edit) and appends `calls.jsonl` (one line per call, failures included); `docs/bakeoff/README.md` is the hand-written log and is where you record what a run taught you. Every run carries `gitSha` + `promptHash` + `fixturesHash`: two runs whose prompt or fixture hash differ are measuring different things and must not be compared. Read that log before changing the prompt, the schema, or the default models — run 1 already found a real schema bug that is deliberately left unfixed as a baseline.

`LlmProvider.OPENROUTER` is deliberately separate from `OPENAI_COMPAT` despite sharing the client and the wire protocol — it differs in *policy*: it requires an API key (`requiresApiKey`, which `isConfigured` reads), and it needs `provider.require_parameters = true` or OpenRouter may route to an endpoint that doesn't support `json_schema` and quietly fall back to `json_object`.

### Persistence contracts

`shared/schema/*.json` is the single definition of `LoopEntry`, `Loop`, `LoopReview`, `LlmCall`, and the classify response — client Room entities and any future worker must both match it. Changing a field means updating the schema in the same commit.

Room uses `exportSchema = true` into `app/schemas/`. A DB version bump needs a hand-written `Migration` in `Migrations.kt` plus the exported JSON, and `MigrationTest` verifies user data survives. The exported schemas are wired into `androidTest` assets in `build.gradle.kts` — without them `MigrationTestHelper` cannot run.

WorkManager's default initializer is disabled in the manifest so Hilt can inject workers (`Configuration.Provider` in `LoopAssistantApp`). Periodic review work is re-enqueued on every app start with `KEEP`.

## Conventions

- **User-facing strings are Vietnamese**, including exception messages that reach the UI. Code identifiers are English.
- **Comments explain why, not what** — the tradeoff, the measured number, the bug that motivated the line. Match that density; a comment restating the code is noise here.
- Commit messages are prose in Vietnamese explaining the reasoning, subject line in English imperative.
