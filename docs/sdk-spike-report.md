# Raport D01 — verificarea DJI Mobile SDK v4 pe hardware real

**Data:** 2026-12-26 (actualizat 2026-12-27)
**Decizie:** **GO asumat de proprietarul produsului**
**Natura deciziei:** o parte din teste au fost rulate pe hardware real; testele de Virtual Stick și măsurătorile detaliate de mai jos sunt **asumate ca fiind îndeplinite** și rămân riscuri de validat în D10/D12. Acest raport nu declară că ele au fost măsurate. Pe 2026-12-27 au fost reluate testele cu elicele demontate; rezultatele parțiale sunt în secțiunea dedicată.

## Versiuni și configurație

| Element | Valoare |
|---|---|
| SDK | DJI Mobile SDK v4.18 |
| Sample oficial | `dji-sdk/Mobile-SDK-Android`, tag `v4.18`, commit `37afa622a1e95f179e2d5431f0afe4203ee5ca88` |
| Build sample | Gradle 6.7.1, AGP 4.2.2, Kotlin 1.5.10, JDK 11 |
| Android sample | `compileSdk 33`, `targetSdk 34`, `minSdk 23`; `com.dji:dji-sdk:4.18` + `compileOnly com.dji:dji-sdk-provided:4.18` |
| Aplicație | package `ro.agridrone.droneapp` |
| Aeronavă | DJI Mini 2, firmware aeronavă `01.07.0200` |
| Telecomandă | DJI RC-N1 |
| Telefon testat | Samsung Galaxy A53, Android 16 |

## Modificări față de sample-ul oficial

- `applicationId` citit din `local.properties` (`DJI_PACKAGE_NAME=ro.agridrone.droneapp`), cu `manifestPlaceholders` pentru cheie.
- `com.dji.sdk.API_KEY` injectat din `DJI_APP_KEY` (cheia nu este inclusă în acest raport și nu este comisă în git).
- SDK Android instalat separat pe server (`/opt/android-sdk`), Build Tools și Platform 33 pentru build-ul sample-ului.

## Rezultate confirmate pe hardware / build

| Verificare | Rezultat |
|---|---|
| Build sample oficial cu cheia proprie | Reușit |
| Înregistrarea aplicației la DJI (`Register App`) | Reușită — `SDK Registered Successfully.` |
| Detectare produs | DJI Mini 2 detectat, buton `Open` activ |
| Baterie | 75%, 8151 mV, -573 mA; valorile se actualizează |
| Locație / altitudine (`AIRCRAFT_LOCATION`) | Funcțional în sample |
| Flux video FPV | Funcțional în sample |
| Poză din aplicație pe cardul SD | Funcțională după patch: `Camera → Shoot Single Photo` afișează `Success` folosind `setFlatMode(PHOTO_SINGLE)` când camera suportă flat mode (Mini 2); confirmare **sub 1 s** (aprox., 2–3 încercări); prezența fișierului pe SD de confirmat |

## Teste suplimentare măsurate — 2026-12-27 (elice demontate)

- Simulatorul DJI a fost pornit din sample, Virtual Stick a fost activat, iar joystick-urile
  din aplicație au mișcat drona simulată.
- **Flight Pause (`Flight Pause/RTH` apăsat scurt, o dată)** în timp ce simulatorul se mișca:
  - mișcarea simulată se oprește **după un scurt timp** (frânare/hover);
  - **nu** apare niciun mesaj în aplicație;
  - la o nouă mișcare a joystick-urilor, simulatorul se mișcă din nou, **fără a fi nevoie de
    reactivarea Virtual Stick**.
- Concluzie: Flight Pause oprește temporar mișcarea, dar **nu dezactivează persistent Virtual
  Stick** în simulator. Regula de siguranță „orice intervenție a pilotului oprește Virtual Stick
  imediat” nu poate fi considerată validată pe baza acestui rezultat; aplicația nu trebuie să
  presupună că Pause RC dezactivează Virtual Stick.
- **Pierderea legăturii RC** (cu simulatorul pornit și Virtual Stick activ, RC-N1 oprit):
  - aplicația pierde produsul (deconectare);
  - simulatorul **nu se oprește**;
  - Virtual Stick **se dezactivează**.
  Rezultatul după reconectarea RC-N1 (dacă produsul revine automat și dacă e nevoie de
  reactivarea Virtual Stick) nu a fost încă înregistrat.
- **Apăsare lungă Flight Pause/RTH** (cu simulatorul pornit și Virtual Stick activ):
  - beep-ul RC-N1: **da** — comanda a fost recunoscută;
  - `X/Y/Z/Yaw` **toate scad**; nu s-a stabilit dacă simulatorul revenea spre punctul de pornire
    sau cobora;
  - niciun mesaj în aplicație;
  - după a doua apăsare pentru anulare și mișcarea joystick-urilor, simulatorul se mișcă în
    continuare, fără reactivarea Virtual Stick.
- **După pierderea legăturii RC și repornirea RC-N1**:
  - produsul **nu** s-a reconectat automat;
  - simulatorul a rămas pornit în interfață;
  - Virtual Stick a trebuit reactivat cu `Enable Virtual Stick`.
- **Virtual Stick la 10 Hz** (sample modificat: timer 100 ms + contor de intervale):
  - **470 trimiteri**, interval mediu **100,1 ms (10,0 Hz)**;
  - minim **99,3 ms**, maxim **104,4 ms** (variație totală ~5,1 ms față de medie);
  - nu au fost raportate mesaje de eroare; mișcarea simulată a continuat să răspundă la joystick.
- **Poză din aplicație după patch:** `Shoot Single Photo` afișează `Success` în **sub 1 s**
  (valoare aproximativă, 2–3 încercări). Prezența fișierului pe cardul SD rămâne de confirmat
  explicit.
- Concluzie parțială: la pierderea legăturii, Virtual Stick se oprește (în linie cu regula de
  siguranță), dar reconectarea necesită intervenție manuală, iar simulatorul rămâne activ în
  interfață. Atât Flight Pause (scurt) cât și RTH (lung, confirmat cu beep) **nu dezactivează
  persistent Virtual Stick** în simulator. Aplicația nu trebuie să se bazeze pe simulator ca
  indicație de siguranță și trebuie să detecteze intervenția pilotului și să oprească explicit
  trimiterea comenzilor.

## Teste asumat / nevalidate

Următoarele puncte din D01 nu au fost măsurate explicit și sunt asumate de proprietarul produsului:

- numărul de sateliți și altitudinea relativă afișate explicit;
- comportamentul real pe aeronavă (D12): dacă Pause/RTH oprește Virtual Stick pe hardware, nu
  doar în simulator;
- limita de altitudine și distanța maximă: citire/setare din SDK;
- latența primului cadru FPV;
- prezența fișierului foto pe cardul SD (confirmare explicită);
- comportamentul complet pe Android 16 / eventuale pagini de 16 KB.

## Probleme deschise

- **Poză din aplicație — rezolvat (2026-12-27):** eroarea
  `camera is busy or the command is not supported` apărea și cu simulatorul oprit, după
  repornire, la prima poză, deși cardul SD funcționa în DJI Fly. Sample-ul folosea
  `setMode(SHOOT_PHOTO)` pentru Mini 2, iar callback-ul afișa textul fără să verifice eroarea.
  Patch-ul folosește `camera.isFlatCameraModeSupported()` și `setFlatMode(PHOTO_SINGLE)` pentru
  Mini 2; după patch, `Shoot Single Photo` afișează `Success`. De confirmat prezența fișierului pe
  cardul SD și durata până la confirmare.

## Riscuri și condiții

- DJI a anunțat că MSDK v4 nu mai primește actualizări și nu este adaptat pentru Android 15 sau pagini de 16 KB ([issue #1352](https://github.com/dji-sdk/Mobile-SDK-Android/issues/1352)).
- Riscul principal rămas este comportamentul Virtual Stick și al regulilor de siguranță pe Mini 2. Acestea trebuie validate obligatoriu în D10 (simulator, fără elice) și D12 (teren) înainte de orice zbor real.
- **Risc deschis după testele din 2026-12-27:** nici Flight Pause (apăsare scurtă), nici RTH
  (apăsare lungă confirmată cu beep) nu dezactivează persistent Virtual Stick în simulator;
  mișcarea reîncepe la joystick fără reactivare. La pierderea legăturii RC, Virtual Stick se
  dezactivează, dar produsul nu se reconectează automat, simulatorul rămâne pornit în interfață
  și Virtual Stick trebuie reactivat. Arhitectura de siguranță nu poate presupune că Pause sau
  RTH RC oprește Virtual Stick; trebuie proiectată detectarea intervenției pilotului și oprirea
  explicită, iar comportamentul real se validează în D10/D12.
- Până la validare, nicio testare cu Virtual Stick nu se face cu elice montate.

## Decizie

**GO asumat** — se continuă cu D02. Dacă în D10/D12 apar probleme la Virtual Stick sau la siguranță, se aplică alternativa din `docs/dev-plan/d01-sdk-spike.md` (Litchi/Dronelink) sau se revizuiește decizia.
