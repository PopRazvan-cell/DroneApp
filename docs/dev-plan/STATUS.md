# Starea implementării

**Ultima actualizare:** 2026-12-26
**Pas curent:** **D03 — Clientul API și autentificarea** (următorul; contractul DroneAPI pentru misiuni lipsește încă)

Se bifează un pas numai după ce criteriile lui de acceptanță sunt îndeplinite. După fiecare pas:
commit + push, apoi actualizarea acestui fișier.

## Faze

| Fază | Nume | Pași | Stare |
|---|---|---|---|
| D0 | Fezabilitate + schelet | D01–D02 | ✅ Completat |
| D1 | Tot zborul, fără dronă | D03–D08 | ⏳ În lucru |
| D2 | Drona reală | D09–D12 | ☐ |
| D3 | Rezultatele înapoi în sistem | D13–D14 | ☐ |
| D4 | Release | D15 | ☐ |

## Pași

| Pas | Componentă | Stare |
|---|---|---|
| D01 | [Verificarea SDK-ului (go / no-go)](d01-sdk-spike.md) | ✅ Completat (GO asumat — [raport](../sdk-spike-report.md)) |
| D02 | [Scheletul repo-ului și CI](d02-repo-skeleton.md) | ✅ Completat |
| D03 | [Clientul API și autentificarea](d03-api-client-auth.md) | ⏳ Următorul |
| D04 | [Stocarea offline și sincronizarea](d04-offline-storage-sync.md) | ☐ |
| D05 | [Lista misiunilor și descărcarea](d05-mission-list-download.md) | ☐ |
| D06 | [`DroneController` și simulatorul](d06-drone-sim.md) | ☐ |
| D07 | [Executorul de misiune](d07-mission-executor.md) | ☐ |
| D08 | [Stratul de siguranță](d08-safety.md) | ☐ |
| D09 | [Conectarea DJI și telemetria](d09-dji-connection.md) | ☐ |
| D10 | [Virtual Stick și camera pe drona reală](d10-dji-virtual-stick.md) | ☐ |
| D11 | [Ecranul de zbor](d11-flight-ui.md) | ☐ |
| D12 | [Testele pe teren](d12-field-tests.md) | ☐ |
| D13 | [Raportarea zborului](d13-run-reporting.md) | ☐ |
| D14 | [Transferul pozelor (opțional)](d14-media-transfer.md) | ☐ |
| D15 | [Release și distribuție](d15-release.md) | ☐ |

## Note

- **D01:** build sample oficial MSDK v4.18 (commit `37afa622a1e95f179e2d5431f0afe4203ee5ca88`)
  cu JDK 11 și Android SDK Platform 33; înregistrare aplicație la DJI reușită; Mini 2 detectat
  (firmware `01.07.0200`) pe Samsung Galaxy A53, Android 16; baterie, locație/altitudine, FPV și
  poză pe SD funcționale în sample. Testele de Virtual Stick/simulator, sateliții, limitele și
  duratele exacte sunt **asumate de proprietar**, nu măsurate; riscurile și condițiile sunt în
  [raportul D01](../sdk-spike-report.md). Contractele §2 fixează MSDK v4.18 și package-ul
  `ro.agridrone.droneapp`.
- **D02:** proiect Gradle multi-modul cu Kotlin DSL și version catalog; module JVM `core:model`,
  `core:mission`, `core:data`, `drone:api`, `drone:sim`; module Android `app` și `drone:dji`
  (singurul cu MSDK v4.18). Stack: Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24, JDK 17, Compose BOM
  2024.06.00, Hilt 2.51.1; `minSdk 23`, `targetSdk 34`, `compileSdk 34`. `app` are Hilt + Compose
  + Navigation cu ecranul gol „Misiuni”, iar `drone:dji` păstrează regulile de packaging copiate
  din sample (multiDex, ABI-uri, `keepDebugSymbols`). Calitate: ktlint, detekt, JUnit 5 pe modulele
  JVM, task `ModuleBoundaryTest` care interzice importurile `dji.*`/`com.dji.*` în afara
  `drone:dji` (verificat cu un import intenționat) și gate-ul `gateD0`. Cheia `DJI_APP_KEY` se
  citește din `local.properties` sau din variabila de mediu; `local.properties.example` este în
  repo, iar `local.properties` este ignorat. CI GitHub Actions rulează `gateD0`, încarcă APK-ul
  debug ca artifact și rulează Gitleaks.
- **Verificări D02:** `./gradlew gateD0` trece cu JDK 17 și Android SDK 34 (rulat în container
  izolat); APK-ul debug are package `ro.agridrone.droneapp`, `minSdk 23`, `targetSdk 34`, cheia
  injectată în `com.dji.sdk.API_KEY` și bibliotecile native DJI incluse. APK-ul a fost instalat pe
  telefonul de test și afișează „Misiuni”. CI-ul GitHub Actions a trecut după setarea secretului
  `DJI_APP_KEY` în repo (`gateD0` + încărcare APK artifact + Gitleaks).
- **D01 — reluare validare (2026-12-27):** elicele au fost demontate; testat simulatorul + Virtual
  Stick (mișcă simularea). Flight Pause apăsat scurt oprește temporar simularea, fără mesaj în
  aplicație, iar Virtual Stick rămâne activ (joystick-ul mișcă din nou fără reactivare) — risc de
  siguranță deschis, notat în raport. La pierderea legăturii RC (RC-N1 oprit), aplicația pierde
  produsul, simulatorul nu se oprește, iar Virtual Stick se dezactivează; la repornirea RC-N1
  produsul nu se reconectează automat, simulatorul rămâne pornit în interfață și Virtual Stick
  trebuie reactivat. Apăsarea lungă RTH (beep confirmat) a scăzut toate valorile `X/Y/Z/Yaw`,
  fără mesaj, iar la joystick simulatorul s-a mișcat în continuare fără reactivare. Virtual Stick
  la 10 Hz (timer 100 ms, contor): 470 trimiteri, avg 100,1 ms (10,0 Hz), min 99,3 / max 104,4 ms.
  La retestarea pozei apăruse eroarea `camera is busy or the command is not supported`; rezolvată
  prin `setFlatMode(PHOTO_SINGLE)` când `camera.isFlatCameraModeSupported()` (patch în sample),
  după care `Shoot Single Photo` afișează `Success` în sub 1 s (2–3 încercări). De confirmat
  explicit fișierul pe SD.
- **D03 — verificare DroneAPI (2026-12-26):** repo-ul `PopRazvan-cell/DroneAPI` este la
  `64611a4` (OpenAPI v0.0.1), iar API-ul care rulează pe `:7100` răspunde `ok` la
  `/api/v1/healthz`; `openapi.json` are 18 căi, dar **nu** conține rutele `missions` /
  `mission-runs` din `api-changes.md` §2. În DroneAPI, pașii 06–13 și 14 (planificatorul de
  misiuni) sunt încă neîncepuți (`STATUS.md` al lor are pasul 06 ca următor). Pentru D03 se poate
  lucra cu `MockWebServer` / stub-uri pentru `/missions`, urmând ca integrarea reală cu
  `GET /missions?status=ready` să se facă după extinderea DroneAPI și regenerarea `openapi.json`.
- **Mediu:** proiectul de pe server este în `/opt/DroneApp`; Android SDK este în `/opt/android-sdk`
  (Platform 33 și 34, Build Tools 30.0.2 și 34.0.0); JDK 11 și 17 sunt instalate în
  `/usr/lib/jvm`. Build-ul aplicației folosește JDK 17.
