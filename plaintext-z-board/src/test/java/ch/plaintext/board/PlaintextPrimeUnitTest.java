package ch.plaintext.board;

import ch.plaintext.primeunit.PlaintextPrimeUnit;
import org.junit.jupiter.api.Test;

/** Seiten gegen die gemeinsamen Regeln (Karte 3166). Der Bestand steht in {@code primeunit-frozen.txt}. */
class PlaintextPrimeUnitTest {

    @Test
    void seitenHaltenDieRegelnEin() {
        PlaintextPrimeUnit.pruefe();
    }
}
