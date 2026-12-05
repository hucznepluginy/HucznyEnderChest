# 1.4:

### Przed zmianą

Usuwamy to co było jako nowy 1.3.1 i robimy pełną wersję 1.4
Pamiętaj o zmianie plugin.yml i builda, będzie nowa funkcja w config.yml więc zmień też version w config.yml

### 1 Zmiana

Dodatkowa konfiguracja do zarządzania priorytetem komendy /enderchest (lowest --> highest)
Uwzględnij migracje w config.yml

  # The bukkit priority of command /enderchest (if some other plugins are messing with it)
  command-priority: "HIGHEST"

Żeby poprawnie dodawało to do konfiguracji przy migracji configu

### 2 Zmiana

Nowy 'typ' bazy danych (ten przy /aec migrate) "VANILLA" który będzie czytał pliki enderchestów z głównego świata, więc jeśli ktoś dopiero wrzuca plugin to będzie miał możliwość przeniesienia, więc np /aec migrate Vanilla h2 - przejdzie
Ale vanilla będzie pierwszym typem który działa tylko w jedną stronę, więc z Vanilla -> H2 jest ok, z H2 -> Vanilla nie ok, bo vanilla ma zupelnie inna strukture i ma jednak tylko 27 slotow
Uwzglednij w version 1.4 nowe wiadomosci z lang oraz auto migracje tych plikow (messages.migration.known-errors.type-only-from)

### 3 Zmiana / poprawka (chyba ze juz jest)

Zauwazylem taki exploit '🛡️ Duplication Exploit Prevention: Native protection against disconnect exploits when admins inspect player inventories.' 
nie jestem pewien co on robi, ale chcialbym upewnic sie ze tutaj nic takigeo nie bedzie mialo miejsca

### 4 Zmiana

protect.open-cooldown - globalny cooldown na samo otwieranie jakiegokolwiek menu - nie dotyczy ZMIANY menu (np zmiana strony/powrot do glownego menu/otworzenie menu enderchest) tylko przy odpaleniu /ec lub kliknieciu w blok 
zawiera to nowy config.yml oraz nowe wiadomosci w lang

### 5 Zmiana:

dodatkowe limity enderchestow w konfiguracji oraz w lang
  # If player has an enderchest open, he can't use any commands
  disable-commands: true
  # If player has an enderchest open, he can't use chat
  # (only works if the event is not canceled)
  disable-chat: true
  # If player has an enderchest open, and he tries to walk the enderchest closes
  disable-walking: true
  # If player is in creative, he can't open any enderchests
  # also works if player originaly opened the enderchest in survival, then switched to creative in some way
  disable-creative: false

### 6 Zmiana:

nowa subkomenda "clear" (wyczysc)
/aec clear <nick> = czysci wszystkie enderchesty tego gracza
/aec clear * = czysci wszystkie enderchesty kazdego gracza (tylko konsola)
przeanalizuj zmiany w lang i uwzglednij je odpowiednio
z racji ze jest to rowniez pod /aec to ma te same permisje co reszta komend z /aec ALE * wymaga uzycia konsoli (rowniez jest wiadomosc pod to w lang)
uwzglednij to w nowej migracji konfiguracji

