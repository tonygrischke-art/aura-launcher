# Aura handoff

Branch: npu-inference-test
Current build: Chat17 / versionCode 17 / versionName 0.1.0-aura-Chat17
Source commit: 87c258a27a95c31341e529bd66dd0f08065b838f
Selected model: LFM3-Omni-2B_Qualcomm_SM8850.litertlm
Model source: litert-community/LFM3-Omni-2B-LiteRT
Model page SHA-256: cd6b2e007fa2299bed309010f01e494c65dd41fdf53e2fc975ec1b192fb22426
Model page size: 2586493840 bytes

DONE
- Checked storage before download: 42 GiB available.
- Started download to ~/models/npu; background process proc_dbbf9249da09.
- Changed source to select only LFM3 Omni in app-private filesDir; no vision/audio input wiring.
- Changed QNN runtime to 2.52.0 and kept LiteRT-LM 0.20.1 / Qualcomm dispatch 2.4.2.
- Disabled GenieX auto-load and its chat branch so no second model is loaded.
- Added manual LiteRT-LM tool-call handling; simple open/call/text commands remain code-routed.
- Added a router regression test so "call me Tony" is chat, not a dial command.

IN PROGRESS
- Model download and local checksum verification.
- Source diff review and commit are done; GitHub CI run 49456938674 is in progress.

NEXT
1. Verify downloaded model size and SHA-256 against the model page.
2. Review and commit Chat17 source, push npu-inference-test, and record the CI run here.
3. After green CI, download the CI APK, stage the verified model in app-private storage, install Chat17, and test hi / open settings / call me Tony.
4. Capture raw NPU backend, load time, TTFT, tok/s, and VmHWM evidence.

CI run: 49456938674 (in progress) https://github.com/tonygrischke-art/aura-launcher/actions/runs/49456938674
APK: CI build in progress
