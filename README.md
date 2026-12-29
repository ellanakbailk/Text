# AutoSelectCopy

Aplikasi Android native (Kotlin) yang menggunakan **AccessibilityService** untuk
memantau kemunculan *floating toolbar* seleksi teks bawaan sistem dan secara otomatis
memilih seluruh teks lalu menyalinnya ke *clipboard*.

## Fitur

- **Mode Otomatis** — Saat diaktifkan dan toolbar seleksi teks muncul, layanan akan
  menekan tombol *Pilih semua / Select all*, menunggu ~150 ms, lalu menekan
  *Salin / Copy* sehingga seluruh teks langsung tersalin.
- **Mode Manual** — Saat Mode Otomatis dimatikan, layanan tidak melakukan klik apa pun,
  sehingga kamu tetap bisa menyeret batas seleksi secara manual dan memakai menu bawaan
  (Salin, Bagikan, titik tiga) seperti biasa.

## Struktur

Proyek standar Android Studio dengan Gradle Kotlin DSL:

```
AutoSelectCopy/
├── .github/workflows/build-apk.yml
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── kotlin/com/autoselectcopy/
│       │   ├── MainActivity.kt
│       │   └── AutoSelectService.kt
│       ├── res/...
│       └── res/xml/accessibility_service_config.xml
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── gradle/wrapper/
```

- `minSdk = 24`, `targetSdk = compileSdk = 34`
- JDK 17, Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24

## Cara menjalankan di perangkat

1. Buka aplikasi **AutoSelectCopy**.
2. Aktifkan **Mode Otomatis** melalui sakelar (Switch).
3. Tekan **Buka Pengaturan Aksesibilitas**, lalu aktifkan layanan
   *AutoSelectCopy* (biasanya di *Layanan Aksesibilitas yang Diunduh / Installed Services*).
4. Kembali ke aplikasi; status akan menunjukkan *Layanan Aksesibilitas: AKTIF*.
5. Pilih teks di aplikasi mana pun — teks akan otomatis terpilih semua dan tersalin.

## Build lokal

```bash
./gradlew assembleDebug
```

APK hasil: `app/build/outputs/apk/debug/app-debug.apk`.

## CI

Workflow GitHub Actions `.github/workflows/build-apk.yml` menggunakan JDK 17 dan
menjalankan `./gradlew assembleDebug`, lalu mengunggah `app-debug.apk` sebagai Artifact
yang bisa langsung diunduh dari halaman *Actions* repositori.
