# YAGCC – Yet Another Google Calendar Clone

Kalendář s oddělenými Google účty.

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

Přepnutí účtu je okamžité: výskyty se načítají pro všechny účty najednou (okno zhruba −2 až +4 měsíce kolem
zobrazeného data) a přepínač jen mění filtr v paměti. Změny z jiných aplikací a ze synchronizace aplikace
zachytí přes `ContentObserver` a sama se obnoví.

### Opakované události

- **Úprava** mění celou sérii (zapisuje se `DTSTART` + `DURATION`, `RRULE` zůstává).
- **Smazání** nabízí „jen tato událost“ nebo „celá série“. Jeden výskyt se u synchronizovaných Google událostí
  (mají `_SYNC_ID`) ruší výjimkou se stavem `CANCELED`. U lokálních nebo ještě nesynchronizovaných událostí se
  přidá `EXDATE`, protože výjimka bez `_SYNC_ID` v poskytovateli AOSP rozbije rozbalení celé série
  (ověřeno na emulátoru s Androidem 15).
- **Přesun do jiného kalendáře** (jen u neopakovaných událostí) se provádí jako vložení nové a smazání původní
  události, protože poskytovatel neumí změnit `CALENDAR_ID`.

## Funkce (MVP)

- **Přepínač účtů** v TopAppBaru se zvýrazněním aktivního účtu; poslední účet a viditelnost pod-kalendářů
  (Svátky, Narozeniny, …) se pamatují přes Jetpack DataStore.
- **Pohledy:** měsíc (mřížka s barevnými proužky, swipování přes `HorizontalPager`), týden, den (časová osa
  0:00–24:00 s červenou linkou aktuálního času), agenda (chronologický seznam).
- Tlačítko **Dnes** a tlačítko **Synchronizovat** v horní liště.
- **CRUD událostí:** název, celodenní přepínač, začátek/konec, výběr pod-kalendáře (jen z aktivního účtu), místo,
  popis, připomenutí (10 min / 30 min / 1 h …).
- Reálné barvy z `CALENDAR_COLOR` a `EVENT_COLOR`, světlý i tmavý režim.
- **Vlastní barvy** (paleta v dialogu): celého kalendáře (ikona palety v bočním menu), jedné události,
  jednoho výskytu i celé série opakované události (ikona palety v detailu události). Ukládají se jen v telefonu
  (DataStore), na Google se neposílají. Priorita: výskyt › série › barva události z Googlu › kalendář.
- **Jazyky:** angličtina (výchozí) a čeština podle jazyka telefonu; na Androidu 13+ lze jazyk aplikace
  přepnout zvlášť v Nastavení › Aplikace › YAGCC › Jazyk.
- Každý účet si pamatuje svůj pohled (měsíc / týden / den / rozvrh); rozkliknutí dne v měsíci je jen dočasné.
- Verze aplikace je vidět dole v bočním menu.
- Obrazovka pro udělení oprávnění při prvním spuštění včetně ošetření zamítnutí.

## Technologie

- Kotlin, Jetpack Compose, Material Design 3
- MVVM: `CalendarRepository`, `CalendarViewModel`, Coroutines + `StateFlow`
- Jetpack DataStore (Preferences)
- `minSdk = 26` (Android 8.0, `java.time` bez desugaringu), `targetSdk = 35`, `compileSdk = 36`
- Gradle 8.14.3, AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2025.10.01, DataStore 1.1.7
  (vše v `gradle/libs.versions.toml`)

## Oprávnění

| Oprávnění | Účel |
|---|---|
| `READ_CALENDAR` | čtení účtů, kalendářů a událostí |
| `WRITE_CALENDAR` | vytváření, úprava a mazání událostí a připomenutí |

Aplikace nepotřebuje přístup k internetu.

## Struktura projektu

```
kalendar/
├── .github/workflows/build.yml          # sestavení APK v GitHub Actions
├── build.gradle.kts, settings.gradle.kts, gradle.properties
├── gradle/libs.versions.toml            # verze závislostí
├── gradle/wrapper/, gradlew, gradlew.bat
└── app/
    ├── build.gradle.kts, proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/                         # ikona, téma, texty (values = EN, values-cs = CZ)
        └── java/cz/kalendar/
            ├── MainActivity.kt
            ├── data/
            │   ├── Models.kt            # účet, kalendář, výskyt, detail, návrh události
            │   ├── CalendarRepository.kt# CalendarContract: čtení, CRUD, připomenutí, sync
            │   ├── SettingsRepository.kt# DataStore: poslední účet, skryté kalendáře, pohled, barvy
            │   ├── ColorOverrides.kt    # vlastní barvy kalendářů, sérií a výskytů
            │   └── SyncGuard.kt         # hlídání synchronizace (WorkManager)
            └── ui/
                ├── CalendarViewModel.kt # stav (StateFlow), navigace, akce
                ├── KalendarApp.kt       # kořen: oprávnění, přepínání obrazovek
                ├── PermissionScreen.kt
                ├── MainScreen.kt        # horní lišta s přepínačem účtů, menu, FAB
                ├── MonthView.kt         # měsíc (HorizontalPager)
                ├── TimelineView.kt      # týden a den (časová osa, linka aktuálního času)
                ├── AgendaView.kt        # rozvrh
                ├── EventDetailScreen.kt
                ├── EventEditorScreen.kt
                ├── Common.kt            # formátování, barvy, pomocné funkce
                ├── ColorPicker.kt       # dialog s paletou barev
                ├── L10n.kt              # přeložené texty mimo Compose
                └── theme/Theme.kt       # Material 3, světlý/tmavý, dynamické barvy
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

Release (zmenšený přes R8, ~1,8 MB, podepsaný debug klíčem tohoto PC):

```powershell
.\gradlew.bat assembleRelease
```

Výsledek: `app/build/outputs/apk/release/app-release.apk`.

### GitHub Actions (bez nastavování PC)

1. Pushnout repozitář na GitHub.
2. Workflow `.github/workflows/build.yml` se spustí automaticky (nebo ručně v záložce **Actions → Run workflow**).
3. Hotové APK (debug i release) stáhnout z artefaktu `kalendar-apk` běhu workflow.

Pozor: GitHub runner si při každém běhu vytvoří nový debug klíč. APK z různých běhů proto mají jiný podpis
a novější verzi nejde nainstalovat přes starší, nejdřív je potřeba aplikaci odinstalovat. Pro pravidelné
aktualizace z CI je potřeba vlastní keystore uložený v GitHub Secrets.

### Instalace do telefonu

Zkopírovat `app-debug.apk` do telefonu a otevřít; je potřeba povolit instalaci z neznámých zdrojů pro aplikaci,
ze které APK otevíráte (Soubory, prohlížeč). Nebo přes USB: `adb install -r app-release.apk`.

Pokud se v přepínači žádný účet neobjeví, zkontrolujte v nastavení telefonu, že má Google účet zapnutou
synchronizaci kalendáře. Lokální kalendáře se zobrazí po zapnutí „Zobrazit i jiné účty“ v bočním menu.

## Licence

Soukromý projekt pro osobní použití.
