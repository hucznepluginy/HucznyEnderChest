# HucznyEnderChest — Historia wersji i zmian konfiguracji

Dokumentacja zmian w poszczególnych wersjach pluginu wraz z mapą kluczy konfiguracyjnych (`config.yml`, `database.yml`, `sounds.yml`, `lang/*.yml`), ułatwiająca przyszłą migrację konfiguracji w `ConfigMigrator` oraz `LangMigrator`.

---

## v1.3.1 (2026-12-04)

### Poprawki (bez zmian w strukturze `config.yml` / `lang/*.yml` — pozostaje `version: 1.3`)
- **Wymuszone nadpisywanie komend (`CommandOverrideListener` + `CommandMap`):**
  - Dodano nasłuchiwanie `PlayerCommandPreprocessEvent` (`EventPriority.LOWEST`, `ignoreCancelled = false`) oraz `TabCompleteEvent` (`EventPriority.HIGHEST`) dla `/ec`, `/enderchest`, `/hucznyec`, `/hucznyenderchest`, `/aec`, `/aenderchest`, `/ahucznyec`, `/ahucznyenderchest` (wraz z prefiksem `hucznyenderchest:*`).
  - Dodatkowo po starcie serwera plugin przypisuje aliasy w `CommandMap` do swoich komend, dzięki czemu działają niezawodnie przed innymi pluginami.

---

## v1.3 (2026-12-02)

### Nowe funkcje
- **Opcja wyłączenia menu wyboru (`pages.selector.enabled`):**
  - Wyłączenie `pages.selector.enabled: false` pomija Selector i otwiera bezpośrednio pierwszy skonfigurowany enderchest z `pages.enderchests` (z zachowaniem kolejności definicji w configu, z obsługą uprawnień i `-unlock`).
  - Przycisk `mainmenu` w otwartym endercheście zamyka GUI, gdy Selector jest wyłączony.
- **Wyszukiwarka przedmiotów z poziomu GUI (`pages.enderchests.actions.search`):**
  - Nowy typ przycisku akcji `search` (`OAK_SIGN`), który otwiera natywną tabliczkę edycji tekstu w Minecrafcie (bez ProtocolLib i bez NMS, na tymczasowym bloku powietrza przywracanym natychmiast po wpisaniu frazy lub wyjściu).
  - Wyszukuje przedmioty po nazwie/ID materiału (np. `grass` -> `minecraft:grass_block`, `minecraft:tall_grass`) oraz po niepustym `displayname` we wszystkich dostępnych skrzyniach celu, z pominięciem zawartości Shulker Boxów.
  - Wyniki wypisywane są na czacie z konfigurowalnymi placeholderami (`%item_name%`, `%item_id%`, `%enderchest_id%`, `%enderchest_name%`, `%slot%`).
- **Globalna komenda `/aenderchest search` (`/aec search`) dla administratorów:**
  - Obsługa argumentów w dowolnej kolejności: fraza (lub przedmiot trzymany w łapce przy braku frazy), flaga strict (`-strict` / z `lang`) sprawdzająca pełną zgodność NBT/ItemMeta, oraz flaga shulker (`-seeinsideshulker` / z `lang`) przeszukująca również zawartość Shulker Boxów.
  - Asynchroniczne skanowanie bazy danych w paczkach (`DatabaseManager.loadChestsForBatch`) połączone ze stanem żywych ekwipunków, z konfigurowalnym BossBarem postępu przy dłuższych operacjach (`color`, `type`, `value`, `text` z `%time_elapsed%`, `%progress_searched%`, `%progress_total%`, `%progress_percentage%`).

### Zmiany w konfiguracji (v1.3)
- **`config.yml` (nowe klucze, `version: 1.3`):**
  - `pages.selector.enabled` (domyślnie: `true`)
  - `pages.enderchests.actions.search` (`material`, `displayname`, `lore`, `glowing`)
  - Domyślny układ `pages.enderchests.<id>` w świeżym configu ma przycisk `"search"` w slocie `48` (migrator dodaje tylko definicję akcji `actions.search` bez nadpisywania istniejących GUI graczy).
- **`lang/en.yml` i `lang/pl.yml` (nowe klucze):**
  - `commands.search`, `commands.search-strict`, `commands.search-shulker`
  - `messages.search.player.*` (`sign`, `not-found`, `success.*`)
  - `messages.search.admin.*` (`not-found`, `progress.bossbar.*`, `success.*`)
- **`plugin.yml` / `pom.xml`:**
  - Zaktualizowano `version` do `1.3`.

---

## v1.2.1 (2026-11-29)

### Poprawki błędów i stabilność (bez zmian w strukturze `config.yml` / `lang/*.yml` — pozostaje `version: 1.2`)
- **Kolejkowanie zapisu i eliminacja race condition (`MenuManager`, `EnderChestListener`, `Main`):**
  - Zapisy dla tej samej skrzyni (`uuid:chestId`) są serializowane przez `pendingSaves`, a odczyty w `openChest` i `openSelector` czekają na zakończenie trwających zapisów dla skrzyni/gracza przed pobraniem danych z bazy.
  - Usunięto podwójny zapis przy przełączaniu stron (`previous` / `next` / `mainmenu`) oraz zablokowano akcje na starym GUI w trakcie ładowania (`transitioningPlayers`).
  - `Main.onDisable()` czeka na trwające zapisy asynchroniczne przed zapisaniem otwartych skrzyń i zamknięciem puli połączeń.
- **Klonowanie `ItemStack[]` (`EnderChestHolder.snapshotContents`):**
  - Przed wysłaniem do wątku asynchronicznego każdy `ItemStack` jest klonowany (`.clone()`), co eliminuje współbieżny dostęp do żywych obiektów GUI.
- **Deduplikacja równoczesnego otwierania tej samej skrzyni (`MenuManager.openChest`):**
  - Ponowne sprawdzenie `activeInventories` na głównym wątku po odczycie z bazy gwarantuje współdzielenie jednego obiektu `Inventory` zamiast nadpisania drugiego.
- **Brak blokowania głównego wątku serwera (`EnderChestCommand`, `MenuManager`, `EnderChestListener`):**
  - Rozwiązywanie graczy offline (`Bukkit.getOfflinePlayer`, zapytania DB) oraz uprawnień LuckPerms (`loadUser().join()`) przeniesione do zadań asynchronicznych i cache'owane w `SelectorHolder` / `EnderChestHolder`.
- **Pula połączeń HikariCP (`DatabaseManager`):**
  - Zastąpiono pojedyncze `Connection` z `synchronized` pulą `HikariDataSource` (relokowaną do `hukalan.hucznyEnderChest.libs.hikari`; MySQL: 10 połączeń, H2: 5, SQLite: 1 + WAL/`busy_timeout`).
- **Drobne poprawki jakościowe:**
  - Czyszczenie `clickCooldowns` i stanu gracza na `PlayerQuitEvent`.
  - `ItemStackSerializer`: usunięcie martwego `nbtbytes:`, `try-with-resources`, logowanie przez logger pluginu zamiast `printStackTrace()`.
  - `UpdateChecker`: współdzielony `HttpClient` z timeoutem 10s i parsowanie JSON przez `Gson`.
  - `MenuManager.createDecorationItem`: `meta.addItemFlags(ItemFlag.values())`; ujednolicenie komunikatów po angielsku oraz poprawa nazw metod `getMsgUnknown*` w `ConfigManager`.

---

## v1.2 (2026-11-29)

### Nowe funkcje
- **Automatyczna migracja `config.yml` (`ConfigMigrator`):**
  - Wykrywanie wersji konfiguracji na podstawie pola `version` na początku pliku `config.yml` (brak pola `version` = `unknown`, czyli v1.0 / v1.1).
  - Pełny backup aktualnych plików konfiguracyjnych (`config.yml`, `database.yml`, `sounds.yml`, `lang/en.yml`, `lang/pl.yml`) do katalogu `plugins/HucznyEnderChest/backups/<wersja>/` (np. `backups/unknown/`).
  - Migracja tekstowa zachowująca oryginalne komentarze i formatowanie YAML.
- **Automatyczna migracja plików językowych (`LangMigrator`):**
  - Wykrywanie brakujących kluczy w sekcji `messages:` w `lang/en.yml` oraz `lang/pl.yml` i dopisywanie ich bez naruszania sekcji `commands:`.
- **bStats (`MetricsManager`):**
  - Integracja z bStats (`bstats-bukkit:3.1.0`, Service ID: `35737`), relokacja do `hukalan.hucznyEnderChest.libs.bstats`.
  - Wykresy własne (`SimplePie`): `database_type`, `enderchest_count`, `language`, `update_checker`.
- **Update Checker (`UpdateChecker`, `AdminJoinListener`):**
  - Asynchroniczne sprawdzanie najnowszej wersji poprzez Modrinth API (`https://api.modrinth.com/v2/project/hucznyenderchest/version`).
  - Logowanie wyniku w konsoli oraz powiadomienie administratorów online (`hucznyenderchest.admin`) i przy wejściu na serwer (z 2-sekundowym opóźnieniem).
- **Klikalne linki Markdown w wiadomościach (`ChatUtil`):**
  - Obsługa składni `[tekst](https://...)` z `ClickEvent.Action.OPEN_URL` oraz `HoverEvent.Action.SHOW_TEXT` dla graczy (oraz czytelnym fallbackiem `tekst (url)` w konsoli).
- **Ujednolicenie logów startowych i błędów po angielsku.**

### Zmiany w konfiguracji (v1.2)
- **`config.yml` (nowe klucze):**
  - `version: 1.2` (klucz główny na górze pliku)
  - `settings.update-checker.check-startup` (domyślnie: `true`)
  - `settings.update-checker.notify` (domyślnie: `true`)
- **`lang/en.yml` i `lang/pl.yml` (nowe klucze):**
  - `messages.update` (lista linii z placeholderami `{new}`, `{old}` oraz klikalnymi linkami do Modrinth i GitHub)
- **`plugin.yml` / `pom.xml`:**
  - Zaktualizowano `version` do `1.2`.

---

## v1.1

### Nowe funkcje i refaktoryzacja
- Wydzielenie tłumaczeń i nazw podkomend z `config.yml` do osobnych plików językowych `lang/en.yml` i `lang/pl.yml` (`settings.lang`).
- Wydzielenie konfiguracji bazy danych do `database.yml`.
- Wydzielenie konfiguracji dźwięków do `sounds.yml`.
- Komendy administracyjne (`/aec help`, `/aec migration`, `/aec reload`, flaga `-unlock`) wczytywane z pliku językowego (`commands.*`).
- Usunięcie przestarzałego systemu migracji `OLD` z poprzednich wydań.

### Struktura plików konfiguracyjnych (v1.1)
- **`config.yml` (bez pola `version`):**
  - `protect.switch-cooldown`, `protect.blacklist`
  - `settings.listen-to-block`, `settings.lang`
  - `pages.selector.*`, `pages.enderchests.*`
- **`database.yml`:** `type`, `file`, `connection.*`
- **`sounds.yml`:** `click-locked`, `open`, `close`, `next`, `previous`
- **`lang/en.yml`, `lang/pl.yml`:** `commands.*`, `messages.help`, `messages.usage.*`, `messages.database-not-loaded`, `messages.blacklist`, `messages.reload`, `messages.migration.*`, `messages.permission.*`

---

## v1.0

### Pierwsze wydanie
- System wieloskrzyń EnderChest z GUI wyboru (`Selector`) oraz osobnymi GUI dla poszczególnych skrzyń (`1..18+`).
- Obsługa baz danych `H2`, `SQLite` oraz `MySQL` (wraz z automatycznym ponawianiem połączenia MySQL i migracją danych między formatami przez `/aec migration`).
- Obsługa zakresów ID i slotów (`np. 0;44`, `1;3`), blacklisty itemów, cooldownu przełączania, kolorów `&` i hex `&#RRGGBB`, uprawnień podglądu i edycji cudzych skrzyń (`hucznyenderchest.others*`).
- Wszystko w pojedynczym pliku `config.yml` (bez `version`, przed wydzieleniem `database.yml`, `sounds.yml` i `lang/*.yml`).

---

## Ściągawka dla przyszłych migracji (`ConfigMigrator` / `LangMigrator`)

| Wersja | Wykrycie w `config.yml` | Dodane w `config.yml` | Dodane w `lang/*.yml` |
|---|---|---|---|
| `v1.0` / `v1.1` | brak klucza `version` (`unknown`) | struktura bazowa (`protect`, `settings.listen-to-block`, `settings.lang`, `pages`) | `commands.*`, `messages.help/usage/database-not-loaded/blacklist/reload/migration/permission` |
| `v1.2` / `v1.2.1` | `version: 1.2` | `version: 1.2`, `settings.update-checker.check-startup`, `settings.update-checker.notify` | `messages.update` |
| `v1.3` / `v1.3.1` | `version: 1.3` | `version: 1.3`, `pages.selector.enabled`, `pages.enderchests.actions.search` | `commands.search*`, `messages.search.*` |
