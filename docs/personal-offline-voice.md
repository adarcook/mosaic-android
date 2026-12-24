# M-VOICE-01 — Personal offline voice foundation

Baseline: Android main `c0b5ebc8c232353e6f83d96fc74aa37deeaa28a7` (Personal 0.31/code 36). The installed APK on the connected Pixel 10 Pro was checked via USB ADB: SHA-256 `48a3f49d5d68a86280eebc7432aca2c64a9c6b64941683ec69c37e1fb961c5b8`. Companion version 0.10.1/code 12. The provisioned Gemma file was present at the existing app-specific path, with the expected 3,113,545,589 bytes; its SHA-256 and signer were not reverified before the PC disconnect. Prior main's Android Build exact-head workflow completed successfully. None of these facts proves a real voice conversation.

## Verified source gap and candidate

The integrated `:personal` host captured microphone audio and transcribed via the signed Zipformer companion. Its only answer route was lexical memory retrieval followed by BlueTTS. Gemma was not in the integrated APK manifest or dependencies. The standalone controller already had an NPU-only LiteRT-LM 0.18.0 Gemma worker and a pinned G5 dispatch preparation/verification path.

Candidate Personal 0.32/code 37 adds one explicit **שיחה קולית · ללא שמירה** button using the existing capture and ASR. It calls tool-free Gemma and then existing BlueTTS; the memory controls and package ID remain unchanged. The Gemma engine/generation is shared with the legacy standalone host, whose tool and archive routes stay there. No tool schema is installed in the Personal conversation; no transcript/answer journal or Room write is made for this button. The IPC caller awaits worker death before the next stage or retry, with bounded cleanup on cancellation. No model/backend changes.

## Validation gates

- Android Build now prepares the existing pinned public G5 dispatch (no model weights), assembles the Personal APK and acceptance runner, checks packaged dispatch, uploads the Personal APK, and runs existing regression gates. The existing Tensor gate still tests the standalone host.
- Optional synthetic component probe (not actual microphone/listener acceptance): matching-signer Personal and test APKs, unlocked screen, provisioned assets, then `adb -d shell am instrument -w -e phase voice_components life.mosaic.tensorllm.test/life.mosaic.tensorllm.MemoryAcceptance`. Two synthetic Hebrew requests only; check NPU response, playback frames, no new transcript/LLM journal, blank-request rejection.
- Candidate build/CI, APK digest/certificate, installation, tests, and device timings are pending at proposal time. No local build or new installation was performed: the Windows connection became unavailable.
- After successful exact-source CI and data-preserving matching-signer install, turn off Wi-Fi and mobile data (restore afterward), open Mosaic, tap the conversation button, speak a short non-private Hebrew request, tap stop. Confirm the response is relevant and its final word audible. Repeat three independent turns without app restart. Test a silent/failed turn and retry; test interruption and recovery. Record only stage timings and owner verdict, not content.
- No milestone completion until actual microphone and owner-confirmed audio, regressions, and merged acceptance. Rollback: do not install pending candidates; retain the current signed app and all data/models. Review any rollback APK/version with owner before install.

### First CI result

Candidate `fa1191f27cd97b59914de512bd924b7be28ad78e`: Tensor gate 51550834618 and Zipformer gate 51550834622 passed. Android Build job 159322269875 failed at `:feature:voice:compileDebugJavaWithJavac`: LiteRT-LM 0.18.0 class-file major 65 (JDK 21) was read by JDK 17 (major 61). The integrated build job now uses JDK 21, matching the already-existing Tensor build requirement. Android target/source compatibility and runtime/model identities are unchanged. Exact corrected candidate CI and all physical gates remain pending.

### Kotlin test compilation follow-up

Commit `dcf5815efbfa8a4012b27e048b398bda764339ab` passed Tensor and Zipformer gates (51551415104, 51551415098). Android Build job 159324141962 failed at `:personal:compileDebugAndroidTestKotlin`: LiteRT-LM's transitive Kotlin stdlib 2.4.0 metadata exceeds the existing compiler's supported 2.1.0. Constrain only the instrumentation compile classpath to the project's 2.1.0 stdlib; do not change the application's runtime dependency, LiteRT-LM, production Kotlin compiler, or other modules. The corrected candidate still requires exact-head CI and device validation.

The reconnected Pixel's pulled-back code36 APK SHA-256 matched the recorded baseline. Its signing certificate SHA-256 and the existing local development key certificate both match `ef154770847924693d77aaceda155a8ef66751f30d2219c72e967ea0a6a61e35`; update compatibility is established for that key, not yet for a candidate APK. No install or data change performed.
