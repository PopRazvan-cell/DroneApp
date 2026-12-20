# D12: Testele pe teren

| | |
|---|---|
| **Scop** | Validarea în trepte, de la hover la misiunea completă, cu jurnal pentru fiecare test |
| **Fază** | D2 |
| **Depinde de** | D10, D11 |
| **Model AI** | Analiza jurnalelor și a problemelor: **mare** |
| **Durată** | 1–2 săptămâni (depinde de vreme) |

## Înainte de primul zbor

- Operator înregistrat la AACR și pilot cu cunoștințele pentru categoria deschisă (A1, Mini 2 < 250 g). Se verifică regulile actuale înainte de zbor.
- Zonă de test fără oameni, fără zone restricționate (se verifică harta zonelor geografice UAS).
- Checklist tipărit; un al doilea om ca observator.
- Firmware-ul dronei și al RC-N1 la versiunea testată în D01.

## Treptele (fiecare trebuie să treacă înainte de următoarea)

| # | Test | Trece dacă |
|---|---|---|
| T1 | Hover manual cu aplicația deschisă | Telemetria și video OK 5 min |
| T2 | Virtual Stick: hover la 10 m, mișcări de 5 m pe fiecare axă | Direcția și distanța corecte; Pauză și RC-N1 opresc imediat |
| T3 | O linie de 100 m la 30 m altitudine, 10 poze, `hover` | Toate pozele, la < 2 m de puncte |
| T4 | Geofence: misiune cu geofence strâns, împinsă intenționat spre margine | Pauză, apoi RTH |
| T5 | Parcelă mică (~2 ha) la 60 m, o baterie | Misiune completă; ortomozaic reușit în DroneAPI |
| T6 | Parcelă de 10–15 ha la 80 m, 2 baterii, cu reluare | Reluarea fără puncte lipsă sau dublate |
| T7 | Pierderea semnalului simulată (RC oprit, la distanță mică, în siguranță) | RTH nativ DJI; jurnalul are `signal_lost` |

## Livrabil

`docs/field-tests/<data>-T<n>.md` pentru fiecare test: condiții (vânt, temperatură), versiuni, rezultat, jurnalul exportat, probleme și ce s-a schimbat după.

## Criterii de acceptanță

- [ ] T1–T6 trecute; T7 trecut sau decizia de a nu-l face e documentată.
- [ ] Pozele din T5 și T6 produc ortomozaic în DroneAPI (pasul 05), cu acoperire completă a parcelei.
- [ ] Toate problemele găsite au issue și fix (sau decizie documentată).

## Prompt de start

```
Analizezi jurnalul de zbor din testul de teren atașat (D12, treapta Tn). Compară traseul real cu planul,
identifică abaterile de poziție, pozele ratate și orice comportament neașteptat; propune cauze și fix-uri.
```

## Capcane

- Vântul real e mai turbulent decât simulatorul. Dacă T3 iese la limită, nu se trece la T5; se ajustează regulatorul.
