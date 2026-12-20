# D11: Ecranul de zbor

| | |
|---|---|
| **Scop** | Pilotul vede tot ce contează dintr-o privire, în soare, și poate opri zborul dintr-o atingere |
| **Fază** | D2 |
| **Depinde de** | D07, D08, D09 (merge și pe simulator, D06) |
| **Model AI** | Implementare: **mediu** · Review UX și siguranță: **mare** |
| **Durată** | 3–4 zile |

## Ce se construiește

1. **Ecranul pre-zbor:** checklist-ul din D08, cu bife automate (verde / roșu) și confirmările manuale ale pilotului; butonul „Pornește misiunea” activ numai când totul e verde.
2. **Ecranul de zbor** (orientare landscape):
   - video FPV pe jumătate de ecran, harta pe cealaltă (comutabile);
   - pe hartă: geofence, traseul, punctele făcute / rămase, poziția dronei, Home;
   - bara de stare: baterie (% și minute), sateliți, semnal, altitudine, viteză, distanță față de Home;
   - progresul: „Punct 143 / 412 · Bateria 1 / 2 · 12 min rămase”;
   - **butoane mari, mereu vizibile:** Pauză, RTH, Abort (Abort cere confirmare cu o glisare, ca să nu fie apăsat din greșeală).
3. **Alerte:** sunet + vibrație + banner pentru baterie, geofence, semnal, poze ratate.
4. **Ecranul de final:** rezumat (poze făcute, ratate, durată, baterii), cu „Sincronizează acum” și „Reia misiunea” (dacă a rămas parțială).
5. **Lizibilitate în soare:** contrast mare, fonturi mari, nicio informație critică exprimată doar prin culoare.

## Criterii de acceptanță

- [ ] Teste Compose: butonul de start inactiv cât timp un punct din checklist e roșu; Abort cere glisarea.
- [ ] Pe simulator: un zbor complet se poate urmări și controla numai din acest ecran.
- [ ] Test pe teren (manual, D12): ecranul e lizibil în soare la luminozitate maximă.
- [ ] Butoanele Pauză / RTH / Abort reacționează în < 200 ms (măsurat pe simulator).

## Prompt de start

```
Ești designer și dezvoltator Compose pentru aplicații folosite în teren. Implementezi pasul D11 din
docs/dev-plan/d11-flight-ui.md. Prioritatea e siguranța: butoanele de oprire sunt mereu vizibile și mari.
Propune întâi un wireframe al ecranului de zbor (landscape, telefon de 6").
```

## Capcane

- UI-ul nu trebuie să încetinească bucla de 10 Hz. Starea vine din `StateFlow` eșantionat pentru UI (ex. 5 Hz), nu direct din callback-urile DJI.
