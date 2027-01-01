/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Bilder an Karten (Karte 3451): sichtbar nur, wer die Karte im eigenen Mandat sieht. */
@Service
@RequiredArgsConstructor
public class BoardAnhangService {

    private final BoardAnhangRepository anhaenge;
    private final BoardZugriff zugriff;

    /** {@code endung} für den Dateinamen: png oder jpg. */
    public record Kopf(long id, String endung) {
    }

    @Transactional(readOnly = true)
    public List<Kopf> liste(long karte, String mandat) {
        zugriff.board(zugriff.card(karte).getBoard().getId(), mandat);
        return anhaenge.findKoepfe(karte).stream().map(k -> new Kopf(k.getId(), endung(k.getTyp()))).toList();
    }

    /** Das Bild als Antwort: fester Typ, kein Raten im Browser, direkt geöffnet ohne Skript. */
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> bild(long id, String mandat) {
        BoardAnhang a = zugriff.anhang(id);
        zugriff.board(a.getCard().getBoard().getId(), mandat);
        boolean png = BoardBild.PNG.equals(a.getTyp());
        return ResponseEntity.ok().contentType(png ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG)
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename("karte-" + a.getCard().getId() + "-" + id + "." + endung(a.getTyp())).build().toString())
                .body(a.getDaten());
    }

    @Transactional
    public void anlegen(BoardCard karte, BoardBild bild) {
        BoardAnhang a = new BoardAnhang();
        a.setCard(karte);
        a.setMandat(karte.getBoard().getMandat());
        a.setTyp(bild.typ());
        a.setDaten(bild.daten());
        anhaenge.save(a);
    }

    private static String endung(String typ) {
        return BoardBild.PNG.equals(typ) ? "png" : "jpg";
    }
}
