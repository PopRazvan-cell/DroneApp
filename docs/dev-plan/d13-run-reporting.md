# D13: Raportarea zborului către sistem

| | |
|---|---|
| **Scop** | După zbor, web-ul știe ce s-a zburat, ce poze există și dacă misiunea mai are puncte rămase |
| **Fază** | D3 |
| **Depinde de** | D04, D07; endpoint-urile `mission-runs` în DroneAPI ([api-changes.md](api-changes.md)) |
| **Model AI** | Implementare: **mediu** · Review: **mare** |
| **Durată** | 2–3 zile |

## Ce se construiește

1. **Jurnalul complet** trimis prin outbox-ul din D04: toate evenimentele, inclusiv `photo_taken` cu timpul, poziția și numele fișierului de pe card.
2. **Starea finală** (`completed` / `partial` / `aborted`) cu ultimul punct făcut.
3. **Legătura cu pozele:** lista `photo_taken` permite DroneAPI să asocieze pozele urcate mai târziu (de pe card) cu punctele planificate (după numele fișierului și ora).
4. **Export local:** jurnalul unui zbor ca GeoJSON + CSV, de pe telefon (util pentru D12 și pentru depanare).
5. **În web** (mic, făcut de dezvoltatorul web): pe detaliul misiunii, zborurile și progresul.

## Criterii de acceptanță

- [ ] După un zbor pe simulator și sincronizare: `GET /missions/{id}/runs` arată zborul cu numărul corect de poze și starea corectă.
- [ ] Zbor parțial → misiunea apare `partially_flown`, iar reluarea pornește de la punctul corect.
- [ ] Exportul GeoJSON se deschide în QGIS și se suprapune peste plan.

## Prompt de start

```
Implementezi pasul D13 din docs/dev-plan/d13-run-reporting.md. Folosește outbox-ul din D04; nu adăuga
apeluri de rețea în executor. Contractul cu serverul e în docs/dev-plan/00-contracts.md §7 și §8.
```

## Capcane

- Ceasul telefonului și cel al dronei pot diferi cu câteva secunde. Pentru asocierea pozelor se folosește numele fișierului ca prim criteriu, iar ora doar ca verificare.
