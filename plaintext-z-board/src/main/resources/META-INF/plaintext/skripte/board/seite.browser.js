/* Alles, was nur der Browser kann: Karten ziehen (Maus und langer Druck), bereinigtes Markdown einsetzen, Live-Anzeige, Kopieren,
   Bilder gross. Gebunden an Klassen und Attribute am document, htmx tauscht die Teile darunter aus. */
(function () {
    'use strict';
    // htmx führt die Skripte nach jedem Austausch des Inhalts neu aus, die Zuhörer sollen aber nur einmal da sein.
    if (window.bdSeite) { return; }
    window.bdSeite = true;

    function alle(wahl, in_) { return Array.prototype.slice.call((in_ || document).querySelectorAll(wahl)); }
    function naechste(el, wahl) { return el && el.closest ? el.closest(wahl) : null; }

    // ---- Austausch durch htmx ----

    var vorher = null, zuletzt = null; // Scrollstand und Fokus vor dem Austausch; zuletzt geöffnete Karte

    /** Der Server schickt für den Dialog nur den Dialog, nicht das ganze Board dahinter. */
    document.addEventListener('htmx:configRequest', function (e) {
        if (e.detail.target && e.detail.target.id === 'bd-dialog' && e.detail.verb === 'get') { e.detail.parameters.teil = 'dialog'; }
        // Eine unveränderte Beschreibung bleibt hier: der Server hat sie, und ab etwa 1 MB nähme er das Formular nicht mehr an.
        var text = document.getElementById('bd-text');
        if (text && text.dataset.bdGleich === 'true' && text.value === text.defaultValue && naechste(e.detail.elt, '#bd-formular')) {
            delete e.detail.parameters.text;
        }
    });
    document.addEventListener('htmx:beforeHistoryUpdate', function (e) {
        var h = e.detail.history;
        if (h && h.path) { h.path = h.path.replace(/([?&])teil=dialog(&|$)/, function (m, vor, nach) { return nach ? vor : ''; }); }
    });

    document.addEventListener('htmx:beforeSwap', function (e) {
        var id = e.detail.target.id, x = e.detail.xhr;
        if (/^bd-/.test(id) && x.status < 400 && x.responseText.indexOf('id="' + id + '"') < 0) { // abgemeldet: richtig dorthin gehen
            e.detail.shouldSwap = false;
            window.location.assign(x.responseURL);
            return;
        }
        if (id === 'bd-live') { return; }
        var lanes = document.querySelector('.bd-lanes'), dialog = document.querySelector('#bd-dialog dialog[open]');
        vorher = {links: lanes ? lanes.scrollLeft : 0, oben: dialog ? dialog.scrollTop : null, fokus: document.activeElement && document.activeElement.id};
    });

    document.addEventListener('htmx:afterSettle', function () {
        einsetzen();
        if (vorher) {
            var lanes = document.querySelector('.bd-lanes'), dialog = document.querySelector('#bd-dialog dialog[open]');
            if (lanes) { lanes.scrollLeft = vorher.links; }
            var ziel = dialog ? vorher.oben !== null && vorher.fokus : zuletzt; // geschlossen: zurück zur Karte
            ziel = ziel && document.getElementById(ziel);
            if (ziel && (dialog ? dialog.contains(ziel) : document.activeElement === document.body)) { ziel.focus({preventScroll: true}); }
            if (dialog && vorher.oben !== null) { dialog.scrollTop = vorher.oben; }
            vorher = null;
        }
        neuesZeigen();
    });

    /** Markdown kommt fertig bereinigt vom Server (BoardMarkdownService). Danach bekommt der Betrachter des drawio-Moduls die Bilder. */
    function einsetzen() {
        alle('[data-bd-html]').forEach(function (el) {
            el.innerHTML = el.getAttribute('data-bd-html');
            el.removeAttribute('data-bd-html');
        });
        if (window.PlaintextDrawioBetrachter) { window.PlaintextDrawioBetrachter.alle(document); }
    }

    // ---- Karten ziehen ----

    var gezogen = null, druck = null;

    /** Erste Karte der Spalte, deren Mitte unter y liegt, ohne die gezogene; null = ans Ende. */
    function vorKarte(spalte, y, ohne) {
        return alle('.bd-karte', spalte).filter(function (k) {
            var r = k.getBoundingClientRect();
            return k !== ohne && y < r.top + r.height / 2;
        })[0] || null;
    }

    function raeumen() {
        alle('.bd-ziel, .bd-davor').forEach(function (el) { el.classList.remove('bd-ziel', 'bd-davor'); });
    }

    function markieren(spalte, vor) {
        raeumen();
        spalte.classList.add('bd-ziel');
        if (vor) { vor.classList.add('bd-davor'); }
    }

    function senden(karte, spalte, vor) {
        raeumen();
        var f = document.getElementById('bd-ziehen'), lane = naechste(spalte, '[data-bd-lane]');
        if (!f || !/^\d+$/.test(karte)) { return; }
        f.elements.karteId.value = karte;
        f.elements.ziel.value = spalte.dataset.bdZiel;
        f.elements.vor.value = vor ? vor.dataset.bdKarte : '';
        f.elements.laneId.value = lane ? lane.dataset.bdLane : '';
        f.requestSubmit();
    }

    document.addEventListener('dragstart', function (e) {
        var karte = naechste(e.target, '.bd-karte');
        if (!karte || !e.dataTransfer) { return; }
        e.dataTransfer.setData('text/plain', karte.dataset.bdKarte);
        e.dataTransfer.effectAllowed = 'move';
        karte.classList.add('bd-zieht');
        gezogen = karte;
    });
    document.addEventListener('dragend', function () {
        if (gezogen) { gezogen.classList.remove('bd-zieht'); }
        gezogen = null;
        raeumen();
    });
    document.addEventListener('dragover', function (e) {
        var spalte = gezogen && naechste(e.target, '.bd-spalte');
        if (!spalte) { return; }
        e.preventDefault(); // sonst gibt es kein drop
        e.dataTransfer.dropEffect = 'move';
        markieren(spalte, vorKarte(spalte, e.clientY, gezogen));
    });
    document.addEventListener('drop', function (e) {
        var spalte = gezogen && naechste(e.target, '.bd-spalte');
        if (!spalte) { return; }
        e.preventDefault();
        senden(gezogen.dataset.bdKarte, spalte, vorKarte(spalte, e.clientY, gezogen));
    });

    // Touch kennt kein Ziehen: 500 ms ohne Bewegung heben die Karte an, Loslassen legt sie ab.
    function druckEnde() {
        if (druck) {
            clearTimeout(druck.timer);
            druck.karte.classList.remove('bd-touch');
        }
        druck = null;
        raeumen();
    }
    function spalteUnter(t) { return naechste(document.elementFromPoint(t.clientX, t.clientY), '.bd-spalte'); }

    document.addEventListener('touchstart', function (e) {
        var karte = naechste(e.target, '.bd-karte');
        if (!karte || e.touches.length !== 1) { return; }
        druck = {karte: karte, x: e.touches[0].clientX, y: e.touches[0].clientY, aktiv: false};
        druck.timer = setTimeout(function () {
            if (!druck) { return; }
            druck.aktiv = true;
            karte.classList.add('bd-touch');
            if (navigator.vibrate) { navigator.vibrate(20); }
        }, 500);
    }, {passive: true});
    document.addEventListener('touchmove', function (e) {
        if (!druck) { return; }
        var t = e.touches[0];
        if (!druck.aktiv) {
            if (Math.abs(t.clientX - druck.x) > 10 || Math.abs(t.clientY - druck.y) > 10) { druckEnde(); } // Scrollen
            return;
        }
        e.preventDefault();
        var spalte = spalteUnter(t);
        if (spalte) { markieren(spalte, vorKarte(spalte, t.clientY, druck.karte)); }
    }, {passive: false});
    document.addEventListener('touchend', function (e) {
        if (druck && druck.aktiv) {
            e.preventDefault(); // kein Klick danach, er öffnete die Karte
            var t = e.changedTouches[0], spalte = spalteUnter(t);
            if (spalte) { senden(druck.karte.dataset.bdKarte, spalte, vorKarte(spalte, t.clientY, druck.karte)); }
        }
        druckEnde();
    }, {passive: false});
    document.addEventListener('touchcancel', druckEnde);

    // ---- Kartendialog ----

    document.addEventListener('click', function (e) {
        var karte = naechste(e.target, '.bd-kartentitel');
        if (karte) { zuletzt = karte.id; }
        if (naechste(e.target, '[data-bd-bilder]')) { document.querySelector('.bd-bilder').showModal(); }
        var knopf = naechste(e.target, '[data-bd-kopieren]');
        if (knopf) { kopieren(knopf.parentNode.querySelector('input'), knopf.parentNode.querySelector('[role="status"]')); }
    });

    /** Karte 3343: ohne await vor writeText, Safari erlaubt das Kopieren nur direkt im Klick. */
    function kopieren(feld, status) {
        function vonHand() {
            status.textContent = status.dataset.fehler;
            feld.hidden = false;
            feld.focus();
            feld.select();
        }
        if (!navigator.clipboard) { // fehlt ohne https
            vonHand();
            return;
        }
        navigator.clipboard.writeText(feld.value).then(function () {
            feld.hidden = true;
            status.textContent = status.dataset.ok;
            setTimeout(function () { if (feld.hidden) { status.textContent = ''; } }, 2000);
        }, vonHand);
    }

    // Enter im Feld «Neues Tag» legt das Tag an, statt die ganze Karte zu speichern.
    document.addEventListener('keydown', function (e) {
        if (e.key === 'Enter' && e.target.dataset && e.target.dataset.bdEnter) {
            e.preventDefault();
            document.getElementById(e.target.dataset.bdEnter).click();
        }
    });

    // ---- Live-Anzeige: zeigt, worüber die KI im Briefing spricht (Karte 2913, 2920) ----

    /** Schreibt hier jemand? Dann bleiben Dialog und Feld stehen, nur das Board lädt. */
    function inArbeit() {
        var text = document.getElementById('bd-text');
        return !!text && !text.hidden || document.activeElement.matches('input[type=text], input[type=search], textarea')
            || alle('#bd-formular input[type=text], #bd-formular textarea').some(function (f) { return f.value !== f.defaultValue; });
    }

    function neuesZeigen() {
        var takt = document.querySelector('.bd-takt[data-laden]');
        if (!takt) { return; }
        var zeige = Object.assign({}, takt.dataset), bleibt = inArbeit(), ziel = bleibt ? '#bd-spalten' : '#inhalt';
        takt.removeAttribute('data-laden');
        window.htmx.ajax('GET', zeige.laden, {target: ziel, select: ziel, swap: 'outerHTML show:none'}).then(function () {
            if (!bleibt) { window.history.replaceState(window.history.state, '', zeige.laden); }
            zeigen(zeige, bleibt);
        });
    }

    function gleich(a, b) { return String(a || '').trim().toLowerCase() === String(b || '').trim().toLowerCase(); }

    function zeigen(z, bleibt) {
        laufStopp();
        // eine Vollansicht des Betrachters liegt als dialog im body und überlebt den Austausch
        alle('dialog.drawio-betrachter-vollansicht [data-drawio-betrachter]').forEach(function (el) {
            if (window.PlaintextDrawioBetrachter) { window.PlaintextDrawioBetrachter.fuer(el).schliessen(); }
        });
        function passt(el) {
            var spalte = naechste(el, '[data-bd-spalte]'), lane = naechste(el, '[data-bd-lane]');
            return (!z.gruppe || el.dataset.bdGruppe === z.gruppe) && (!z.spalte || spalte && gleich(spalte.dataset.bdSpalte, z.spalte))
                && (!z.lane || lane && gleich(lane.dataset.bdLaneTitel, z.lane));
        }
        var wahl = z.gruppe ? '[data-bd-karte]' : z.spalte ? '[data-bd-spalte]' : z.lane ? '[data-bd-lane]' : null;
        var treffer = z.karte ? alle('[data-bd-karte="' + z.karte + '"]') : wahl ? alle(wahl).filter(passt) : [];
        treffer.forEach(function (el) { el.classList.add('bd-live'); });
        if (z.nurDas === 'true') { // alles zuklappen, was nicht zu Lane, Spalte und Gruppe gehört
            alle('[data-bd-lane]').filter(function (l) { return z.lane && !gleich(l.dataset.bdLaneTitel, z.lane); })
                .concat(alle('[data-bd-spalte]').filter(function (s) { return z.spalte && !gleich(s.dataset.bdSpalte, z.spalte); }))
                .concat(alle('[data-bd-karte]').filter(function (k) { return z.gruppe && k.dataset.bdGruppe !== z.gruppe; }))
                .forEach(function (el) { el.classList.add('bd-live-zu'); });
        }
        if (z.oeffnen === 'true' && !bleibt) {
            if (z.element || z.vollbild === 'true') { grafik(z.element, z.vollbild === 'true', 20); }
            if (z.abschnitt || z.scrollen) { inKarte(z.abschnitt, Number(z.scrollen)); }
        } else if (treffer[0]) {
            treffer[0].scrollIntoView({block: 'center', inline: 'center', behavior: 'smooth'});
        }
    }

    var lauf = null; // langsames Scrollen der offenen Karte, jeder Griff hält es an

    function laufStopp() {
        if (lauf) {
            cancelAnimationFrame(lauf.frame);
            ['wheel', 'pointerdown', 'touchstart'].forEach(function (n) { lauf.box.removeEventListener(n, laufStopp); });
        }
        lauf = null;
    }

    /** Springt in der offenen Karte zur Überschrift mit diesem Text und scrollt langsam (Pixel je Sekunde). */
    function inKarte(abschnitt, tempo) {
        var box = document.querySelector('#bd-dialog dialog[open]');
        if (!box) { return; }
        if (abschnitt) {
            var h = alle('h1, h2, h3, h4, h5, h6', box).filter(function (el) {
                return el.textContent.toLowerCase().indexOf(abschnitt.trim().toLowerCase()) >= 0;
            })[0];
            if (h) { box.scrollTop += h.getBoundingClientRect().top - box.getBoundingClientRect().top - 8; }
        }
        if (!(tempo > 0)) { return; }
        lauf = {box: box, frame: 0, zeit: null, rest: 0};
        ['wheel', 'pointerdown', 'touchstart'].forEach(function (n) { box.addEventListener(n, laufStopp, {passive: true}); });
        lauf.frame = requestAnimationFrame(function schritt(t) {
            if (!lauf || lauf.box !== box) { return; }
            if (lauf.zeit !== null) {
                lauf.rest += tempo * (t - lauf.zeit) / 1000;
                var px = Math.floor(lauf.rest);
                lauf.rest -= px;
                box.scrollTop += px;
            }
            lauf.zeit = t;
            if (!box.isConnected || box.scrollTop + box.clientHeight >= box.scrollHeight - 1) {
                laufStopp();
                return;
            }
            lauf.frame = requestAnimationFrame(schritt);
        });
    }

    /** Entfernt aus einem SVG des Servers alles, was Code ausführen könnte (Skripte, on…-Attribute, javascript:). */
    function entschaerfen(svg) {
        [svg].concat(alle('*', svg)).forEach(function (el) {
            if (/^script$/i.test(el.localName)) {
                el.remove();
                return;
            }
            Array.prototype.slice.call(el.attributes).forEach(function (a) {
                var wert = String(a.value).replace(/\s+/g, '').toLowerCase();
                if (/^on/i.test(a.localName) || (a.localName === 'href' || a.localName === 'src') && /^(javascript|data:text\/html)/.test(wert)) {
                    el.removeAttributeNode(a);
                }
            });
        });
        return svg;
    }

    /** Der Betrachter findet benannte Elemente nur in einem eingebetteten svg: ersetzt das img durch das SVG desselben Diagramms. */
    function einbetten(huelle) {
        var img = huelle.querySelector('img');
        if (!img || !/drawio\/api\/diagramme\/\d+\/bild/.test(img.getAttribute('src') || '')) { return Promise.resolve(huelle); }
        huelle.bdSvg = huelle.bdSvg || fetch(img.src, {credentials: 'same-origin'}).then(function (r) {
            return r.ok && /svg/.test(r.headers.get('Content-Type') || '') ? r.text() : '';
        }).then(function (text) {
            var doc = new DOMParser().parseFromString(text, 'image/svg+xml'), svg = doc.documentElement;
            if (!svg || svg.localName !== 'svg' || doc.getElementsByTagName('parsererror').length) { return huelle; }
            var neu = document.createElement('span');
            neu.setAttribute('data-drawio-betrachter', 'true');
            ['border', 'borderRadius', 'background'].forEach(function (k) { neu.style[k] = huelle.style[k]; });
            neu.appendChild(document.importNode(entschaerfen(svg), true));
            huelle.replaceWith(neu);
            return neu;
        }).catch(function () { return huelle; });
        return huelle.bdSvg;
    }

    /** Grafik der offenen Karte auf ein Element zoomen und/oder im Vollbild zeigen, sobald sie geladen ist. */
    function grafik(name, vollbild, versuche) {
        var b = window.PlaintextDrawioBetrachter;
        var els = alle('#bd-dialog [data-drawio-betrachter]').filter(function (el) { return !naechste(el, '.bd-bilder'); });
        function spaeter() { if (versuche > 0) { setTimeout(function () { grafik(name, vollbild, versuche - 1); }, 250); } }
        if (!b || !els.length) { // das Kontextdiagramm kommt per fetch nach
            spaeter();
        } else if (!name) {
            b.fuer(els[0]).vollansicht();
        } else {
            Promise.all(els.map(einbetten)).then(function (huellen) {
                var gefunden = huellen.some(function (h) {
                    var sicht = b.fuer(h);
                    if (!sicht.zeige({element: name})) { return false; }
                    if (vollbild) {
                        sicht.vollansicht();
                        sicht.zeige({element: name});
                    } else {
                        h.scrollIntoView({block: 'center'});
                    }
                    return true;
                });
                if (!gefunden) { spaeter(); }
            });
        }
    }

    einsetzen();
})();
