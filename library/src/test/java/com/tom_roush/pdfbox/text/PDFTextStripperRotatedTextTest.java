/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.tom_roush.pdfbox.text;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDFont;
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font;
import com.tom_roush.pdfbox.util.Matrix;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Tests for {@link PDFTextStripper#setHandleRotatedText(boolean)}. The documents are created with PDFBox itself, so
 * the way the rotated text is placed can be seen in the test.
 */
public class PDFTextStripperRotatedTextTest
{
    private static final String REGULAR = "Regular text line.";
    private static final String WATERMARK = "DRAFT copy";
    private static final String SECOND_LINE = "Second watermark";

    /** Angles of the baseline in degrees, counter-clockwise. */
    private static final double[] ANGLES = { 45, 90, 135, -38, -90 };

    /** Start of the first rotated string, in PDF user space. */
    private static final float X = 150;
    private static final float Y = 450;

    /**
     * The previous behaviour is not changed by the new option: without it, rotated text is left to the regular line
     * detection, which does not know non-horizontal baselines. Depending on the angle and the glyph advances, the
     * glyphs end up on separate lines or get merged with each other in arbitrary ways, so the only thing that can be
     * relied upon is the sequence of the letters.
     */
    @Test
    public void legacyBehaviourIsUnchanged() throws IOException
    {
        for (double angle : ANGLES)
        {
            for (boolean glyphByGlyph : new boolean[] { false, true })
            {
                byte[] pdf = createPdf(angle, glyphByGlyph, null);
                String legacy = extract(pdf, false, false);
                String withoutSpaces = legacy.replace(REGULAR, "").replaceAll("\\s", "");
                assertEquals("angle " + angle + ", glyph by glyph: " + glyphByGlyph,
                    "DRAFTcopy", withoutSpaces);
            }
        }
    }

    @Test
    public void rotatedTextIsOneLineWhenEnabled() throws IOException
    {
        for (double angle : ANGLES)
        {
            for (boolean glyphByGlyph : new boolean[] { false, true })
            {
                String text = extract(createPdf(angle, glyphByGlyph, null), true, false);
                assertEquals("angle " + angle + ", glyph by glyph: " + glyphByGlyph,
                    Arrays.asList(REGULAR, WATERMARK), lines(text));
            }
        }
    }

    @Test
    public void enabledOptionDoesNotChangeRegularText() throws IOException
    {
        byte[] pdf = createRegularPdf();
        String legacy = extract(pdf, false, false);
        assertEquals(Arrays.asList("First regular line.", "Second regular line."), lines(legacy));
        assertEquals(legacy, extract(pdf, true, false));
    }

    @Test
    public void parallelBaselineGivesSeparateLine() throws IOException
    {
        // the second string sits on a baseline parallel to the first one, 60 points away
        double angle = Math.toRadians(45);
        float[] origin = { X - 60 * (float) Math.sin(angle), Y + 60 * (float) Math.cos(angle) };
        String text = extract(createPdf(45, false, origin), true, false);
        assertEquals(Arrays.asList(REGULAR, WATERMARK, SECOND_LINE), lines(text));
    }

    @Test
    public void largeGapStartsNewLine() throws IOException
    {
        // the second string continues the same baseline after a gap of 300 points
        double angle = Math.toRadians(45);
        float[] origin = { X + 300 * (float) Math.cos(angle), Y + 300 * (float) Math.sin(angle) };
        String text = extract(createPdf(45, false, origin), true, false);
        assertEquals(Arrays.asList(REGULAR, WATERMARK, SECOND_LINE), lines(text));
    }

    @Test
    public void rotatedTextSurvivesSorting() throws IOException
    {
        List<String> expected = Arrays.asList(REGULAR, WATERMARK);
        for (double angle : ANGLES)
        {
            String text = extract(createPdf(angle, false, null), true, true);
            assertTrue("angle " + angle + ": " + lines(text), lines(text).containsAll(expected));
        }
    }

    @Test
    public void rotatedTextIsCollectedPerPage() throws IOException
    {
        PDDocument document = PDDocument.load(createTwoPagePdf());
        try
        {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setHandleRotatedText(true);
            assertEquals(Arrays.asList(REGULAR, WATERMARK, REGULAR, SECOND_LINE),
                lines(stripper.getText(document)));
        }
        finally
        {
            document.close();
        }
    }

    private static String extract(byte[] pdf, boolean handleRotatedText, boolean sortByPosition)
        throws IOException
    {
        PDDocument document = PDDocument.load(pdf);
        try
        {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setHandleRotatedText(handleRotatedText);
            stripper.setSortByPosition(sortByPosition);
            return stripper.getText(document);
        }
        finally
        {
            document.close();
        }
    }

    /** Non-empty lines of the extracted text. */
    private static List<String> lines(String text)
    {
        List<String> result = new ArrayList<String>();
        for (String line : text.split("\\r\\n|\\r|\\n"))
        {
            if (!line.isEmpty())
            {
                result.add(line);
            }
        }
        return result;
    }

    /**
     * A4 page with one regular line at the top and one or two rotated strings.
     *
     * @param angle angle of the baseline in degrees, counter-clockwise
     * @param glyphByGlyph true to place every glyph with its own text matrix, the way PDF writers do around kerning
     * @param secondOrigin start of a second rotated string, or null
     */
    private static byte[] createPdf(double angle, boolean glyphByGlyph, float[] secondOrigin)
        throws IOException
    {
        PDDocument document = new PDDocument();
        try
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);

            PDType0Font font = loadFont(document);
            PDPageContentStream stream = new PDPageContentStream(document, page);
            writeRegularLine(stream, font, 750);

            stream.beginText();
            stream.setFont(font, 24);
            writeRotated(stream, font, WATERMARK, angle, X, Y, glyphByGlyph);
            if (secondOrigin != null)
            {
                writeRotated(stream, font, SECOND_LINE, angle, secondOrigin[0], secondOrigin[1], false);
            }
            stream.endText();
            stream.close();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
        finally
        {
            document.close();
        }
    }

    private static byte[] createRegularPdf() throws IOException
    {
        PDDocument document = new PDDocument();
        try
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);

            PDType0Font font = loadFont(document);
            PDPageContentStream stream = new PDPageContentStream(document, page);
            stream.beginText();
            stream.setFont(font, 12);
            stream.newLineAtOffset(50, 750);
            stream.showText("First regular line.");
            stream.newLineAtOffset(0, -20);
            stream.showText("Second regular line.");
            stream.endText();
            stream.close();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
        finally
        {
            document.close();
        }
    }

    private static byte[] createTwoPagePdf() throws IOException
    {
        PDDocument document = new PDDocument();
        try
        {
            PDType0Font font = loadFont(document);

            PDPage firstPage = new PDPage(PDRectangle.A4);
            document.addPage(firstPage);
            PDPageContentStream stream = new PDPageContentStream(document, firstPage);
            writeRegularLine(stream, font, 750);
            stream.beginText();
            stream.setFont(font, 24);
            writeRotated(stream, font, WATERMARK, 90, X, Y, false);
            stream.endText();
            stream.close();

            PDPage secondPage = new PDPage(PDRectangle.A4);
            document.addPage(secondPage);
            stream = new PDPageContentStream(document, secondPage);
            writeRegularLine(stream, font, 750);
            stream.beginText();
            stream.setFont(font, 24);
            writeRotated(stream, font, SECOND_LINE, -38, X, Y, true);
            stream.endText();
            stream.close();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
        finally
        {
            document.close();
        }
    }

    private static PDType0Font loadFont(PDDocument document) throws IOException
    {
        InputStream input = PDFont.class.getResourceAsStream(
            "/com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf");
        return PDType0Font.load(document, input, true);
    }

    private static void writeRegularLine(PDPageContentStream stream, PDFont font, float y) throws IOException
    {
        stream.beginText();
        stream.setFont(font, 12);
        stream.newLineAtOffset(50, y);
        stream.showText(REGULAR);
        stream.endText();
    }

    /**
     * Writes text of size 24 along a baseline through the given point. The font size is set by the caller.
     */
    private static void writeRotated(PDPageContentStream stream, PDFont font, String text, double angle,
                                     float x, float y, boolean glyphByGlyph) throws IOException
    {
        double theta = Math.toRadians(angle);
        if (!glyphByGlyph)
        {
            stream.setTextMatrix(Matrix.getRotateInstance(theta, x, y));
            stream.showText(text);
            return;
        }
        float offset = 0;
        for (int i = 0; i < text.length(); i++)
        {
            String glyph = String.valueOf(text.charAt(i));
            stream.setTextMatrix(Matrix.getRotateInstance(theta,
                x + offset * (float) Math.cos(theta), y + offset * (float) Math.sin(theta)));
            stream.showText(glyph);
            offset += font.getStringWidth(glyph) / 1000 * 24;
        }
    }
}
