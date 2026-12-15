/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import com.vladsch.flexmark.ext.gfm.tasklist.TaskListExtension;
import com.vladsch.flexmark.ext.tables.TablesExtension;
import com.vladsch.flexmark.html.HtmlRenderer;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.data.MutableDataSet;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Entities;
import org.jsoup.nodes.TextNode;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rendert Karten-Beschreibungen (Markdown, aus dem Nextcloud-Deck uebernommen) zu sicherem HTML
 * fuer die Kartendetail-Ansicht. Muster WikiMarkdownRenderer (gleiche Pipeline):
 * flexmark (GFM-Tabellen + Tasklisten) -> jsoup-Sanitizing (relaxed + Tasklisten-Checkboxen),
 * das IMMER laeuft — entfernt Script-Tags, Event-Handler und javascript:-URLs.
 *
 * <p>Karte 2840: {@code {drawio:<id>}} (Schreibweise wie im Wiki) wird nach dem Sanitizing zum Bild
 * des drawio-Moduls ({@code /drawio/api/diagramme/<id>/bild}, prueft Rolle, Mandat und Ablage selbst)
 * samt Link «bearbeiten» in dessen Editor. Nur Ziffern als Id, ausserhalb von Code — so bleibt der
 * Kartentext ohne Einfluss auf Adressen.</p>
 */
@Service
public class BoardMarkdownService {

    private final Parser parser;
    private final HtmlRenderer renderer;
    private final Safelist safelist;

    public BoardMarkdownService() {
        MutableDataSet optionen = new MutableDataSet();
        optionen.set(Parser.EXTENSIONS, List.of(TablesExtension.create(), TaskListExtension.create()));
        this.parser = Parser.builder(optionen).build();
        this.renderer = HtmlRenderer.builder(optionen).build();
        this.safelist = Safelist.relaxed()
                .addAttributes(":all", "class")
                .addAttributes("input", "checked", "disabled", "type");
    }

    /** Markdown → sicheres HTML; leer/null → leerer String. */
    public String render(String markdown) {
        if (markdown == null || markdown.isBlank()) {
            return "";
        }
        String roh = renderer.render(parser.parse(markdown));
        Document.OutputSettings ausgabe = new Document.OutputSettings().prettyPrint(false)
                .escapeMode(Entities.EscapeMode.xhtml);
        String sauber = Jsoup.clean(roh, "", safelist, ausgabe);
        if (!sauber.contains("{drawio:")) {
            return sauber;
        }
        Document doc = Jsoup.parseBodyFragment(sauber);
        doc.outputSettings(ausgabe);
        for (TextNode text : alleTexte(doc.body())) {
            if (!imCode(text)) {
                drawioEinsetzen(text);
            }
        }
        return doc.body().html();
    }

    static final Pattern DRAWIO = Pattern.compile("\\{drawio:(\\d{1,18})}");

    private static boolean imCode(TextNode text) {
        for (Element e = (Element) text.parent(); e != null; e = e.parent()) {
            if (e.normalName().equals("code") || e.normalName().equals("pre")) {
                return true;
            }
        }
        return false;
    }

    private static List<TextNode> alleTexte(Element wurzel) {
        List<TextNode> texte = new java.util.ArrayList<>();
        wurzel.traverse((knoten, tiefe) -> {
            if (knoten instanceof TextNode t) {
                texte.add(t);
            }
        });
        return texte;
    }

    /** Ersetzt jeden Platzhalter im Textknoten durch Bild + Bearbeiten-Link; der Rest bleibt Text. */
    private static void drawioEinsetzen(TextNode text) {
        Matcher m = DRAWIO.matcher(text.getWholeText());
        if (!m.find()) {
            return;
        }
        String ganz = text.getWholeText();
        int ab = 0;
        org.jsoup.nodes.Node davor = text;
        m.reset();
        while (m.find()) {
            davor = einfuegen(davor, new TextNode(ganz.substring(ab, m.start())));
            String id = m.group(1);
            Element bild = new Element("span").addClass("pt-board-drawio");
            // Karte 2914/2915: Betrachter des drawio-Moduls (ziehen, zoomen, Vollansicht); ohne ihn bleibt das Bild
            bild.appendElement("span").attr("data-drawio-betrachter", "true").appendElement("img").attr("src", "drawio/api/diagramme/" + id + "/bild")
                    .attr("alt", "draw.io-Diagramm " + id).attr("loading", "lazy");
            bild.appendElement("span").addClass("pt-board-drawio-link").appendElement("a")
                    .attr("href", "drawio-editor.html?id=" + id + "&zurueck=%2Fboard.html")
                    .attr("target", "_blank").attr("rel", "noopener").text("bearbeiten");
            davor = einfuegen(davor, bild);
            ab = m.end();
        }
        einfuegen(davor, new TextNode(ganz.substring(ab)));
        text.remove();
    }

    private static org.jsoup.nodes.Node einfuegen(org.jsoup.nodes.Node nach, org.jsoup.nodes.Node neu) {
        nach.after(neu);
        return neu;
    }
}
