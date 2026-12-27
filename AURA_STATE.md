# AURA_STATE

Branch: tier-wiring
Last commit: 7673433 Chat61: fix stripMarkdown and INSTANCE compilation errors
Current HEAD: 7673433

Installed version: unknown (dumpsys not available in Termux)
APK: not built (CI failing, native build obstacles)

CI status: all tier-wiring runs failing - build failures predate this session
- Chat61 (52064991968): failure - Kotlin compilation errors
- Chat60 (51886831837): failure - stripMarkdown/INSTANCE issues
- Earlier chats: various build failures

Known issues:
- stripMarkdown function in GenieXInferenceEngine.kt has Kotlin syntax errors
- getInstance() was removed in Chat60 but code still references it
- Native Termux Gradle build has SDK license and dependency issues
- CI was failing before this session started

This file: verify against git and the installed version before trusting it.
