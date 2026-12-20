# D09: Conectarea DJI și telemetria reală

| | |
|---|---|
| **Scop** | Aplicația vede drona reală: înregistrare SDK, conectare, telemetrie, video |
| **Fază** | D2 |
| **Depinde de** | D01 (go), D06 (interfața) |
| **Model AI** | Implementare: **mare** · Review: **mare** |
| **Durată** | 3–4 zile |

## Ce se construiește (`drone:dji`)

1. **Înregistrarea SDK** la pornire (cu cheia din `local.properties`), cu mesaje clare la eșec (fără internet la prima pornire, cheie greșită).
2. **Detectarea produsului:** conectat / deconectat; refuzul altor modele decât Mini 2, cu mesaj clar.
3. **Telemetria** mapată pe `Telemetry` din `drone:api`: poziție, altitudine relativă, viteze, heading, baterie (%, tensiune, timp estimat), sateliți, starea Home, puterea semnalului RC.
4. **Evenimentele** DJI mapate pe `DroneEvent` (baterie scăzută, pierderea semnalului, RTH pornit de dronă, mesaje de avertizare).
5. **Video FPV:** componenta Compose `FpvView` (prin `AndroidView`) cu decodorul video DJI.
6. **Ecran de diagnostic** (numai debug): toate valorile brute, pentru testele pe teren.

## Criterii de acceptanță

- [ ] Pe hardware: conectarea, telemetria și video funcționează; valorile corespund cu aplicația DJI Fly (comparație manuală, notată).
- [ ] Deconectarea cablului → stare „deconectat” în < 2 s, fără crash.
- [ ] Testele unitare ale maparii DJI → `Telemetry` (cu obiecte DJI simulate prin MockK).

## Prompt de start

```
Ești dezvoltator Android cu experiență în DJI MSDK v4. Implementezi pasul D09 din docs/dev-plan/d09-dji-connection.md.
Tot codul DJI stă în modulul drone:dji și expune numai tipurile din drone:api. Folosește comportamentele notate
în docs/sdk-spike-report.md (D01), nu presupuneri.
```

## Capcane

- Callback-urile DJI vin pe thread-uri proprii. Convertește-le în `Flow` și nu atinge UI-ul direct din ele.
