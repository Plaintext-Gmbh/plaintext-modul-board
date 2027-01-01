/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.security.ModulRolle;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.NoSuchElementException;

/** Bilder der Karten für den Browser (Karte 3451), mit der Anmeldung der Seite. deck holt sie über {@link BoardDeckController}. */
@RestController
@RequiredArgsConstructor
public class BoardAnhangController {

    private final BoardAnhangService anhaenge;
    private final PlaintextSecurity security;
    private final ModulRolle modulRolle;

    /** Fremd, unbekannt und ohne Recht am Board sehen gleich aus: 404. */
    @GetMapping("/board/api/anhaenge/{id}")
    public ResponseEntity<byte[]> bild(@PathVariable long id) {
        if (BoardSeiten.ROLLEN.stream().noneMatch(security::ifGranted) || !modulRolle.darf("board")) {
            return ResponseEntity.notFound().build();
        }
        try {
            return anhaenge.bild(id, security.getMandat());
        } catch (NoSuchElementException e) {
            return ResponseEntity.notFound().build();
        }
    }
}
