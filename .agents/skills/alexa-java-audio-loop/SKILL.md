---
name: alexa-java-audio-loop
description: >-
  Guides implementation and testing of the Java 21 ASK SDK v2 AudioPlayer skill,
  including 2x-3x 30-second preview looping, AMAZON.NextIntent different-vibe
  fallback, and SaveSongIntent voice handling. Use when building or debugging
  the alexa-lambda module.
---

# Alexa Java AudioPlayer Loop & Voice Feedback

Build reliable wake-up playback and hands-free feedback using ASK SDK v2 for Java.

## Steps

1. **Token Encoding:** Encode playback context in the `AudioPlayer` stream token as `yyyy-MM-dd|SLOT|loopCount` (for example, `2026-12-05|PRIMARY|1`).
2. **Launch Playback (`LaunchRequestHandler`):**
   - Load today's slate from DynamoDB (`MorningDjDailySlate`).
   - Emit a short morning greeting and `AudioPlayer.Play` with `PlayBehavior.REPLACE_ALL` and `loopCount = 1`.
3. **2x–3x Preview Looping (`PlaybackNearlyFinishedHandler`):**
   - Parse `loopCount` from the incoming `token`.
   - If `loopCount < maxLoops` (default `3`), enqueue the same `previewUrl` using `PlayBehavior.ENQUEUE`, `expectedPreviousToken = currentToken`, and `loopCount + 1`.
   - When `loopCount >= maxLoops`, do not enqueue further loops.
4. **Change Song (`AMAZON.NextIntent` / `ChangeSongIntent`):**
   - Mark the current slot as `SKIPPED` in DynamoDB.
   - Immediately stream `BACKUP_DIFFERENT_VIBE` with `PlayBehavior.REPLACE_ALL` and `loopCount = 1`.
5. **Save Song (`SaveSongIntent`):**
   - Trigger `YouTubeFeedbackWriter` (like + add to playlist) and `TelegramNotificationSender`.
   - Respond with a brief spoken confirmation.

## Validation

- Run `alexa-lambda` JUnit 5 handler tests covering Launch, 3x loop boundary, Next/Change, Save, and PlaybackFailed.
- Verify responses in the Alexa Developer Console Simulator before testing on a physical Echo.

