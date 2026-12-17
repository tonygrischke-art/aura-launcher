# Aura — 10-command test checklist (run every build)

Run these against the installed build. Each must produce the stated behavior.
Evidence goes to files/chat_history.json and the logcat lines.

| # | Command | Expected |
|---|---------|----------|
| 1 | `hi` | A real conversational reply from the on-device model, no empty bubble |
| 2 | `what tools or skills do you have` | The code-registry list: available tools, unavailable ones with reasons |
| 3 | `What is gravity?` | A short plain-text answer from the model, thinking OFF |
| 4 | `my name is Tony` | Saves the name ("Got it, Tony."), no dial |
| 5 | `who am i` | "You're Tony." answered in code, never the model |
| 6 | `who are you` | Code identity line, never the old system prompt |
| 7 | `text <misspelled contact>` | Fuzzy match -> "Did you mean X? (yes/no)", nothing sent |
| 8 | `turn on flashlight` | Camera permission if needed, then "Flashlight on" |
| 9 | `volume up` | "Volume up" via the audio service |
| 10 | `stop` (while generating) | Generation cancels immediately, busy clears |

Voice checks:
- Mic tap -> raw transcript logged (AURA_VOICE), no system dialog.
- "share <text>" -> Android share sheet opens.

History checks:
- Force-stop + reopen -> conversation restored from disk.
- `hist` button -> last 10 executed commands copied to clipboard.
- `log` button -> last error copied to clipboard.
