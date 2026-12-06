# Manager Muse

Satu APK Android untuk 7 harness: 5 slot Muse (Muse 1..5), 1 Hermes seperti
Pomelu, 1 Custom LLM yang diatur sendiri. Slot Muse tampil sebagai Muse 1..5;
setelah login di suatu slot, namanya berganti otomatis ke nama panggilan akun
Muse yang login di slot itu (dibaca dari halaman muse.ai).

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
| B2.2 | Diagnosis render putih + nama slot Muse 1..5: log console JS + probe DOM di logcat, penggelapan algoritmik WebView dimatikan, cookie pihak ketiga diizinkan per WebView; slot tampil Muse 1..5 dengan status jujur "Belum login", nama akun ter-login dibaca otomatis dari halaman muse.ai |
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

## Catatan B2.2 (jujur)

- Tes ADB 6 Des 20:53 (B2.1, HP Motorola, WebView 158): Back TERBUKTI beres,
  muse.ai TERBUKTI dimuat (log console: logo muse.ai ter-load, tidak ada
  error muat), TAPI halaman login tampil putih polos — hanya tombol
  "Learn more" yang terlihat, di-scroll tetap putih. Di Chrome HP yang sama,
  muse.ai tampil normal (halaman login gelap + pilihan akun). Penyebab pasti
  belum terbukti dari kode saja. Yang B2.2 lakukan:
  - WebChromeClient mencatat semua pesan console JS + judul halaman ke
    logcat (tag `ManagerMuseWebView`), dan setiap halaman selesai dimuat
    menjalankan probe DOM (judul, panjang isi teks body, jumlah anak root,
    warna latar/teks hasil hitung, prefers-color-scheme, user agent,
    apakah teks login muncul). Baca dengan
    `adb logcat -s ManagerMuseWebView`. Kalau body kosong → JS aplikasi
    tidak memasang kontennya; kalau DOM ada tapi layar putih → warna
    latar/teks yang membuktikannya.
  - Kandidat penyebab yang diperbaiki langsung: tema aplikasi DayNight +
    HP mode gelap membuat WebView bisa menggelapkan/membalik warna halaman
    secara algoritmik — penggelapan itu dimatikan, supaya halaman tampil
    seperti yang dirancang situsnya. Cookie pihak ketiga diizinkan per
    WebView (chooser login Meta lintas domain). User agent dibiarkan
    bawaan (tidak dipalsukan jadi Chrome) dan dicatat di log probe.
  - Bukti warna latar aplikasi BUKAN penutup konten: tangkapan B2.1
    menampilkan area halaman PUTIH, bukan hijau gelap #0A1F14 — halaman
    muse.ai sendiri yang mengecat latarnya putih.
- Slot Muse 1..5 (bukan nama akun): profil WebView ikut jadi muse1..muse5.
  Aman karena belum ada login sungguhan di slot mana pun. Status "Sudah
  login" B1-B2.1 sudah dihapus; semua slot "Belum login" sampai nama akun
  benar-benar terbaca dari halaman setelah login. Nama dibaca berlapis
  (alt foto profil → aria-label/data-testid profil → sapaan "Hi, Nama");
  kalau tidak terbaca, slot tetap "Muse N" — tidak ada nama tebakan.
  Nama hanya disimpan di memori aplikasi selama sesi ini.

## Aturan keamanan

- Manager tidak pernah menyimpan password.
- Slot mana pun yang dipakai untuk login akun Sari tetap butuh izin Sari
  dan login diisi Sari sendiri — label slot (Muse 1..5) tidak mengubah
  aturan itu. Nama "Hawaw" tidak lagi dipakai sebagai label slot.
- Key LLM Custom terenkripsi, tidak masuk log.
