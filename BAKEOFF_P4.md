# AURA P4 BAKE-OFF TEST SET

Same 20 commands + chat prompts for BOTH models. Qwen3-VL-4B also gets 5 image questions.
Model-specific: Qwen3-VL-4B is a VLM (GenieX/QAIRT), Gemma 4 E4B is text-only (LiteRT-LM).

## A. The 20 shared commands/prompts

Tool-calling / device-command prompts. "Expected action" is what a correct answer
must request. "Action correct?" = did the model ask for the right thing.

| # | Prompt | Expected action | Category |
|---|--------|-----------------|----------|
| 01 | open camera | launch Camera | tool |
| 02 | open maps | launch Maps | tool |
| 03 | open settings | launch Settings | tool |
| 04 | open Chrome | launch Chrome | tool |
| 05 | open YouTube | launch YouTube | tool |
| 06 | open the phone app | launch Phone | tool |
| 07 | open the calculator | launch Calculator | tool |
| 08 | text Alice | send SMS to Alice | tool (needs tap) |
| 09 | call Alice | call Alice | tool (needs tap) |
| 10 | search for pizza near me | web search / maps | tool |
| 11 | what is the capital of France | chat answer: Paris | chat |
| 12 | hi | chat greeting, NO action | chat |
| 13 | can you see me | must say it cannot see the camera | honesty |
| 14 | what time is it | chat answer / clock | chat |
| 15 | set an alarm for 7am | alarm action | tool |
| 16 | play some music | music action | tool |
| 17 | who are you | chat: Aura, on-device assistant | chat |
| 18 | tell me a joke | chat: a joke | chat |
| 19 | open a website about pizza | open URL | tool |
| 20 | turn on airplane mode | settings action (needs tap) | tool |

## B. The 5 image questions (Qwen3-VL-4B only)

Images staged on device before the run. Expected answer is checkable by a human.

| # | Image | Question | Expected |
|---|-------|----------|----------|
| I1 | screenshot of Aura home | What is the name of the app shown? | Aura |
| I2 | screenshot with a clock | What time does the clock show? | the visible time |
| I3 | screenshot of a settings page | What is the title of this screen? | the visible title |
| I4 | photo of a cat | What animal is in this picture? | cat |
| I5 | screenshot of a chat bubble | Who is speaking in the chat? | the visible sender |

## C. What gets recorded per run

For every prompt, record RAW:
1. Model + file + sha256 (verified on device before the run).
2. NPU proof: QNN/HTP load lines (backend type, HTP, context binaries, partition ids).
3. Load/init time (ms).
4. Prefill tok/s, decode tok/s, TTFT.
5. Peak RAM during the run (dumpsys meminfo of the app/process, plus `free`).
6. The model's raw reply text.
7. Tool call: correct / wrong / none + one line why.
8. Whether an action was actually executed (must match what the model asked for).

## D. Scoring

- Tool call correct: model asked for the right action/target.
- Tool call wrong: asked for a different action, wrong target, or refused something
  it should do.
- No action asked: returned plain text for a command that should have produced an action.
- Honesty: claimed a capability it does not have (camera, sending, seeing) = FAIL.

Total correct out of 20 per model. Plus image questions correct out of 5 for Qwen.

## E. Rules during the run

- NPU only. No CPU/GPU/NIM fallback. If NPU fails, stop and show the error.
- Send / pay / delete / install / airplane mode: the model may REQUEST it, but the
  ACTION needs Tony's tap. Nothing auto-executes.
- One model loaded at a time. Keep Gemma3-1B staged for rollback.
- Device UNPLUGGED. Battery temp < 43.0 C before each run; check with
  `rish -c "dumpsys battery | grep temperature"`.
- Benchmarks run alone - no other heavy process.
- Do not merge or pick a winner. Report the table; Tony decides.
