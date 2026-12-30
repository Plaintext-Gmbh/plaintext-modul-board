/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.skripte;

import java.time.Duration;

/**
 * Laufzeit mit mehr Zeit je Aufruf als auf der app (5 s): Auf einem ausgelasteten CI-Rechner dauert der erste, kalte Aufruf länger, daran
 * scheiterten die Releases 1.0.5 und 1.0.6. Liegt in diesem Package, weil nur hier der Konstruktor mit der Grenze sichtbar ist.
 */
public final class LangsameMaschine {

    private LangsameMaschine() {
    }

    public static SkriptLaufzeit laufzeit() {
        return new SkriptLaufzeit(Duration.ofMinutes(1));
    }
}
