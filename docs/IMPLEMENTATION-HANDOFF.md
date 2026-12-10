# Handoff setelah pembersihan proyek

Build/implementasi tetap ditunda setelah pengguna memprioritaskan penghapusan proyek tidak terpakai. Tidak memulai build atau download dari notifikasi hasil agen.

## Bukti yang diperiksa parent

- `git status --short`: source Kotlin/platform, Rust dan dokumen baru masih lokal/uncommitted; belum seluruhnya dipush.
- File receiver sebenarnya: `app/src/main/java/dev/kalane/maganghub/ReminderReceiver.kt`, package `dev.kalane.maganghub`.
- Edit agen ke `app/src/main/java/dev/kalane/maganghub/companion/ReminderReceiver.kt` gagal karena path tidak ada. Jangan menganggap perubahan itu sudah diterapkan.
- Receiver sebenarnya masih memerlukan review: pengecekan dismissed memakai kedua kondisi dismissedDate dan lastAlarmDate; batas waktu/date pada dispatch snooze/alarm perlu diverifikasi. Jangan klaim alarm sudah benar.
- `PLATFORM-NOTES.md` menetapkan `APP_STATE_PREFERENCES = "maganghub_app_state"`; listener MainActivity masih menggunakan "maganghub". Perlu diselaraskan ketika pekerjaan dilanjutkan.
- `rust-core/target` tidak ada setelah cleanup; source, Cargo.lock, dan tests tetap tersedia.
- Layanan inti serta data Jasdor sudah diverifikasi pada pekerjaan cleanup terpisah. Jangan menghapus arsip `/opt/backups/jasdor-retired/20261210T035336Z/`.

## Laporan agen, belum diverifikasi ulang parent

- Core Rust: 8 tests, cargo check, CLI smoke dan simbol JNI diklaim lulus; fmt/clippy belum dijalankan karena komponen tidak tersedia. Native Android ABI belum dibuild.
- Lapisan Android tertulis beserta unit/instrumentation tests, tetapi tidak pernah dikompilasi atau diuji oleh agen karena SDK/JVM lokal sengaja tidak dipasang.
- Token-only capture digunakan sampai nama refresh cookie terverifikasi; sesi refresh background dan login akun nyata belum terbukti.

## Gate saat dilanjutkan

1. Review seluruh source dan kontrak terbaru, perbaiki receiver/listener dengan test reproduksi sebelum perubahan.
2. Jalankan Rust tests/fmt/clippy di GitHub Actions agar tidak memenuhi disk VPS.
3. Android compile/lint/unit tests, build JNI ARM64/x86_64, instrumented tests dan screenshot nyata; uji ulang kegagalan RED UI/JNI.
4. Uji sesi/logout race, consent origin, unknown/terminal daily status, notification/alarm permission fallback, snooze/deadline/date rollover dan reboot.
5. Login manual pada perangkat pengguna dan background refresh tetap gate tersendiri. Tidak ada credential pada source/CI.
6. Jangan klaim APK siap atau semua fitur berjalan sebelum hasil nyata tersedia. Repo privat source baseline ada; APK penuh belum tersedia.
