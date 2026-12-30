// Der Zustand der Seite «Kanban» steht in ihrer Adresse: jeder Link und jedes Formular nimmt ihn mit, ein Neuladen zeigt dasselbe.
// «suche» und «gruppe» schickt das Filterformular im Klartext, in Links stehen sie verschlüsselt als «s» und «g».
const SEITE = '/board.html';

const kode = t => encodeURIComponent(t).replace(/[_!~*'()]/g, z => '%' + z.charCodeAt(0).toString(16).toUpperCase()).replace(/%/g, '_');

const dekode = t => {
    try {
        return decodeURIComponent((t || '').replace(/_/g, '%'));
    } catch (e) {
        return t; // von Hand verändert: trifft nichts, statt ohne Filter alles zu zeigen
    }
};

exports.SEITE = SEITE;

exports.zustand = w => ({
    board: w.board || '', suche: w.suche === undefined ? dekode(w.s) : w.suche, label: w.label || '', tag: w.tag || '',
    gruppe: w.gruppe === undefined ? dekode(w.g) : w.gruppe, bild: w.bild || '', live: w.live || '', mobil: w.mobil || ''
});

/** {z: Zustand, mehr: weitere Werte wie karte oder teil} -> Adresse der Seite. */
exports.adresse = (z, mehr) => {
    const werte = {board: z.board, s: z.suche, label: z.label, tag: z.tag, g: z.gruppe, bild: z.bild, live: z.live, mobil: z.mobil, ...mehr};
    const teile = Object.keys(werte).filter(k => werte[k] !== undefined && werte[k] !== null && werte[k] !== '')
        .map(k => k + '=' + kode(String(werte[k])));
    return SEITE + (teile.length ? '?' + teile.join('&') : '');
};

/** Derselbe Zustand ohne Filter. */
exports.ohneFilter = z => ({board: z.board, suche: '', label: '', tag: '', gruppe: '', bild: '', live: z.live, mobil: ''});
