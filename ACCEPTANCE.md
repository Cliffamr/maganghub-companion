# Acceptance and evidence

User scope: native Android app with Rust core, official login/site/API, local 30-minute checks and a critical 23:29 reminder. Not a replacement administrative backend or automated attendance client. Release is unofficial. No participant/password values are stored in source, CI, fixtures or docs.

## Required behavior

- Native home UI launches without account/network; Rust JNI loads on ARM64 and x86_64.
- Default reminders disabled until user enables; status unknown until an actual authenticated check succeeds.
- User-controlled official SSO hosted by SIAPKerja, official MagangHub callback untouched. No custom password collection, TLS bypass, Origin spoof or JavaScript native bridge.
- Explicit consent before locally persisting an official session for checks and explicitly confirmed native form actions. AES/GCM AndroidKeyStore session vault, app backup disabled, no credential logging. Logout clears local session and cancels local schedules/alerts; racing requests cannot resurrect a session.
- Every 30 minutes within chosen time range, worker checks own status. Only fresh same-day success with mandatory typed booleans may be interpreted as pending/complete/offday. Unauthorized/network/error/stale/malformed/future timestamp cannot mean absent.
- Completion/offday suppress today's reminder/alarm, but tomorrow still gets checked. A manual dismissal/snooze is not attendance.
- Critical alarm defaults 23:29 in the authenticated server datetime/timezone from /system/time, not device/manual placement timezone; date rollover, reboot, app update and permission change reschedule safely. Exact alarm permission denied falls back with explicit warning, not a crash or exact-delivery claim.
- Critical safety warning may ring if status cannot be verified, but must say so rather than claim absence. Stop, 10-minute snooze and Open Presensi actions are explicit. Audio bounded to 60 seconds; user sound/DND permissions respected. Never force fullscreen or modify DND.
- Manual attendance remains the user's action. Native form submits only after field validation, actual fresh GPS for new PRESENT, confirmation checkbox and review dialog. No automated submission, spoofed GPS, survey fills or privileged approvals. Readback must verify exact own record before success; no automatic mutation retry.
- Official web attendance geolocation, if needed, asks native permission only on explicit request from official origin. Do not authorize unknown sites or automate location.

## Evidence plan

1. Native UI RED baseline in isolated GitHub Actions emulator (empty Activity must fail home-view/JNI acceptance). No production classes added before observing relevant failure.
2. Rust RED/GREEN host tests + fmt/clippy; deterministic JSON cases date/schema/state/window/alarm/snooze. Keep fixtures only under test paths.
3. Android pure tests and emulator instrumentation: vault at-rest encryption+clear, session race, time/state, JNI, launcher, reminder notification, snooze/stop, permission fallback and schedule cancellation/next-day handling where emulator supports.
4. Android lint + debug build; native libs for arm64-v8a/x86_64; ELF/ZIP 16KB alignment check; APK signature verification; install/launch + screenshot + no AndroidRuntime crash.
5. Account SSO and official site navigation require actual user/device verification; no credentials accepted through CI or chat. Do not infer this from emulator fixtures.
6. Real-device Doze/reboot/alarm sound/background SSO refresh/network expiry/device manufacturer's battery policy remain separate acceptance; no exact 30-minute or always-on guarantee from WorkManager.

## Packaging

Source in private Cliffamr/maganghub-companion. Artifact downloadable signed debug/test APK + source + test evidence. Debug signing is for sideload validation, not a Play Store production release. Future app updates should retain signing identity; production release key must be user-managed and not posted to chat or repo.
