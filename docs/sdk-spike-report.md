# Raport D01 — verificarea DJI Mobile SDK v4 pe hardware real

**Data:** 2026-12-26
**Decizie:** **GO asumat de proprietarul produsului**
**Natura deciziei:** o parte din teste au fost rulate pe hardware real; testele de Virtual Stick și măsurătorile detaliate de mai jos sunt **asumate ca fiind îndeplinite** și rămân riscuri de validat în D10/D12. Acest raport nu declară că ele au fost măsurate.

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
| Poză din aplicație pe cardul SD | Funcțională în sample |

## Teste asumate / nevalidate

Următoarele puncte din D01 nu au fost măsurate explicit și sunt asumate de proprietarul produsului:

- numărul de sateliți și altitudinea relativă afișate explicit;
- pornirea simulatorului DJI din aplicație;
- Virtual Stick în simulator, stabilitatea trimiterii la 10 Hz;
- comportamentul la Pause/RTH de pe RC-N1 în timpul Virtual Stick;
- comportamentul Virtual Stick la pierderea legăturii RC;
- limita de altitudine și distanța maximă: citire/setare din SDK;
- durata exactă până la confirmarea `shootPhoto` și latența primului cadru FPV;
- comportamentul complet pe Android 16 / eventuale pagini de 16 KB.

## Riscuri și condiții

- DJI a anunțat că MSDK v4 nu mai primește actualizări și nu este adaptat pentru Android 15 sau pagini de 16 KB ([issue #1352](https://github.com/dji-sdk/Mobile-SDK-Android/issues/1352)).
- Riscul principal rămas este comportamentul Virtual Stick și al regulilor de siguranță pe Mini 2. Acestea trebuie validate obligatoriu în D10 (simulator, fără elice) și D12 (teren) înainte de orice zbor real.
- Până la validare, nicio testare cu Virtual Stick nu se face cu elice montate.

## Decizie

**GO asumat** — se continuă cu D02. Dacă în D10/D12 apar probleme la Virtual Stick sau la siguranță, se aplică alternativa din `docs/dev-plan/d01-sdk-spike.md` (Litchi/Dronelink) sau se revizuiește decizia.
