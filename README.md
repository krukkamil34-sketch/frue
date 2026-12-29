# SchematicBuilder AI

Mod kliencki Fabric do **Minecraft Java 1.21.4**. Wczytuje `.schem`, `.schematic` i `.litematic`, a potem steruje
Twoją postacią: chodzi, obraca się, wybiera bloki z ekwipunku i stawia je zwykłymi kliknięciami gracza.
Niczego nie wkleja do świata.

## Skąd wziąć plik .jar

**GitHub (bez instalowania czegokolwiek):** wrzuć ten folder do repozytorium. Zakładka **Actions** → **Zbuduj mod**
sama zbuduje mod, a gotowy plik będzie na dole strony przebiegu w sekcji *Artifacts*.

**Własny komputer:** zainstaluj Javę 21 i uruchom `gradlew.bat build` (Windows) albo `./gradlew build`.
Plik pojawi się w `build/libs/`.

## Instalacja

1. Zainstaluj Fabric Loader dla 1.21.4.
2. Do folderu `mods` wrzuć ten mod i **Fabric API** dla 1.21.4.

## Użycie

1. Wpisz `/schematicbuilder` albo naciśnij **K**.
2. **Wybierz plik...** otwiera okno systemowe. Możesz też przeciągnąć plik na panel albo wrzucić go do `.minecraft/schematics`.
3. **Miejsce budowy** ustawia położenie, obrót i odbicie. Zielony zarys w świecie pokazuje, gdzie stanie budowla.
4. **Materiały** pokazuje, czego brakuje. W trybie kreatywnym pomiń ten krok: bot sam bierze każdy potrzebny blok
   (także ziemię na rusztowania). W survivalu weź też około dwóch stosów ziemi na rusztowania.
5. **START**.

| Sterowanie | Działanie |
|---|---|
| K | panel |
| J | wstrzymaj / wznów |
| W A S D | natychmiast oddaje Ci sterowanie i wstrzymuje budowę |
| `/schematicbuilder start`, `pauza`, `stop` | to samo z czatu |

Postęp zapisuje się sam. Po powrocie do gry wybierz **Wznów poprzedni projekt**, potem **Wznów budowę**;
bot najpierw sprawdzi, co już stoi.

## Jak bot buduje

- Idzie warstwami od dołu; ozdoby (pochodnie, drzwi, znaki) stawia po ścianach.
- Kierunek schodów, drzwi, kłód czy obserwatorów ustala, pytając grę, co powstałoby po danym kliknięciu, i staje tam,
  skąd wyjdzie właściwy wariant.
- Gdy blok wisi w powietrzu albo jest za wysoko, stawia tymczasowe rusztowanie z ziemi i na końcu je zbiera.
- Gdy zabraknie materiału, sięga do shulkerów w ekwipunku, a jeśli i tam nie ma, czeka, aż go uzupełnisz.
- Zatrzymuje się przy niskim zdrowiu, śmierci, zmianie wymiaru i gdy serwer cofa stawiane bloki.

## Tryb kreatywny

- Bot lata, nie kuca i stawia nawet jeden blok na tick. Kucnie na moment tylko wtedy, gdy blok da się oprzeć wyłącznie
  o skrzynię lub stół, bo inaczej by je otworzył.
- W ciasnych miejscach (dwie kratki wysokości) na chwilę schodzi na nogi.
- Ustawienia „Tryb” i „Klik co” dotyczą wtedy tylko survivalu. Lot wyłączysz opcją „Lot w kreatywnym”.

## Czego nie zrobi

- Nie wylewa wody ani lawy, nie orze ziemi, nie sadzi kwiatów w doniczkach. Wypisuje to w **Problemy**.
- Nie odtwarza tekstu na tabliczkach ani zawartości skrzyń.
- W ciasnych wnętrzach może pominąć pojedyncze bloki lub zostawić resztki rusztowań. Lista z pozycjami jest w **Problemy**.

Na serwerach używaj tylko tam, gdzie automatyczne sterowanie jest dozwolone. Mod nie omija zabezpieczeń ani uprawnień.

## Kod

`core/` nie zależy od gry (pliki, trasy, podgląd) i ma testy w `src/test`. `plan/` zna bloki, `bot/` steruje postacią, `gui/` to okna.
