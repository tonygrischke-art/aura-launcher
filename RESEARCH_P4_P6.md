# AURA P4/P5/P6 RESEARCH REPORT - 2026-12-14

Repo mining: READ-ONLY. No build, no merge, no run of their code.
Nothing was picked or merged. Tony decides.

License evidence was taken from the GitHub API (`/repos/<r>` -> `license.spdx_id`)
AND the raw LICENSE file text. Both agree for every repo listed.

===============================================================================
1. RANKED TOP 10 - WHAT WE CAN ACTUALLY REUSE
===============================================================================

Rank 1 - mobile-harness: the safety + memory + per-app-notes rulebook
  repo:    droidrun/mobile-harness
  commit:  321868e6de647d68f9520e9a36da1fc67538c4c7  (2026-11-03)
  license: MIT  (raw LICENSE first lines verbatim:
            "MIT License / Copyright (c) 2026 Droidrun / Permission is hereby
             granted, free of charge, to any person obtaining a copy ...")
  files:
    platforms/android/GUIDE.md      (Observe-Act-Verify loop, Credential Gate)
    core/memory/GUIDE.md            (memory format + Never Store list)
    core/credentials/GUIDE.md       (credential screens, ask-before-acting)
    apps/android/<pkg>/CARD.md      (per-app notes; Chrome, Settings, eBay, Gmail)
    SKILL.md                        (frontmatter format for the whole harness)
  what it does: Defines the exact loop Aura needs: "1. Observe current state
    before acting. 2. Identify foreground package and activity. 3. Load
    apps/android/<package>/CARD.md if present and not already loaded this turn.
    4. Act once. 5. Observe again and verify the expected change. 6. If the
    expected change did not happen, read platforms/android/recovery/GUIDE.md."
    Plus a Credential Gate: "If the screen asks for a username, password, API
    key, OTP, 2FA, payment detail, recovery code, or other secret, stop."
    Plus a swipe budget: scroll_until(..., max_swipes=10) - "after max_swipes
    means the swipe budget ran out. Do not re-call it blindly."
    Plus a context budget: "Read only the current package card. Do not scan
    every app card." and "Do not load all files."
  work to port: 2-3 days. These are markdown rulebooks, so the port is: copy the
    text into Aura's SafetyLayer/AgentLoop prompts and add a CARD.md reader that
    loads one card per foreground package. No Kotlin to rewrite, but the
    enforcement (step limit, card cache) must be coded in Aura's AgentLoop.
  RAM/NPU: zero RAM, zero NPU. Pure prompt text (~2-4 KB context).

Rank 2 - closepaw: the tool-call policy engine (tiered approval)
  repo:    imoonkey/closepaw
  commit:  75dae2653f5a6b25d5df51ee7008b0f830de1536
  license: Apache-2.0  (raw LICENSE: "Apache License / Version 2.0, January
            2004 / http://www.apache.org/licenses/")
  file:    app/src/main/kotlin/ai/closepaw/tool/PolicyEngine.kt  (181 lines)
  what it does: Decides Allow / Deny / AskUser for every tool call with a
    canonical order: non-screen-changing -> Allow; escape (back/home) -> Allow;
    effective tier == BLOCKED -> Deny ("Blocked: financial/auth app"); browser
    script gets its own matrix; session allow-list -> Allow (but ALWAYS_ASK
    wins over it); then approval mode ALWAYS_ASK / SMART / AUTO on the effective
    tier. "Effective tier = stricter of the two" - for open_app the destination
    package's tier is used too, so navigating INTO a financial app is blocked
    even if the current app is normal.
  work to port: 3-5 days. Aura already has SafetyLayer.requiresConfirmation()
    (399 lines) and an AppClassifier is the missing piece. Port the tier enum,
    the check order, and the stricter-wins rule; keep Aura's existing orb UI.
  RAM/NPU: zero RAM, zero NPU. Runs before the model is called.

Rank 3 - closepaw: per-app SKILL.md with DANGEROUS / SAFE action lists
  repo:    imoonkey/closepaw (same commit)
  license: Apache-2.0
  files:   app/src/main/assets/app_skills/com.simplemobiletools.calendar.pro/SKILL.md
           app/src/main/assets/app_skills/com.dimowner.audiorecorder/SKILL.md
           app/src/main/assets/app_skills/com.simplemobiletools.gallery.pro/SKILL.md
           app/src/main/assets/agent_skills/browser-use/SKILL.md  (101 lines)
  what it does: Frontmatter with name/description/metadata.package, then
    per-app knowledge: "CRITICAL - Month grid has no per-cell accessibility
    nodes / Do not click coordinates to select dates. Tap the day-number text."
    and a Safety section:
      "**DANGEROUS -- ask user before:** Deleting events; Modifying date, time,
       or title of existing events.
       **SAFE -- proceed normally:** Creating new events as specified in the
       task; Reading event details..."
    That is Tony's "sends, payments, deletes need my tap" rule, written as
    data next to the app knowledge.
  work to port: 1-2 days for the format + one example app card; the content
    itself is hand-written per app and scales with how many apps Aura supports.
  RAM/NPU: one card in context (~0.5 KB). Zero NPU.

Rank 4 - gallery: the SKILL.md parser and loader
  repo:    google-ai-edge/gallery
  commit:  e76d323e1192f0fd3f34b94b6174ddd38e8dcb2e  (2026-12-13)
  license: Apache-2.0  (11357-byte LICENSE, Apache 2.0)
  files:   Android/src/app/src/main/java/com/google/ai/edge/gallery/skills/SkillManager.kt
             - convertSkillMdToProto() at line 1509 (80 lines)
             - parseSkillFromDirectory() at line 343
           Android/src/app/src/main/java/com/google/ai/edge/gallery/customtasks/agentchat/SkillManagerViewModel.kt
           skills/README.md  (579 lines, the format spec)
           skills/built-in/*/SKILL.md  (9 skills) + Android/src/app/src/main/assets/skills/*/SKILL.md (12 skills)
  what it does: Parses SKILL.md frontmatter with a hand-written parser: splits
    on "---", requires at least 3 parts, reads name/description at the top level
    and metadata.require-secret / require-secret-description / homepage under
    "metadata:", then the remaining text is the instruction body. Returns
    Pair<Skill?, List<String>> so bad skills fail loudly with an error list.
    Also handles remote import by URL, local SAF import, name-collision
    rejection, and path containment (a skill dir must resolve strictly inside
    filesDir/skills/).
    Skill format is: frontmatter name+description, then "# Title", "## Persona",
    "## Instructions" with numbered steps. The LLM sees name+description in the
    system prompt and the body is loaded only when the skill triggers.
  work to port: 1-2 days. convertSkillMdToProto is self-contained; Aura needs
    a SkillManager that scans filesDir/skills/*/SKILL.md and injects the
    matching body into the conversation. Beware: gallery's version needs a
    protobuf Skill type; Aura can use a plain data class instead.
  RAM/NPU: name+description always in context (~30 tokens each); body only
    when triggered. Zero NPU.

Rank 5 - OAssist: the Tool interface (privilege, permissions, confirmation text)
  repo:    outsidepro-arts/OAssist
  commit:  a97039d7b293958cb4a83785802f3c00579ec741
  license: MIT  (raw LICENSE: "MIT License / Copyright (c) 2026 Outsidepro Arts")
  files:   core/agent/src/main/kotlin/ru/outsideproarts/oassist/core/agent/Tools.kt
           core/agent/src/main/kotlin/ru/outsideproarts/oassist/core/agent/ToolRegistry.kt
           core/agent/src/main/kotlin/ru/outsideproarts/oassist/core/agent/ToolCatalog.kt
           core/a11y/src/main/kotlin/ru/outsideproarts/oassist/core/a11y/AccessibilityInvariants.kt
  what it does: A Tool interface where every tool declares `schema` (name,
    description, JSON-schema parameters), `groupKey` (user on/off per group),
    `privilege` (PrivilegeLevel), `requiredPermissions`, and
    `describeForConfirmation(arguments)` - which renders a human-readable
    confirmation line and is documented as "tools with a meaningful action
    override it to a clear text without secrets". ToolResult carries
    success/output/images and `diagnosticSecrets()` lets a tool declare what
    must be scrubbed from logs. ToolCatalog.createTools(...) is the single
    assembly point so the tool list is defined once.
    AccessibilityInvariants is a checkable ruleset (48dp touch target, 4.5:1
    contrast, focus order = reading order, every gesture needs an alternative).
  work to port: 3-4 days. Aura's AgentAction/AgentActionParser (321 lines) is
    the thing to replace with a schema-driven registry. JSON-schema validation
    would be new code; Aura currently uses hand-rolled parsing.
  RAM/NPU: the tool schemas sit in the system prompt. With ~12 tools that is
    roughly 800-1500 tokens of context - it competes with the 1280-token KV
    cache Aura's Gemma3 uses, so the tool set must be kept small or the KV
    window raised. Zero NPU for the registry itself.

Rank 6 - PokeClaw: the tool base class (smallest, most directly portable)
  repo:    agents-io/PokeClaw
  commit:  0a1d14bc5d1da745ba2a8439ffa2f4def714e7b2
  license: Apache-2.0  (raw LICENSE: "Apache License / Version 2.0 ...")
           NOTICE file also exists: "This product includes software developed
           at agents.io (https://github.com/agents.io). Licensed under the
           Apache License, Version 2.0."
  files:   app/src/main/java/io/agents/pokeclaw/tool/ToolParameter.kt   (11 lines)
           app/src/main/java/io/agents/pokeclaw/tool/BaseTool.kt        (163 lines)
           app/src/main/java/io/agents/pokeclaw/tool/ToolRegistry.kt    (98 lines)
           app/src/main/java/io/agents/pokeclaw/tool/ToolResult.kt
           app/src/main/java/io/agents/pokeclaw/tool/impl/  (30+ tools)
           app/src/main/java/io/agents/pokeclaw/service/ClawAccessibilityService.java
  what it does: ToolParameter(name, type, description, isRequired) - a 4-field
    data class. BaseTool adds a shared wait_after parameter (auto-appended to
    every non-observation tool, capped at 10000 ms), typed parameter helpers
    (requireString/requireInt/requireLong/optionalX) that throw
    IllegalArgumentException("Missing required parameter: key"), a
    requireAccessibilityService(timeoutMs = 20_000) helper that tolerates the
    service rebinding mid-run, and validateCoordinates(x,y) that returns an
    error string when the point is off-screen.
  work to port: 1 day. This is the least invasive option and fits Aura's
    existing style. ToolParameter maps 1:1 onto Aura's AgentAction fields.
    Keep the attribution header (Apache-2.0 requires the notice).
  RAM/NPU: zero RAM, zero NPU.

Rank 7 - agent-vscreen: teach-and-replay with passwords never saved
  repo:    kilolonion/agent-vscreen
  commit:  26844946253081c06926a1f94b7c4ca025134d1c
  license: MIT  (raw LICENSE: "MIT License / Copyright (c) 2026 kilolonion")
  files:   app/src/main/java/com/kilon/agentvscreen/cmd/VScreenTeach.kt  (1024 lines)
           app/src/main/java/com/kilon/agentvscreen/ui/TeachActivity.kt
           app/src/main/java/com/kilon/agentvscreen/ui/TeachReview.kt
           app/src/main/java/com/kilon/agentvscreen/cmd/RunBook.kt
           app/src/main/java/com/kilon/agentvscreen/cmd/UserWait.kt
           app/src/main/java/com/kilon/agentvscreen/api/Policy.kt, Tokens.kt
  what it does: Records Tony demonstrating a task and turns it into a saved
    lesson. The header says: "a tap on words that are on the screen once
    becomes `tap <word>` (survives layout changes); otherwise `tap x y`; typed
    text becomes a parameter `{1}` by default ... a password is never kept."
    The mechanism is a `secret: Boolean` on each recorded line. A typed event
    is secret when the focused element was a password field:
      val secret = e.before?.els.orEmpty().any { it.focused && it.password }
    and when the lesson is written to disk:
      .put("typed", if (l.secret) null else l.typed).put("secret", l.secret)
    so the typed text is persisted as null. The review sheet shows "type ***".
  work to port: 5-8 days - this is the largest single feature. It needs a
    recording mode in Aura's AccessibilityService, a lesson format, a
    parameteriser, and a replay runner. But the SECRET rule is a 3-line change
    and can be adopted immediately, independent of the rest.
  RAM/NPU: a lesson is a few KB of JSON plus screenshots (the screenshots are
    the RAM cost). Zero NPU.

Rank 8 - PhoneCLI/PhoneGo: display-id aware accessibility actions
  repo:    HKUDS/PhoneCLI (the project is now called PhoneGo)
  commit:  c90dfc8064dbb9549e001f34b551f3b128126979  (2026-12-14)
  license: MIT  (raw LICENSE: "MIT License / Copyright (c) 2024 xuyifan-0731 /
           Copyright (c) 2025 yangqin-jiang")
  file:    android-app/app/src/main/java/com/phoneagent/app/PhoneAgentAccessibilityService.kt
           android-app/app/src/main/java/com/phoneagent/app/pairing/{Pairing,Crypto,AdbShell}.kt
  what it does: Every accessibility action takes a displayId:
    beginDump(displayId), beginClick(displayId, text), beginScroll(displayId,
    forward), beginSetText(displayId, value). That matters because it drives a
    HIDDEN virtual display, so actions must target the right display. It also
    has a pairing service with crypto for local ADB, and a CapsuleService.
  work to port: 2-3 days IF Aura ever runs on a virtual display (that is P2's
    agent-vscreen, not Aura). For plain single-display use the displayId
    parameter is noise. Value to Aura right now: only if P2 lands.
  RAM/NPU: zero RAM, zero NPU. The pairing service holds a key in memory.

Rank 9 - mobileappagent (PrivateAgent): macro replay - IDEAS ONLY, NO CODE
  repo:    punnppz321/mobileappagent
  commit:  b46df41c34bb09db040036a9f00d45f090c99098  (2026-10-17)
  license: **NO LICENSE FILE**. `find` over the whole tree found no LICENSE,
           no COPYING, no NOTICE, and zero SPDX-License-Identifier headers.
           -> ideas only, no copied code.
  files:   lib/services/skill_memory_service.dart (138 lines)
           lib/models/skill.dart
           android/app/src/main/kotlin/com/privateagent/private_agent/AgentAccessibilityService.kt
  what it does (design only): "Local 'macro replay' memory: stores successful
    action sequences per goal so repeated tasks skip LLM calls entirely."
    Matching is exact-normalized first, then token Jaccard similarity >= 0.75
    (_matchThreshold = 0.75), max 100 skills, stored as one JSON list in
    SharedPreferences under `skill_memory_v1`. Terminal `done` steps are
    stripped on save because replay ends when the list runs out. Unsupported
    steps are filtered out too.
  work to port: 2-3 days to implement the same design in Kotlin. The idea -
    save a successful action sequence keyed by a normalized goal, replay it
    without the model - is exactly Tony's P6.
  RAM/NPU: a macro is a few KB. Replaying it costs ZERO NPU and zero model
    tokens - that is the whole point of the feature.

Rank 10 - VisionClicker / aura-launcher (Tony's own code): the GenieX NPU path
  repo:    /data/data/com.termux/files/home/visionclicker  (local, not cloned)
  commit:  b16628df2d6ef18a8dd239b401bab4a0f2b773f4  (2026-12-05)
  license: **NO LICENSE FILE** at the root. It is Tony's own repo, so that is
           his call, but the same "add a LICENSE" action is needed as for
           aura-launcher.
  file:    visionclicker/aura-launcher/app/src/main/java/com/aetheria/aura/geniex/GenieXInferenceEngine.kt (807 lines)
           visionclicker/aura-launcher/app/src/main/assets/model_list.json
           visionclicker/app/src/main/java/com/aetheria/visionclicker/input/InputDispatcher.kt (33 lines)
  what it does: This is the code the P4 bake-off needs. It already has the
    GenieX/QAIRT VLM integration:
      implementation("com.qualcomm.qti:geniex-android:0.12.0")
      VlmWrapper.builder().vlmCreateInput(VlmCreateInput(
          model_path = paths.model_path, mmproj_path = paths.mmproj_path,
          config = ModelConfig(nCtx=0, nThreads=0, ..., nGpuLayers=0),
          runtime_id = resolvedRuntimeId, compute_unit = ComputeUnitValue.NPU))
    It has importLocalModel() using ModelPullInput(hub = HubSource.LOCALFS,
    local_path = ...) so a downloaded QAIRT bundle can be registered without a
    network pull, and its model_list.json already declares
      {"id":"Qwen2.5-VL-7B-Instruct-SM8850", "modelName":"ai-hub-models/Qwen2.5-VL-7B-Instruct",
       "hub":"AUTO","chipset":"Samsung Galaxy S26","type":"vlm","runtime":"qairt"}
    InputDispatcher.kt is a 33-line dispatchGesture tap helper.
  work to port: 0 days - it is already written and it is already ours. The
    bake-off should reuse this file rather than reimplementing GenieX.
  RAM/NPU: this IS the NPU path. Qwen3-VL-4B QAIRT w4a16 is a ~3 GB model;
    Gemma 4 E4B SM8850 is ~3.86 GB. Only one may be resident at a time.

===============================================================================
2. NOT FOUND / BLOCKED
===============================================================================

  byrem6/gallery  - REPOSITORY NOT FOUND.
    git ls-remote https://github.com/byrem6/gallery -> "remote: Repository not found."
    GitHub API /users/byrem6/repos lists 9 repos: ai-dev-tools (MIT), AwesomeDialog,
    byrem6, face_recognition, loupe, proto_emb, tcowpub, worklogx, XyzShop.
    NONE is a gallery and NONE is a voice assistant.
    -> The correct repo could not be identified. Closest name match is
       google-ai-edge/gallery, already ranked #4. No claim is made that
       byrem6/gallery == google-ai-edge/gallery.

  Mobile-harness "learn once and replay" - the repo has a memory GUIDE and
    per-app CARD.md but NO macro recorder. Replay ideas came from
    mobileappagent (#9, no license) and agent-vscreen (#7).

  OAssist - MIT, but its code and comments are largely in Russian, so the
    strings would need translating before use.

  No repo in this list provides a working "whisper-tiny on SM8850" STT
  implementation. STT stays paused per Tony.

===============================================================================
3. WHAT AURA ALREADY HAS (so we do not port what we have)
===============================================================================

  AuraAccessibilityService.kt (300 lines): dumpScreen(), click(identifier),
    findNodeByText(), tapByCoordinates() via dispatchGesture, swipe(),
    scroll(), setText(), takeScreenshot(), waitForChange(timeoutMs, predicate).
  SafetyLayer.kt (399 lines): requiresConfirmation(), wrapAsUntrustedData()
    ("screen text is data"), isPromptSafe(), AutonomyLevel, stop broadcast.
  AgentAction.kt (321 lines): the action model Aura has today.
  CommandRouter.kt (104 lines, new in Chat12): code-first command routing.
  AgentLoop.kt (186 lines): observe-decide-act with stuck detection.

  Missing in Aura: a LICENSE file (repo is PUBLIC), a SKILL.md ability format,
  per-app notes, a tool schema registry, a macro recorder, and the tiered
  approval policy.

===============================================================================
4. ATTRIBUTION REQUIRED IF ANY OF THIS IS PORTED
===============================================================================

  Apache-2.0 (PokeClaw, closepaw, gallery): keep the copyright notice, the
    license text and a NOTICE stating the product includes software from
    agents.io / imoonkey / Google AI Edge. Per-file headers in PokeClaw and
    closepaw already say "Copyright 2026 PokeClaw (agents.io). All rights
    reserved. Licensed under the Apache License, Version 2.0." - keep those.
  MIT (mobile-harness, OAssist, agent-vscreen, PhoneCLI): keep the copyright
    line and the permission notice in copies or substantial portions.
  NO LICENSE (mobileappagent): ideas only. Do not copy code.
  PokeClaw also has a trademark clause: "The name 'PokeClaw' and the PokeClaw
    logo may not be used to endorse or promote products derived from this
    software without prior written permission. Forks must be renamed before
    distribution." -> do not name anything in Aura "PokeClaw".
