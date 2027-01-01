/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.web.Meldung;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.NoSuchElementException;

/** Erzeugt und widerruft die Zugänge fremder Anwendungen, nur ROOT in einer echten Anmeldung. */
@Controller
@RequiredArgsConstructor
@RequestMapping(BoardFeedbackZugaengeSeite.ADRESSE)
public class BoardFeedbackZugaengeSeite {

    static final String ADRESSE = "/board-feedback-zugaenge.html";

    private final BoardFeedbackZugaenge zugaenge;
    private final BoardProzessService prozesse;
    private final PlaintextSecurity security;

    @ModelAttribute
    void pruefe() {
        if (!prozesse.darfAusnahme()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @GetMapping
    String zeige(Model model) {
        return seite("", 0, model);
    }

    private String seite(String name, long board, Model model) {
        model.addAttribute("adresse", ADRESSE).addAttribute("zugaenge", zugaenge.liste()).addAttribute("ziele", zugaenge.ziele())
                .addAttribute("umgebung", zugaenge.ausUmgebung()).addAttribute("name", name).addAttribute("board", board);
        return "board/feedback-zugaenge";
    }

    /** Das Token steht nur in dieser einen Antwort. Darum keine Weiterleitung: Sie legte es in der Sitzung ab. */
    @PostMapping(params = "aktion=erzeugen")
    String erzeugen(@RequestParam(defaultValue = "") String name, @RequestParam(defaultValue = "0") long board, Model model, HttpServletResponse antwort) {
        antwort.setHeader("Cache-Control", "no-store");
        try {
            model.addAttribute("token", zugaenge.erzeuge(name, board, security.getUser()));
        } catch (IllegalArgumentException e) {
            model.addAttribute("meldung", Meldung.fehler("Nicht erzeugt", e.getMessage()));
            return seite(name, board, model);
        }
        return seite("", 0, model);
    }

    @PostMapping(params = "aktion=widerrufen")
    String widerrufen(@RequestParam long id, RedirectAttributes ziel) {
        try {
            zugaenge.widerrufe(id, security.getUser());
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, null, e);
        }
        ziel.addFlashAttribute("meldung", Meldung.info("Zugang widerrufen"));
        return "redirect:" + ADRESSE;
    }
}
