# D01: Verificarea SDK-ului pe hardware-ul real (go / no-go)

| | |
|---|---|
| **Scop** | Dovada că DJI MSDK v4 funcționează cu Mini 2, RC-N1 și telefonul vostru, **înainte** de a scrie aplicația |
| **Fază** | D0 |
| **Depinde de** | — |
| **Model AI** | Implementare: **mediu** · Analiza rezultatelor: **mare** |
| **Durată** | 2–4 zile |

> Pasul ăsta decide tot proiectul. Dacă iese „no-go”, restul planului nu se începe (vezi „Dacă iese no-go”).

## Ce se verifică

1. **Cont DJI Developer** și **cheie de aplicație MSDK v4** pentru pachetul `ro.agridrone.droneapp` (sau numele ales). Se verifică dacă DJI încă emite chei v4 pentru conturi noi.
2. **Ultima versiune MSDK v4** și pe ce versiuni de Android rulează (`minSdk`, `targetSdk`, probleme cunoscute pe Android 13/14).
3. **Sample-ul oficial DJI** (Android, v4), compilat cu cheia voastră, pe telefonul vostru conectat la RC-N1:
   - [ ] înregistrarea aplicației la DJI reușește;
   - [ ] produsul e detectat ca Mini 2;
   - [ ] telemetria vine: GPS, altitudine, baterie, număr de sateliți;
   - [ ] fluxul video FPV apare pe ecran;
   - [ ] o poză se face din aplicație și apare pe cardul SD.
4. **Virtual Stick în simulatorul DJI** (dronă conectată, **fără elice**):
   - [ ] simulatorul pornește din aplicație (`FlightController.getSimulator()`);
   - [ ] `enableVirtualStick` reușește; comenzile de viteză mișcă drona simulată;
   - [ ] butonul Pause/RTH de pe RC-N1 oprește Virtual Stick (notează exact ce se întâmplă);
   - [ ] frecvența de trimitere de 10 Hz e stabilă.
5. **Comportamente de notat** (intră în contracte):
   - cât durează `shootPhoto` până la confirmare;
   - ce se întâmplă cu Virtual Stick la pierderea legăturii RC;
   - dacă altitudinea maximă și distanța maximă se pot citi sau seta din SDK.

## Livrabil

`docs/sdk-spike-report.md`: versiunile exacte, telefonul testat, ce a mers și ce nu, capturi de ecran, valorile măsurate, decizia **go / no-go**. Versiunea MSDK se trece apoi în `00-contracts.md` §2.

## Dacă iese no-go

| Problemă | Alternativă |
|---|---|
| Nu se mai poate obține cheie v4 sau SDK-ul nu merge pe Android actual | Zboruri cu **Litchi** sau **Dronelink** (suportă Mini 2), folosind exportul KML / CSV din pasul 14 al DroneAPI. Fără aplicație proprie |
| Vreți aplicație proprie pe termen lung | O dronă suportată de MSDK v5 (lista modelelor se verifică pe site-ul DJI la momentul deciziei) |

## Prompt de start

```
Ești dezvoltator Android cu experiență în DJI Mobile SDK v4. Mă ajuți cu pasul D01 din docs/dev-plan/d01-sdk-spike.md.
Întâi: lista de pași concreți pentru a obține cheia de aplicație și a compila sample-ul oficial v4 pentru Mini 2.
Nu presupune nimic despre versiuni: spune-mi ce trebuie verificat în documentația DJI și unde.
```

## Capcane

- Testele cu Virtual Stick se fac **numai în simulator și fără elice** în acest pas.
- Unele telefoane cer setarea USB „Transfer fișiere / Android Auto” ca RC-N1 să fie văzută. Notează ce a mers.
