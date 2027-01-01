// Der Kartendialog. Was getippt ist, reist mit jedem Knopf mit und steht danach wieder da.
const a = require('adresse');

const vals = werte => JSON.stringify(werte);

/** {g: Sperre {spalte, gruende, darfAusnahme}, zug: Werte des Zugs} -> dazu die Werte des Knopfs: derselbe Zug mit Begründung. */
exports.sperre = (g, zug) => ({...g, vals: vals({aktion: 'ausnahme', ...zug, sperrSpalte: g.spalte, sperrGruende: g.gruende.join('\n')})});

const neu = (w, z, mehr) => {
    const n = java.neueKarte({board: z.board, spalte: w.neu});
    if (!n) {
        return {art: 'hinweis', text: text('Diese Spalte nimmt keine neuen Karten an.')};
    }
    return {art: 'karte', neu: true, kopf: text('Neue Karte') + ': ' + n.titel, id: null, titel: w.titel || '', text: w.text || '', basis: '',
        roh: true, faellig: w.faellig || '', kennung: w.kennung || n.kennung, ...mehr};
};

/** {w: Werte der Anfrage, z: Zustand der Seite, mehr: fehler, meldung, sperre, roh oder geleerte Felder} -> Daten des Dialogs. */
exports.dialog = (w, z, mehr) => {
    if (w.neu) {
        return neu(w, z, mehr);
    }
    const k = java.karte({karte: w.karte});
    if (!k) {
        return {art: 'hinweis', text: text('Karte nicht gefunden')};
    }
    // Hat hier niemand am Text geschrieben, gilt der neuste Stand: ein Entscheid oder ein Agent kann etwas angehängt haben.
    const getippt = w.text !== undefined && !java.unveraendert({text: w.text, basis: w.basis});
    const d = {
        art: 'karte', neu: false, kopf: text('Karte') + ' ' + k.id, id: k.id, board: k.board, claude: k.claude,
        titel: w.titel === undefined ? k.titel : w.titel, faellig: w.faellig === undefined ? k.faellig : w.faellig,
        text: getippt ? w.text : k.text, gleich: !getippt, basis: getippt ? w.basis : k.basis, html: getippt ? java.ansichtVon({text: w.text}) : k.html,
        roh: w.roh === 'ja', kommentar: w.kommentar || '', neuesTag: w.neuesTag || '', projektId: w.projektId || '', kennung: java.kennung(),
        bilder: k.bilder.map(id => ({id, alt: text('draw.io-Diagramm %1', id)})), kontext: k.bilder.join(','),
        anhaenge: k.anhaenge.map((id, i) => ({id, alt: text('Bild %1', i + 1)})),
        verlauf: k.verlauf.map(v => ({...v, klasse: 'bd-verlauf-' + (v.art === 'Rückfrage' ? 'Rueckfrage' : v.art)})),
        kommentare: k.kommentare, projekt: k.projekt, thema: k.thema,
        labels: k.labels.map(l => ({...l, vals: vals({aktion: 'label', labelId: l.id, an: !l.an})})),
        tags: k.tags.map(t => ({...t, vals: vals({aktion: 'tag', tagId: t.id, an: !t.an})})),
        ziele: k.ziele.map(s => ({titel: s.titel, vals: vals({aktion: 'nachSpalte', ziel: s.id})})),
        frage: k.frage && {...k.frage, option: Number(w.option) || k.frage.empfehlung, detail: w.detail || ''}
    };
    return {...d, ...mehr};
};
