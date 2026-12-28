package pl.schematicbuilder.core;

/** Uproszczony obraz świata dla wyszukiwania trasy. */
public interface Grid {
    byte OPEN = 0;    // można przejść
    byte LOW = 1;     // niska przeszkoda (płyta, dywan, łóżko) - stoi się na niej w tej samej komórce
    byte FULL = 2;    // można na tym stanąć
    byte BLOCKED = 3; // nie da się przejść ani stanąć (płot, szyba)
    byte CLIMB = 4;   // drabina, pnącza
    byte DOOR = 5;    // drzwi, które da się otworzyć ręką
    byte DANGER = 6;  // lawa, woda, ogień, kaktus...
    byte UNKNOWN = 7; // niezaładowany chunk albo poza dozwolonym obszarem

    byte cell(int x, int y, int z);

    /** Czy wolno tu postawić tymczasowy blok pomocniczy. */
    boolean canScaffold(int x, int y, int z);

    /** Czy wolno zniszczyć ten blok, żeby przejść. */
    boolean canBreak(int x, int y, int z);
}
