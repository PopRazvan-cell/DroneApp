# D04: Stocarea offline și sincronizarea

| | |
|---|---|
| **Scop** | Misiunile și jurnalele de zbor stau pe telefon; nimic nu se pierde fără semnal |
| **Fază** | D1 |
| **Depinde de** | D03 |
| **Model AI** | Implementare: **mediu** · Review: **mare** |
| **Durată** | 2–3 zile |

## Ce se construiește

1. **Room** (`core:data`), cu tabelele:
   - `mission` (JSON-ul complet, `sha256`, data descărcării);
   - `mission_run` (local: id, misiune, stare, ultimul punct făcut, `server_run_id` după sincronizare);
   - `run_event_outbox` (evenimentele din contracte §8, cu `event_id` UUID v7 și `sent_at`).
2. **Repository-uri** expuse ca `Flow` către UI.
3. **Sincronizarea cu WorkManager**, cu constrângerea „rețea disponibilă”:
   - creează `run`-ul pe server dacă nu există (`POST /missions/{id}/runs`);
   - trimite evenimentele în loturi de maxim 200;
   - marchează trimise numai cele confirmate; retrimiterea e sigură (server idempotent);
   - trimite starea finală (`PATCH /mission-runs/{id}`).
4. **Retenție:** misiunile zburate și jurnalele trimise se păstrează 90 de zile, apoi se șterg local.

## Criterii de acceptanță

- [ ] Test Room (Robolectric): evenimentele scrise în timpul zborului apar în outbox, în ordine.
- [ ] Test cu `MockWebServer`: server căzut → nimic marcat ca trimis; server revenit → toate trimise o singură dată.
- [ ] Test: 5.000 de evenimente se trimit în loturi, fără duplicate pe server (contorizat în mock).
- [ ] Repornirea aplicației în mijlocul sincronizării nu pierde și nu dublează evenimente.

## Prompt de start

```
Implementezi pasul D04 din docs/dev-plan/d04-offline-storage-sync.md. Modelul e „outbox”: totul se scrie local întâi,
iar WorkManager trimite când are rețea. Serverul e idempotent pe event_id.
```

## Capcane

- Nu trimite evenimente direct din executorul de zbor. Executorul scrie local; sincronizarea e complet separată.
