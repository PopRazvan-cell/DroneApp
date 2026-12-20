# Ce trebuie adăugat în DroneAPI pentru DroneApp

> Fișierul ăsta e pentru dezvoltatorul DroneAPI. Conținutul intră în repo-ul DroneAPI ca extindere a pasului 14 și ca scoatere a MQTT din planul general.

## 1. Fluxul de control se schimbă: fără MQTT

- Aplicația de pe telefon **descarcă** misiunea prin REST, zboară offline și trimite starea înapoi când are semnal.
- Nu mai e nevoie de broker MQTT, de topic-uri sau de comenzi live server → telefon.
- În `docs/dev-plan/00-README.md` și în planul general, mențiunile „Companion App, MQTT, control live” se înlocuiesc cu „DroneApp (Android), misiuni descărcate prin API, fără MQTT”.

## 2. Extinderea pasului 14 (planificatorul de misiuni)

1. **Formatul JSON al misiunii** (`format_version = 1`), exact ca în `DroneApp/docs/dev-plan/00-contracts.md` §6:
   - `geofence` = parcela cu buffer, în 4326;
   - `sha256` calculat peste JSON-ul canonic (chei sortate, fără câmpul `sha256`);
   - `battery_splits` din `estimate.py`.
2. **Starea misiunii:** `draft` → `ready` (marcată din web) → `flown` / `partially_flown`.
3. **Endpoint-uri noi:**
   - `GET /missions?status=ready`
   - `GET /missions/{id}?format=json` (formatul de mai sus)
   - `POST /missions/{id}/runs` → `{run_id}`
   - `POST /mission-runs/{id}/events`: loturi; `event_id` unic → inserarea repetată se ignoră (idempotent)
   - `PATCH /mission-runs/{id}`: `completed` | `aborted` | `partial`, cu `last_point_index`
   - `GET /missions/{id}/runs`: pentru web (istoric și progres)
4. **Tabele noi:** `mission_run` (misiune, pilot, început, sfârșit, stare, ultimul punct) și `mission_run_event` (unic pe `event_id`).
5. **Legătura cu zborul:** la `run_started` se creează (sau se leagă) un `flight` pe parcelă, ca pozele urcate ulterior să ajungă la zborul corect.

## 3. Teste de acceptanță în DroneAPI

- [ ] JSON-ul misiunii validează contra schemei; `sha256` se recalculează identic.
- [ ] Retrimiterea aceluiași lot de evenimente nu creează duplicate.
- [ ] Un utilizator din altă organizație nu vede misiunile și zborurile (404).
- [ ] `openapi.json` regenerat și tag nou → DroneApp își regenerează clientul.

## 4. Web (mic)

- În planificator (W11): butonul „Gata de zbor” (`draft` → `ready`).
- Pe detaliul misiunii: lista zborurilor și progresul (puncte făcute din total), din `GET /missions/{id}/runs`.
