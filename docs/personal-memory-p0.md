# Personal Second Brain P0

The [roadmap](https://github.com/adarcook/mosaic-docs/blob/main/ROADMAP.md)
and [system architecture](https://github.com/adarcook/mosaic-docs/blob/main/docs/architecture/SYSTEM_ARCHITECTURE.md)
define the Android-first memory loop. The `:personal` APK uses the existing
voice package ID, signed Zipformer companion, and provisioned BlueTTS pack.
The separate Fit app and standalone voice experiment remain buildable modules.

## Use on Pixel

1. Build `./gradlew :personal:assembleDebug`. For an existing installation use
   the same local signing certificate, a compatible signed Zipformer companion
   with the Hebrew pack, and the local BlueTTS pack. The screen's voice setup
   imports BlueTTS from the local Documents folder.
2. Tap **התחלת בדיקה קולית**, speak in Hebrew, and tap **סיום הקלטה**.
   Capture ends automatically at 12 seconds. A successful transcription is
   archived verbatim on the device. Select the temporary switch before recording
   to keep the transcript in memory for up to 15 minutes or until the screen closes.
3. Use **שמירה בזיכרון** to confirm a fact or mark it as a candidate.
   **תיקון זיכרון קיים** links the new voice transcript to a new revision.
   **השלכת תמלול** removes an unlinked transcript. Review exposes the source
   and older versions, supports typed corrections, and can delete the memory
   and its versions. The transcript archive has its own deletion control.
4. Record a question and select **שליפה והקראה**. Retrieval uses lexical
   matching over current, user-confirmed entries. It answers verbatim for a
   single match and reports ambiguity for tied matches. Candidates need explicit
   confirmation before they can support an answer.

Room stores transcripts and individual revisions with source, timestamps,
status, confidence and a predecessor ID. User confirmation uses confidence
1.0 and a user-marked inference uses a placeholder 0.5 until confirmation.
Writes for a correction and its supersession are one transaction. Captured PCM
is held in memory for the ASR call and no raw PCM files are created by this
flow. The package disables backup and has no Internet permission. The monitor
shows per-stage elapsed time and logs timing fields without transcript or
answer text.

## Pixel evidence on 2026-12-24

Pixel 10 Pro, app 0.31/code 36, signed Zipformer companion 0.10.1, provisioned
BlueTTS 2.5 and RenikudPlus. Local APK SHA-256
`48a3f49d5d68a86280eebc7432aca2c64a9c6b64941683ec69c37e1fb961c5b8`.
The APK was installed as an update after comparing its signer with the
installed app. The launcher was also opened and inspected on the device.

The acceptance runner rendered synthetic Hebrew with BlueTTS and passed
16 kHz PCM directly to the production Zipformer worker. The first invocation
saved the fact. After a force-stop, the second loaded and corrected it with a
separate transcript. After another force-stop, the third spoke the corrected
value through the production BlueTTS service with the phone in airplane mode.
The device reported 110,592 playback-head frames. Airplane mode was restored.
The gate probe checked candidate exclusion and removal of a discarded
transcript. Test fixtures created by successful probes were removed.

| Stage | Save | Correct | Retrieve after restart |
| --- | ---: | ---: | ---: |
| Zipformer request (including verification and loading) | 2,588 ms | 2,387 ms | 2,210 ms |
| Zipformer compute | 327 ms | 267 ms | 312 ms |
| Archive transcript | 71 ms | 13 ms | 63 ms |
| Room action | 32 ms | 26 ms | 26 ms |
| BlueTTS request | | | 8,341 ms |
| BlueTTS synthesis / playback | | | 1,377 / 2,693 ms |

These measurements are single observations. Microphone input and listener-rated
intelligibility still require a spoken trial.

## Repeat the device acceptance test

Build `:personal:assembleDebug :personal:assembleDebugAndroidTest` and install
both APKs with matching signing on an enrolled Pixel. Use the following with
USB ADB and an unlocked screen for the spoken-reply phase. Use airplane mode for
the offline trial and restore the previous connectivity setting afterwards.

```text
adb -d shell am instrument -w -e phase gate life.mosaic.tensorllm.test/life.mosaic.tensorllm.MemoryAcceptance
adb -d shell am instrument -w -e phase store life.mosaic.tensorllm.test/life.mosaic.tensorllm.MemoryAcceptance
adb -d shell am force-stop life.mosaic.tensorllm
adb -d shell am instrument -w -e phase update life.mosaic.tensorllm.test/life.mosaic.tensorllm.MemoryAcceptance
adb -d shell am force-stop life.mosaic.tensorllm
adb -d shell am instrument -w -e phase retrieve life.mosaic.tensorllm.test/life.mosaic.tensorllm.MemoryAcceptance
```

Each passing phase emits `result=pass`. Run the phases in order. If a run stops
after storing or updating a test fact, remove that synthetic fact from review
before rerunning the full sequence.
