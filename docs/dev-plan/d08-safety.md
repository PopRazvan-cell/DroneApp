# D08: Stratul de siguranță

| | |
|---|---|
| **Scop** | Regulile din contracte §9 sunt aplicate automat și testate pe fiecare defect posibil |
| **Fază** | D1 |
| **Depinde de** | D07 |
| **Model AI** | Implementare: **mare** · Review: **mare** (obligatoriu, cu alt model) |
| **Durată** | 3–4 zile |

## Ce se construiește (`core:mission/safety`)

1. **Checklist pre-zbor** (blochează decolarea până trece tot):
   - GPS: cel puțin 10 sateliți și punctul Home înregistrat;
   - baterie ≥ 90% la începutul misiunii (sau ≥ pragul pentru reluare);
   - drona în interiorul geofence-ului sau la < 100 m de el;
   - misiunea validă (D05) și cu `altitude_m` ≤ `max_altitude_m` ≤ 120;
   - confirmări bifate de pilot: zona liberă de oameni, vizibilitate directă (VLOS), vânt acceptabil.
2. **Monitorul în zbor** (rulează la fiecare tick, independent de executor):
   - ieșirea din geofence (cu buffer) → `PAUSED` imediat, apoi RTH după 10 s fără intervenție;
   - altitudine peste limită → coborâre la limită;
   - distanță față de Home peste `max_distance_m` → pauză;
   - baterie sub prag → `BATTERY_SWAP`;
   - pierderea semnalului → oprirea Virtual Stick; comportamentul nativ DJI (RTH) preia controlul;
   - telemetria nu mai vine de > 1 s → hover, apoi RTH.
3. **Intervenția pilotului:** butoanele Pauză / RTH / Abort din aplicație și butonul de pe RC-N1 (comportamentul exact, din D01) au prioritate față de orice altceva.
4. **Nicio setare nu dezactivează monitorul.** Pragurile pot fi doar mai stricte, nu mai permisive.

## Criterii de acceptanță (pe simulator, cu defecte injectate)

- [ ] Fiecare punct din checklist, picat pe rând, blochează decolarea cu mesajul corect.
- [ ] Vânt care împinge drona afară din geofence → pauză în < 200 ms de la depășire, apoi RTH.
- [ ] Pierderea semnalului → Virtual Stick oprit în < 200 ms; evenimentul `signal_lost` e în jurnal.
- [ ] Baterie care cade brusc de la 50% la 20% → RTH și punct de reluare salvat.
- [ ] Telemetrie oprită 2 s → hover, apoi RTH.
- [ ] Pilotul apasă Pauză în timpul unei capturi → pauză imediată, fără poza următoare.
- [ ] Un test verifică faptul că monitorul nu poate fi dezactivat (nu există setarea).

## Prompt de start

```
Ești inginer de siguranță pentru sisteme autonome. Implementezi pasul D08 din docs/dev-plan/d08-safety.md.
Monitorul de siguranță e separat de executor și are prioritate. Fiecare regulă are un test cu defect injectat
în SimulatedDroneController. Listează întâi toate regulile și ordinea lor de prioritate.
```

## Capcane

- Nu combina siguranța cu executorul în aceeași clasă: un bug în executor nu trebuie să poată bloca monitorul.
