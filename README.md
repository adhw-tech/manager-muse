# Manager Muse

Satu APK Android untuk 7 harness: 5 slot Muse (Voyager, Coco, Hawaw aktif +
2 cadangan standby), 1 Hermes seperti Pomelu, 1 Custom LLM yang diatur sendiri.

- Bahasa: Kotlin native + Jetpack Compose (bukan Flutter — keputusan arsitektur).
- Build: hanya lewat GitHub Actions (`.github/workflows/build-apk.yml`).
  Build Gradle lokal di VM tidak jalan, jangan dicoba.
- PRD: `~/workspace/goals/manager-muse-multi-account-app/files/manager-muse-prd/manager-muse-prd.md`
- Arsitektur: `~/workspace/goals/manager-muse-multi-account-app/files/manager-muse-arsitektur-v2/manager-muse-arsitektur-v2.md`

## Tahap build

| Tahap | Isi |
|---:|---|
| B1 | Rangka: daftar 7 harness, navigasi portrait/landscape, tema hijau |
| B2 | WebView per slot Muse dengan profil terpisah (SELESAI kode, belum ada APK B2) |
| B2.1 | Perbaikan Back + blank putih: Back kembali ke daftar (mundur WebView dulu kalau bisa), AndroidView ganti WebView saat ganti slot, error pemuatan halaman tampil sebagai layar error bukan blank |
| B3 | Lima slot dengan profil terpisah — GERBANG: 3 akun login bersamaan tanpa saling keluar |
| B4 | Hermes: chat + kartu persetujuan Setuju/Tolak |
| B5 | Custom: formulir LLM + Tes Koneksi + chat |
| B6 | Pool Chat: ruangan grup, label pengirim, batas 2 putaran, Stop |
| B7 | Halaman detail lengkap, hapus harness, pengaturan |

B3 adalah gerbang keputusan. Kalau profil terpisah gagal, berhenti dan coba jalur
proses terpisah dulu. Jangan lanjut ke B4-B7 sebelum B3 lolos.

## Catatan B2 (jujur)

- Profil terpisah butuh **Android System WebView di perangkat** yang mendukung
  `MULTI_PROFILE`. Kalau WebView sistemnya lama dan tidak mendukung, slot
  menampilkan pesan jujur "Slot ini belum bisa dibuka" dan tidak dibuka sama
  sekali — aplikasi dilarang diam-diam kembali ke profil bersama.
- WebView dibuat saat slot dibuka saja, disimpan hidup selama aplikasi
  berjalan, dan dilepas paling lama tidak dipakai dulu bila memori menipis.
  Sesi login tetap tersimpan di profil tiap slot.
- B2 belum membuktikan apa pun soal login bersamaan. Bukti itu baru di B3:
  3 akun login bersamaan di HP Adit tanpa saling keluar, setelah APK B2 ada.

## Aturan keamanan

- Manager tidak pernah menyimpan password.
- Hawaw milik Sari: hanya jika Sari izinkan, login diisi Sari sendiri.
- Key LLM Custom terenkripsi, tidak masuk log.
