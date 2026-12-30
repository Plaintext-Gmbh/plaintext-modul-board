// «Briefings»: Verlauf der Besprechungen, geschrieben von der KI, nur zum Lesen.
exports.anzeigen = () => ({titel: text('Briefings'), daten: {briefings: java.briefings()}});
