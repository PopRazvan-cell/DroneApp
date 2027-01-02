# Starea implementării

**Ultima actualizare:** 2027-01-01
**Pas curent:** **D11 — implementat; urmează testarea completă în simulator și apoi D12**

Se bifează un pas numai după ce criteriile lui de acceptanță sunt îndeplinite. După fiecare pas:
commit + push, apoi actualizarea acestui fișier.

## Faze

| Fază | Nume | Pași | Stare |
|---|---|---|---|
| D0 | Fezabilitate + schelet | D01–D02 | ✅ Completat |
| D1 | Tot zborul, fără dronă | D03–D08 | ✅ Completat |
| D2 | Drona reală | D09–D12 | ⏳ În lucru |
| D3 | Rezultatele înapoi în sistem | D13–D14 | ☐ |
| D4 | Release | D15 | ☐ |

## Pași

| Pas | Componentă | Stare |
|---|---|---|
| D01 | [Verificarea SDK-ului (go / no-go)](d01-sdk-spike.md) | ✅ Completat (GO asumat — [raport](../sdk-spike-report.md)) |
| D02 | [Scheletul repo-ului și CI](d02-repo-skeleton.md) | ✅ Completat |
| D03 | [Clientul API și autentificarea](d03-api-client-auth.md) | ✅ Completat |
| D04 | [Stocarea offline și sincronizarea](d04-offline-storage-sync.md) | ✅ Completat |
| D05 | [Lista misiunilor și descărcarea](d05-mission-list-download.md) | ✅ Completat |
| D06 | [`DroneController` și simulatorul](d06-drone-sim.md) | ✅ Completat |
| D07 | [Executorul de misiune](d07-mission-executor.md) | ✅ Completat |
| D08 | [Stratul de siguranță](d08-safety.md) | ✅ Completat |
| D09 | [Conectarea DJI și telemetria](d09-dji-connection.md) | ✅ Completat (0.6.13; verificat pe hardware) |
| D10 | [Virtual Stick și camera pe drona reală](d10-dji-virtual-stick.md) | 🔧 Componente testate în simulator; misiunea de 50 puncte se validează în D11 |
| D11 | [Ecranul de zbor](d11-flight-ui.md) | 🔧 Implementat; testare manuală în simulator rămasă |
| D12 | [Testele pe teren](d12-field-tests.md) | ☐ |
| D13 | [Raportarea zborului](d13-run-reporting.md) | ☐ |
| D14 | [Transferul pozelor (opțional)](d14-media-transfer.md) | ☐ |
| D15 | [Release și distribuție](d15-release.md) | ☐ |

## Note

- **D09:** `drone:dji` conține `DjiSdkManager` (înregistrare SDK la pornire cu `registerApp`, callback-uri
  produs/componente/init/descărcare bază de date, mesaje clare pentru lipsă internet sau cheie
  greșită, conexiune produs și refuz al altor modele decât DJI Mini 2 cu mesaj explicit),
  `DjiMini2Controller` care implementează `DroneController` pentru conectare/telemetrie/evenimente
  (comenzile de zbor/cameră rămân stub-uri cu eroare clară până în D10) și expune `DjiRawDiagnostics`
  pentru ecranul de diagnostic. `DjiTelemetryMapper` mapează poziția/altitudinea relativă, vitezele
  NED, heading-ul, bateria (%/mV), timpul rămas din `GoHomeAssessment`, sateliții, Home și semnalul
  RC (0–5 → 0–100%); `DjiEventMapper` mapează RTH pornit, `LowBattery` (warning/serious/prag),
  `SignalLost`/`SignalRestored`, avertismente (altitudine/distanță/vânt/IMU/confirmare aterizare)
  și diagnosticele DJI în `Error`, cu deduplicare pe episod. `DjiFlightStateSource`/
  `DjiBatteryStateSource` sunt adaptoare subțiri testabile pe JVM cu MockK (clasele DJI din
  `dji-sdk-provided` nu pot fi încărcate pe JVM). `FpvView` este componentă Compose în `drone:dji`
  bazată pe `TextureView` + `DJICodecManager` + `VideoFeeder.primaryVideoFeed`, cu cleanup.
  Aplicația inițializează SDK-ul în `DroneApplication`, expune `DjiMini2Controller` prin Hilt și
  are în Setări (debug) butonul „Diagnostic DJI (debug)” cu ecranul de valori brute + `FpvView` +
  buton de conectare. 9 teste MockK noi în `drone:dji` (3 telemetrie, 6 evenimente); `gateD0`
  include acum și `:drone:dji:testDebugUnitTest`; total 61 teste automate, `gateD0` trece.
  Testul manual pe hardware (conectare, comparație cu DJI Fly, deconectare cablu < 2 s, FPV) rămâne
  de făcut. Prima variantă 0.6.0 închidea aplicația la pornire din cauza inițializării SDK DJI în
  `Application.onCreate`; în 0.6.1 pornirea SDK a fost mutată în ecranul „Diagnostic DJI (debug)”
  (buton „Pornește / reia SDK DJI”), iar `CrashLogger` salvează ultima excepție Java sau ultima
  operație întreruptă brusc (pentru diagnosticarea unui eventual crash nativ) și o afișează în
  ecranul de diagnostic și în Setări. În 0.6.2 ecranul „Diagnostic DJI” nu mai atinge nicio clasă
  DJI la deschidere: starea SDK/produs este într-un `DjiSdkState` pur Kotlin, `DjiMini2Controller`
  se creează abia la apăsarea butonului (prin `Provider`), iar `FpvView` se compune doar după
  apăsarea „Pornește video FPV”; marcatorii din `CrashLogger` acoperă pornirea SDK și pornirea FPV.
  Testul pe telefon a arătat cauza reală: `NoClassDefFoundError` pentru clasele DJI protejate —
  lipsea `com.cySdkyc.clx.Helper.install(this)` din `DroneApplication.attachBaseContext`, necesar
  pentru deșifrarea/încărcarea claselor SDK DJI 4.18. În 0.6.3 `Helper.install` este apelat în
  `attachBaseContext`, iar `DjiSdkManager.initialize(this)` a fost reactivat la pornire. Testul pe
  telefon a arătat apoi că produsul nu este detectat deși înregistrarea reușește: lipsea din
  `AndroidManifest.xml` intent-filter-ul `android.hardware.usb.action.USB_ACCESSORY_ATTACHED` și
  meta-data-ul `accessory_filter` pe `MainActivity` (necesare pentru permisiunea USB accessory și
  detecția RC-N1); în 0.6.4 au fost adăugate, plus `android:extractNativeLibs="true"`. Drona a fost
  detectată și acceptată; la apăsarea FPV a apărut `NoSuchMethodError` pentru semnătura Compose a
  `FpvView` deoarece modulul `drone:dji` nu avea activat plugin-ul Compose; în 0.6.5 am adăugat
  `buildFeatures { compose = true }` și `composeOptions` în `drone:dji`. În 0.6.6 `FpvView` folosește
  sursa explicită `UsbAccessoryService.VideoStreamSource.Camera` atât la `DJICodecManager`, cât și
  la `sendDataToDecoder`, ca în sample-ul oficial DJI 4.18. În 0.6.8 `FpvView` folosește exact
  abordarea sample-ului oficial (`SurfaceView` + `SurfaceHolder` + `DJICodecManager(..., Camera)`),
  iar ecranul de diagnostic afișează starea video: suprafață, listener, cadre primite și mărimea
  ultimului cadru. În 0.6.9 `FpvView` creează codec-ul abia după `surfaceChanged` cu dimensiuni
  valide, monitorul video nu mai declanșează recompoziții la fiecare cadru, iar `SurfaceView` este
  scos din zona derulabilă a ecranului de diagnostic. În 0.6.10 afișează și starea decoderului
  (`isDecoderOK`, rezoluția video) pentru diagnosticarea imaginii negre. În 0.6.11 `FpvView` revine
  la `TextureView` și folosește `DJICodecManager.VideoSource.CAMERA` la creare și la
  `sendDataToDecoder`. În 0.6.12 se aplică soluția din DJI Mobile-SDK-Android issue #1248:
  `setCodecName` cu decodorul software pe telefoanele Exynos (Samsung A53), plus buton de
  schimbare a decodorului în diagnostic. Pe hardware (Samsung A53 + Mini 2 `01.07.0200` + RC-N1)
  FPV pornește și afișează imaginea cu decodorul software, cu o mică întârziere vizuală acceptată;
  conectarea USB funcționează. Conectarea: `MainActivity` este `singleTop` și retransmite SDK-ului
  evenimentul USB, produsul este recitit când apar componentele, iar diagnosticul arată accesoriul
  USB și permisiunea. Deconectarea/reconectarea cablului funcționează pe hardware. În 0.6.13 se
  adaugă permisiunile Android `ACCESS_FINE_LOCATION`/`ACCESS_COARSE_LOCATION` (cerute la pornire și din
  ecranul de diagnostic), citirea poziției și prin Keyed Interface (`FlightControllerKey.AIRCRAFT_LOCATION`
  și `HOME_LOCATION`) ca fallback când starea clasică raportează `NaN`/`0,0`, validarea coordonatelor și
  diagnostic pentru ambele surse. Pe 0.6.13, după acordarea permisiunii de locație precisă, lat/lon
  și coordonatele Home se actualizează pe hardware (8–11 sateliți verificați în exterior); Home este
  stabilit automat de DJI la poziția avionului la pornire/takeoff, nu de aplicație. Deconectarea și
  reconectarea cablului USB funcționează. D09 este completat. În 0.6.7 URL-ul API și tokenul sunt
  hardcodate ca valori implicite (`https://api.agridrone.binarysquad.club`, `dev-token`) și se
  aplică automat la instalare/actualizare, fără completare manuală în Setări.
- **D10:** `DjiMini2Controller` implementează complet `DroneController` fără modificarea executorului sau
  a stratului de siguranță: decolare/aterizare/RTH prin `FlightController`, Virtual Stick cu moduri
  explicite `GROUND` + `VELOCITY` (pitch = est, roll = nord, yaw = viteză unghiulară, verticalThrottle =
  -down), trimitere automată la 10 Hz cu limitare la ±15 m/s orizontal (vector), ±4 m/s vertical și
  ±100°/s yaw, statistici de jitter în diagnostic și oprire automată la evenimente de siguranță,
  RTH/aterizare/semnal pierdut/baterie sau intervenția pilotului din RC-N1 (joystick sau butoanele
  Pause/RTH). `setGimbalPitch` folosește `Rotation` absolut și verifică unghiul prin telemetria
  gimbal-ului; `shootPhoto` pregătește modul foto (flat mode pe Mini 2, altfel SHOOT_PHOTO + SINGLE),
  setează formatul JPEG sau JPEG+DNG din Setări, așteaptă confirmarea camerei și numele fișierului de pe
  card prin `MediaFile.Callback`, apoi emite `PhotoTaken`. Camera, gimbal-ul și RC-ul sunt curățate la
  deconectare. În ecranul de diagnostic (debug) sunt butoane pentru simulatorul DJI, decolare/aterizare/
  RTH, activare/dezactivare Virtual Stick, pulsuri pe fiecare axă, gimbal -90°, foto și setare Home,
  plus afișarea jitter-ului. Testele unitare noi acoperă maparea axelor NED→DJI, limitările și
  evenimentul `Landed`; `gateD0` trece. Pe 0.7.0 toate testele de componente în simulatorul DJI,
  fără elice, au trecut: decolare/aterizare/RTH, Virtual Stick pe fiecare axă, jitter < 30 ms,
  gimbal -90°, foto cu confirmare, oprire Virtual Stick din RC-N1/Pause/RTH și pornire/oprire
  simulator. Rămâne validarea misiunii complete de 50 de puncte cu executorul, după legarea
  ecranului de zbor în D11.
- **D11:** ecranul de zbor este în `app/.../flight`: `FlightViewModel` leagă `MissionExecutor`, `MissionExecutorRunner`,
  `SafetyMonitor`, `PreflightChecker`, jurnalul Room și snapshot-urile existente; executorul și stratul de
  siguranță nu au fost modificate. Ecranul de pre-zbor afișează cele 9 verificări D08 cu ✅/❌ și cele trei
  confirmări ale pilotului; butonul „Pornește misiunea” este activ doar cu drona conectată și toate
  verificările verzi. Ecranul de zbor landscape (forțat, ecran treaz) are bară de sus cu stare/progres/alertă,
  FPV + hartă 50/50 comutabile pe panou mare, hartă MapLibre cu geofence, traseu, puncte făcute/ratate/rămase,
  dronă și Home, bară de telemetrie (baterie+minute, sateliți, semnal, altitudine, viteză, distanță Home) și
  butoane mari permanente Pauză/Reia, RTH și Abort cu glisare obligatorie. Alertele au banner + ton + vibrație;
  evenimentele DJI, directivele `SafetyMonitor` și erorile din jurnal sunt mapate pe alerte, iar intervenția
  pilotului din RC oprește Virtual Stick și pune misiunea în pauză. Schimbarea bateriei are panou dedicat și
  continuare după confirmare; ecranul final afișează rezultatul, pozele făcute/ratate, durata, bateriile și
  butoanele „Sincronizează acum” / „Reia misiunea”. În debug, „Dronă simulată” folosește `SimulatedDroneController`
  pornit în primul punct foto; în release simulatorul nu există. Teste Compose noi în `FlightUiTest` verifică
  butonul de start blocat când o verificare e roșie și Abort care necesită glisare, nu tap; testul de
  integrare `FlightViewModelIntegrationTest` rulează o misiune de 2 puncte cu `SimulatedDroneController` din
  preflight până la rezumat complet (2 poze) și trece. `gateD0` include acum și `:app:testDebugUnitTest` și
  trece. Testarea manuală completă în simulator (misiune 50 puncte, Pauză/RTH/Abort, timpi <200 ms,
  lizibilitate în soare) rămâne de făcut.
- **D08:** stratul de siguranță este separat în `core:mission/safety`: `PreflightChecker`
  (9 verificări: misiune validă, altitudine ≤ max_altitude ≤ 120 m, GPS ≥ 10 sateliți, Home
  înregistrat, baterie ≥ 90% la start sau ≥ pragul misiunii la reluare, geofence/100 m,
  confirmările pilotului pentru zonă liberă, VLOS și vânt) și `SafetyMonitor` independent, cu
  priorități: pilot Abort > pilot RTH > pilot Pause/override > pierdere semnal > telemetrie
  învechită (>1 s hover, >2 s RTH) > baterie sub prag (RTH + punct de reluare) > geofence cu
  buffer (pauză imediată, RTH după 10 s fără intervenție) > distanță peste limită (pauză) >
  altitudine peste limită (coborâre la limită). `SafetyConfig` poate doar înăspri pragurile și
  nu are opțiune de dezactivare; `PreflightConfig` validează limite dure. Executorul are hook
  opțional `preflightGate` (blochează `PREFLIGHT` cu `preflight_blocked`) și intrare prioritară
  `safetyBatterySwap`; monitorul expune `notifyPilotIntervention`/`notifyPilotResume`, iar
  jurnalul primește `geofence_breach`, `signal_lost`, `battery_swap_required`, erori de prag.
  `SimulatedDroneController` are acum `setTelemetryFrozen` pentru testul de telemetrie
  învechită. 16 teste noi: 7 în `PreflightCheckerTest` (fiecare check picat separat, mesaje,
  prag reluare, proximitate geofence, config nereglabilă, integrare cu executorul) și 9 în
  `SafetyMonitorTest` (pierdere semnal <200 ms + jurnal; geofence din vânt cu pauză <200 ms și
  RTH la 10 s; intervenția pilotului anulează RTH automat; telemetrie oprită 1 s/2 s; baterie
  50→20 cu RTH și snapshot de reluare; distanță; altitudine; pauză în timpul capturii fără poză
  următoare; imposibilitatea relaxării/dezactivării). Total 52 teste automate; `gateD0` trece.
  Aplicația urcă la 0.5.0.
- **D07:** executorul de misiune este în `core:mission/executor`, Kotlin pur, folosind numai
  `DroneController`: `MissionExecutor` cu stările `IDLE → PREFLIGHT → READY → TAKEOFF → CLIMB →
  GOTO_POINT → CAPTURE → … → RTH → LANDING → DONE/ABORTED`, plus `PAUSED`, `BATTERY_SWAP`,
  tranziții globale pentru pauză/RTH/abandon/baterie și tabel explicit de tranziții valide
  (`ExecutorStateMachine`). `PositionController`: conversie locală ENU, PI orizontal + damping
  pe viteza măsurată (`Kd = 1,4`) pentru rafale/zgomot, filtru exponențial al poziției (`α = 0,25`),
  profil de frânare la apropiere, PI vertical, heading fix pe leg și plafonare la `speed_ms`.
  Captura hover: sosire ≤1,5 m și viteză ≤0,5 m/s, stabilizare 1 s, 2 reîncercări, apoi punct
  ratat cu eveniment `error`/`photo_missed`; fly-through are fereastră 2 m / 1 m/s. Bateriile:
  sfârșit de split sau prag → RTH cu `battery_swap_required(resumePoint)`, după confirmare se
  reia prin `PREFLIGHT → READY → TAKEOFF → CLIMB` exact de la punctul rămas. `MissionExecutorRunner`
  rulează tick-ul la 10 Hz pe dispatcher dedicat și trimite `heartbeat` pentru continuitatea
  Virtual Stick în timpul operațiunilor suspendate. Jurnalul trece prin portul `MissionRunJournal`
  (adaptor `RunRepositoryMissionJournal`), snapshot-urile prin `ExecutorSnapshotStore` (adaptor
  Room `RoomExecutorSnapshotStore`, tabelă nouă `mission_run_snapshot`, DB v2 cu migrare 1→2).
  Reluarea după crash folosește `MissionExecutor.restore` și pornește de la primul punct
  neconfirmat. 8 teste noi în `core:mission` (200 puncte fără vânt toate pozele < 1,5 m; vânt
  6 m/s + rafale toate pozele < 2,5 m fără ieșire din geofence; zgomot GPS ±1,5 m cu ≤ 2 schimbări
  de sens pe punct; 3 refuzuri de poză → punct ratat și continuare; split baterie → RTH și reluare
  fără dubluri; crash la mijloc → reluare de la punctul 2; pauză/reluare; evenimente aleatoare cu
  tranziții valide) și 2 teste în `core:data` pentru snapshot + jurnal. Total 36 teste automate;
  `./gradlew gateD0` trece. Aplicația urcă la 0.4.0 (migrare Room v1→v2).
- **D06:** `drone:api` define `DroneController`, `Telemetry`, `VelocityCommand` (NED + yaw rate),
  `DroneInfo`, `PhotoInfo`, `DroneEvent` (PhotoTaken/PhotoRefused/LowBattery/SignalLost/
  SignalRestored/PilotOverride/ReturnToHomeStarted/Landed/Error), `DroneClock` și excepțiile
  aferente. `drone:sim` conține `SimulatedDroneController` în Kotlin pur, determinist cu seed:
  poziție ENU locală convertită equirectangular în lon/lat; dinamică de ordinul I cu constanta de
  timp 0,5 s, accelerație max 12 m/s², viteză orizontală max 10 m/s și verticală 4 m/s; baterie
  dependentă de timp și viteză, prag configurabil `LowBattery` + RTH automat; cameră cu latență
  configurabilă și interval minim 2 s; defecte injectabile constant/rafale de vânt, zgomot GPS,
  pierdere semnal, cădere bruscă de baterie, pilot override și refuz de poză; `TestClock` avansează
  timpul în pași de 100 ms, iar `advanceBy`/`exportTrackGeoJson` permit rularea și inspectarea
  zborului. 11 teste JVM în `drone:sim` (5 m/s nord 10 s → ~47,7 m; interval poze < 2 s refuzat;
  latență poză; refuz injectat; baterie → `LowBattery` + RTH; cădere bruscă baterie; pierdere semnal
  oprește Virtual Stick; pilot override; 30 min simulați în ~0,02 s; defecte combinate identice cu
  același seed; export GeoJSON LineString). În aplicație, în build-ul debug, Setări are comutatorul
  „Dronă simulată”, persistat local; versiunea aplicației urcă la 0.3.0. `./gradlew gateD0` trece
  (inclusiv `:drone:api` și `:drone:sim`).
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
- **D05:** validarea misiunii este cod Kotlin pur în `core:mission`: `MissionPlan`/modele,
  `MissionHash` (JSON canonic cu chei sortate, separatori fără spații, UTF-8; hash SHA-256 fără
  `sha256`, verificat pe un fixture real produs de DroneAPI cu hash
  `99a90ed134f175e59117b814b7f7421c8af637c51756eb0a451dca96c84dd9a4`) și `MissionValidator`
  (respinge `format_version` necunoscut cu mesajul „Actualizează aplicația”, hash greșit și puncte
  foto în afara geofence-ului; point-in-polygon cu suport pentru găuri). 4 teste JVM în
  `core:mission`. `DroneApiClient.downloadMissionJson` aduce JSON-ul brut de la
  `GET /missions/{id}?format=json`. `app`: ecranul Misiuni afișează misiunile `ready` de pe server
  și misiunile descărcate local (marcate „Disponibil offline”), cu nume, parcelă, durată, poze,
  baterii; descărcarea validează, salvează în Room și pornește descărcarea hărții offline.
  Previzualizarea folosește MapLibre 11.0.0 (`MissionDetailScreen`/`MissionMapView`) cu geofence,
  linii pe leg-uri, puncte foto și culori diferite pe baterii; `OfflineMapDownloader` salvează
  regiunea de tile-uri pentru stilul găzduit `https://agridrone.binarysquad.club/map_style.json` (raster Esri World Imagery), zoom 14–18,
  pe bounds-ul misiunii; regiunea este pornită explicit cu `setDownloadState(STATE_ACTIVE)` și
  oprită la finalizare, iar misiunile deja descărcate au buton „Descarcă harta offline” până
  când regiunea offline e gata.
  `DroneApiClientTest` are acum 5 teste (inclusiv descărcarea brută), total 11 în `core:data`.
  `./gradlew gateD0` trece. Test manual pe telefon (2026-12-30): descărcarea hărții offline
  se termină rapid, iar în modul avion misiunea se deschide și harta satelitară Esri cu
  geofence-ul, liniile și punctele foto este vizibilă. Stilul hărții este găzduit la
  `https://agridrone.binarysquad.club/map_style.json`, iar APK-ul publicat păstrează numele
  fix `droneapp.apk` (QR: `droneapp-qr.png?v=<versionName>`).
- **D04:** `core:data` a devenit modul Android (Room 2.6.1 + WorkManager 2.9.1); `core:model`
  și `core:mission` rămân JVM pure, iar testele din `core:data` rulează cu JUnit 4 + Robolectric
  (JUnit 5 rămâne pe modulele JVM). Baza Room `droneapp.db` (v1) are tabelele `mission`
  (JSON complet, `sha256`, `downloadedAt`, `flownSyncedAt` pentru retenție), `mission_run`
  (`localId`, `missionId`, `status`, `lastPointIndex`, `serverRunId`, `startedAt`, `finishedAt`,
  `finalSyncedAt`) și `run_event_outbox` (`id` autoincrement pentru ordine, `eventId` UUID v7
  unic, tip, timestamp, `pointIndex`, `filename`, `detailsJson`, `sentAt`). `RunRepository`
  expune `Flow` pentru misiuni, run-uri și outbox și oferă `saveMission`, `createRun`,
  `appendEvent`/`appendEvents`, `finishRun` și `purgeExpired` (90 de zile pentru misiunile
  zborate și evenimentele trimise). `RunSyncEngine` creează run-ul pe server dacă lipsește,
  trimite evenimentele în loturi de maximum 200, marchează `sentAt` doar după confirmare,
  trimite `PATCH` final (`completed`/`aborted`/`partial`) și setează `flownSyncedAt`.
  `RunSyncWorker` (CoroutineWorker) rulează sincronizarea, iar `SyncScheduler` enqueue-uiește
  muncă unică cu constrângerea `NetworkType.CONNECTED`; `DroneApplication` inițializează
  `SyncEnvironment` cu baza Room și credențialele din `SecureSettingsStore`. Clientul API are
  acum `startMissionRun`, `sendRunEvents` și `finishMissionRun`. Teste noi (10 în `core:data`):
  outbox în ordine + UUID v7, `appendEvents`/`finishRun`, retenție 90 zile, server căzut fără
  marcare + revenire cu trimitere unică, 5.000 de evenimente în 25 de loturi fără duplicate,
  repornire la mijlocul sincronizării cu retrimitere idempotentă (200 duplicate pe server,
  450 unice) și `PATCH` final. `gateD0` rulează acum și `:core:data:testDebugUnitTest` și trece.
- **D03:** contractul DroneAPI sincronizat din repo-ul local (commit `509a549`, OpenAPI 0.0.1,
  cu rutele `missions` / `mission-runs`) prin `scripts/api-sync.sh`; scriptul acceptă `API_DIR`,
  `API_SPEC`, `API_REF` sau căutare locală, folosește `openapi-generator-cli` 7.10.0 (Kotlin,
  `jvm-retrofit2`, `kotlinx_serialization`, coroutines) și normalizează determinist modelele
  generate (`@Contextual` eliminat, `Any` → `JsonElement`, UUID/date → `String`, BigDecimal →
  `Double`) pentru că generatorul 7.10 nu produce cod kotlinx.serialization valid pentru OpenAPI
  3.1. Clientul generat este în `core:data` (exclus de la ktlint/detekt), iar `DroneApiClient`
  expune `health()` și `readyMissions()` (status `ready`), trimite `Authorization: Bearer` prin
  schema generată `DevToken`, transformă răspunsurile non-2xx `problem+json` în
  `ApiError(status, title, detail)` și erorile de rețea în `NetworkError`. `app` are ecran de
  setări cu URL API și token `dev-token`, tokenul salvat în `EncryptedSharedPreferences`
  (`MasterKey` AES256_GCM), navigare Misiuni/Setări și ecranul Misiuni care apelează
  `/healthz` + `/missions?status=ready` și afișează starea serverului și misiunile. Cleartext HTTP
  este permis numai în debug (`src/debug/res/xml/network_security_config.xml`), iar release-ul
  are `cleartextTrafficPermitted=false`. Teste `MockWebServer`: header Authorization, parsare
  health, `/missions?status=ready` cu parametrii `limit`/`offset`, 404 problem+json → `ApiError`,
  eroare de rețea → `NetworkError` (4/4 trec). Verificat live pe API-ul local:
  `/api/v1/healthz` și `/api/v1/missions?status=ready` răspund 200 cu `Bearer dev-token`
  (listă ready goală). `./gradlew gateD0` trece. Verificat și din aplicația de pe telefon:
  cu URL `http://192.168.31.15:7100` și token `dev-token`, ecranul Misiuni afișează
  `Server: ok (v0.0.1)` și `Misiuni gata de zbor: 0`.
- **Mediu:** proiectul de pe server este în `/opt/DroneApp`; Android SDK este în `/opt/android-sdk`
  (Platform 33 și 34, Build Tools 30.0.2 și 34.0.0); JDK 11 și 17 sunt instalate în
  `/usr/lib/jvm`. Build-ul aplicației folosește JDK 17.
