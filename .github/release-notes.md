Perbaikan Uang Saku yang gagal dimuat: kode penyebab kini terbaca dan beberapa bentuk data resmi diterima. Biru first-party, label, ID, rute dan kebijakan kirim tidak berubah. Satu APK final.

## Perubahan

- Pesan galat Uang Saku kini menyebut kode penyebab (bentuk tetap, tanpa nilai data/nominal/rekening). Diagnosis menampilkan "Uang Saku, kegagalan terakhir".
- Tanggal periode klaim yang ditulis sebagai timestamp pada hari yang sama diterima; angka hari berbentuk string digit diterima. Tanggal lain atau akun lain tetap ditolak.
- Baris informasi opsional yang bentuknya tak terduga (rekening snapshot, tanggal rinci, kalender libur, jendela pengajuan) menjadi "Belum dapat dipastikan", bukan menggagalkan seluruh layar.
- Uang Saku tetap baca-saja, tanpa nominal dan tanpa tombol kirim.
- Catatan jujur: API resmi tidak dapat dipanggil dari lingkungan pengembangan dan tidak ada rekaman respons; perubahan ini berdasarkan analisis kode. Belum terbukti pada akun nyata. Jika masih gagal, kirim kode yang tampil di layar atau Diagnosis.
