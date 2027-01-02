# DroneApp

Aplicația Android (Kotlin, DJI MSDK v4) care execută pe DJI Mini 2 misiunile planificate în AgriDrone. Descarcă misiunea din DroneAPI prin REST, zboară offline cu Virtual Stick și trimite jurnalul înapoi când are semnal. Fără MQTT.

- Contracte obligatorii (SDK, `DroneController`, formatul misiunii, siguranță): [docs/dev-plan/00-contracts.md](docs/dev-plan/00-contracts.md)
- Planul pe faze D0–D4 (DoD + teste de gate): [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md)
- Pașii D01–D15: [docs/dev-plan/00-README.md](docs/dev-plan/00-README.md)
- Ce trebuie adăugat în DroneAPI: [docs/dev-plan/api-changes.md](docs/dev-plan/api-changes.md)

Faza curentă: D2 — drona reală (D01–D10 completate/verificate în simulator; D11 implementat în 0.8.0 — ecran pre-zbor, zbor landscape, hartă/FPV, Pauză/RTH/Abort și rezumat; urmează testarea manuală în simulator și D12), după D01 GO asumat. Starea detaliată: `docs/dev-plan/STATUS.md`.

Reguli:
- Numai modulul `drone:dji` importă clase DJI. Zborul se testează pe `drone:sim`.
- Regulile de siguranță (contracte §9) nu se relaxează și nu se dezactivează.
- Teste cu elice montate numai în D12, după treptele anterioare.
- După orice modificare a aplicației Android: rulează `scripts/publish-apk-qr.sh`
  (construiește APK-ul cu cheia reală, îl urcă în DroneWeb și generează codul QR) și
  include în răspuns linkul APK, linkul codului QR și imaginea Markdown a codului QR,
  ca utilizatorul să scaneze și să instaleze imediat versiunea nouă.
- Păstrează numele aplicației `DroneApp`, package-ul `ro.agridrone.droneapp` și numele
  fișierului publicat `droneapp.apk` (respectiv `droneapp-qr.png`); între versiuni crește
  doar `versionCode`/`versionName`, ca utilizatorul să instaleze peste aplicația existentă
  fără dezinstalare. Query-ul `?v=<versionName>` din URL/QR este doar pentru cache-busting.

Comenzi: `./gradlew test` · `./gradlew gateD1` · `./gradlew assembleDebug`
