# D03: Clientul API și autentificarea

| | |
|---|---|
| **Scop** | Aplicația vorbește cu DroneAPI prin tipuri generate, cu token păstrat în siguranță |
| **Fază** | D1 |
| **Depinde de** | D02; DroneAPI cu endpoint-urile de misiuni (vezi [api-changes.md](api-changes.md)) sau stub-urile lor |
| **Model AI** | Implementare: **mediu** · Review: **mare** |
| **Durată** | 2 zile |

## Ce se construiește

1. **Sincronizarea contractului:** scriptul `scripts/api-sync.sh` copiază `openapi.json` din `../DroneAPI/openapi/` (sau de la un tag) și generează clientul Kotlin (`openapi-generator`, generator `kotlin`, cu Retrofit + kotlinx.serialization) în `core:data`.
2. **Configurare server:** ecran de setări cu URL-ul API-ului (dev: IP-ul local, ex. `http://192.168.x.x:7100`; prod: `https://<domeniu>`).
3. **Autentificare:**
   - acum: `dev-token` introdus o dată în setări;
   - după faza A8 din DroneAPI: login cu email și parolă.
   - token-ul stă în `EncryptedSharedPreferences`.
4. **Erori:** `problem+json` → `ApiError(status, title, detail)`; erorile de rețea → `NetworkError`; UI-ul le afișează clar.

## Criterii de acceptanță

- [ ] Test cu `MockWebServer`: header-ul `Authorization` e trimis; un 404 problem+json devine `ApiError` cu `detail`.
- [ ] Clientul generat compilează din `openapi.json` curent; regenerarea e un singur comandă.
- [ ] Contra DroneAPI local, `GET /healthz` și `GET /missions?status=ready` răspund din aplicație.
- [ ] Cleartext HTTP permis **numai** în build-ul debug (`network_security_config`).

## Prompt de start

```
Implementezi pasul D03 din docs/dev-plan/d03-api-client-auth.md. Tipurile vin numai din clientul generat din openapi.json;
nu scrie DTO-uri de mână. Token-ul se păstrează în EncryptedSharedPreferences.
```

## Capcane

- Telefonul și laptopul trebuie să fie în aceeași rețea; `localhost` de pe telefon nu e laptopul.
