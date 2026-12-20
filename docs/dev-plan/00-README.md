# DroneApp — pașii aplicației de control al dronei

Aplicația Android care execută pe **DJI Mini 2** misiunile planificate în web. Fluxul:

```
Web: planifici misiunea → „Gata de zbor”
  → DroneApp descarcă misiunea prin DroneAPI (REST) și o ține pe telefon
  → la câmp: checklist → pilotul confirmă → zbor automat (Virtual Stick), offline
  → când are semnal: jurnalul zborului ajunge la DroneAPI
  → pozele: de pe cardul SD prin web (implicit) sau din aplicație (D14, opțional)
```

Fără MQTT și fără comenzi live de la server.

- Fazele D0–D4, Definition of Done și testele de gate: [../IMPLEMENTATION_PLAN.md](../IMPLEMENTATION_PLAN.md)
- Contractele acestui repo: [00-contracts.md](00-contracts.md)
- Ce trebuie adăugat în DroneAPI: [api-changes.md](api-changes.md)

## Cum folosești un pas cu un asistent AI

1. Dai asistentului [00-contracts.md](00-contracts.md) și fișierul pasului.
2. Folosești promptul din „Prompt de start”.
3. Ceri întâi un plan, apoi implementarea.
4. Pasul e gata când trec criteriile de acceptanță. Faza e gata când trece `./gradlew gateDN`.
5. Branch per pas (ex. `feat/d07-mission-executor`) și **pull request cu review** de un model egal sau mai mare. Pentru D07, D08 și D10, review-ul e obligatoriu și cu un model diferit de cel care a scris codul.

## Pașii

| Pas | Ce | Fază | Depinde de | Nevoie de dronă? | Model (impl. / review) | Durată |
|---|---|---|---|---|---|---|
| D01 | [Verificarea SDK-ului (go / no-go)](d01-sdk-spike.md) | D0 | — | **Da** (fără elice) | Mediu / Mare | 2–4 zile |
| D02 | [Scheletul repo-ului și CI](d02-repo-skeleton.md) | D0 | D01 | Nu | Mediu / Mare | 1–2 zile |
| D03 | [Clientul API și autentificarea](d03-api-client-auth.md) | D1 | D02 | Nu | Mediu / Mare | 2 zile |
| D04 | [Stocarea offline și sincronizarea](d04-offline-storage-sync.md) | D1 | D03 | Nu | Mediu / Mare | 2–3 zile |
| D05 | [Lista misiunilor și descărcarea](d05-mission-list-download.md) | D1 | D03, D04 | Nu | Mediu / Mediu | 2–3 zile |
| D06 | [`DroneController` și simulatorul](d06-drone-sim.md) | D1 | D02 | Nu | **Mare** / Mare | 3 zile |
| D07 | [Executorul de misiune](d07-mission-executor.md) | D1 | D05, D06 | Nu | **Mare** / Mare | 5–7 zile |
| D08 | [Stratul de siguranță](d08-safety.md) | D1 | D07 | Nu | **Mare** / Mare | 3–4 zile |
| D09 | [Conectarea DJI și telemetria](d09-dji-connection.md) | D2 | D01, D06 | **Da** | **Mare** / Mare | 3–4 zile |
| D10 | [Virtual Stick și camera pe drona reală](d10-dji-virtual-stick.md) | D2 | D07, D08, D09 | **Da** (simulator DJI, fără elice) | **Mare** / Mare | 4–5 zile |
| D11 | [Ecranul de zbor](d11-flight-ui.md) | D2 | D07, D08, D09 | Nu (merge pe simulator) | Mediu / Mare | 3–4 zile |
| D12 | [Testele pe teren](d12-field-tests.md) | D2 | D10, D11 | **Da** (zbor real) | — / Mare | 1–2 săpt. |
| D13 | [Raportarea zborului](d13-run-reporting.md) | D3 | D04, D07 | Nu | Mediu / Mare | 2–3 zile |
| D14 | [Transferul pozelor (opțional)](d14-media-transfer.md) | D3 | D09, D13 | **Da** | Mediu / Mare | 3–4 zile |
| D15 | [Release și distribuție](d15-release.md) | D4 | D12 | Nu | Mediu / Mare | 2 zile |

Total: aproximativ 10–12 săptămâni pentru un dezvoltator, plus vremea pentru testele pe teren.

## Ordinea pe săptămâni

```
Săpt. 1       D01 (go / no-go) ─► D02
Săpt. 2       D03 ─► D04 ║ D06
Săpt. 3       D05 ─► D07
Săpt. 4       D07 ─► D08
Săpt. 5       D09 ─► D10
Săpt. 6       D10 ─► D11
Săpt. 7–8     D12 (teren) ║ D13
Săpt. 9       D14 (opțional)
Săpt. 10      D15
```

Pașii D03–D08 se fac complet fără dronă, pe simulator. Drona e nevoie doar în D01, apoi din D09 încolo.

## De ce are nevoie din DroneAPI

| Ce | Când e nevoie | Unde |
|---|---|---|
| Planificatorul de misiuni (pasul 14) cu formatul JSON v1 | D05 | [api-changes.md](api-changes.md) §2 |
| Endpoint-urile `missions` / `mission-runs` | D03 (stub-uri), D13 (reale) | [api-changes.md](api-changes.md) §2 |
| Upload tus (pasul 04, există) | D14 | — |
| Autentificare reală (faza A8) | D15 | până atunci `dev-token` |

Până apar endpoint-urile reale, D03–D05 folosesc un `MockWebServer` cu misiuni exemplu.
