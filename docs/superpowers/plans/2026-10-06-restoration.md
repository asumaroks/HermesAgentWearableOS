# Hermes Wear Implementation Plan

> Execution: native in this session, selected under the user's authorization to decide the implementation.

**Goal:** Restore the Wear OS client described in the shared development history.

**Architecture:** A JVM core owns protocol contracts; an Android application owns device and UI lifecycle. The optional companion lives in this repository.

**Tech Stack:** Kotlin 2.1.20, Compose, AGP 8.9.2, Gradle 8.13, OkHttp, Gson.

**Spec:** ../specs/2026-10-06-restoration-design.md

## Global Constraints

- API 30+, Russian UI and voice, no authored code comments or removal of existing comments.
- No secrets in QR, logs, Git, backups or terminal URLs except single-use tickets.
- All source changes in this repository.

## Review Focus

- Endpoint with credentials, query, fragment or non-HTTP scheme must be rejected.
- Network loss must preserve the draft and recover inflight plus requests.
- Late events from an old session must not change the new chat.
- Failed JSON-RPC replies must leave questions visible.
- OAuth refresh failure must distinguish invalid credentials from temporary outages.

## Task 1 — Protocol core

- [x] Add EndpointTest, ConversationTest and GatewayTest for address validation, recovery, events and real WebSocket responses.
- [x] Run :core:test and record failures before implementation.
- [x] Implement Endpoint, Conversation, GatewayClient and DashboardAuth.
- [x] Run :core:test including timeouts and disconnect tests.

## Task 2 — Android runtime and UI

- [x] Implement CredentialStore, HermesRuntime, MainActivity and screens.
- [x] Restore authentication, chat, prompts, models, attachments, notifications and Russian speech.
- [x] Restore PTY and consent-based device handlers.
- [x] Run :app:assembleDebug :app:lintDebug and fix compilation/lint errors.

## Task 3 — Companion and acceptance

- [x] Test and package the optional Hermes device companion and pairing generator.
- [x] Run UI acceptance on a round emulator where available; retain exact evidence and limits.
- [x] Add CI, README and build instructions; inspect the final diff and run all tests.
- [x] Push the branch, open and attach a pull request; publish APK as a downloadable artifact.
