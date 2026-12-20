# D14: Transferul pozelor din aplicație (opțional)

| | |
|---|---|
| **Scop** | Pozele ajung în sistem direct din aplicație, fără scoaterea cardului SD |
| **Fază** | D3 |
| **Depinde de** | D09, D13; upload tus din DroneAPI (pasul 04) |
| **Model AI** | Implementare: **mediu** · Review: **mare** |
| **Durată** | 3–4 zile |

> **Varianta implicită rămâne cardul SD urcat din web** (pasul W12 din web). Pasul ăsta se face numai dacă D01 arată că descărcarea prin SDK e destul de rapidă.

## Ce se construiește

1. **Descărcarea de pe dronă** prin `MediaManager` (MSDK v4): numai pozele zborului curent (după lista `photo_taken`), în stocarea aplicației.
2. **Upload tus** cu `tus-android-client`:
   - `POST /flights/{id}/upload-session` → `tus_endpoint` + `upload_token`;
   - un fișier odată sau câte 2, numai pe Wi-Fi (setare), reluabil după întrerupere;
   - progresul pe ecranul de final al zborului.
3. **Curățarea:** pozele urcate și confirmate se șterg de pe telefon după 7 zile.

## Criterii de acceptanță

- [ ] Viteza de descărcare de pe dronă e măsurată și notată (MB/s). Dacă 400 de poze durează > 30 min, pasul se oprește și rămâne varianta cu cardul SD.
- [ ] Un upload întrerupt (Wi-Fi oprit) se reia de unde a rămas.
- [ ] Pozele urcate apar în DroneAPI la zborul corect, fără duplicate (deduplicarea pe sha256 din pasul 04).

## Prompt de start

```
Implementezi pasul D14 din docs/dev-plan/d14-media-transfer.md. Măsoară întâi viteza de descărcare prin MediaManager
pe hardware și raportează-mi-o înainte de a construi restul.
```

## Capcane

- Descărcarea prin SDK ține telecomanda și drona pornite și consumă bateria dronei. Nu se face cu bateria aproape descărcată.
