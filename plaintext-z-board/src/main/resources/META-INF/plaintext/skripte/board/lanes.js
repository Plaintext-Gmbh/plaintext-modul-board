// Verteilt die Karten des Boards auf Swimlanes (je Thema eine) und Spalten.
const a = require('adresse');

const OHNE_THEMA = '0';

const karte = (k, z, labels, tags) => ({
    id: k.id, titel: k.titel, gruppe: k.gruppe, faellig: k.faellig, url: a.adresse(z, {karte: k.id}),
    labels: k.labels.map(id => labels[id]).filter(l => l), tags: k.tags.map(id => tags[id]).filter(t => t)
});

/** {b: Board aus Java, z: Zustand der Seite} -> [{schluessel, titel, kopf, offen, anzahl, spalten}]. Ohne Themen genau eine ohne Kopf. */
exports.lanes = (b, z) => {
    const labels = {}, tags = {};
    b.labels.forEach(l => { labels[l.id] = l; });
    b.tags.forEach(t => { tags[t.id] = t.titel; });
    const mitLanes = b.tags.length > 0 && b.lanes.modus !== 'AUS';

    const jeLane = {};
    b.karten.forEach(k => {
        const lane = mitLanes && k.thema ? String(k.thema) : OHNE_THEMA;
        jeLane[lane] = jeLane[lane] || {};
        (jeLane[lane][k.spalte] = jeLane[lane][k.spalte] || []).push(karte(k, z, labels, tags));
    });
    const lane = (schluessel, titel) => {
        const karten = jeLane[schluessel] || {};
        const spalten = b.spalten.map(s => ({id: s.id, titel: s.titel, wip: s.wip, zuViele: s.wip !== null && s.gesamt > s.wip,
            mobil: String(s.id) === z.mobil, karten: karten[s.id] || [], neu: a.adresse(z, {neu: s.id, lane: mitLanes ? schluessel : ''})}));
        return {
            schluessel: mitLanes ? schluessel : '', titel, kopf: mitLanes, spalten, anzahl: spalten.reduce((n, s) => n + s.karten.length, 0),
            offen: !mitLanes || !!z.live || (b.lanes.modus === 'EINE' ? b.lanes.offen === schluessel : !b.lanes.zu.includes(schluessel))
        };
    };
    if (!mitLanes) {
        return [lane(OHNE_THEMA, '')];
    }
    const klein = id => tags[id].toLowerCase();
    const r = Object.keys(jeLane).filter(id => tags[id] !== undefined).sort((x, y) => klein(x) < klein(y) ? -1 : klein(x) > klein(y) ? 1 : 0)
        .map(id => lane(id, tags[id]));
    return jeLane[OHNE_THEMA] || !r.length ? r.concat([lane(OHNE_THEMA, text('Ohne Thema'))]) : r;
};
