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

    var lauf = null; // Karte 2920: langsames Scrollen der offenen Karte

    function laufStopp() {
        if (lauf) {
            window.cancelAnimationFrame(lauf.frame);
            lauf.ziel.removeEventListener('wheel', laufStopp);
            lauf.ziel.removeEventListener('pointerdown', laufStopp);
            lauf.ziel.removeEventListener('touchstart', laufStopp);
        }
        lauf = null;
    }

    function zuruecksetzen() {
        laufStopp();
        var alt = document.querySelectorAll('.pt-board-live, .pt-board-live-zu');
        for (var i = 0; i < alt.length; i++) {
            alt[i].classList.remove('pt-board-live', 'pt-board-live-zu');
        }
        // eine Vollansicht des Betrachters liegt als <dialog> im body und ueberlebt das Ajax-Update
        var voll = document.querySelectorAll('dialog.drawio-betrachter-vollansicht [data-drawio-betrachter]');
        for (var j = 0; voll.length && window.PlaintextDrawioBetrachter && j < voll.length; j++) {
            window.PlaintextDrawioBetrachter.fuer(voll[j]).schliessen();
        }
    }

    /** Karte 3343: ohne await vor writeText, Safari erlaubt das Kopieren nur direkt im Klick. */
    document.addEventListener('click', function (e) {
        var knopf = naechste(e.target, '.pt-board-kopieren-knopf');
        if (!knopf) {
            return;
        }
        var status = knopf.parentNode.querySelector('[role="status"]');
        var feld = knopf.parentNode.querySelector('input');
        function vonHand() {
            status.textContent = status.getAttribute('data-fehler');
            feld.hidden = false;
            feld.focus();
            feld.setSelectionRange(0, feld.value.length);
        }
        if (!navigator.clipboard) { // fehlt ohne https
            vonHand();
            return;
        }
        navigator.clipboard.writeText(feld.value).then(function () {
            feld.hidden = true;
            status.textContent = status.getAttribute('data-ok');
            window.setTimeout(function () {
                if (feld.hidden) {
                    status.textContent = '';
                }
            }, 2000);
        }, vonHand);
    });

    function gleich(a, b) {
        return String(a || '').trim().toLowerCase() === String(b || '').trim().toLowerCase();
    }

    /** Karte 2913/2920: zeigt, worueber die KI im Briefing spricht (args = Callback-Parameter von liveLesen). */
    window.PlaintextBoard = {
        zeigen: function (args) {
            if (!args || !args.zeige) {
                return;
            }
            zuruecksetzen();
            function passt(el) {
                var spalte = naechste(el, '[data-pt-spalte]');
                var lane = naechste(el, '[data-pt-lane]');
                return (!args.gruppe || el.getAttribute('data-pt-gruppe') === args.gruppe)
                    && (!args.spalte || (spalte && gleich(spalte.getAttribute('data-pt-spalte'), args.spalte)))
                    && (!args.lane || (lane && gleich(lane.getAttribute('data-pt-lane-titel'), args.lane)));
            }
            var wahl = args.karte ? '[data-pt-karte="' + args.karte + '"]'
                : args.gruppe ? '[data-pt-karte]' : args.spalte ? '[data-pt-spalte]' : args.lane ? '[data-pt-lane]' : null;
            var treffer = !wahl ? [] : Array.prototype.filter.call(document.querySelectorAll(wahl), function (el) {
                return args.karte || passt(el);
            });
            treffer.forEach(function (el) {
                el.classList.add('pt-board-live');
            });
            if (args.nurDas) {
                // alles zuklappen, was nicht zu Lane, Spalte und Gruppe gehoert
                var zu = [];
                if (args.lane) {
                    zu = zu.concat(Array.prototype.slice.call(document.querySelectorAll('[data-pt-lane]')).filter(function (l) {
                        return !gleich(l.getAttribute('data-pt-lane-titel'), args.lane);
                    }));
                }
                if (args.spalte) {
                    zu = zu.concat(Array.prototype.slice.call(document.querySelectorAll('[data-pt-spalte]')).filter(function (s) {
                        return !gleich(s.getAttribute('data-pt-spalte'), args.spalte);
                    }));
                }
                if (args.gruppe) {
                    zu = zu.concat(Array.prototype.slice.call(document.querySelectorAll('[data-pt-karte]')).filter(function (k) {
                        return k.getAttribute('data-pt-gruppe') !== args.gruppe;
                    }));
                }
                zu.forEach(function (el) {
                    el.classList.add('pt-board-live-zu');
                });
            }
            if (window.PlaintextDrawioBetrachter) { // p:poll global=false löst pfAjaxComplete nicht aus
                window.PlaintextDrawioBetrachter.alle(document);
            }
            var dialog = window.PrimeFaces && window.PrimeFaces.widgets.karteDlg;
            if (dialog && args.oeffnen) {
                dialog.show();
                if (args.element || args.vollbild) {
                    grafik(args.element, !!args.vollbild, 20);
                }
                if (args.abschnitt || args.scrollen) {
                    inKarte(dialog, args.abschnitt, args.scrollen);
                }
            } else if (dialog) {
                dialog.hide();
            }
            if (treffer[0] && !args.oeffnen) {
                treffer[0].scrollIntoView({block: 'center', inline: 'center', behavior: 'smooth'});
            }
        }
    };

    /** Springt in der offenen Karte zur Ueberschrift mit diesem Text und/oder scrollt langsam (Pixel je Sekunde). */
    function inKarte(dialog, abschnitt, tempo) {
        var box = dialog.content && dialog.content[0];
        if (!box) {
            return;
        }
        if (abschnitt) {
            var such = String(abschnitt).trim().toLowerCase();
            var h = Array.prototype.filter.call(box.querySelectorAll('h1, h2, h3, h4, h5, h6'), function (el) {
                return el.textContent.toLowerCase().indexOf(such) >= 0;
            })[0];
            if (h) {
                box.scrollTop += h.getBoundingClientRect().top - box.getBoundingClientRect().top - 8;
            }
        }
        if (tempo > 0) {
            lauf = {ziel: box, frame: 0, zeit: null, rest: 0};
            box.addEventListener('wheel', laufStopp, {passive: true});
            box.addEventListener('pointerdown', laufStopp);
            box.addEventListener('touchstart', laufStopp, {passive: true});
            var schritt = function (t) {
                if (!lauf || lauf.ziel !== box) {
                    return;
                }
                if (lauf.zeit !== null) {
                    lauf.rest += tempo * (t - lauf.zeit) / 1000;
                    var px = Math.floor(lauf.rest);
                    lauf.rest -= px;
                    box.scrollTop += px;
                }
                lauf.zeit = t;
                if (box.scrollTop + box.clientHeight >= box.scrollHeight - 1) {
                    laufStopp();
                    return;
                }
                lauf.frame = window.requestAnimationFrame(schritt);
            };
            lauf.frame = window.requestAnimationFrame(schritt);
        }
    }

    /** Entfernt aus einem SVG des Servers alles, was Code ausfuehren koennte (Skripte, on*-Attribute, javascript:). */
    function entschaerfen(svg) {
        var alle = [svg].concat(Array.prototype.slice.call(svg.querySelectorAll('*')));
        alle.forEach(function (el) {
            if (/^script$/i.test(el.localName)) {
                el.remove();
                return;
            }
            Array.prototype.slice.call(el.attributes).forEach(function (a) {
                var wert = String(a.value).replace(/\s+/g, '').toLowerCase();
                if (/^on/i.test(a.localName) || ((a.localName === 'href' || a.localName === 'src')
                        && /^(javascript|data:text\/html)/.test(wert))) {
                    el.removeAttributeNode(a);
                }
            });
        });
        return svg;
    }

    /**
     * Der Betrachter findet benannte Elemente nur in einem eingebetteten svg, die Karte zeigt aber ein img
     * (Karte 2920, Zoom ging nie). Ersetzt das img durch das SVG desselben Diagramms; liefert die Huelle.
     */
    function einbetten(huelle) {
        var img = huelle.querySelector('img');
        var src = img && img.getAttribute('src');
        if (!src || !/drawio\/api\/diagramme\/\d+\/bild/.test(src) || !window.fetch || !window.DOMParser) {
            return Promise.resolve(huelle);
        }
        if (!huelle.__svg) {
            huelle.__svg = fetch(img.src, {credentials: 'same-origin'}).then(function (r) {
                return r.ok && /svg/.test(r.headers.get('Content-Type') || '') ? r.text() : null;
            }).then(function (text) {
                var doc = text && new DOMParser().parseFromString(text, 'image/svg+xml');
                var svg = doc && doc.documentElement;
                if (!svg || svg.localName !== 'svg' || doc.getElementsByTagName('parsererror').length) {
                    return huelle;
                }
                var neu = document.createElement('span');
                neu.setAttribute('data-drawio-betrachter', 'true');
                ['border', 'borderRadius', 'background'].forEach(function (k) {
                    neu.style[k] = huelle.style[k];
                });
                neu.appendChild(document.importNode(entschaerfen(svg), true));
                huelle.replaceWith(neu);
                return neu;
            }).catch(function () {
                return huelle;
            });
        }
        return huelle.__svg;
    }

    /** Grafik der offenen Karte auf ein Element zoomen und/oder im Vollbild zeigen, sobald sie geladen ist. */
    function grafik(name, vollbild, versuche) {
        var b = window.PlaintextDrawioBetrachter;
        var els = Array.prototype.slice.call(document.querySelectorAll('[id="bf:karteDetail"] [data-drawio-betrachter]'));
        // das Kontextdiagramm kommt per fetch nach; ohne Betrachter oder Grafik spaeter nochmals
        if (!b || !els.length) {
            if (versuche > 0) {
                window.setTimeout(function () {
                    grafik(name, vollbild, versuche - 1);
                }, 250);
            }
            return;
        }
        if (!name) {
            b.fuer(els[0]).vollansicht();
            return;
        }
        Promise.all(els.map(einbetten)).then(function (huellen) {
            for (var i = 0; i < huellen.length; i++) {
                var sicht = b.fuer(huellen[i]);
                if (sicht.zeige({element: name})) {
                    if (vollbild) {
                        sicht.vollansicht();
                        sicht.zeige({element: name});
                    } else {
                        huellen[i].scrollIntoView({block: 'center'});
                    }
                    return;
                }
            }
            if (versuche > 0) {
                window.setTimeout(function () {
                    grafik(name, vollbild, versuche - 1);
                }, 250);
            }
        });
    }

    function raeumen() {
        var markiert = document.querySelectorAll('.pt-board-ziel, .pt-board-davor');
        for (var i = 0; i < markiert.length; i++) {
            markiert[i].classList.remove('pt-board-ziel', 'pt-board-davor');
        }
    }
})();
