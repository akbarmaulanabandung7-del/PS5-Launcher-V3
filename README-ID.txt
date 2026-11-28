PS5 LAUNCHER V3 - PROJECT ANDROID

Target: Samsung Galaxy A14
Package: com.akbar.ps5launcher

Fitur prototipe:
- Android Home launcher intent
- Setup nama profil
- UI landscape bergaya PS5 Blue, Midnight, dan Cinematic
- Daftar aplikasi Android
- Tab Games, Media, Library, dan Settings
- Virtual pad bergaya DualSense
- Input gamepad/keyboard dasar
- Pengaturan volume dan efek suara
- Pemilihan dan pemutaran video background dari URI Android yang persisten

Build lokal:
1. Pastikan Android SDK Platform 35 dan Build Tools 35.0.0 tersedia.
2. Jalankan `./gradlew assembleDebug`.
3. APK berada di `app/build/outputs/apk/debug/app-debug.apk`.

Build GitHub Actions:
Workflow `.github/workflows/build.yml` memasang SDK yang diperlukan dan mengunggah artifact `PS5-Launcher-V3-APK`.

Catatan: Ini launcher Android bergaya PS5, bukan sistem operasi PS5. Audio pihak ketiga hanya boleh digunakan sesuai izin/hak pemiliknya.
