# JagaKamar 0.6

Kode BELUM dikompilasi atau diuji.

## Build
1. Buka folder ini di Android Studio versi terbaru, tunggu Gradle Sync (butuh internet).
   Wrapper JAR tidak disertakan; jika diminta, pakai Gradle 8.11.1.
2. Sambungkan HP (Android 8+) dengan USB debugging, tekan Run.
3. APK: Build > Build APK(s).

## Pakai
Tekan "Mulai pantau", buka alamatnya di browser HP utama, pengguna `kay`, sandi PIN.
Gunakan Chrome/Firefox; dukungan MJPEG di browser lain perlu diuji.

## Beda dari dokumen prototipe
- SharedPreferences menggantikan DataStore.
- Pratinjau hanya tampil saat siaran.
- Layout satu kolom (belum ada mode lanskap dua kolom).
- Animasi loading memakai indikator bawaan.
- Ditambah wake lock ; batas 2 penonton dihapus di v0.4 (gambar diambil satu per satu).
- v0.2: halaman browser, kualitas, deteksi gerakan, jeda PIN per IP, tampilan baru.

## Sebelum rilis
Kontak: kaydev012@gmail.com, t.me/kaydevstore. cek nama, uji HTTPS, tinjau aspek hukum (UU 27/2022).

## Kunci tanda tangan
Buat sekali, simpan cadangannya, JANGAN unggah ke repository:

    keytool -genkeypair -keystore kunci.p12 -storetype PKCS12 -alias jagakamar -keyalg RSA -keysize 2048 -validity 10000
    base64 -w0 kunci.p12 > kunci.txt

GitHub > Settings > Secrets and variables > Actions: KEYSTORE_B64 (isi kunci.txt) dan KEYSTORE_PASSWORD.
