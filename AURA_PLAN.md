# Aura Plan

**Goal:** Build my AI launcher “Aura” for Samsung Galaxy S26 Ultra (SM‑8850, Snapdragon 8 Elite Gen 5, Hexagon v81).

**Repo:** `tonygrischke-art/aura-launcher`

---

## FIRST
- Save this whole message as `AURA_PLAN.md`.
- Create `PROGRESS.md`.
- Commit and push both.
- At the start of every session, read them.
- After every step, record what works, what failed, the commit and the next action.

---

## BASE
- Test release `aura‑39cd35d` and branches
  - `wip/phase1‑4`
  - `feat/geniex`
  - `rebuild/core` (if pushed)
- Pick the best with raw proof. No rewrites.

---

## BUILD IN ORDER
1. **Home launcher that stays default**
2. **Orb only, no panels, named “Aura”** – idle / listening / thinking / acting, voice waveform, my orb clips
3. **Speech in and out** – open apps and sites, search, call, text
4. **Screen control by AccessibilityService** – read, tap, type, checkboxes, any web form
5. **Vision brain** – `~/qwen3_vl_4b_instruct‑geniex_qairt.zip` on NPU with GenieX.
   - Loop: screenshot → one action → verify.
   - Prove NPU use with logs.
   - Use the 2B model if 4B is too heavy.
6. **VisionClicker mode** – I pick a target on screen; match it by image (no LLM) and tap repeatedly.
   - Speed first, never tap when blocked, self‑tune, big Stop button.
7. **NVIDIA NIM fallback**
8. **“Hey Aura” wake word**
9. **Fast/smart/vision tiers, model picker, Heretic GGUF uncensored mode, NPU vs GPU vs CPU test**
10. **Task memory, sub‑agents, proactive ideas**
11. **Photo to description, price, listing or poster**
12. **Termux and Shizuku access**

---

## RULES
- **One step at a time:** commit, build with GitHub Actions, install, wait for my OK.
- **Raw terminal output as proof.** If something fails, stop and report. No fake or placeholder code.
- **Never delete or force‑push branches.** No keys or passwords in GitHub.
- **Ask me before sending, buying, submitting or posting.** Hand CAPTCHA and 2FA to me.