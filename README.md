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
| B4 | Approval izin dan Auto Approve untuk kategori aman |
| B5 | Hermes dan Custom LLM: konfigurasi koneksi + chat |
| B6 | Pool Chat: ruangan grup, label pengirim, batas 2 putaran, Stop |
| B7 | Halaman detail lengkap, hapus harness, pengaturan |

B3 adalah gerbang keputusan. Kalau profil terpisah gagal, berhenti dan coba jalur
proses terpisah dulu. Jangan lanjut ke B4-B7 sebelum B3 lolos.

## Roadmap fitur kolaborasi dan manajemen akun

Target pengembangan Manager Muse mengikuti kebutuhan pengguna: lima akun Muse,
Hermes, dan Custom LLM, dengan tema dan antarmuka Manager Muse sendiri.
Fitur berikut direncanakan berdasarkan referensi kemampuan Musenatix.
Status awal: backlog, belum tersedia untuk penggunaan produksi.

| Tahap | Fitur | Kriteria penerimaan |
|---|---|---|
| B2.7–B3 | Login Muse dan manajemen sesi | Halaman login tampil; login manual berhasil; minimal 3 akun berbeda tetap login setelah berpindah slot dan membuka ulang aplikasi; 5 slot tersedia |
| B4 | Approval izin | Kartu permintaan izin menampilkan aksi, akun, kategori, rincian, tombol Setuju/Tolak, dan hasil yang terverifikasi |
| B4 | Auto Approve | Opt-in per slot dan kategori untuk tindakan aman; permintaan pembayaran, penghapusan data, password, OTP, dan izin berisiko tetap membutuhkan persetujuan sesuai platform; tindakan tidak dikenal membutuhkan review; riwayat keputusan |
| B5 | Hermes dan Custom LLM | Koneksi dan chat teruji per agen, kunci disimpan aman |
| B6 | Team Chat | Ruang chat bersama untuk agen yang dipilih, identitas pengirim, batas putaran, Stop, status kirim dan jawaban |
| B6 | Ruangan divisi | Daftar ruangan dan anggota berbeda per divisi, pembatasan distribusi pesan sesuai anggota |
| B6 | Mention @nama | Autocomplete nama, pengiriman ke agen yang dituju, gaya visual mention |
| B6 | Polling | Pertanyaan, opsi, pencatatan suara per anggota, hasil dan status polling |
| B7 | Stok konten | Tugas, lampiran, penanggung jawab, status draft, menunggu ACC, disetujui, dijadwalkan, tayang |
| B7 | Transfer dan daftar skill | Katalog paket dan versi, pratinjau dan unduh paket, riwayat transfer, pemasangan melalui mekanisme resmi agen bila tersedia |
| B7 | Statistik aktivitas | Jumlah aktivitas per anggota dan ringkasan tujuh hari dari kejadian tercatat |
| B8 | Proxy manual | Konfigurasi koneksi global; per akun jika isolasi jaringan mendukungnya, tes sambungan, kredensial terlindungi |
| B8 | Status VPN dan cek IP | Indikator VPN sistem dan IP keluar melalui permintaan jaringan yang diinisiasi pengguna |
| B8 | Update dalam aplikasi | Cek versi dari GitHub Releases; unduh APK resmi yang cocok dengan paket dan tanda tangan; pengguna menyetujui instalasi Android |

Integrasi pengiriman pesan, approval, dan transfer skill memerlukan mekanisme
yang didukung oleh masing-masing agen. Uji pengiriman dan respons aktual
sebelum mengklaim integrasi bekerja. Proxy per akun memerlukan uji isolasi;
jika diperlukan gunakan proses WebView terpisah. Jangan gunakan koneksi
untuk menghindari batas akses layanan.

B2.7 menggabungkan lifecycle WebView B2.6 dengan uji layer hardware,
pemeriksaan visual-ready saat commit halaman, dan invalidasi gambar saat
renderer siap. Hasil login tetap menunggu pengujian perangkat.

## B4.1 — Pusat pemeriksaan Approval Muse

B3 dikonfirmasi lolos oleh pengguna pada Motorola, dan B2.8 digabung ke main.
B4.1 menambahkan menu Approval untuk hasil pemeriksaan lima slot native.
- Slot memeriksa kandidat kartu izin dari kontrol positif/negatif yang
  terlihat dan konteks izin, hanya pada dokumen HTTPS Muse.
- Hasil pemeriksaan terakhir (jumlah kandidat dan waktu) disimpan atomik
  di perangkat tanpa teks percakapan, kredensial, atau cookie.
- Pemindaian berlangsung saat Activity slot berada di foreground. Saat
  slot ditutup, pusat Approval menampilkan snapshot lama dengan timestamp.
- Pengguna membuka slot untuk memeriksa konteks dan mengambil keputusan
  langsung pada kartu izin asli Muse.
- Deteksi bersifat heuristik dan belum diverifikasi pada kartu izin Muse
  asli; 0 kandidat tidak membuktikan tidak ada permintaan. Mode lama
  AndroidX tidak dipindai.
- Auto Approve belum terhubung. Integrasi keputusan dan kategori perlu
  diuji dengan kartu nyata serta memastikan tindakan berisiko diproses manual.

## B2.8 — Uji WebView native dalam proses terpisah

Uji perangkat B2.7 menunjukkan halaman masih putih dengan tombol Learn more.
B2.8 membuka setiap slot melalui Activity native yang berjalan di proses Android
tersendiri. Application mengatur direktori WebView unik sebelum WebView dibuat.
Profil default dalam tiap proses memakai penyimpanan sendiri. Activity tidak
memerlukan fitur AndroidX MULTI_PROFILE atau Compose AndroidView.

Mode ini menjadi default. Tombol mode di halaman utama memungkinkan kembali
ke jalur B2.7; data profil lama tidak dihapus dan tidak disalin.
Sesi baru menggunakan direktori baru, sehingga login ulang mungkin diperlukan.
Status login/nama lintas proses belum diimplementasikan; slot menampilkan
status sesi terpisah tanpa mengklaim akun sudah login. Tampilan landscape mode
native membuka Activity penuh saat memilih slot.

WebView memakai user agent bawaan, JavaScript dan DOM storage, layer hardware,
serta dukungan jendela login yang dipicu pengguna. Diagnostik pada header
menampilkan ukuran viewport, panjang teks DOM, tinggi HTML, dan jumlah error JS
tanpa isi halaman atau kredensial.

Kriteria uji:
- Buka Muse 1 di mode default; periksa apakah halaman login tampil normal.
- Jika tetap putih, ambil tangkapan layar termasuk baris diagnosis di header.
- Login ke Muse 1, Muse 2, dan Muse 3 menggunakan akun berbeda; kembali dan
  buka ulang masing-masing, termasuk setelah aplikasi ditutup.
- Verifikasi mode lama dapat dibuka dan sesi profil sebelumnya tetap tersimpan.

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
