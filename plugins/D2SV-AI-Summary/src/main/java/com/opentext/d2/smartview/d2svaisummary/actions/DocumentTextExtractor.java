package com.opentext.d2.smartview.d2svaisummary.actions;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.zip.Inflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Extracts clean, normalized text from DOCX, PDF, and plain-text Documentum streams
 * with zero mandatory external JAR dependencies.
 */
public final class DocumentTextExtractor {

    private static final Logger LOGGER = LoggerFactory.getLogger(DocumentTextExtractor.class);
    private static final int MAX_STREAM_BYTES = 25 * 1024 * 1024; // 25 MB safety cap

    private DocumentTextExtractor() {
    }

    /**
     * Reads the Documentum content stream and extracts readable text based on format/extension/magic bytes.
     */
    public static String extract(InputStream inputStream, String objectName, String contentType) throws Exception {
        if (inputStream == null) {
            return "";
        }

        byte[] rawBytes = readBoundedBytes(inputStream, MAX_STREAM_BYTES);
        if (rawBytes.length == 0) {
            return "";
        }

        String lowerName = objectName != null ? objectName.toLowerCase() : "";
        String lowerType = contentType != null ? contentType.toLowerCase() : "";

        if (isPdf(rawBytes, lowerName, lowerType)) {
            return normalizeWhitespace(extractPdf(rawBytes));
        }

        if (isDocx(rawBytes, lowerName, lowerType)) {
            return normalizeWhitespace(extractDocx(rawBytes));
        }

        return normalizeWhitespace(new String(rawBytes, StandardCharsets.UTF_8));
    }

    private static boolean isPdf(byte[] bytes, String lowerName, String lowerType) {
        if (lowerName.endsWith(".pdf") || lowerType.equals("pdf")) {
            return true;
        }
        return bytes.length >= 4 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F';
    }

    private static boolean isDocx(byte[] bytes, String lowerName, String lowerType) {
        if (lowerName.endsWith(".docx") || lowerType.equals("msw12") || lowerType.equals("msw14") || lowerType.equals("msw15")) {
            return true;
        }
        return bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K' && bytes[2] == 3 && bytes[3] == 4
                && !lowerName.endsWith(".xlsx") && !lowerName.endsWith(".pptx");
    }

    /**
     * Extracts text from PDF: uses Apache PDFBox via reflection if present on Tomcat's classpath,
     * otherwise falls back to pure-Java FlateDecode stream &amp; PDF text operator parsing.
     */
    private static String extractPdf(byte[] pdfBytes) {
        // 1. Try PDFBox 2.x (PDDocument.load(byte[])) or 3.x (Loader.loadPDF(byte[])) via reflection
        try {
            Object pdDocument = loadPdfBoxDocument(pdfBytes);
            if (pdDocument != null) {
                try {
                    Class<?> stripperClass = Class.forName("org.apache.pdfbox.text.PDFTextStripper");
                    Object stripper = stripperClass.getDeclaredConstructor().newInstance();
                    Method setSort = stripperClass.getMethod("setSortByPosition", boolean.class);
                    setSort.invoke(stripper, true);
                    Method getText = stripperClass.getMethod("getText", pdDocument.getClass());
                    return (String) getText.invoke(stripper, pdDocument);
                } finally {
                    pdDocument.getClass().getMethod("close").invoke(pdDocument);
                }
            }
        } catch (Throwable t) {
            LOGGER.debug("PDFBox not available on classpath or failed ({}), using built-in PDF extractor.", t.getMessage());
        }

        // 2. Built-in pure-Java PDF stream fallback
        return extractPdfPureJava(pdfBytes);
    }

    private static Object loadPdfBoxDocument(byte[] pdfBytes) {
        try {
            Class<?> pdDocClass = Class.forName("org.apache.pdfbox.pdmodel.PDDocument");
            Method loadMethod = pdDocClass.getMethod("load", byte[].class);
            return loadMethod.invoke(null, (Object) pdfBytes);
        } catch (Throwable ignored) {
            // Try PDFBox 3.x Loader
            try {
                Class<?> loaderClass = Class.forName("org.apache.pdfbox.Loader");
                Method loadPdfMethod = loaderClass.getMethod("loadPDF", byte[].class);
                return loadPdfMethod.invoke(null, (Object) pdfBytes);
            } catch (Throwable ignored2) {
                return null;
            }
        }
    }

    private static String extractPdfPureJava(byte[] pdfBytes) {
        String raw = new String(pdfBytes, StandardCharsets.ISO_8859_1);
        StringBuilder out = new StringBuilder();
        int idx = 0;

        while ((idx = raw.indexOf("stream", idx)) != -1) {
            int start = idx + 6;
            if (start < raw.length() && raw.charAt(start) == '\r') start++;
            if (start < raw.length() && raw.charAt(start) == '\n') start++;

            int end = raw.indexOf("endstream", start);
            if (end == -1) break;

            byte[] streamBytes = new byte[end - start];
            System.arraycopy(pdfBytes, start, streamBytes, 0, streamBytes.length);

            String content = tryInflate(streamBytes);
            if (content == null) {
                content = new String(streamBytes, StandardCharsets.ISO_8859_1);
            }
            extractTextOperators(content, out);
            idx = end + 9;
        }
        return out.toString();
    }

    private static String tryInflate(byte[] compressed) {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(compressed);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!inflater.finished()) {
                int count = inflater.inflate(buf);
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break;
                }
                baos.write(buf, 0, count);
            }
            return baos.size() > 0 ? baos.toString(StandardCharsets.ISO_8859_1) : null;
        } catch (Exception e) {
            return null;
        } finally {
            inflater.end();
        }
    }

    private static void extractTextOperators(String content, StringBuilder out) {
        if (!content.contains("BT") || (!content.contains("Tj") && !content.contains("TJ"))) {
            return;
        }
        boolean inString = false;
        boolean escaped = false;
        StringBuilder current = new StringBuilder();

        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (escaped) {
                if (c == 'n') current.append('\n');
                else if (c == 'r') current.append('\r');
                else if (c == 't') current.append('\t');
                else current.append(c);
                escaped = false;
                continue;
            }
            if (c == '\\' && inString) {
                escaped = true;
                continue;
            }
            if (c == '(' && !inString) {
                inString = true;
                current.setLength(0);
            } else if (c == ')' && inString) {
                inString = false;
                out.append(current);
            } else if (inString) {
                current.append(c);
            } else if ((c == 'T' && i + 1 < content.length() && (content.charAt(i + 1) == '*' || content.charAt(i + 1) == 'd' || content.charAt(i + 1) == 'D'))) {
                out.append('\n');
            }
        }
        out.append('\n');
    }

    private static String extractDocx(byte[] docxBytes) throws Exception {
        StringBuilder sb = new StringBuilder();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(docxBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if ("word/document.xml".equals(name)
                        || name.startsWith("word/header")
                        || name.startsWith("word/footer")) {
                    byte[] xmlBytes = readZipEntryBytes(zis);
                    Document doc = builder.parse(new ByteArrayInputStream(xmlBytes));
                    extractWordXmlText(doc.getDocumentElement(), sb);
                    sb.append('\n');
                }
                zis.closeEntry();
            }
        }
        return sb.toString();
    }

    private static void extractWordXmlText(Node node, StringBuilder sb) {
        if (node == null) {
            return;
        }
        if (node.getNodeType() == Node.ELEMENT_NODE) {
            Element el = (Element) node;
            String localName = el.getLocalName() != null ? el.getLocalName() : el.getNodeName();

            if ("t".equals(localName)) {
                sb.append(el.getTextContent());
                return;
            }
            if ("tab".equals(localName)) {
                sb.append('\t');
                return;
            }
            if ("br".equals(localName) || "cr".equals(localName)) {
                sb.append('\n');
                return;
            }

            NodeList children = el.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                extractWordXmlText(children.item(i), sb);
            }

            if ("p".equals(localName)) {
                sb.append('\n');
            } else if ("tc".equals(localName)) {
                sb.append(" | ");
            } else if ("tr".equals(localName)) {
                sb.append('\n');
            }
        }
    }

    private static byte[] readBoundedBytes(InputStream is, int maxBytes) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int total = 0;
        int nRead;
        while (total < maxBytes && (nRead = is.read(chunk, 0, Math.min(chunk.length, maxBytes - total))) != -1) {
            buffer.write(chunk, 0, nRead);
            total += nRead;
        }
        return buffer.toByteArray();
    }

    private static byte[] readZipEntryBytes(ZipInputStream zis) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int nRead;
        while ((nRead = zis.read(chunk, 0, chunk.length)) != -1) {
            buffer.write(chunk, 0, nRead);
        }
        return buffer.toByteArray();
    }

    static String normalizeWhitespace(String text) {
        if (text == null) {
            return "";
        }
        String cleaned = text.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", " ");
        cleaned = cleaned.replaceAll("[ \\t]+", " ");
        cleaned = cleaned.replaceAll("\\r?\\n{3,}", "\n\n");
        return cleaned.trim();
    }
}
