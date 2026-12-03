# Bizzare Launcher — Auto App Switcher Android (Kotlin)

Aplikasi Android native berbasis Kotlin untuk membuka dan berpindah antar 1–25 aplikasi secara otomatis menggunakan sistem **Full Cycle Rotation** dengan tepat 2 putaran (**Putaran 1** dan **Putaran 2**).

## Fitur Utama
- **Pemilihan 1–25 Aplikasi**: Mengambil aplikasi terinstal melalui `PackageManager` tanpa root, mendukung tambah, hapus, ganti aplikasi, dan ubah urutan bebas.
- **Sistem 2 Putaran**: Hanya tersedia **Putaran 1** dan **Putaran 2** (tidak ada Putaran 3). Durasi dalam detik berlaku seragam untuk seluruh aplikasi di dalam putaran tersebut dan dapat diubah sebelum proses dimulai.
- **Alur Berakhir di Putaran 2**: `Putaran 1 (App 1 → N) → Putaran 2 (App 1 → N)` lalu berakhir otomatis setelah aplikasi terakhir di Putaran 2 selesai (tanpa kembali ke Putaran 1), atau berhenti kapan saja saat pengguna menekan **STOP**.
- **Background Safe (Tanpa Force Close)**: Menggunakan `FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT` melalui konteks `SwitcherAccessibilityService` sehingga aplikasi sebelumnya tetap hidup di background stack.
- **Kontrol Penuh & Notifikasi**: Tombol `START`, `PAUSE`, `RESUME`, `STOP` di Dashboard dan tombol `STOP` langsung pada Foreground Notification.

## Cara Build APK
1. Buka folder `BizzareLauncher` di **Android Studio** (Ladybug atau lebih baru), lalu pilih **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
2. Atau via terminal:
   ```bash
   gradle assembleDebug
   ```
   File APK akan tersedia di `app/build/outputs/apk/debug/app-debug.apk`.
3. Atau push ke GitHub dan jalankan workflow **Build Bizzare Launcher APK** pada tab Actions untuk mengunduh APK secara otomatis.
