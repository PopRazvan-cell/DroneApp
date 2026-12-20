# D07: Executorul de misiune

| | |
|---|---|
| **Scop** | Inima aplicației: execută planul punct cu punct prin Virtual Stick, face pozele și gestionează bateriile |
| **Fază** | D1 |
| **Depinde de** | D05, D06 |
| **Model AI** | Implementare: **mare** · Review: **mare** (obligatoriu, cu alt model) |
| **Durată** | 5–7 zile |

## Ce se construiește (`core:mission`)

1. **Mașina de stări** (explicită, cu tranziții testate):
   ```
   IDLE → PREFLIGHT → READY (pilotul confirmă) → TAKEOFF → CLIMB → GOTO_POINT(i) → CAPTURE(i)
        → … → GOTO_POINT(next) … → RTH → LANDING → DONE
   Oricând: PAUSED ⇄ (reluare) · ABORTED · BATTERY_SWAP (RTH + punct de reluare salvat)
   ```
2. **Controlul de poziție** la 10 Hz:
   - eroarea de poziție (m, local) → comandă de viteză cu un regulator PI, plafonată la `speed_ms`;
   - încetinire lină la apropierea de punct;
   - punct „atins” sub o toleranță (ex. 1,5 m) și viteză sub 0,5 m/s, în modul `hover`;
   - altitudinea ținută la `altitude_m` (relativ la decolare);
   - heading fix pe direcția liniei, ca pozele să aibă aceeași orientare.
3. **Captura:**
   - `hover`: oprire → stabilizare 1 s → `shootPhoto` → confirmare → următorul punct;
   - `fly_through` (opțional): poză când drona trece la < 2 m de punct, la viteză mică;
   - o poză eșuată se reîncearcă de 2 ori, apoi punctul se marchează ratat și zborul continuă.
4. **Baterii:** la sfârșitul unui `battery_split` sau sub `min_battery_pct_to_continue` → salvarea punctului de reluare → RTH. După schimbarea bateriei, misiunea se reia de la acel punct.
5. **Jurnal:** fiecare tranziție și fiecare poză devin `RunEvent` în outbox (D04).
6. **Reluarea după un crash al aplicației:** starea curentă e salvată în Room. La repornire, aplicația propune „Reia de la punctul N” sau „Încheie”.

## Criterii de acceptanță (pe simulator)

- [ ] Misiune de 200 de puncte, fără vânt: toate pozele făcute, fiecare la < 1,5 m de punctul planificat.
- [ ] Vânt constant 6 m/s + rafale: toate pozele la < 2,5 m; nicio ieșire din geofence.
- [ ] Zgomot GPS ± 1,5 m: nicio oscilație (viteza nu schimbă sensul de mai mult de 2 ori pe punct).
- [ ] Poză refuzată de 3 ori → punct marcat ratat, zborul continuă, evenimentul e în jurnal.
- [ ] Split de baterie: RTH la punctul corect; reluarea face exact punctele rămase, fără dubluri.
- [ ] Crash simulat al aplicației la mijloc → reluarea de la ultimul punct confirmat.
- [ ] Teste de proprietate (zboruri aleatoare cu seed): mașina de stări nu ajunge niciodată într-o stare nevalidă.

## Prompt de start

```
Ești inginer de control pentru drone. Implementezi pasul D07 din docs/dev-plan/d07-mission-executor.md
respectând docs/dev-plan/00-contracts.md. Executorul folosește numai DroneController (fără DJI) și se testează
pe SimulatedDroneController cu ceas controlabil. Propune întâi mașina de stări completă (stări, evenimente,
tranziții) și regulatorul de poziție; aștept confirmarea înainte de cod.
```

## Capcane

- Comenzile Virtual Stick trebuie trimise **continuu** (10 Hz). Dacă bucla se blochează, drona se oprește sau intră în failsafe. Bucla rulează pe un dispecer dedicat, nu pe thread-ul UI.
- Mini 2 are rolling shutter: în `fly_through`, viteza mare face poze deformate. De aceea `hover` e implicit.
