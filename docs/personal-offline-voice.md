# M-VOICE-01 — Personal offline voice foundation

Baseline: Android main `c0b5ebc8c232353e6f83d96fc74aa37deeaa28a7` (Personal 0.31/code 36). The installed APK on the connected Pixel 10 Pro was checked via USB ADB: SHA-256 `48a3f49d5d68a86280eebc7432aca2c64a9c6b64941683ec69c37e1fb961c5b8`. Companion version 0.10.1/code 12. The provisioned Gemma file was present at the existing app-specific path, with the expected 3,113,545,589 bytes; its SHA-256 and signer were not reverified before the PC disconnect. Prior main's Android Build exact-head workflow completed successfully. None of these facts proves a real voice conversation.

## Verified source gap and candidate

The integrated `:personal` host captured microphone audio and transcribed via the signed Zipformer companion. Its only answer route was lexical memory retrieval followed by BlueTTS. Gemma was not in the integrated APK manifest or dependencies. The standalone controller already had an NPU-only LiteRT-LM 0.18.0 Gemma worker and a pinned G5 dispatch preparation/verification path.

Candidate Personal 0.32/code 37 adds one explicit **שיחה קולית · ללא שמירה** button using the existing capture and ASR. It calls tool-free Gemma and then existing BlueTTS; the memory controls and package ID remain unchanged. The Gemma engine/generation is shared with the legacy standalone host, whose tool and archive routes stay there. No tool schema is installed in the Personal conversation; no transcript/answer journal or Room write is made for this button. The IPC caller awaits worker death before the next stage or retry, with bounded cleanup on cancellation. No model/backend changes.

## Validation gates

- Android Build now prepares the existing pinned public G5 dispatch (no model weights), assembles the Personal APK and acceptance runner, checks packaged dispatch, uploads the Personal APK, and runs existing regression gates. The existing Tensor gate still tests the standalone host.
- Optional synthetic component probe (not actual microphone/listener acceptance): matching-signer Personal and test APKs, unlocked screen, provisioned assets, then `adb -d shell am instrument -w -e phase voice_components life.mosaic.tensorllm.test/life.mosaic.tensorllm.MemoryAcceptance`. Two synthetic Hebrew requests only; check NPU response, playback frames, no new transcript/LLM journal, blank-request rejection.
- Candidate build/CI, APK digest/certificate, installation, tests, and device timings are pending at proposal time. No local build or new installation was performed: the Windows connection became unavailable.
- After successful exact-source CI and data-preserving matching-signer install, turn off Wi-Fi and mobile data (restore afterward), open Mosaic, tap the conversation button, speak a short non-private Hebrew request, tap stop. Confirm the response is relevant and its final word audible. Repeat three independent turns without app restart. Test a silent/failed turn and retry; test interruption and recovery. Record only stage timings and owner verdict in Git. Ordinary turns retain no diagnostic content; the explicit synthetic-test exception is described below.
- No milestone completion until actual microphone and owner-confirmed audio, regressions, and merged acceptance. Rollback: do not install pending candidates; retain the current signed app and all data/models. Review any rollback APK/version with owner before install.

### First CI result

Candidate `fa1191f27cd97b59914de512bd924b7be28ad78e`: Tensor gate 51550834618 and Zipformer gate 51550834622 passed. Android Build job 159322269875 failed at `:feature:voice:compileDebugJavaWithJavac`: LiteRT-LM 0.18.0 class-file major 65 (JDK 21) was read by JDK 17 (major 61). The integrated build job now uses JDK 21, matching the already-existing Tensor build requirement. Android target/source compatibility and runtime/model identities are unchanged. Exact corrected candidate CI and all physical gates remain pending.

### Kotlin test compilation follow-up

Commit `dcf5815efbfa8a4012b27e048b398bda764339ab` passed Tensor and Zipformer gates (51551415104, 51551415098). Android Build job 159324141962 failed at `:personal:compileDebugAndroidTestKotlin`: LiteRT-LM's transitive Kotlin stdlib 2.4.0 metadata exceeds the existing compiler's supported 2.1.0. Constrain only the instrumentation compile classpath to the project's 2.1.0 stdlib; do not change the application's runtime dependency, LiteRT-LM, production Kotlin compiler, or other modules. The corrected candidate still requires exact-head CI and device validation.

The reconnected Pixel's pulled-back code36 APK SHA-256 matched the recorded baseline. Its signing certificate SHA-256 and the existing local development key certificate both match `ef154770847924693d77aaceda155a8ef66751f30d2219c72e967ea0a6a61e35`; update compatibility is established for that key, not yet for a candidate APK. No install or data change performed.


### Preliminary connected-device result and test observability follow-up (2026-12-24)

Exact candidate `400b7ff3ae4fec5d92d488cae0b9ed1224099d4e` passed Android Build 51588075870, Tensor 51588075921 and Zipformer 51588075882. Personal 0.32/code37 was installed with the existing matching local signing certificate, preserving app data. CI artifact 17768794776; artifact ZIP SHA-256 `8cbc3bbba9def142d034725718cc7c3c1ee13b7cdc3cffee28f6704b7c5cb978`; CI APK SHA-256 `4ef6c50a9d2a65a2cb1269fc017f3498c3227039398cba7e12a0056e67a52ea4`; installed locally signed APK SHA-256 `fe91c9c4f3bd8cc7d851fe7ab52e767c5a4fed15493eb34767401829b99ef458`. Three preliminary real microphone turns ran in the same host process; stage totals (capture/ASR/Gemma/TTS, ms) were 9176/3020/6338/15158, 3404/2769/7232/15247, and 4311/2840/6722/11849. Gemma reported NPU initialization and playback reached expected frames. Owner found spoken replies clear but reported an incorrect response to a simple arithmetic question. No content-retention trace existed, so ASR, LLM or pronunciation causality cannot be established retroactively. Relevance/accuracy acceptance not met; Wi-Fi and mobile data were enabled, so offline acceptance is pending. No private recorded content is committed.

#### Debug-only diagnostic session

Personal 0.33/code38 adds an explicit switch for non-private test questions only; ordinary conversation and memory actions do not journal content. Enabling starts a new local bounded JSONL session; the switch defaults off, turns off when the activity leaves the foreground, and switching off explicitly removes the journal. The last journal remains in app-private cache after leaving the activity for ADB retrieval; enabling again deletes it. Only the debug app can enable the feature; shared workers release diagnostic-only prompt, normalized text, chunk, phoneme and error details only when specifically requested by the local voice route in a debuggable app. No raw audio, Room changes, logcat content, cloud upload, or replay/reconstruction. The file is bounded to 512 KiB; export before the cap or starting a new session.

After enabling the switch, speak non-private fixtures and retrieve the local test journal through USB:

```powershell
adb -d shell run-as life.mosaic.tensorllm cat cache/voice-diagnostics.jsonl
```

The trace has correlated turn IDs, monotonic and wall timestamps, capture metadata, ASR transcript and worker metrics, exact Gemma system/user prompt and answer, BlueTTS normalization/chunks/phonemes and playback metrics, worker errors and terminal state. A test phase (`voice_diagnostics`) checks disabled behavior, full synthetic ASR/Gemma/TTS trace, PCM exclusion, multiple turns and explicit deletion using the existing instrumentation runner. Do not run it over a journal that has not yet been exported. Exact-head CI, installation, instrumentation and manual listener validation are still pending; this addition does not change ASR, Gemma or TTS model behavior. Do not merge until owner acceptance.


### Owner-reported playback truncation on candidate code38, 2026-12-24

Exact head `49e81cc3017af5d8fe05f52e6d3a518f56e10254` passed Android Build/Tensor/Zipformer CI and was installed with matching signer, code38. Two explicit synthetic microphone turns completed end-to-end in PID 7714. ASR/Gemma/TTS stage totals: 2601/8341/14137 ms and 2836/7814/10871 ms. For the second turn, the diagnostic trace verifies accurate ASR, complete relevant Gemma text, identical normalized TTS text, two complete text chunks and IPA sequences. Both chunks report all frames written and playback head reached the final frame (64512 and 49152 at 44.1kHz, respectively). The owner heard truncation mid-second sentence. The playback head is not acoustic proof; there is no retained source waveform for that failed turn, so synthesis versus physical playback cannot yet be distinguished. Radios were observed enabled; offline/repeated audible acceptance is still pending. No private content or recordings committed.

Owner approved **only generated test response audio**, never microphone capture, temporarily in app-private cache. Code39 adds a PCM16 mono WAV of the exact synthesized samples (quantized from float before AudioTrack), with per-chunk start frame, length and sample rate in the existing test trace. No playback/model/ASR behavior changes; no new memory or audio recording. Only the latest explicit diagnostic turn has a WAV, bounded to 4 MiB of PCM; the next test turn or explicit switch change removes the previous output. It remains local until ADB export; do not use personal content. Standard WAV headers are updated after each append so partial test failures retain earlier valid chunks.

```powershell
adb -d shell run-as life.mosaic.tensorllm ls -l cache/voice-diagnostic-generated.wav
# Binary-safe transfer of the generated test WAV: use adb exec-out and a binary-safe local writer.
```

Existing test phase checks chunk offsets, header and explicit deletion; new JVM test verifies PCM order, bounds and error behavior. Candidate CI/device validation and comparison of the same generated samples on an independent playback path remain pending. No claim of a truncation fix until validated.


### Same-generated-waveform isolation and tail-only correction (2026-12-24)

Code39 (`4ab801c38e9aa16cfe9d29dc4804b5794217c786`) passed all three exact-head CI workflows and installed with matching signer. The owner repeated the non-private synthetic arithmetic fixture; ASR, Gemma answer, normalized text and both IPA chunks were intact and matched the code38 reproduction. The generated-only WAV has 113664 mono PCM16 frames at 44100Hz, SHA-256 `bab8a19335d95585b5f41df4ca094b7f36c863a000ab3340d34290736ac1418e`. Final chunk had 49152 frames (1.115s), all written and playback head equal; owner heard the last word truncated. Its last 50ms and 10ms RMS were 2231 and 2346 in PCM16 units; the WAV did not fade into silence. The same extracted second chunk was replayed independently on Windows without changing volume; the owner confirmed the **generated file itself** clipped the final word. This localizes this instance to generated audio before AudioTrack rather than ASR, Gemma, text normalization or the Pixel playback path. No audio file or full diagnostic text is committed.

Inspection: BlueVoice's inherited processing removed one full vocoder frame from both edges. Pinned fixture has base chunk 512, compression 6, sample rate 44100Hz: the discarded trailing frame is 3072 samples (69.66ms). Code40 changes only trailing trimming; preserves the first-frame handling, same prompt, seed, duration predictor, model files/runtime, TTS chunking, peak normalization and playback. This is a minimal hypothesis-driven correction, not a verified audible fix. For the same input and model, expected output frame counts increase by exactly 3072 for each long chunk (67584 and 52224 in this fixture). JVM tests cover final-frame retention and short clips. Verify exact-head CI, matching signature, repeat the same question and compare generated waveform and listener verdict. If the final word remains clipped, do not blindly extend the model; isolate duration prediction/vocoder output next. Wi-Fi/mobile were enabled in the reproduction, so offline MVP acceptance still pending.


### Code40 rejected for vocoder artifact; preserve edge removal with synthesis context

Owner completed a new real-microphone test on code40. ASR was correct, but Gemma returned an incorrect arithmetic result; the complete text reached TTS, so the arithmetic error is model reasoning, not an ASR or speech error. General arithmetic is not the memory-classification objective; no LLM/prompt changes in this slice. The listener reported new noise after each sentence. The generated-only WAV had 119808 frames at 44100Hz, SHA-256 `4f21db65f97097663b59a873c9ae64f188648742d7f9a015462f5e424e41578a`. Compared with code39, the identical second text/IPA chunk increased from 49152 to 52224 generated frames as expected. Its 49152-frame prefix correlation was 1.0, with amplitude reduced to approximately 0.139 of the code39 waveform because the newly exposed vocoder boundary spike dominated peak normalization. The tail peak reached 31129 PCM16 while the preceding speech peak was 4335; first chunk showed a similar large terminal spike. This verifies that blindly retaining the vocoder's last frame introduces an artifact and also changes normal speech level. Code40 fails listener acceptance.

An offline local-only comparison reused the exact captured code40 waveform, cut at the measured terminal burst (retained an additional 1980 and 880 samples of the two chunks, respectively), applied a 5ms fade and recalculated speech peak normalization. The owner confirmed noise disappeared but the last word remained cut. Therefore post-processing alone cannot restore the missing speech; do not ship an adaptive tail heuristic or simply hide the artifact. No audio or private text committed.

Code41 restores the original leading and trailing edge trim, and allocates two extra latent frames (one per trimmed edge, 139.3ms at the pinned 44.1kHz/frame3072) **before acoustic synthesis**, preserving the predicted speech duration after edge removal. The model/weights, prompt, G2P, style, seed, CFG, normalization and player are unchanged. This is a specific hypothesis to test, not proof of a fix; altering the latent length can change synthesized acoustics. Existing focused tests check output-length arithmetic, exact removal of both edge artifacts and short-array behavior. Repeat the exact last-word fixture and verify noise-free intelligible playback, then the three offline turns and recovery. If duration padding still fails, stop and evaluate the pinned BlueTTS reference implementation instead of stacking adjustments.
