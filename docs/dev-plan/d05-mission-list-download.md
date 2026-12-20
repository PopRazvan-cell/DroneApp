# D05: Lista misiunilor, descărcarea și previzualizarea

| | |
|---|---|
| **Scop** | Pilotul vede misiunile gata de zbor, le descarcă pe telefon și verifică traseul pe hartă înainte de plecare |
| **Fază** | D1 |
| **Depinde de** | D03, D04 |
| **Model AI** | Implementare: **mediu** · Review: **mediu** |
| **Durată** | 2–3 zile |

## Ce se construiește

1. **Ecranul „Misiuni”:** misiunile `ready` de pe server și cele deja descărcate (marcate „disponibil offline”); nume, parcelă, durată, poze, baterii.
2. **Descărcarea:** `GET /missions/{id}?format=json` → validare:
   - `format_version` cunoscut (altfel mesaj clar: „Actualizează aplicația”);
   - `sha256` recalculat identic;
   - geofence-ul conține toate punctele foto.
3. **Previzualizarea pe hartă (MapLibre):** geofence, liniile, punctele foto, împărțirea pe baterii (culori diferite), estimările.
4. **Hartă offline:** la descărcare se salvează și tile-urile de fundal pentru zona misiunii (zoom 14–18), ca harta să meargă la câmp fără internet.

## Criterii de acceptanță

- [ ] Test: o misiune cu `format_version: 2` e refuzată cu mesaj clar.
- [ ] Test: un JSON cu un punct modificat (hash greșit) e refuzat.
- [ ] Test: un punct foto în afara geofence-ului face misiunea invalidă.
- [ ] Manual, în modul avion: misiunea descărcată se deschide, iar harta se vede.

## Prompt de start

```
Implementezi pasul D05 din docs/dev-plan/d05-mission-list-download.md. Validarea misiunii (format, hash, geofence)
e cod Kotlin pur în core:mission, cu teste pe JVM. UI-ul doar o afișează.
```

## Capcane

- Hash-ul trebuie calculat pe exact aceeași formă canonică a JSON-ului ca serverul. Se scrie un test cu un exemplu produs de DroneAPI.
