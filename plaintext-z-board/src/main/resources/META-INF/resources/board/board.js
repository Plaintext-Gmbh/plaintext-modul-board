/*
 * Drag and Drop des Kanban-Boards (board.xhtml, Karte 2193 Phase 4). HTML5-DnD:
 * Karten tragen data-pt-karte, Spalten data-pt-stack; der Drop ruft den p:remoteCommand
 * «verschieben» mit karte/ziel/vor auf. Anbindung ueber Klassen/Attribute statt fester IDs,
 * damit mehrere Spalten und zwei Boards auf einer Seite nebeneinander laufen.
 * Karte 2859: «vor» = Karte, vor die die gezogene kommt (leer = ans Ende) — so priorisiert Ziehen
 * auch innerhalb der Spalte. Touch feuert kein DnD: dort hebt ein langer Druck die Karte an.
 */
(function () {
    'use strict';

    function naechste(el, sel) {
        return el && el.closest ? el.closest(sel) : null;
    }

    /** Erste Karte der Spalte, deren Mitte unter y liegt (ohne die gezogene) — null = ans Ende. */
    function vorKarte(spalte, y, gezogen) {
        var karten = spalte.querySelectorAll('.pt-board-karte');
        for (var i = 0; i < karten.length; i++) {
            if (karten[i] === gezogen) {
                continue;
            }
            var r = karten[i].getBoundingClientRect();
            if (y < r.top + r.height / 2) {
                return karten[i];
            }
        }
        return null;
    }

    /** Swimlane der Spalte (Karte 2914): Tag-Id, 0 = «Ohne Thema», leer = Board ohne Lanes. */
    function lane(spalte) {
        var l = naechste(spalte, '[data-pt-lane]');
        return l ? l.getAttribute('data-pt-lane') : '';
    }

    function markieren(spalte, vor) {
        raeumen();
        spalte.classList.add('pt-board-ziel');
        if (vor) {
            vor.classList.add('pt-board-davor');
        }
    }

    function senden(karteId, spalte, vor) {
        raeumen();
        if (karteId && typeof window.verschieben === 'function') {
            // remoteCommand wandelt ein {k: v}-Objekt selbst in Params um
            window.verschieben({
                karte: karteId,
                ziel: spalte.getAttribute('data-pt-stack'),
                lane: lane(spalte),
                vor: vor ? vor.getAttribute('data-pt-karte') : ''
            });
        }
    }

    var gezogen = null;

    document.addEventListener('dragstart', function (e) {
        var karte = naechste(e.target, '.pt-board-karte');
        if (!karte || !e.dataTransfer) {
            return;
        }
        e.dataTransfer.setData('text/plain', karte.getAttribute('data-pt-karte'));
        e.dataTransfer.effectAllowed = 'move';
        karte.classList.add('pt-board-zieht');
        gezogen = karte;
    });

    document.addEventListener('dragend', function (e) {
        var karte = naechste(e.target, '.pt-board-karte');
        if (karte) {
            karte.classList.remove('pt-board-zieht');
        }
        gezogen = null;
        raeumen();
    });

    document.addEventListener('dragover', function (e) {
        var spalte = naechste(e.target, '.pt-board-spalte');
        if (!spalte || !e.dataTransfer) {
            return;
        }
        // Ohne preventDefault feuert kein drop (HTML5-Regel).
        e.preventDefault();
        e.dataTransfer.dropEffect = 'move';
        markieren(spalte, vorKarte(spalte, e.clientY, gezogen));
    });

    document.addEventListener('drop', function (e) {
        var spalte = naechste(e.target, '.pt-board-spalte');
        if (!spalte || !e.dataTransfer) {
            return;
        }
        e.preventDefault();
        senden(e.dataTransfer.getData('text/plain'), spalte, vorKarte(spalte, e.clientY, gezogen));
    });

    // ── Touch: langer Druck (500 ms ohne Bewegung) hebt die Karte an, Loslassen legt sie ab ──
    var druck = null;

    function druckEnde() {
        if (druck) {
            clearTimeout(druck.timer);
            druck.karte.classList.remove('pt-board-touch');
        }
        druck = null;
        raeumen();
    }

    document.addEventListener('touchstart', function (e) {
        var karte = naechste(e.target, '.pt-board-karte');
        if (!karte || e.touches.length !== 1) {
            return;
        }
        var t = e.touches[0];
        druck = {karte: karte, x: t.clientX, y: t.clientY, aktiv: false};
        druck.timer = setTimeout(function () {
            if (druck) {
                druck.aktiv = true;
                karte.classList.add('pt-board-touch');
                if (navigator.vibrate) {
                    navigator.vibrate(20);
                }
            }
        }, 500);
    }, {passive: true});

    document.addEventListener('touchmove', function (e) {
        if (!druck) {
            return;
        }
        var t = e.touches[0];
        if (!druck.aktiv) {
            // Bewegung vor Ablauf = Scrollen, kein Anheben
            if (Math.abs(t.clientX - druck.x) > 10 || Math.abs(t.clientY - druck.y) > 10) {
                druckEnde();
            }
            return;
        }
        e.preventDefault();
        var spalte = naechste(document.elementFromPoint(t.clientX, t.clientY), '.pt-board-spalte');
        if (spalte) {
            markieren(spalte, vorKarte(spalte, t.clientY, druck.karte));
        }
    }, {passive: false});

    document.addEventListener('touchend', function (e) {
        if (!druck) {
            return;
        }
        if (druck.aktiv) {
            e.preventDefault(); // kein Klick danach (wuerde das Kartendetail oeffnen)
            var t = e.changedTouches[0];
            var spalte = naechste(document.elementFromPoint(t.clientX, t.clientY), '.pt-board-spalte');
            if (spalte) {
                senden(druck.karte.getAttribute('data-pt-karte'), spalte,
                    vorKarte(spalte, t.clientY, druck.karte));
            }
        }
        druckEnde();
    }, {passive: false});

    document.addEventListener('touchcancel', druckEnde);

    // Karte 2914/2915: nach jedem Ajax-Update neue Diagramme an den Betrachter des drawio-Moduls geben
    if (window.jQuery) {
        window.jQuery(document).on('pfAjaxComplete', function () {
            if (window.PlaintextDrawioBetrachter) {
                window.PlaintextDrawioBetrachter.alle(document);
            }
        });
    }

    /** Karte 2913: zeigt, worueber die KI im Briefing spricht (args = Callback-Parameter von liveLesen). */
    window.PlaintextBoard = {
        zeigen: function (args) {
            if (!args || !args.zeige) {
                return;
            }
            var alt = document.querySelectorAll('.pt-board-live');
            for (var i = 0; i < alt.length; i++) {
                alt[i].classList.remove('pt-board-live');
            }
            var wahl = args.karte ? '[data-pt-karte="' + args.karte + '"]'
                : args.gruppe ? '[data-pt-karte]' : '[data-pt-spalte]';
            var treffer = Array.prototype.filter.call(document.querySelectorAll(wahl), function (el) {
                var spalte = naechste(el, '[data-pt-spalte]');
                return (args.karte || !args.gruppe || el.getAttribute('data-pt-gruppe') === args.gruppe)
                    && (args.karte || !args.spalte || spalte.getAttribute('data-pt-spalte') === args.spalte)
                    && (args.karte || args.gruppe || args.spalte);
            });
            treffer.forEach(function (el) {
                el.classList.add('pt-board-live');
            });
            if (window.PlaintextDrawioBetrachter) { // p:poll global=false löst pfAjaxComplete nicht aus
                window.PlaintextDrawioBetrachter.alle(document);
            }
            var dialog = window.PrimeFaces && window.PrimeFaces.widgets.karteDlg;
            if (dialog && args.oeffnen) {
                dialog.show();
                if (args.element) {
                    element(args.element, 20);
                }
            } else if (dialog) {
                dialog.hide();
            }
            if (treffer[0] && !args.oeffnen) {
                treffer[0].scrollIntoView({block: 'center', inline: 'center', behavior: 'smooth'});
            }
        }
    };

    /** Zoomt die Grafik der offenen Karte auf ein benanntes Element, sobald sie geladen ist. */
    function element(name, versuche) {
        var b = window.PlaintextDrawioBetrachter;
        var els = document.querySelectorAll('[id="bf:karteDetail"] [data-drawio-betrachter]');
        for (var i = 0; b && i < els.length; i++) {
            var sicht = b.fuer(els[i]);
            if (sicht && sicht.zeige({element: name})) {
                els[i].scrollIntoView({block: 'center'});
                return;
            }
        }
        if (versuche > 0) {
            window.setTimeout(function () {
                element(name, versuche - 1);
            }, 250);
        }
    }

    function raeumen() {
        var markiert = document.querySelectorAll('.pt-board-ziel, .pt-board-davor');
        for (var i = 0; i < markiert.length; i++) {
            markiert[i].classList.remove('pt-board-ziel', 'pt-board-davor');
        }
    }
})();
