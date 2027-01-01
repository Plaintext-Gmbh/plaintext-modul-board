/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

/**
 * Ein geprüftes Bild (Karte 3451). Der Typ kommt aus dem Inhalt, nie aus einer Angabe. Gespeichert wird nur, was aus den Bildpunkten neu
 * geschrieben ist: Ort, Kommentare und angehängte Daten fallen dabei weg.
 */
record BoardBild(String typ, byte[] daten) {

    static final String PNG = "image/png";
    static final String JPEG = "image/jpeg";
    static final int MAX_BYTES = 5 * 1024 * 1024;
    static final long MAX_PUNKTE = 25_000_000;
    private static final float QUALITAET = 0.9f; // Schrift auf Bildschirmbildern bleibt lesbar
    private static final byte[] PNG_ANFANG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
    private static final byte[] JPEG_ANFANG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff};

    /** Nacheinander: ein entpacktes Bild belegt bis 100 MB. */
    static synchronized BoardBild aus(byte[] roh) {
        if (roh == null || roh.length > MAX_BYTES) {
            throw new IllegalArgumentException("Ein Bild darf höchstens 5 MB gross sein.");
        }
        boolean png = beginnt(roh, PNG_ANFANG);
        if (!png && !beginnt(roh, JPEG_ANFANG)) {
            throw new IllegalArgumentException("Möglich sind nur Bilder im Format PNG oder JPEG.");
        }
        ImageReader leser = ImageIO.getImageReadersByFormatName(png ? "png" : "jpeg").next();
        try {
            leser.setInput(new MemoryCacheImageInputStream(new ByteArrayInputStream(roh)), true, true);
            if ((long) leser.getWidth(0) * leser.getHeight(0) <= MAX_PUNKTE) { // vor dem Entpacken, das Bild nennt seine Grösse im Kopf
                return new BoardBild(png ? PNG : JPEG, schreiben(leser.read(0), png));
            }
        } catch (IOException | RuntimeException e) { // die Leser werfen bei kaputten Daten beides
            throw new IllegalArgumentException("Ein Bild lässt sich nicht lesen.", e);
        } finally {
            leser.dispose();
        }
        throw new IllegalArgumentException("Ein Bild darf höchstens 25 Millionen Bildpunkte haben.");
    }

    private static byte[] schreiben(BufferedImage bild, boolean png) throws IOException {
        ImageWriter schreiber = ImageIO.getImageWritersByFormatName(png ? "png" : "jpeg").next();
        ByteArrayOutputStream aus = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream ziel = new MemoryCacheImageOutputStream(aus)) {
            schreiber.setOutput(ziel);
            ImageWriteParam wie = schreiber.getDefaultWriteParam();
            if (!png) {
                wie.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                wie.setCompressionQuality(QUALITAET);
            }
            schreiber.write(null, new IIOImage(bild, null, null), wie);
        } finally {
            schreiber.dispose();
        }
        return aus.toByteArray();
    }

    private static boolean beginnt(byte[] daten, byte[] anfang) {
        return daten.length > anfang.length && Arrays.equals(daten, 0, anfang.length, anfang, 0, anfang.length);
    }
}
