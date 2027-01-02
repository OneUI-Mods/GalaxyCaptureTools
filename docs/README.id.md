# Galaxy Capture Tools

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyCaptureTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyCaptureTools/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Capture Tools adalah modul Vector eksperimental yang memperluas fitur perekaman layar dan tangkapan layar pada Android bawaan dan perangkat Samsung.

Android 15 (API 35) ke atas · Khusus ARM 64-bit (`arm64-v8a`) · APK rilis bertanda tangan terbaru tersedia di [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) atau [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases).

## Fitur Utama

### Area Rekaman dan Rotasi

- Mempertahankan dimensi video awal dan memutar gambar 90° mengikuti orientasi perangkat untuk mengurangi bilah hitam.
- Mengabaikan putaran 180° dapat diatur terpisah dari koreksi bilah hitam.
- Memilih aplikasi atau jendela dari **Area perekaman** Samsung menggunakan pemilih khusus dengan riwayat, daftar lengkap, dan pencarian.
- Opsional mengunci rekaman hanya pada jendela utama yang dipilih.

### Audio

- Saat merekam aplikasi, pilih audio khusus aplikasi tersebut atau audio seluruh perangkat.
- Opsional menyertakan pemutaran panggilan ke audio internal pada perekam Android bawaan dan Samsung (mati secara default).
- Merekam media dan mikrofon bersamaan atau memprioritaskan mikrofon saat speaker aktif, serta mengatur volume rekaman di Samsung Capture.

### Kontrol dan Tangkapan Layar

- Mengatur bilah kontrol rekaman, hitung mundur, dan ikon pencerminan ganda di sisi kanan secara terpisah.
- Memindahkan indikator rekaman Samsung ke kanan sambil tetap bisa diketuk untuk berhenti (mode potret, mati secara default).
- Mengurangi munculnya kontrol pada rekaman saat rotasi dan tangkapan layar beruntun.
- Mengatur pembebasan batasan tangkapan layar dan perekaman layar secara terpisah (keduanya mati secara default).
- Menyembunyikan bilah tangkapan layar saat bermain game atau melewati analisis otomatis segera setelah mengambil tangkapan layar.
- **Batasi analisis tangkapan layar pascasimpan ke 10% CPU** (memerlukan root): membatasi proses analisis pascasimpan Samsung hingga 10% total waktu CPU semua inti dengan pemantauan backoff hemat daya tanpa fork subshell terus-menerus.
- Menjaga proses tangkapan layar Samsung Capture atau SystemUI tetap siaga di memori untuk mengurangi waktu mulai (memakai RAM tambahan), dengan opsi pelepasan otomatis cache GPU/grafis melalui DexKit setelah bilah ditutup.
- Pengaturan tersinkronisasi dengan **Pengaturan khusus** Samsung Capture.

Sejak v0.4.15, efek kaca kontrol dikelola oleh [Galaxy Glass Tools](https://github.com/OneUI-Mods/GalaxyGlassTools) yang memigrasikan pengaturan lama sekali.

## Persyaratan

Memerlukan perangkat ARM 64-bit (`arm64-v8a`) dengan Android 15 (minSdk 35) ke atas; target SDK adalah Android 17 (targetSdk 37). Modul membutuhkan lingkungan root yang didukung dan Vector dengan libxposed API 102.

- **Galaxy di Android 15 dan 16**: mendukung penyembunyian bilah di game dan melewati analisis otomatis pada Samsung Capture yang kompatibel; Android 16 juga mendukung perekaman layar jika struktur internal cocok.
- **Galaxy di Android 17 / One UI 9 ke atas**: mencocokkan struktur SystemUI, Samsung Capture, dan kerangka sistem secara dinamis tanpa daftar model tetap. Lihat [catatan kompatibilitas Android 17 (Jepang)](compatibility/android17.md).

## Pemasangan dan Penggunaan

1. Pasang APK bertanda tangan dari [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) atau [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases).
2. Aktifkan modul di Vector lalu pilih Sistem Android, SystemUI, dan Samsung Capture (untuk tangkapan layar saja di Android 15/16, pilih Samsung Capture).
3. Lakukan soft reboot saat pertama kali memuat modul ke kerangka sistem.
4. Nyalakan sakelar utama di aplikasi dan pilih fitur yang diinginkan; pengaturan berlaku pada rekaman atau tangkapan layar berikutnya.

Dapat juga diakses dari Pengaturan Samsung: **Fitur lanjutan → Gambar layar dan perekam layar → Pengaturan khusus**.

### Tab dan Tampilan

- Terdiri dari tab **Umum**, **Galaxy**, **Status**, dan **Tentang** (pada mode khusus tangkapan layar, tab Umum dan mulai otomatis disembunyikan).
- Mendukung tema terang/gelap Material 3, warna dinamis **Material You**, serta tampilan layar penuh **Lisensi sumber terbuka** dengan pencarian dan salin teks.

## Bahasa yang Didukung

Aplikasi mendukung 10 bahasa berikut secara penuh. Pada Android 13 ke atas, bahasa aplikasi dapat dipilih terpisah dari bahasa sistem melalui **Pengaturan → Aplikasi → Galaxy Capture Tools → Bahasa**.

- Inggris (`en`)
- Jepang (`ja`)
- Korea (`ko`)
- Tionghoa Sederhana (`zh-CN`)
- Tionghoa Tradisional (`zh-TW`)
- Rusia (`ru`)
- Portugis (Brasil) (`pt-BR`)
- Indonesia (`id`)
- Turki (`tr`)
- Spanyol (`es`)

## Mulai Otomatis, Buka Kunci Pertama, dan Kompatibilitas

- **Mulai otomatis setelah boot** aktif secara default dan hanya memulihkan fitur yang dipilih.
- Inisialisasi hook berbasis pengaturan dan cache menunggu **buka kunci pertama setelah boot** melalui acara sistem tanpa polling atau layanan latar belakang tambahan.
- Setelah memperbarui aplikasi target, buka Galaxy Capture Tools sekali hingga persiapan selesai lalu buka kembali aplikasi target. DexKit 2.3.1 mengidentifikasi target secara dinamis dan menyimpan cache per aplikasi.

## Stabilitas, Performa, dan Batasan

- Peningkatan pada penemuan DexKit, perlindungan crash (HostGuard / CrashGuard), jalur utama SystemUI, fallback audio/rekaman, serta pemantauan batas CPU analisis tangkapan layar.
- APK rilis hanya menyertakan `arm64-v8a` dan 10 bahasa di atas, diperkecil dengan R8, membuang metadata yang tidak perlu, serta bertanda tangan V2/V3.
- Koreksi rotasi tidak berlaku untuk mode **Sebagian layar** Samsung; sebagian konten DRM mungkin tetap hitam meski batasan dilepas.
- Perekaman audio panggilan bersifat eksperimental dan mungkin tidak tersedia untuk panggilan seluler, Bluetooth, atau jalur audio khusus aplikasi.

## Menonaktifkan dan Perlindungan Crash

Matikan sakelar utama untuk menghentikan semua ekstensi sambil menyimpan pengaturan; untuk menonaktifkan sepenuhnya, matikan di Vector dan muat ulang proses target. Setelah crash berulang, HostGuard menangguhkan hook; atur ulang di **Status → Atur ulang perlindungan crash** lalu lakukan soft reboot.

## Pengembangan dan Lisensi

Lihat [panduan pengembang (Jepang)](development.md) dan [lingkungan build](build-environment.md). Laporkan masalah di [Issues](https://github.com/OneUI-Mods/GalaxyCaptureTools/issues) disertai model perangkat, versi OS/aplikasi, dan langkah reproduksi.

Dirilis di bawah [MIT License](../LICENSE). Ini bukan aplikasi resmi Samsung.

[Katalog aplikasi OneUI Mods](https://github.com/OneUI-Mods)

## Dukung pengembangan

Jika proyek ini bermanfaat bagi Anda, Anda bisa mendukung pengembangannya melalui [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Dukung pengembangan](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
