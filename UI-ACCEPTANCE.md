# Native UI acceptance

Design read: aplikasi utilitas peserta magang, native Android, linen hangat/cokelat pekat, aksen hijau, informasi kiri, motion minimum. Tidak meniru logo/afiliasi Kemnaker.

MainActivity wajib:

- Status utama (ID `0x1001`) jelas: belum terhubung / status tidak diketahui / belum presensi / sudah presensi / hari libur. Jangan tampilkan fixture palsu saat belum login.
- Tombol primer (ID `0x1002`) membuka presensi/login resmi; default bukan submit presensi.
- Switch pengingat (ID `0x1003`) default mati; label interval30menit dan best-effort.
- Alarm23.29, toggle terpisah, snooze10menit, berhenti; izin exact/notif jelas.
- Pengaturan waktu mulai/akhir; zona dan waktu read-only dari server akun setelah login; validasi akhir >=awal dan jam UI24h.
- Tombol periksa status tidak memblok UI; update tampilan saat preferensi status berubah.
- Status koneksi, waktu pemeriksaan terakhir dan penjelasan error tanpa credential.
- Izin notifikasi runtime13+, exact alarm special access31+, link channel/app settings, tidak minta whitelist baterai paksa.
- Tombol tes notifikasi/alarm perlu tindakan pengguna eksplisit; bunyi otomatis berhenti60detik. Tes tidak mengubah presensi atau status.
- Info privasi dan putus tautan dengan konfirmasi; clear session worker race terjaga.
- Minimum target sentuh48dp, teks dapat dibaca font besar, scroll untuk layar kecil/insets status/navigation bar, screen-reader text labels.
- Native view UI; WebView hanya login/aksi pada situs resmi.

Test-first native-home acceptance berada pada `MainActivitySmokeTest.kt`; baseline Activity tanpa kontrol sengaja harus gagal dulu. Full UI setelah log RED teramati. Tidak mengklaim smoke atau login berhasil tanpa output emulator/perangkat.
