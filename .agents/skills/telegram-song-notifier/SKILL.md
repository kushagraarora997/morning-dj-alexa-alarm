---
name: telegram-song-notifier
description: >-
  Guides implementation and formatting of saved-song notifications sent via the
  free Telegram Bot API. Use when implementing or modifying NotificationSender
  or Telegram message templates.
---

# Telegram Song Notifier

Send clean, formatted YouTube Music links to the user for free when they save a morning song.

## Steps

1. **Credentials:** Read `TELEGRAM_BOT_TOKEN` and `TELEGRAM_CHAT_ID` from environment variables / AWS SSM Parameter Store (never hardcode).
2. **HTML Escaping:** Escape `&`, `<`, and `>` in song titles, artist names, genres, and reasons before formatting with `parse_mode = "HTML"`.
3. **Message Template:** Use the approved template from `docs/KNOWLEDGE_BASE.md` including track title, artist, vibe/genre, reason summary, YT Music Like + Playlist confirmation, and clickable `https://music.youtube.com/watch?v=<videoId>` link.
4. **Resilience:** Log non-2xx Telegram API errors cleanly without failing the Alexa voice confirmation or YouTube save state.

## Validation

- Run `TelegramNotificationSenderTest` covering HTML escaping (e.g., `"Artist & Friends <Live>"`) and non-2xx failure handling.
- Confirm a real test message arrives via `POST https://api.telegram.org/bot<TOKEN>/sendMessage`.

