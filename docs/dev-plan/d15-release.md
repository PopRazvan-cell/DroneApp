# D15: Release și distribuție

| | |
|---|---|
| **Scop** | APK semnat, versionat, instalabil pe telefoanele pilotului, cu manual de utilizare |
| **Fază** | D4 |
| **Depinde de** | D12 (testele pe teren trecute) |
| **Model AI** | Implementare: **mediu** · Review: **mare** |
| **Durată** | 2 zile |

## Ce se construiește

1. **Semnare:** keystore de release păstrat în afara repo-ului (secret CI + backup offline). Pierderea lui înseamnă că actualizările nu se mai pot instala peste versiunea veche.
2. **Versionare:** `versionName` = tag-ul git (`v1.0.0`), `versionCode` incremental; în aplicație se vede versiunea și versiunea de format de misiune suportată.
3. **Distribuție internă** (nu Google Play): APK atașat la GitHub Release sau Firebase App Distribution. Instalarea pe telefoanele pilotului e documentată.
4. **Raportarea erorilor:** crash-uri trimise la un serviciu ales (ex. Sentry), fără date personale; jurnalele de zbor rămân la DroneAPI.
5. **Manualul pilotului** (`docs/pilot-manual.md` + PDF): instalare, configurarea serverului, descărcarea misiunilor, checklist, ce face fiecare buton, ce face aplicația la fiecare defect, schimbarea bateriei, sincronizarea.
6. **Build-ul de release:** fără comutatorul „Dronă simulată”, fără ecranul de diagnostic, fără HTTP necriptat.

## Criterii de acceptanță

- [ ] CI construiește APK-ul semnat la fiecare tag `v*`.
- [ ] Un test verifică faptul că build-ul de release nu conține simulatorul și ecranul de diagnostic.
- [ ] Instalarea peste versiunea anterioară păstrează misiunile și jurnalele locale.
- [ ] Manualul a fost urmat de cineva care nu a scris aplicația, iar întrebările lui sunt rezolvate în manual.

## Prompt de start

```
Implementezi pasul D15 din docs/dev-plan/d15-release.md. Pregătește semnarea în CI cu secrete GitHub,
fără keystore în repo, și un build de release fără funcțiile de debug.
```

## Capcane

- Aplicațiile cu MSDK v4 au nevoie de internet la prima pornire pentru înregistrarea SDK-ului. Manualul trebuie să spună să fie deschisă o dată cu internet înainte de plecarea la câmp.
