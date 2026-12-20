# D10: Virtual Stick, decolare, RTH și camera pe drona reală

| | |
|---|---|
| **Scop** | `DjiMini2Controller` complet: executorul din D07 poate zbura drona reală |
| **Fază** | D2 |
| **Depinde de** | D07, D08, D09 |
| **Model AI** | Implementare: **mare** · Review: **mare** (obligatoriu) |
| **Durată** | 4–5 zile |

## Ce se construiește (`drone:dji`)

1. **Decolare, aterizare, RTH** prin `FlightController`.
2. **Virtual Stick:**
   - activare / dezactivare, cu modurile de control setate explicit (viteză în sistemul NED, yaw ca unghi sau viteză, altitudine ca poziție);
   - `sendVelocity` la 10 Hz, cu limitarea valorilor la intervalul permis de SDK;
   - dezactivare automată la orice eveniment de siguranță.
3. **Gimbal:** pitch -90° înainte de prima poză, verificat prin telemetria gimbal-ului.
4. **Camera:** mod foto, format JPEG (sau JPEG+DNG, din setări), `shootPhoto` cu confirmarea și numele fișierului de pe card.
5. **Testare în simulatorul DJI** (dronă conectată, **fără elice**): același set de misiuni ca în D07, rulat prin `DjiMini2Controller`.

## Criterii de acceptanță

- [ ] În simulatorul DJI: o misiune de 50 de puncte se execută complet; pozele se fac (verificate pe card).
- [ ] În simulatorul DJI: Pauză, RTH și Abort din aplicație funcționează; butonul de pe RC-N1 oprește Virtual Stick.
- [ ] Bucla de 10 Hz e stabilă (jitter măsurat < 30 ms, notat în raport).
- [ ] Niciun test cu elice montate în acest pas.

## Prompt de start

```
Implementezi pasul D10 din docs/dev-plan/d10-dji-virtual-stick.md. DjiMini2Controller implementează exact interfața
DroneController; executorul și siguranța nu se modifică. Testarea se face numai în simulatorul DJI, fără elice.
```

## Capcane

- Sistemul de coordonate al Virtual Stick (corp vs. NED) și semnul axelor sunt sursa clasică de accidente. Testează fiecare axă separat în simulator înainte de o misiune întreagă.
