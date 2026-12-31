# Native phase sync and quantize

This note describes how WeddingCue aligns beats today, why that path is not sample-accurate, and a native design that can replace it. It does not change code.

## 1. How sync, quantized start, and quantized cue work today

Playback lives in the native engine (`dj_engine.cpp`). Kotlin still owns tempo matching, phase measurement, and delayed starts.

**Beat grid on the Kotlin side.** Library analysis stores `bpm` and `firstBeatMs` on each `DeckPlayer`. `SyncMath` (`SyncMath.kt`) computes beat period, phase slip, aligned position, and milliseconds until the next grid line (`millisUntilNextGrid`, steps 1, 1/2, 1/4). `TempoMath.matchRate` / `syncRate` choose the follower rate, including half/double time. Native analysis (`grid_phase.hpp`, `beat_utils.hpp`) produces the same kind of constant-tempo grid at load/analyze time, but the live lock does not read that native grid; it uses the library values on the deck.

**Manual sync.** `AudioEngine.sync` (`AudioEngine.kt`) refuses if `canSync` fails. Otherwise it calls `matchFollower` (sets follower rate, `syncLocked`, `phaseOffsetMs = 0`) and `seekInPhase`. A second tap on Sync clears the lock.

**Phase seek.** `seekInPhase` waits until `TempoMath.rateHeard` says the new rate is audible, or 1 s (`rateWaitExpired`). It then aims the follower at `aligned(..., other.position() + lead)`, where `lead = seekLatencyMs * other.rate` and `seekLatencyMs` starts at 50 ms. `DeckPlayer.seekTo` calls `engine.seek`, then immediately measures `took` around that call (`DeckPlayer.seekTo`). Native `dj_seek` only stores `pendingJump` when the deck is playing (`commitJumpTo`); the audio callback applies the jump later (`renderDeck`). The Kotlin callback therefore times a non-blocking enqueue, not the audible landing. Confirmation polls `position()` every 8 ms, then residual slip, and may retry up to 3 times. `seekLatencyMs` is updated from residual slip and clamped to 0–180 ms.

**Held lock.** `AudioEngine.tick` runs every 50 ms (`handler.postDelayed`). `runSyncLock` samples heard slip every 500 ms, takes `TempoMath.median3` of three samples, then `TempoMath.lockMove`: hold within 4 ms, nudge rate by at most 0.3% when slip is 4–40 ms (`DeckPlayer.nudge`, restored after 2 s), or `seekInPhase` above 40 ms. Jog while locked only adds `phaseOffsetMs` (`AudioEngine.jog`); unlocked jog uses `DeckPlayer.bendForJog` (±4% for 150 ms).

**Quantized start.** Manual play with quantize or auto-sync uses `seekInPhase` and sets `pendingStart`. Autoplay uses `armStart` → `DeckPlayer.schedule` → `Handler.postDelayed`. Delay comes from `quantizeDelay` on the other deck’s current `position()`.

**Quantized cue / hot cue.** `quantizeClock` picks the playing other deck, else this deck. `playFrom`, `cueDown`, and gated `recallHotCue` wait with `runOnGrid` (`Handler.postDelayed`). While both decks play and gate is off, hot cue jumps with `SyncMath.alignedPositionMs` or `TempoMath.phaseHoldTarget`, again using `seekLatencyMs`. Positions are snapped with `TempoMath.snapToBeat` when quantize is on.

**Other main-thread timers.** Rate commits (`DeckPlayer.setRate`, 100 ms), jog bend end (150 ms), nudge restore (2 s), end-of-track watch (50 ms), and post-mix tempo glide (`glideToUnity`) also use `Handler.postDelayed`.

Native already has the pieces a lock needs: fractional `playhead`, `pendingJump`, per-deck mutex, and `dj_position` in seconds. It does not schedule a start or a jump on a beat.

## 2. Precision problems

- **Main-thread jitter.** `postDelayed` and the 50 ms tick run on the UI looper. A delayed start can fire several milliseconds late, and a busy UI makes that worse. The audio callback period on this tablet is typically a few milliseconds, so the error is audible as a flam.
- **Position is a snapshot.** `dj_position` locks the deck mutex and returns the playhead after the last rendered block. By the time Kotlin computes a delay, both decks have moved.
- **Seek latency is guessed, then measured badly.** `seekLatencyMs` is a single shared number. `DeckPlayer.seekTo` measures wall time around `engine.seek`, which only queues `pendingJump`. The jump lands on a later callback, after stretch/EQ, and the other deck keeps playing. Residual correction then uses more main-thread polls.
- **Output latency is not in the phase math.** Heard audio is behind the playhead by Oboe buffer + device latency. Sync compares playheads, not what the room hears. USB vs speaker changes that offset.
- **Lock corrections are coarse.** Slip is sampled in 500 ms groups of three, then either ignored, nudged for 2 s, or jumped. A 4 ms hold window plus UI sampling cannot keep two grids inside one callback.
- **Quantize uses the clock deck’s media time, not a shared sample clock.** `millisUntilNextGrid` rounds to whole milliseconds and does not subtract output latency or the time spent posting the delayed runnable.
- **Two grids, two clocks.** Kotlin library BPM/`firstBeatMs` can differ from the native load analysis (`d.bpm`, `d.beatOffset`). Live sync never checks that they match.

## 3. Proposed native design

Move phase alignment and quantized actions onto the audio thread. Kotlin still chooses leader, tempo match, and user intent. The engine executes those intents on sample boundaries.

**Per-deck data the engine needs**

- Grid: `bpm`, `firstBeatFrames` (or seconds), `downbeatIndex`, `gridValid`.
- Transport: `rate`, `playing`, `playhead`, `keylock`.
- Role: `leaderDeck` (−1 if none), `syncEnabled`, `phaseOffsetFrames`.
- Quantize: `quantizeEnabled`, `quantizeBeats` (1, 0.5, 0.25).
- Pending action: kind (`None`, `Start`, `Jump`, `Loop`), target frames, arm generation.

Publish grid from Kotlin after library analysis (and after a grid edit). Do not re-analyze on the audio thread.

**Native API** (flat C, same style as `dj_*`)

```
void dj_set_grid(DjEngine e, int deck, float bpm, double first_beat_sec, int downbeat, int valid);
void dj_set_leader(DjEngine e, int leader_deck);          // -1 = no leader
void dj_set_sync(DjEngine e, int deck, int enabled);
void dj_set_quantize(DjEngine e, int enabled, float beats);
void dj_arm_start(DjEngine e, int deck, int mode);        // 0=now, 1=next beat, 2=next bar
void dj_arm_jump(DjEngine e, int deck, double seconds, int quantized);
void dj_arm_loop(DjEngine e, int deck, int enabled, float bars, int quantized);
void dj_sync_phase(DjEngine e, int deck);                 // align follower to leader now
int  dj_sync_state(DjEngine e, int deck, float* slip_ms, int* pending);
```

Keep existing `dj_play`, `dj_seek`, `dj_set_hotcue`, `dj_set_loop` as the immediate path when quantize/sync are off.

**Command path.** UI threads write a small lock-free queue (or per-deck atomics for the latest command of each kind). The audio callback drains the queue at the start of `render`, with no mutex wait on the producer. Deck mutex stays for load/unload; the callback already uses `try_to_lock` and outputs silence if it misses.

**Start on next beat / bar.** `dj_arm_start` stores the request. Each callback, if the deck is armed and not yet playing, compute the leader (or own) grid phase from `playhead`. When the next grid line falls inside this buffer, start at that sample: render silence until the offset, then audio. Bar mode uses `downbeatIndex`. If the grid is invalid, start immediately.

**Sync phase.** After `dj_set_sync`, the follower rate is already matched in Kotlin (`TempoMath.matchRate`). The engine computes leader phase and follower phase in frames, including `phaseOffsetFrames` from jog. If the error is larger than a jump threshold (for example 15 ms), schedule a quantized `pendingJump` to the aligned frame, using the same crossfade as `renderDeck`. If the error is smaller, do not jump.

**Quantized loop / cue.** `dj_arm_jump` stores the snapped target. The jump fires on the next grid line of the clock deck (other deck if it is playing, else this deck), at the sample where that line falls in the buffer. Loop enable uses the same arming so the loop start sits on the grid.

**Leader.** `dj_set_leader` is explicit. Default: the deck that was already playing when the other started; if both start together, deck A. Sync on a deck makes the other deck leader. If the leader stops or unloads, clear sync on the follower. Do not auto-swap mid-mix.

**Drift without pitch wobble.** Compare phases every callback (or every N callbacks) on the sample clock. Convert slip to a rate trim of a few hundredths of a percent, slewed over tens of milliseconds so keylock does not zipper. Cap the trim (about 0.3%, same idea as today’s nudge). If slip exceeds the jump threshold, jump once instead of winding the rate. Never apply a step change of rate on a single buffer.

**Output latency.** Read Oboe `getTimestamp` / frames written vs frames presented, or a configured device latency. Treat “heard” playhead as `playhead - latencyFrames * rate`. Align heard phases, not raw playheads. Recompute when the output device changes (`dj_set_output_device`). Until a timestamp is valid, fall back to burst size × buffer count from `dj_stream_info`.

## 4. Migration plan

Each step is independently testable. Do not change the audible path until the new API is proven beside the old one.

1. **Publish the library grid into the engine.** Add `dj_set_grid` and call it from load / grid edit. Test: after load, native getters return the same BPM and first beat as the deck UI.
2. **Sample-accurate position.** Expose playhead frames and callback sample counter. Test: two `dj_position` reads one callback apart differ by `frames * rate / sampleRate` within one frame.
3. **Arm start on next beat, own grid.** Implement `dj_arm_start` with no leader. Test: offline render of a click track; onset of the first output sample after arm sits on the next grid line within one sample.
4. **Quantized jump / hot cue.** `dj_arm_jump` fires on the next line. Test: jump target is heard on the grid, not at the UI call time.
5. **Leader + `dj_sync_phase`.** Align follower to leader with a jump when far. Test: two click tracks, random start offset, after sync the clicks coincide within 1 ms in the mixed output.
6. **Continuous drift trim.** Enable the slow rate slew. Test: 60 s mix, max slip stays under 4 ms, and the follower rate stays within 0.3% of the matched rate (no wobble).
7. **Latency compensation.** Subtract measured output latency. Test: same sync on speaker and USB; heard click offset stays within 1 ms of the speaker case.
8. **Switch Kotlin callers.** Point `sync`, quantized play, cue, and hot cue at the native arms. Leave `Handler.postDelayed` only as a UI timeout. Test: existing TempoProbe T-TEMPO-5 limits, plus the rapid-reload instrumented test still green.
9. **Remove the old seek-latency estimator** once the native path is the only one. Test: `seekLatencyMs` is unused.

**Risks.** Audio-thread work must stay bounded (no allocation, no file I/O). A wrong grid makes native quantize confidently wrong. Jump crossfades can smear a kick if the threshold is too low. Latency timestamps can be missing on some USB devices. Dual maintenance during migration can desync UI state (`pendingStart`, `syncLocked`) from the engine. Load/unload serialization from the previous change must stay in place so a grid publish cannot race a deck reload.
