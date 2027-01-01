## Tentang Aplikasi

G'Oplay menampilkan video berdasarkan folder atau seluruh media, lengkap dengan thumbnail, durasi, kualitas, ukuran berkas, dan tanggal. Pengguna dapat mencari folder, mengganti mode tampilan, mengurutkan berdasarkan tanggal, nama, ukuran, atau durasi, menyembunyikan thumbnail folder tertentu, mengganti nama video, menghapus video, dan membuka pengaturan dari halaman khusus.

Build dilakukan melalui GitHub Actions untuk target arm64-v8a, compileSdk 36, minSdk 26, dan targetSdk 36. Aplikasi mendukung Android 8.0 ke atas, dengan perhatian khusus pada Android 8.1, perangkat RAM kecil, decoder hardware terbatas, inset layar, immersive mode, dan kompatibilitas popup serta dialog.

## Keunggulan


### Mesin libmpv

Keunggulan utama G'Oplay adalah mesin libmpv. Mesin ini dikenal kuat untuk memutar beragam format video dan audio, termasuk format modern dan format lama yang sering gagal di pemutar bawaan. Pengguna dapat memilih decoder HW, HW+, atau SW sesuai perangkat dan berkas yang diputar, tanpa kehilangan posisi putar saat berganti mode.

Dengan libmpv, G'Oplay tidak bergantung sepenuhnya pada codec bawaan Android. Video dengan codec, container, atau trek audio yang tidak umum tetap memiliki peluang besar untuk diputar dengan benar, termasuk berkas MKV, MP4, AVI, WMV, FLV, RMVB, 3GP, HEVC, AV1, AC3, DTS, dan format lain (Kayaknya :v) yang didukung FFmpeg di dalam libmpv.

### Dukungan Rich Subtitle

G'Oplay mendukung subtitle kaya melalui libass bawaan libmpv. Subtitle ASS dan SSA dapat menampilkan gaya asli, posisi, warna, outline, bayangan, font tertanam, animasi, dan efek karaoke sesuai berkas aslinya. Subtitle polos seperti SRT dan VTT ditampilkan melalui overlay khusus yang dapat diatur ukuran, posisi bawah, ketebalan, outline, latar, opasitas, dan font kustom.

Pengguna dapat memilih trek subtitle tertanam, menambahkan subtitle eksternal, menyalakan atau mematikan subtitle dengan satu ketuk, dan membuka menu subtitle dengan tekan lama. Tujuannya sederhana: subtitle harus terbaca seperti yang dimaksud pembuatnya, bukan sekadar teks putih di bawah layar.

### Stabilitas dan Kompatibilitas

Stabilitas adalah prioritas utama. G'Oplay dirancang agar tetap dapat digunakan di perangkat lama, termasuk Android 8.1 dengan RAM 2 GB, tanpa mengorbankan pengalaman di perangkat baru. Pool pemutar Doomscroll dibatasi pada perangkat lama, kepemilikan surface dijaga ketat, audio buffer disesuaikan, watchdog memulihkan video yang membeku, dan thumbnail memakai cache agar galeri tidak memuat ulang terus-menerus.

Kompatibilitas dijaga di banyak sisi: tema terang, gelap, dan sistem; tampilan List dan Columns; portrait dan landscape; immersive dan non-immersive; decoder hardware dan software; subtitle tertanam dan eksternal; serta kontrol gestur yang dapat disesuaikan. Pengaturan disimpan dan diterapkan tanpa memaksa pengguna memulai ulang aplikasi untuk perubahan umum.

## Doomscrolling

Nah, bagian terakhir ini agak beda. G'Oplay juga punya Doomscroll, fitur _perusak otak_ yang biasanya cuma ada di TikTok, Instagram Reels, Facebook, dan YouTube Shorts, sekarang dibawa ke video lokal kamu sendiri!!.

Pilih folder, lalu geser ke atas terus. Video acak muncul satu per satu, langsung muter, loop, bisa mute, bisa lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, lanjut lagi, sampai lupa waktu. Tidak ada algoritma, tidak ada iklan, tidak ada komentar orang asing. Isinya cuma video kamu sendiri, tapi rasa candunya tetap sama.

Gunakan dengan bijak. Atau tidak juga tidak apa-apa, aku tidak peduli juga. Satu video lagi memang selalu terdengar masuk akal.
