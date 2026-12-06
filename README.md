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
| B2 | Gerbang WebView: 1 slot login dan tetap login setelah aplikasi ditutup |
| B3 | Lima slot dengan profil terpisah — GERBANG: 3 akun login bersamaan tanpa saling keluar |
| B4 | Hermes: chat + kartu persetujuan Setuju/Tolak |
| B5 | Custom: formulir LLM + Tes Koneksi + chat |
| B6 | Pool Chat: ruangan grup, label pengirim, batas 2 putaran, Stop |
| B7 | Halaman detail lengkap, hapus harness, pengaturan |

B3 adalah gerbang keputusan. Kalau profil terpisah gagal, berhenti dan coba jalur
proses terpisah dulu. Jangan lanjut ke B4-B7 sebelum B3 lolos.

## Aturan keamanan

- Manager tidak pernah menyimpan password.
- Hawaw milik Sari: hanya jika Sari izinkan, login diisi Sari sendiri.
- Key LLM Custom terenkripsi, tidak masuk log.
