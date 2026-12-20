# DroneApp — plan de implementare pe faze

Fiecare fază se termină cu un **gate**: Definition of Done + teste care trebuie să treacă. O fază e gata numai când `./gradlew gateDN` trece în CI și verificările manuale sunt bifate în ultimul PR al fazei.

- Pașii detaliați (ce se construiește, prompturi, capcane): [dev-plan/00-README.md](dev-plan/00-README.md)
- Contracte: [dev-plan/00-contracts.md](dev-plan/00-contracts.md)

## Fazele

| Fază | Ce | Pași | Săpt. | Demo la final |
|---|---|---|---|---|
| **D0** | Fezabilitate + schelet | D01, D02 | 1 | Sample DJI pe drona voastră; APK gol din CI |
| **D1** | Tot zborul, fără dronă | D03–D08 | 2–4 | O misiune reală, descărcată de la DroneAPI, zburată complet pe simulator, cu defecte injectate |
| **D2** | Drona reală | D09–D12 | 5–8 | Parcelă de 10–15 ha zburată automat cu 2 baterii; ortomozaic reușit în DroneAPI |
| **D3** | Rezultatele înapoi în sistem | D13, D14 | 7–9 | Web-ul arată zborul și progresul; pozele ajung la zborul corect |
| **D4** | Release | D15 | 10 | APK semnat instalat de pilot după manual |

```
D0 ─► D1 ─► D2 ─► D4
         └──► D3 (în paralel cu D2)
```

## Reguli

- **D0 e un gate de tip go / no-go.** Dacă D01 iese no-go, nu se începe D1 (alternativele sunt în [d01-sdk-spike.md](dev-plan/d01-sdk-spike.md)).
- **Nicio fază D2 nu începe până nu trece D1 complet pe simulator.** Codul de zbor se dovedește întâi fără risc.
- Gate-urile rămân în CI permanent.
- Pragurile de siguranță se pot schimba doar mai strict, printr-un PR cu review de model mare.

## Definition of Done comun (fiecare fază)

- [ ] Respectă [00-contracts.md](dev-plan/00-contracts.md); numai `drone:dji` importă DJI.
- [ ] `./gradlew ktlintCheck detekt test` trece; APK-ul debug se construiește.
- [ ] Orice cod nou în `core:mission` (executor, siguranță) are teste pe simulator, inclusiv scenarii de defect.
- [ ] Fără secrete în git (cheia DJI, keystore).
- [ ] Pull request cu review de un model egal sau mai mare; D07, D08 și D10 cu review de alt model.
- [ ] Gate-ul fazei și cele anterioare trec în CI.

---

## D0 — Fezabilitate și schelet

**Pași:** D01, D02.

**Definition of Done**
- [ ] `docs/sdk-spike-report.md` cu decizia **go**, versiunile exacte și comportamentele măsurate.
- [ ] Proiectul multi-modul compilează; APK debug în CI.

**Teste de gate — `./gradlew gateD0`**

| Test | Trece dacă |
|---|---|
| Build + ktlint + detekt | Fără erori |
| `ModuleBoundaryTest` | Numai `drone:dji` importă `dji.*` |
| `gitleaks` (CI) | Nicio cheie în repo |
| Manual (din raport) | Sample-ul DJI: înregistrare, telemetrie, video, poză, Virtual Stick în simulator |

---

## D1 — Tot zborul, fără dronă

**Pași:** D03, D04, D05, D06, D07, D08.

**Definition of Done**
- [ ] O misiune descărcată (de la DroneAPI sau din `MockWebServer`) se zboară complet pe simulator, din UI-ul debug.
- [ ] Toate regulile de siguranță din contracte §9 au teste cu defect injectat.
- [ ] Jurnalul zborului ajunge în outbox și se sincronizează fără duplicate.

**Teste de gate — `./gradlew gateD1`**

| Test | Trece dacă |
|---|---|
| `ApiClientTest` (MockWebServer) | Header de autorizare; problem+json → `ApiError` |
| `OutboxSyncTest` | Server căzut → nimic pierdut; revenit → trimis o dată; 5.000 de evenimente fără duplicate |
| `MissionValidationTest` | Respinge `format_version` necunoscut, hash greșit, punct în afara geofence-ului |
| `SimulatorTest` | 5 m/s × 10 s → 50 ± 3 m; interval poze < 2 s refuzat; zbor de 30 min rulat în < 5 s |
| `ExecutorNominalTest` | 200 de puncte: toate pozele la < 1,5 m |
| `ExecutorWindTest` | Vânt 6 m/s + rafale: poze la < 2,5 m, nicio ieșire din geofence |
| `ExecutorGpsNoiseTest` | Zgomot ± 1,5 m: fără oscilații |
| `BatterySplitResumeTest` | RTH la punctul corect; reluarea fără puncte lipsă sau dublate |
| `CrashRecoveryTest` | Reluarea de la ultimul punct confirmat |
| `ExecutorPropertyTest` | Zboruri aleatoare: mașina de stări nu ajunge în stări nevalide |
| `SafetyChecklistTest` | Fiecare punct din checklist picat blochează decolarea |
| `SafetyGeofenceTest` | Pauză în < 200 ms de la depășire, apoi RTH |
| `SafetySignalLossTest` | Virtual Stick oprit în < 200 ms |
| `SafetyTelemetryStaleTest` | Telemetrie oprită 2 s → hover, apoi RTH |
| `SafetyNotDisableableTest` | Nu există setare care oprește monitorul |

---

## D2 — Drona reală

**Pași:** D09, D10, D11, D12.

**Definition of Done**
- [ ] `DjiMini2Controller` implementează complet `DroneController`; executorul și siguranța nu au fost modificate pentru DJI.
- [ ] Testele pe teren T1–T6 trecute și documentate în `docs/field-tests/`.
- [ ] Pozele din T5 și T6 produc ortomozaic în DroneAPI, cu acoperire completă.

**Teste de gate — `./gradlew gateD2`** (automate) + raportul de teren (manual)

| Test | Trece dacă |
|---|---|
| `DjiTelemetryMappingTest` (MockK) | Valorile DJI se mapează corect pe `Telemetry` |
| `FlightScreenTest` (Compose) | Start inactiv cu checklist roșu; Abort cere glisare; butoanele răspund în < 200 ms pe simulator |
| Simulatorul DJI (manual, fără elice) | Misiune de 50 de puncte completă; Pauză / RTH / Abort și butonul RC-N1 funcționează; jitter < 30 ms |
| Teren T1–T6 (manual) | Conform tabelului din [d12-field-tests.md](dev-plan/d12-field-tests.md) |

---

## D3 — Rezultatele înapoi în sistem

**Pași:** D13, D14 (opțional).

**Definition of Done**
- [ ] Endpoint-urile din [api-changes.md](dev-plan/api-changes.md) există în DroneAPI și sunt folosite.
- [ ] Web-ul arată zborurile și progresul unei misiuni.
- [ ] D14 făcut sau decizia „rămâne cardul SD” documentată (cu viteza măsurată).

**Teste de gate — `./gradlew gateD3`**

| Test | Trece dacă |
|---|---|
| `RunReportingIntegrationTest` (contra DroneAPI local) | Zborul simulat apare la `GET /missions/{id}/runs` cu pozele și starea corecte |
| `PartialRunTest` | Zbor parțial → `partially_flown`; reluarea de la punctul corect |
| `FlightLogExportTest` | GeoJSON valid, suprapus peste plan |
| `MediaUploadResumeTest` (dacă D14) | Upload întrerupt se reia; fără duplicate în DroneAPI |

---

## D4 — Release

**Pași:** D15.

**Definition of Done**
- [ ] APK semnat din CI la tag; keystore cu backup offline.
- [ ] Manualul pilotului urmat de cineva care nu a scris aplicația.
- [ ] Build-ul de release fără simulator, fără diagnostic, fără HTTP necriptat.

**Teste de gate — `./gradlew gateD4`**

| Test | Trece dacă |
|---|---|
| `ReleaseBuildContentTest` | APK-ul de release nu conține `drone:sim` și ecranul de diagnostic |
| `UpgradeKeepsDataTest` | Instalarea peste versiunea anterioară păstrează misiunile și jurnalele |
| Toate gate-urile anterioare | `gateD0` … `gateD3` trec |
