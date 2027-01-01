/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Karte 3451: nur PNG und JPEG, am Inhalt erkannt, und nur die Bildpunkte bleiben. */
class BoardBildTest {

    private static final String GEHEIM = "ORT 47.0N 7.4E";

    static byte[] png(int breite, int hoehe) {
        return bild(breite, hoehe, "png");
    }

    private static byte[] bild(int breite, int hoehe, String format) {
        BufferedImage b = new BufferedImage(breite, hoehe, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, breite / 2, hoehe);
        g.dispose();
        ByteArrayOutputStream aus = new ByteArrayOutputStream();
        try {
            ImageIO.write(b, format, aus);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return aus.toByteArray();
    }

    /** Setzt {@code einschub} an die Stelle {@code ab} und hängt am Ende noch Text an. */
    private static byte[] mit(byte[] bild, int ab, byte[] einschub) {
        byte[] ende = GEHEIM.getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(bild.length + einschub.length + ende.length).put(bild, 0, ab).put(einschub).put(bild, ab, bild.length - ab).put(ende).array();
    }

    private static byte[] pngBlock(String typ, byte[] inhalt) {
        byte[] t = ByteBuffer.allocate(4 + inhalt.length).put(typ.getBytes(StandardCharsets.US_ASCII)).put(inhalt).array();
        CRC32 crc = new CRC32();
        crc.update(t);
        return ByteBuffer.allocate(8 + t.length).putInt(inhalt.length).put(t).putInt((int) crc.getValue()).array();
    }

    private static void nurBildpunkte(byte[] roh, String typ) throws IOException {
        assertThat(new String(roh, StandardCharsets.ISO_8859_1)).contains(GEHEIM);
        BoardBild b = BoardBild.aus(roh);
        assertThat(b.typ()).isEqualTo(typ);
        assertThat(new String(b.daten(), StandardCharsets.ISO_8859_1)).doesNotContain("ORT", "Exif", "tEXt");
        BufferedImage neu = ImageIO.read(new ByteArrayInputStream(b.daten()));
        assertThat(neu.getWidth()).isEqualTo(40);
        assertThat(new Color(neu.getRGB(2, 10)).getRed()).isGreaterThan(240);
        assertThat(new Color(neu.getRGB(37, 10)).getRed()).isLessThan(15);
    }

    @Test
    void zusatzdatenFallenWeg() throws IOException {
        nurBildpunkte(mit(png(40, 20), 33, pngBlock("tEXt", ("Comment\0" + GEHEIM).getBytes(StandardCharsets.US_ASCII))), BoardBild.PNG);
        byte[] exif = ("Exif\0\0" + GEHEIM).getBytes(StandardCharsets.US_ASCII);
        nurBildpunkte(mit(bild(40, 20, "jpeg"), 2, ByteBuffer.allocate(4 + exif.length).putShort((short) 0xffe1).putShort((short) (2 + exif.length)).put(exif).array()),
                BoardBild.JPEG);
    }

    @Test
    void anderesWirdAbgelehnt() throws IOException {
        byte[] halb = java.util.Arrays.copyOf(png(40, 20), 45);
        for (byte[] b : new byte[][]{null, {}, "<svg onload='x()'/>".getBytes(StandardCharsets.UTF_8), bild(4, 4, "gif"), "RIFF0000WEBP".getBytes(StandardCharsets.US_ASCII),
                halb, new byte[BoardBild.MAX_BYTES + 1]}) {
            assertThatThrownBy(() -> BoardBild.aus(b)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    /** Ein kleines PNG, das im Kopf riesige Masse nennt, wird gar nicht erst entpackt. */
    @Test
    void riesigeMasseWerdenVorDemEntpackenAbgelehnt() {
        byte[] b = png(40, 20);
        byte[] kopf = pngBlock("IHDR", ByteBuffer.allocate(13).putInt(50_000).putInt(50_000).put(new byte[]{8, 2, 0, 0, 0}).array());
        System.arraycopy(kopf, 0, b, 8, kopf.length);
        assertThatThrownBy(() -> BoardBild.aus(b)).hasMessageContaining("25 Millionen");
    }
}
