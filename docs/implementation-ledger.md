# Restoration ledger

2026-10-06: Public history recovered through browser. Original C:\HermesAgentWearableOS absent; target private GitHub repo empty. User authorized restoration or fresh creation and delegated implementation choices. Existing Android SDK 35/36, Gradle 8.13 and JDK 23 discovered.

Ruling: restore the original architecture in one repo and ship an optional device companion instead of modifying C:\hermes-agent. This preserves the user's all-changes-in-repo requirement.

Ruling: perform native execution; preserve the original agreed feature scope and do not restart design approval loops after explicit authorization to decide.


Implementation complete: restored protocol core and native Wear UI/runtime, PKCE/session credentials, approvals/clarification/secrets, uploads, sessions/model/rewrite/streaming, reconnect and services, native terminal, optional device companion and offline pairing.

TDD evidence: original core stubs failed 12 tests; implementation passed. Contract refinements first failed attachment/clarify tests and were repaired. Interim and empty-final regressions failed before fixes, passed afterward. Companion initially failed six validation tests, all now pass. Instrumented UI found lazy test lookup issues, cleanup fixture issues, and the genuine absent-WebView failure; native PTY fixes passed output/input/resize verification.

Independent code review found persisted row addressing, interim segmentation, Activity request lifetime, device cancellation and endpoint credential binding issues. Fixes were implemented and covered with core/UI tests. Exact validation and external limits are recorded in validation.md.

Final protocol review also corrected model.options providers/slug/string-model parsing; regression test and instrumented model inventory check passed.
Final red/green UI checks reproduced unsubmitted token carryover and terminal canvas overflow. Endpoint-keyed token state and bounded Canvas drawing fixed both; 2 instrumentation scenarios and all core/companion/QR/build/lint checks passed.
