// «Kanban»: Board mit Spalten und Swimlanes, Filter, Kartendialog, «Board einrichten» und Live-Anzeige.
const a = require('adresse');
const karten = require('karte');
const lanes = require('lanes');

const hole = z => java.board({board: z.board, suche: z.suche, label: z.label, tag: z.tag, gruppe: z.gruppe, bild: z.bild ? 'true' : ''});

/** Der Zustand passt zum gezeigten Board: eine Karte bringt ihr Board mit, und Filter eines anderen Boards gelten hier nicht. */
const stelle = w => {
    let z = a.zustand(w);
    if (w.karte) {
        const k = java.karte({karte: w.karte});
        if (k && String(k.board) !== z.board) {
            z = {...(z.board ? a.ohneFilter(z) : z), board: String(k.board)};
        }
    }
    const b = hole(z);
    if (!b || !z.board || String(b.id) === z.board) {
        return {b, z: b ? {...z, board: String(b.id)} : z};
    }
    z = {...a.ohneFilter(z), board: String(b.id)};
    return {b: hole(z), z};
};

const einrichten = (w, z, mehr) => {
    const e = java.einrichten({board: z.board});
    if (!e) {
        return null;
    }
    const getippt = (feld, id, sonst) => w[feld + id] === undefined ? sonst : w[feld + id];
    return {
        art: 'einrichten', kennung: e.kennung, prozesse: e.prozesse, kriterien: e.kriterien,
        spalten: e.spalten.map(s => ({id: s.id, titel: getippt('titel-', s.id, s.titel), wip: getippt('wip-', s.id, s.wip), karten: s.gesamt,
            links: JSON.stringify({aktion: 'spalteSchieben', spalte: s.id, richtung: -1}),
            rechts: JSON.stringify({aktion: 'spalteSchieben', spalte: s.id, richtung: 1}),
            weg: JSON.stringify({aktion: 'spalteLoeschen', spalte: s.id})})),
        neueSpalte: w.neueSpalte || '', neuerProzess: w.neuerProzess || '',
        regel: {prozess: w.regelProzess, spalte: w.regelSpalte, kriterium: w.regelKriterium, wert: w.regelWert || ''}, ...mehr
    };
};

const dialog = (w, z, mehr) => w.karte || w.neu ? karten.dialog(w, z, mehr) : w.einrichten ? einrichten(w, z, mehr) : null;

/** Adresse der Seite, wie sie gerade steht, samt offenem Dialog. */
const hier = (w, z) => a.adresse(z, {karte: w.karte, neu: w.neu, lane: w.lane, einrichten: w.einrichten});

const rahmen = (w, z) => ({hier: hier(w, z), zurueck: a.adresse(z)});

const nurDialog = (w, mehr) => {
    const z = a.zustand(w);
    return {vorlage: 'dialog', daten: {...rahmen(w, z), dialog: dialog(w, z, mehr)}};
};

const zeige = (w, offen) => {
    const {b, z} = stelle(w);
    if (!b) {
        return {titel: text('Kanban'), daten: {b: null, name: '', kennung: java.kennung(), ...rahmen(w, z), dialog: null}};
    }
    const l = lanes.lanes(b, z);
    const anzahl = id => b.karten.filter(k => k.spalte === id).length;
    const meiste = Math.max(1, ...b.spalten.map(s => anzahl(s.id)));
    const jetzt = z.live ? java.live({board: b.id}) : null;
    return {
        titel: text('Kanban'),
        daten: {
            b, z, name: b.titel, darf: java.darf(), kennung: java.kennung(), lanes: l, ersteLane: l[0].schluessel || '0',
            uebersicht: b.spalten.map(s => ({titel: s.titel, anzahl: anzahl(s.id), wip: s.wip, zuViele: s.wip !== null && s.gesamt > s.wip,
                breite: Math.round(anzahl(s.id) * 100 / meiste), url: a.adresse({...z, mobil: s.id})})),
            modi: [['AUS', 'Ohne Lanes'], ['EINE', 'Eine offen'], ['ALLE', 'Alle offen']].map(m => ({wert: m[0], titel: text(m[1])})),
            alleSpalten: a.adresse({...z, mobil: ''}), einrichtenUrl: a.adresse(z, {einrichten: 'ja'}),
            live: z.live ? {takt: a.adresse(z, {teil: 'live', seit: jetzt ? jetzt.nr : 0})} : null,
            ...rahmen(w, z), dialog: offen || dialog(w, z)
        }
    };
};

/** Takt der Live-Anzeige: zeigt die KI etwas Neues, steht hier, was, und von welcher Adresse es zu laden ist. */
const takt = w => {
    let z = a.zustand(w);
    const jetzt = java.live({board: z.board});
    const nr = jetzt ? jetzt.nr : 0;
    const live = {takt: a.adresse(z, {teil: 'live', seit: nr})};
    if (jetzt && String(nr) !== w.seit) {
        const b = hole(z);
        const sichtbar = !jetzt.karte && !jetzt.gruppe || b && b.karten.some(k => jetzt.karte ? k.id === jetzt.karte : k.gruppe === jetzt.gruppe);
        z = sichtbar ? z : a.ohneFilter(z); // ein Filter von Hand darf nicht verstecken, was die KI zeigt
        Object.assign(live, jetzt, {laden: a.adresse(z, {karte: jetzt.oeffnen ? jetzt.karte : ''})});
    }
    return {vorlage: 'live', daten: {live}};
};

exports.anzeigen = e => e.werte.teil === 'live' ? takt(e.werte) : e.werte.teil === 'dialog' ? nurDialog(e.werte) : zeige(e.werte);

// ---- Kartendialog: die Antwort ist nur der Dialog, das Board dahinter lädt beim Schliessen ----

/** {r: Ergebnis aus Java, geleert: Felder, die nach Erfolg leer sind} */
const imDialog = (e, r, geleert) => r.fehler ? nurDialog(e.werte, {fehler: text(r.fehler)}) : nurDialog({...e.werte, ...geleert});

exports.ansicht = e => nurDialog(e.werte, {roh: false});

exports.bearbeiten = e => nurDialog(e.werte, {roh: true});

exports.label = e => imDialog(e, java.labelSetzen({karte: e.werte.karte, label: e.werte.labelId, an: e.werte.an}));

exports.tag = e => imDialog(e, java.tagSetzen({karte: e.werte.karte, tag: e.werte.tagId, an: e.werte.an}));

exports.tagNeu = e => imDialog(e, java.tagAnlegen({karte: e.werte.karte, titel: e.werte.neuesTag}), {neuesTag: ''});

exports.thema = e => imDialog(e, java.themaSetzen({karte: e.werte.karte, tag: e.werte.themaId}));

exports.kommentar = e => imDialog(e, java.kommentieren({karte: e.werte.karte, text: e.werte.kommentar, kennung: e.werte.kennung}), {kommentar: ''});

exports.entscheiden = e => imDialog(e, java.entscheiden({karte: e.werte.karte, zeit: e.werte.zeit, option: e.werte.option, detail: e.werte.detail}),
    {option: '', detail: ''});

exports.einplanen = e => {
    const r = java.einplanen({karte: e.werte.karte, projekt: e.werte.projektId});
    return r.fehler ? imDialog(e, r) : nurDialog({...e.werte, projektId: ''}, {meldung: text('Eingeplant')});
};

/** Tastatur und Telefon: eine Position hoch oder runter in der eigenen Spalte. */
exports.schritt = e => {
    const r = java.schieben({karte: e.werte.karte, richtung: e.werte.richtung});
    return r.fehler ? imDialog(e, r) : nurDialog(e.werte, {meldung: text('Platz %1 von %2', r.platz, r.von)});
};

exports.nachSpalte = e => {
    const zug = {karteId: e.werte.karte, ziel: e.werte.ziel, vor: '', laneId: ''};
    const r = java.einreihen({karte: zug.karteId, ziel: zug.ziel, vor: '', lane: ''});
    return r.gesperrt ? nurDialog(e.werte, {sperre: karten.sperre(r.gesperrt, zug)}) : imDialog(e, r);
};

exports.speichern = e => {
    const w = e.werte;
    const zurueck = a.adresse(a.zustand(w));
    if (w.neu) {
        const r = java.karteAnlegen({board: w.board, spalte: w.neu, lane: w.lane, titel: w.titel, text: w.text, faellig: w.faellig, kennung: w.kennung});
        return r.fehler ? zeige(w, karten.dialog(w, a.zustand(w), {fehler: text(r.fehler)})) : {weiter: zurueck};
    }
    const r = java.karteSpeichern({karte: w.karte, titel: w.titel, text: w.text, basis: w.basis, faellig: w.faellig});
    if (r.fehler) {
        return zeige(w, karten.dialog(w, a.zustand(w), {fehler: text(r.fehler)}));
    }
    return r.ergaenzt ? {weiter: zurueck, meldung: text('Inzwischen angehängte Abschnitte wurden übernommen.')} : {weiter: zurueck};
};

const weiter = (e, r) => r.fehler ? {weiter: a.adresse(a.zustand(e.werte)), fehler: text(r.fehler)} : {weiter: a.adresse(a.zustand(e.werte))};

exports.karteLoeschen = e => weiter(e, java.karteLoeschen({karte: e.werte.karte}));

// ---- Ziehen auf dem Board ----

exports.verschieben = e => {
    const w = e.werte;
    const r = java.einreihen({karte: w.karteId, ziel: w.ziel, vor: w.vor, lane: w.laneId});
    const zug = {karteId: w.karteId, ziel: w.ziel, vor: w.vor, laneId: w.laneId};
    return r.gesperrt ? zeige(w, {art: 'sperre', sperre: karten.sperre(r.gesperrt, zug)}) : weiter(e, r);
};

/** Gesperrter Zug mit Begründung, aus dem Kartendialog oder nach dem Ziehen. */
exports.ausnahme = e => {
    const w = e.werte;
    const zug = {karteId: w.karteId, ziel: w.ziel, vor: w.vor, laneId: w.laneId};
    const r = java.einreihenMitAusnahme({karte: w.karteId, ziel: w.ziel, vor: w.vor, lane: w.laneId, grund: w.grund});
    const sperre = karten.sperre({spalte: w.sperrSpalte, gruende: (w.sperrGruende || '').split('\n'), darfAusnahme: true}, zug);
    if (w.karte) {
        return r.fehler ? nurDialog(w, {fehler: text(r.fehler), sperre}) : nurDialog(w);
    }
    return r.fehler ? zeige(w, {art: 'sperre', fehler: text(r.fehler), sperre}) : weiter(e, r);
};

// ---- Board ----

exports.boardAnlegen = e => {
    const r = java.boardAnlegen({titel: e.werte.titel, kennung: e.werte.kennung});
    return r.fehler ? weiter(e, r) : {weiter: a.SEITE + '?board=' + r.id};
};

exports.boardLoeschen = e => {
    const r = java.boardLoeschen({board: e.werte.boardId});
    return r.fehler ? weiter(e, r) : {weiter: a.SEITE};
};

exports.erledigte = e => weiter(e, java.erledigteAusblenden({an: e.werte.an}));

exports.laneModus = e => weiter(e, java.laneModus({board: e.werte.boardId, modus: e.werte.modus, erste: e.werte.erste}));

exports.laneKlappen = e => weiter(e, java.laneKlappen({board: e.werte.boardId, lane: e.werte.laneId, an: e.werte.an}));

// ---- Board einrichten ----

/** Nach Erfolg gilt wieder der Bestand, nach einer Ablehnung bleibt Getipptes stehen. */
const eingerichtet = (e, r, meldung) => {
    const w = e.werte;
    return r.fehler ? nurDialog(w, {fehler: text(r.fehler)}) : nurDialog({...a.zustand(w), einrichten: 'ja'}, {meldung: meldung && text(meldung)});
};

exports.spaltenSpeichern = e => {
    const spalten = Object.keys(e.werte).filter(k => k.startsWith('titel-')).map(k => k.slice(6))
        .map(id => ({id, titel: e.werte['titel-' + id], wip: e.werte['wip-' + id]}));
    return eingerichtet(e, java.spaltenSpeichern({board: e.werte.board, spalten}), 'Gespeichert');
};

exports.spalteAnlegen = e => eingerichtet(e, java.spalteAnlegen({board: e.werte.board, titel: e.werte.neueSpalte, kennung: e.werte.kennung}));

exports.spalteSchieben = e => eingerichtet(e, java.spalteSchieben({board: e.werte.board, spalte: e.werte.spalte, richtung: e.werte.richtung}));

exports.spalteLoeschen = e => eingerichtet(e, java.spalteLoeschen({board: e.werte.board, spalte: e.werte.spalte}));

exports.alsVorgabe = e => eingerichtet(e, java.alsVorgabe({board: e.werte.board}), 'Neue Boards dieses Mandats bekommen ab jetzt diese Spalten.');

exports.prozessAnlegen = e => eingerichtet(e, java.prozessAnlegen({board: e.werte.board, titel: e.werte.neuerProzess, kennung: e.werte.kennung}));

exports.prozessSchalten = e => eingerichtet(e, java.prozessSchalten({prozess: e.werte.prozess, an: e.werte.an}));

exports.prozessLoeschen = e => eingerichtet(e, java.prozessLoeschen({prozess: e.werte.prozess}));

exports.regelAnlegen = e => eingerichtet(e, java.regelAnlegen({prozess: e.werte.regelProzess, spalte: e.werte.regelSpalte,
    kriterium: e.werte.regelKriterium, wert: e.werte.regelWert, kennung: e.werte.kennung}));

exports.regelLoeschen = e => eingerichtet(e, java.regelLoeschen({regel: e.werte.regel}));
