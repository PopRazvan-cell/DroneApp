# D02: Scheletul repo-ului și CI

| | |
|---|---|
| **Scop** | Un proiect Android multi-modul care compilează, are teste și produce un APK în CI |
| **Fază** | D0 |
| **Depinde de** | D01 (go + versiunea MSDK) |
| **Model AI** | Implementare: **mediu** · Review: **mare** |
| **Durată** | 1–2 zile |

## Ce se construiește

1. **Modulele** din `00-contracts.md` §4: `app`, `core:model`, `core:mission`, `core:data`, `drone:api`, `drone:sim`, `drone:dji`.
   - `core:*`, `drone:api` și `drone:sim` sunt module **Kotlin/JVM** (nu Android), testabile rapid.
   - `drone:dji` e singurul care depinde de MSDK v4.
2. **Gradle:** Kotlin DSL, `libs.versions.toml`, JVM 17; `minSdk` / `targetSdk` din raportul D01.
3. **Hilt, Compose, navigare** cu un ecran gol „Misiuni”.
4. **Calitate:** ktlint, detekt; JUnit 5 pe modulele JVM.
5. **Secrete:** `DJI_APP_KEY` din `local.properties` local și din GitHub Secrets în CI; `local.properties.example` în repo.
6. **CI (GitHub Actions):** `./gradlew ktlintCheck detekt test assembleDebug`; APK-ul debug ca artifact.
7. **Gate:** task Gradle `gateD0` care rulează tot ce e mai sus.

## Criterii de acceptanță

- [ ] `./gradlew gateD0` trece local și în CI.
- [ ] Un test (Gradle sau detekt custom) verifică faptul că numai `drone:dji` importă `dji.*`.
- [ ] APK-ul debug se instalează pe telefon și pornește.
- [ ] Nicio cheie DJI în git (`gitleaks` în CI).

## Prompt de start

```
Ești senior Android engineer. Implementezi pasul D02 din docs/dev-plan/d02-repo-skeleton.md respectând
docs/dev-plan/00-contracts.md. Modulele core și drone:api/sim sunt Kotlin/JVM pur. Propune întâi structura Gradle.
```

## Capcane

- MSDK v4 are cerințe speciale de packaging (`packagingOptions`, `multiDex`, biblioteci native). Copiază-le din sample-ul care a mers în D01, nu din memorie.
