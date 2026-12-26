# 00: Contracte pentru `DroneApp`

> Atașează fișierul ăsta la **fiecare** sesiune cu un asistent AI în acest repo.
> Contractele backend-ului sunt în `DroneAPI/docs/dev-plan/00-contracts.md`. Aici e doar ce privește aplicația de control.

## 1. Ce face aplicația (și ce nu face)

- **Face:** descarcă misiuni planificate în web, le arată pilotului, le execută pe DJI Mini 2 cu Virtual Stick (poze în punctele din plan), salvează jurnalul zborului și îl trimite la API când are semnal.
- **Nu face:**
  - nu calculează trasee (le primește de la API, pasul 14 din DroneAPI);
  - nu primește comenzi live de la server (fără MQTT);
  - nu decolează fără confirmarea pilotului.
- **Pilotul are mereu ultimul cuvânt:** butoanele Pauză / RTH / Abort sunt pe ecran tot timpul, iar telecomanda RC-N1 rămâne în mână.

## 2. Hardware și SDK

| Ce | Valoare |
|---|---|
| Dronă | DJI Mini 2 (Fly More Combo), telecomandă RC-N1 |
| SDK | **DJI Mobile SDK v4.18** (singura versiune fixată pentru acest proiect; Mini 2 nu e suportată de MSDK v5) |
| Package aplicație | `ro.agridrone.droneapp` |
| Platformă | Android, telefon conectat prin cablu la RC-N1; telefon de referință Samsung Galaxy A53, Android 16 |
| Zbor automat | **Virtual Stick** (Mini 2 nu are misiuni waypoint native) |
| Cameră | 12 MP, senzor ≈ 6,17 × 4,55 mm, focală 4,49 mm; interval minim între poze: 2 s |
| Altitudine | relativă la punctul de decolare |

## 3. Stack

| Ce | Alegere |
|---|---|
| Limbaj | Kotlin (JVM 17) |
| Build | Gradle Kotlin DSL, version catalog (`libs.versions.toml`) |
| UI | Jetpack Compose; ecranul video DJI prin `AndroidView` |
| Arhitectură | MVVM + Kotlin coroutines / `Flow`; DI cu Hilt |
| Rețea | OkHttp + Retrofit + kotlinx.serialization; tipuri generate din `openapi.json` al DroneAPI |
| Stocare locală | Room (misiuni, zboruri, coada de evenimente); `EncryptedSharedPreferences` pentru token |
| Sincronizare | WorkManager (trimite evenimentele și starea când există rețea) |
| Hartă | MapLibre Android, cu tile-uri de fundal descărcate pentru zona misiunii (merge offline) |
| Teste | JUnit 5, Turbine (Flow), MockK; Robolectric unde e nevoie; teste instrumentate pe telefon numai pentru partea DJI |
| Calitate | ktlint + detekt; CI pe GitHub Actions |

## 4. Structura repo-ului

```
DroneApp/
├── CLAUDE.md
├── settings.gradle.kts  build.gradle.kts  gradle/libs.versions.toml
├── app/                         # UI Compose, navigare, DI
├── core/model/                  # tipuri pure: Mission, Waypoint, Telemetry, RunEvent (fără Android)
├── core/mission/                # executorul de misiune + stratul de siguranță (Kotlin pur, testabil pe JVM)
├── core/data/                   # API client, Room, sincronizare
├── drone/api/                   # interfața DroneController
├── drone/sim/                   # SimulatedDroneController (Kotlin pur)
├── drone/dji/                   # DjiMini2Controller (MSDK v4) — singurul modul care importă DJI
└── docs/
    ├── IMPLEMENTATION_PLAN.md
    └── dev-plan/
```

**Regula de aur:** numai `drone/dji/` importă clase DJI. Executorul și siguranța lucrează exclusiv cu `DroneController`, ca să poată fi testate complet pe simulator, fără dronă.

## 5. Interfața `DroneController`

```kotlin
interface DroneController {
    val telemetry: StateFlow<Telemetry>          // poziție, altitudine relativă, viteză, heading, baterie, GPS, semnal
    val events: SharedFlow<DroneEvent>           // PhotoTaken, LowBattery, SignalLost, PilotOverride, Error...
    suspend fun connect(): Result<DroneInfo>
    suspend fun takeOff(): Result<Unit>
    suspend fun land(): Result<Unit>
    suspend fun returnToHome(): Result<Unit>
    suspend fun enableVirtualStick(): Result<Unit>
    suspend fun disableVirtualStick(): Result<Unit>
    fun sendVelocity(cmd: VelocityCommand)       // NED, m/s + yaw rate; apelat la 10 Hz
    suspend fun setGimbalPitch(deg: Float): Result<Unit>
    suspend fun shootPhoto(): Result<PhotoInfo>
}
```

Implementări: `SimulatedDroneController` (D06) și `DjiMini2Controller` (D10).

## 6. Formatul misiunii (de la API, `format_version = 1`)

```json
{
  "format_version": 1,
  "mission_id": "uuid",
  "parcel_id": "uuid",
  "name": "Parcela Nord — 80 m",
  "sha256": "hash peste conținutul canonic, fără acest câmp",
  "altitude_m": 80,
  "speed_ms": 6.0,
  "gimbal_pitch_deg": -90,
  "capture_mode": "hover",
  "photo_points": [{"index": 0, "lon": 27.1, "lat": 44.55, "leg": 0}],
  "legs": [{"index": 0, "start_point": 0, "end_point": 24}],
  "battery_splits": [{"battery": 1, "first_point": 0, "last_point": 180}],
  "geofence": {"type": "Polygon", "coordinates": [[[27.09, 44.54], "..."]]},
  "limits": {"max_altitude_m": 120, "max_distance_m": 500, "min_battery_pct_to_continue": 30},
  "estimates": {"duration_min": 31, "photos": 412, "batteries": 2}
}
```

- Coordonate EPSG:4326 (lon, lat). Altitudinea e relativă la decolare.
- `capture_mode`:
  - `hover`: oprire în fiecare punct și poză (implicit; recomandat pentru rolling shutter);
  - `fly_through`: poze în mers, la viteză mică.
- Aplicația **refuză** o misiune cu `format_version` necunoscut sau cu `sha256` care nu corespunde.

## 7. Contractul cu DroneAPI (endpoint-uri)

| Endpoint | Folosit pentru |
|---|---|
| `GET /missions?status=ready` | lista misiunilor de zburat |
| `GET /missions/{id}?format=json` | planul complet (§6) |
| `POST /missions/{id}/runs` | înregistrează începutul unui zbor; întoarce `run_id` |
| `POST /mission-runs/{id}/events` | loturi de evenimente; fiecare eveniment are `event_id` (UUID v7), deci retrimiterea e idempotentă |
| `PATCH /mission-runs/{id}` | starea finală: `completed`, `aborted`, `partial` (cu ultimul punct făcut) |
| `POST /flights/{id}/upload-session` | upload tus pentru poze (numai dacă se face D14) |

Până la autentificarea reală (faza A8 din DroneAPI), aplicația folosește `Bearer dev-token`. Endpoint-urile de mai sus nu există încă în DroneAPI: vezi [api-changes.md](api-changes.md).

## 8. Evenimentele unui zbor (`RunEvent`)

`run_started`, `preflight_passed`, `takeoff`, `leg_started`, `photo_taken` (index punct, timp, poziție), `paused`, `resumed`, `battery_swap_required` (punct de reluare), `rth_started`, `landed`, `pilot_override`, `geofence_breach`, `signal_lost`, `error`, `run_finished`.

Toate se scriu **întâi local** (Room), apoi se trimit în loturi de WorkManager. Nimic nu se pierde dacă telefonul nu are semnal.

## 9. Reguli de siguranță (nenegociabile)

- Decolarea numai după checklist-ul pre-zbor trecut **și** confirmarea explicită a pilotului.
- Altitudinea maximă 120 m (UE), plafonată și de `limits.max_altitude_m`.
- Ieșirea din geofence → pauză imediată (hover), apoi RTH dacă pilotul nu intervine.
- Bateria sub prag → salvarea punctului de reluare și RTH.
- Pierderea legăturii → comportamentul nativ DJI (RTH). Aplicația nu încearcă să „continue”.
- Orice intervenție a pilotului (Pauză / RTH pe RC-N1 sau pe ecran) oprește Virtual Stick imediat.
- Aceste reguli au teste pe simulator și nu pot fi dezactivate din setări.

## 10. Reguli pentru codul scris de asistenți AI

- `core/` e Kotlin pur, fără Android și fără DJI. Tot ce ține de zbor se testează pe JVM, cu simulatorul.
- Orice cod nou în executor sau siguranță are teste cu scenarii de defect (vânt, baterie, semnal, geofence).
- Cheia DJI (`DJI_APP_KEY`) stă în `local.properties` / secrete CI, niciodată în git.
- Fără `Log.d` împrăștiat: un logger comun, iar jurnalul de zbor merge în Room.
