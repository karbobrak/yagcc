# Kalendář – oddělené Google účty

Osobní nativní Android aplikace kalendáře (Kotlin + Jetpack Compose, Material 3), která **striktně odděluje Google účty**
přihlášené v telefonu. Jedním klepnutím v horní liště se přepne celý pohled jen na události vybraného účtu.

Zdarma, bez reklam, bez analytiky, bez backendu, bez OAuth a bez Google Cloud Console.

## Proč

Oficiální Google Kalendář míchá události ze všech účtů do jednoho pohledu. Přepnutí profilové ikony mění jen výchozí
účet pro novou událost, ne samotný pohled. Tahle aplikace to řeší:

- v horní liště jsou taby pro všechny nalezené Google účty (Účet A, Účet B, …),
- klepnutí na účet zobrazí **výhradně** jeho události a pod-kalendáře (`ACCOUNT_NAME == vybraný účet`),
- přepnutí je okamžité, nic se neodškrtává ručně v bočním menu,
- tlačítko `+` (FAB) vytvoří událost v primárním kalendáři právě zobrazeného účtu.

## Jak to funguje

Aplikace nepoužívá webové Google Calendar API. Čte a zapisuje přímo do systémové databáze kalendářů přes
`CalendarContract` ContentProvider. Synchronizaci s Googlem dělá Android sám na pozadí, takže odpadá přihlašování
i expirace tokenů.

| Co | Odkud |
|---|---|
| Seznam účtů | `CalendarContract.Calendars` seskupené podle `ACCOUNT_NAME` + `ACCOUNT_TYPE` (výchozí filtr `com.google`, v nastavení lze povolit i lokální účty) |
| Události v rozsahu | `CalendarContract.Instances` (správně rozbalí opakované události `RRULE`), vždy filtrováno podle aktivního účtu a viditelných pod-kalendářů |
| Vytvoření / úprava / smazání | `CalendarContract.Events` |
| Připomenutí | `CalendarContract.Reminders` |
| Ruční synchronizace | `ContentResolver.requestSync` |

Časové zóny: běžné události ukládají `EVENT_TIMEZONE = TimeZone.getDefault().id`, celodenní události `UTC`
(dle specifikace `CalendarContract`).

## Funkce (MVP)

- **Přepínač účtů** v TopAppBaru se zvýrazněním aktivního účtu; poslední účet a viditelnost pod-kalendářů
  (Svátky, Narozeniny, …) se pamatují přes Jetpack DataStore.
- **Pohledy:** měsíc (mřížka s barevnými proužky, swipování přes `HorizontalPager`), týden, den (časová osa
  0:00–24:00 s červenou linkou aktuálního času), agenda (chronologický seznam).
- Tlačítko **Dnes** a tlačítko **Synchronizovat** v horní liště.
- **CRUD událostí:** název, celodenní přepínač, začátek/konec, výběr pod-kalendáře (jen z aktivního účtu), místo,
  popis, připomenutí (10 min / 30 min / 1 h …).
- Reálné barvy z `CALENDAR_COLOR` a `EVENT_COLOR`, světlý i tmavý režim.
- Obrazovka pro udělení oprávnění při prvním spuštění včetně ošetření zamítnutí.

## Technologie

- Kotlin, Jetpack Compose, Material Design 3
- MVVM: `CalendarRepository`, `CalendarViewModel`, Coroutines + `StateFlow`
- Jetpack DataStore (Preferences)
- `minSdk = 26` (Android 8.0, `java.time` bez desugaringu), `targetSdk = 35`
- Verze závislostí v `gradle/libs.versions.toml`

## Oprávnění

| Oprávnění | Účel |
|---|---|
| `READ_CALENDAR` | čtení účtů, kalendářů a událostí |
| `WRITE_CALENDAR` | vytváření, úprava a mazání událostí a připomenutí |

Aplikace nepotřebuje přístup k internetu.

## Plánovaná struktura projektu

```
kalendar/
├── .github/workflows/build.yml      # sestavení APK v GitHub Actions
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradle/libs.versions.toml
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/
        └── java/.../
            ├── MainActivity.kt
            ├── data/          # CalendarRepository, modely, DataStore
            ├── ui/            # obrazovky (měsíc, týden, den, agenda, editor, detail, oprávnění), téma
            └── viewmodel/     # CalendarViewModel
```

## Sestavení APK

### Android Studio

1. Otevřít složku projektu v Android Studiu (Ladybug nebo novější, JDK 17).
2. Počkat na Gradle sync.
3. **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
4. APK je v `app/build/outputs/apk/debug/app-debug.apk`.

Z příkazové řádky (Windows):

```powershell
.\gradlew.bat assembleDebug
```

### GitHub Actions (bez nastavování PC)

1. Pushnout repozitář na GitHub.
2. Workflow `.github/workflows/build.yml` se spustí automaticky (nebo ručně v záložce **Actions → Run workflow**).
3. Hotové APK stáhnout z artefaktů běhu workflow.

### Instalace do telefonu

Zkopírovat `app-debug.apk` do telefonu a otevřít; je potřeba povolit instalaci z neznámých zdrojů pro aplikaci,
ze které APK otevíráte (Soubory, prohlížeč).

## Licence

Soukromý projekt pro osobní použití.
