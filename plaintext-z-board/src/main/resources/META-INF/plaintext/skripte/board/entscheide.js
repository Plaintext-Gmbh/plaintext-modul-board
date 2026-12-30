// «Entscheide»: offene Rückfragen der Agenten aller Boards. Der Link einer Benachrichtigung bringt ?karte= mit, diese steht zuoberst.
const SEITE = '/entscheide.html';

const seite = (w, fehler) => {
    const fragen = java.fragen();
    const hier = f => String(f.karte) === (w.karteId || w.karte);
    const getippt = f => fehler && hier(f);
    return {
        titel: text('Offene Entscheide'),
        daten: {
            boardDa: !!java.board({}), fehler,
            fragen: fragen.filter(hier).concat(fragen.filter(f => !hier(f))).map(f => ({...f, frage: f.frage && {...f.frage,
                option: getippt(f) && Number(w.option) || f.frage.empfehlung, detail: getippt(f) ? w.detail : ''}}))
        }
    };
};

exports.anzeigen = e => seite(e.werte);

exports.entscheiden = e => {
    const w = e.werte;
    const r = java.entscheiden({karte: w.karteId, zeit: w.zeit, option: w.option, detail: w.detail});
    return r.fehler ? seite(w, text(r.fehler)) : {weiter: SEITE, meldung: text('Entscheid gesendet')};
};
