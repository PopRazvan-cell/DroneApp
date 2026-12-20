# D06: Interfața `DroneController` și simulatorul

| | |
|---|---|
| **Scop** | O dronă simulată în Kotlin pur, pe care se dezvoltă și se testează tot zborul automat fără hardware |
| **Fază** | D1 |
| **Depinde de** | D02 |
| **Model AI** | Implementare: **mare** · Review: **mare** |
| **Durată** | 3 zile |

## Ce se construiește

1. **`drone:api`:** interfața `DroneController` din contracte §5 și tipurile `Telemetry`, `VelocityCommand`, `DroneEvent`, `PhotoInfo`.
2. **`drone:sim` — `SimulatedDroneController`:**
   - poziție în metri local (ENU) față de punctul de decolare, convertită în lon/lat la ieșire;
   - dinamică simplă: viteza urmează comanda cu o constantă de timp (~0,5 s), accelerație și viteză maximă limitate (ca Mini 2: ~10 m/s orizontal în mod normal);
   - baterie care scade cu timpul și cu viteza; RTH automat sub un prag configurabil;
   - `shootPhoto` cu latență configurabilă și interval minim de 2 s;
   - **injectare de defecte:** vânt constant și rafale, zgomot GPS, pierderea semnalului, baterie care cade brusc, intervenția pilotului, refuzul unei poze;
   - **ceas controlabil** (`TestClock`): testele rulează un zbor de 30 de minute în câteva secunde.
3. **Înregistrare:** traseul simulat se poate exporta ca GeoJSON, ca să fie văzut pe hartă în teste sau în aplicație.
4. **În aplicație:** un comutator „Dronă simulată” (numai în build-ul debug), ca tot UI-ul să poată fi folosit fără dronă.

## Criterii de acceptanță

- [ ] Test: comandă de 5 m/s spre nord timp de 10 s → deplasare 50 ± 3 m spre nord.
- [ ] Test: interval între poze < 2 s → a doua poză e refuzată cu eroare.
- [ ] Test: bateria simulată ajunge la prag → evenimentul `LowBattery` e emis.
- [ ] Test: un zbor de 30 min simulat rulează în < 5 s pe JVM.
- [ ] Defectele se pot combina și se pot reproduce cu un seed fix.

## Prompt de start

```
Ești inginer de software pentru drone. Implementezi pasul D06 din docs/dev-plan/d06-drone-sim.md.
Simulatorul e Kotlin pur, determinist cu seed și ceas controlabil. Nu e un simulator de fizică exact:
trebuie doar să fie suficient de realist ca executorul să fie testat pe vânt, zgomot GPS și defecte.
```

## Capcane

- Conversia lon/lat ↔ metri: pe distanțe de câteva sute de metri, o proiecție locală (equirectangular) e suficientă. Nu e nevoie de UTM în telefon.
