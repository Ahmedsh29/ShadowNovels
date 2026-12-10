package me.ag2s.epublib.util.commons.io;

import java.io.IOException;
import java.text.MessageFormat;

/**
 * Chooses a charset encoding from BOM, XML prolog, and content-type evidence.
 */
final class XmlStreamReaderDetector {

    /**
     * Process the raw stream.
     *
     * @param bom     BOMInputStream to detect byte order marks
     * @param pis     BOMInputStream to guess XML encoding
     * @param lenient indicates if the charset encoding detection should be
     *                relaxed.
     * @return the encoding to be used
     * @throws IOException thrown if there is a problem reading the stream.
     */
    static String doRawStream(final BOMInputStream bom, final BOMInputStream pis, final boolean lenient,
                            final String defaultEncoding)
            throws IOException {
        final String bomEnc = bom.getBOMCharsetName();
        final String xmlGuessEnc = pis.getBOMCharsetName();
        final String xmlEnc = XmlStreamReaderProlog.getXmlProlog(pis, xmlGuessEnc);
        try {
            return calculateRawEncoding(bomEnc, xmlGuessEnc, xmlEnc, defaultEncoding);
        } catch (final XmlStreamReaderException ex) {
            if (lenient) {
                return doLenientDetection(null, ex, defaultEncoding);
            }
            throw ex;
        }
    }

    /**
     * Process a HTTP stream.
     *
     * @param bom             BOMInputStream to detect byte order marks
     * @param pis             BOMInputStream to guess XML encoding
     * @param httpContentType The HTTP content type
     * @param lenient         indicates if the charset encoding detection should be
     *                        relaxed.
     * @return the encoding to be used
     * @throws IOException thrown if there is a problem reading the stream.
     */
    static String processHttpStream(final BOMInputStream bom, final BOMInputStream pis, final String httpContentType,
                                      final boolean lenient, final String defaultEncoding) throws IOException {
        final String bomEnc = bom.getBOMCharsetName();
        final String xmlGuessEnc = pis.getBOMCharsetName();
        final String xmlEnc = XmlStreamReaderProlog.getXmlProlog(pis, xmlGuessEnc);
        try {
            return calculateHttpEncoding(httpContentType, bomEnc, xmlGuessEnc, xmlEnc, lenient, defaultEncoding);
        } catch (final XmlStreamReaderException ex) {
            if (lenient) {
                return doLenientDetection(httpContentType, ex, defaultEncoding);
            }
            throw ex;
        }
    }

    /**
     * Do lenient detection.
     *
     * @param httpContentType content-type header to use for the resolution of
     *                        the charset encoding.
     * @param ex              The thrown exception
     * @return the encoding
     * @throws IOException thrown if there is a problem reading the stream.
     */
    static String doLenientDetection(String httpContentType,
                                       XmlStreamReaderException ex, final String defaultEncoding) throws IOException {
        if (httpContentType != null && httpContentType.startsWith("text/html")) {
            httpContentType = httpContentType.substring("text/html".length());
            httpContentType = "text/xml" + httpContentType;
            try {
                return calculateHttpEncoding(httpContentType, ex.getBomEncoding(),
                        ex.getXmlGuessEncoding(), ex.getXmlEncoding(), true, defaultEncoding);
            } catch (final XmlStreamReaderException ex2) {
                ex = ex2;
            }
        }
        String encoding = ex.getXmlEncoding();
        if (encoding == null) {
            encoding = ex.getContentTypeEncoding();
        }
        if (encoding == null) {
            encoding = defaultEncoding == null ? XmlStreamReaderConstants.UTF_8 : defaultEncoding;
        }
        return encoding;
    }

    /**
     * Calculate the raw encoding.
     *
     * @param bomEnc      BOM encoding
     * @param xmlGuessEnc XML Guess encoding
     * @param xmlEnc      XML encoding
     * @return the raw encoding
     * @throws IOException thrown if there is a problem reading the stream.
     */
    static String calculateRawEncoding(final String bomEnc, final String xmlGuessEnc,
                                     final String xmlEnc, final String defaultEncoding) throws IOException {

        // BOM is Null
        if (bomEnc == null) {
            if (xmlGuessEnc == null || xmlEnc == null) {
                return defaultEncoding == null ? XmlStreamReaderConstants.UTF_8 : defaultEncoding;
            }
            if (xmlEnc.equals(XmlStreamReaderConstants.UTF_16) &&
                    (xmlGuessEnc.equals(XmlStreamReaderConstants.UTF_16BE) || xmlGuessEnc.equals(XmlStreamReaderConstants.UTF_16LE))) {
                return xmlGuessEnc;
            }
            return xmlEnc;
        }

        // BOM is UTF-8
        if (bomEnc.equals(XmlStreamReaderConstants.UTF_8)) {
            if (xmlGuessEnc != null && !xmlGuessEnc.equals(XmlStreamReaderConstants.UTF_8)) {
                final String msg = MessageFormat.format(XmlStreamReaderConstants.RAW_EX_1, bomEnc, xmlGuessEnc, xmlEnc);
                throw new XmlStreamReaderException(msg, bomEnc, xmlGuessEnc, xmlEnc);
            }
            if (xmlEnc != null && !xmlEnc.equals(XmlStreamReaderConstants.UTF_8)) {
                final String msg = MessageFormat.format(XmlStreamReaderConstants.RAW_EX_1, bomEnc, xmlGuessEnc, xmlEnc);
                throw new XmlStreamReaderException(msg, bomEnc, xmlGuessEnc, xmlEnc);
            }
            return bomEnc;
        }

        // BOM is UTF-16BE or UTF-16LE
        if (bomEnc.equals(XmlStreamReaderConstants.UTF_16BE) || bomEnc.equals(XmlStreamReaderConstants.UTF_16LE)) {
            if (xmlGuessEnc != null && !xmlGuessEnc.equals(bomEnc)) {
                final String msg = MessageFormat.format(XmlStreamReaderConstants.RAW_EX_1, bomEnc, xmlGuessEnc, xmlEnc);
                throw new XmlStreamReaderException(msg, bomEnc, xmlGuessEnc, xmlEnc);
            }
            if (xmlEnc != null && !xmlEnc.equals(XmlStreamReaderConstants.UTF_16) && !xmlEnc.equals(bomEnc)) {
                final String msg = MessageFormat.format(XmlStreamReaderConstants.RAW_EX_1, bomEnc, xmlGuessEnc, xmlEnc);
                throw new XmlStreamReaderException(msg, bomEnc, xmlGuessEnc, xmlEnc);
            }
            return bomEnc;
        }

        // BOM is UTF-32BE or UTF-32LE
        if (bomEnc.equals(XmlStreamReaderConstants.UTF_32BE) || bomEnc.equals(XmlStreamReaderConstants.UTF_32LE)) {
            if (xmlGuessEnc != null && !xmlGuessEnc.equals(bomEnc)) {
                final String msg = MessageFormat.format(XmlStreamReaderConstants.RAW_EX_1, bomEnc, xmlGuessEnc, xmlEnc);
                throw new XmlStreamReaderException(msg, bomEnc, xmlGuessEnc, xmlEnc);
            }
            if (xmlEnc != null && !xmlEnc.equals(XmlStreamReaderConstants.UTF_32) && !xmlEnc.equals(bomEnc)) {
                final String msg = MessageFormat.format(XmlStreamReaderConstants.RAW_EX_1, bomEnc, xmlGuessEnc, xmlEnc);
                throw new XmlStreamReaderException(msg, bomEnc, xmlGuessEnc, xmlEnc);
            }
            return bomEnc;
        }

        // BOM is something else
        final String msg = MessageFormat.format(XmlStreamReaderConstants.RAW_EX_2, bomEnc, xmlGuessEnc, xmlEnc);
        throw new XmlStreamReaderException(msg, bomEnc, xmlGuessEnc, xmlEnc);
    }


    /**
     * Calculate the HTTP encoding.
     *
     * @param httpContentType The HTTP content type
     * @param bomEnc          BOM encoding
     * @param xmlGuessEnc     XML Guess encoding
     * @param xmlEnc          XML encoding
     * @param lenient         indicates if the charset encoding detection should be
     *                        relaxed.
     * @return the HTTP encoding
     * @throws IOException thrown if there is a problem reading the stream.
     */
    static String calculateHttpEncoding(final String httpContentType,
                                      final String bomEnc, final String xmlGuessEnc, final String xmlEnc,
                                      final boolean lenient, final String defaultEncoding) throws IOException {

        // Lenient and has XML encoding
        if (lenient && xmlEnc != null) {
            return xmlEnc;
        }

        // Determine mime/encoding content types from HTTP Content Type
        final String cTMime = XmlStreamReaderContentType.getContentTypeMime(httpContentType);
        final String cTEnc = XmlStreamReaderContentType.getContentTypeEncoding(httpContentType);
        final boolean appXml = XmlStreamReaderContentType.isAppXml(cTMime);
        final boolean textXml = XmlStreamReaderContentType.isTextXml(cTMime);

        // Mime type NOT "application/xml" or "text/xml"
        if (!appXml && !textXml) {
            final String msg = MessageFormat.format(XmlStreamReaderConstants.HTTP_EX_3, cTMime, cTEnc, bomEnc, xmlGuessEnc, xmlEnc);
            throw new XmlStreamReaderException(msg, cTMime, cTEnc, bomEnc, xmlGuessEnc, xmlEnc);
        }

        // No content type encoding
        if (cTEnc == null) {
            if (appXml) {
                return calculateRawEncoding(bomEnc, xmlGuessEnc, xmlEnc, defaultEncoding);
            }
            return defaultEncoding == null ? XmlStreamReaderConstants.US_ASCII : defaultEncoding;
        }

        // UTF-16BE or UTF-16LE content type encoding
        if (cTEnc.equals(XmlStreamReaderConstants.UTF_16BE) || cTEnc.equals(XmlStreamReaderConstants.UTF_16LE)) {
            if (bomEnc != null) {
                final String msg = MessageFormat.format(XmlStreamReaderConstants.HTTP_EX_1, cTMime, cTEnc, bomEnc, xmlGuessEnc, xmlEnc);
                throw new XmlStreamReaderException(msg, cTMime, cTEnc, bomEnc, xmlGuessEnc, xmlEnc);
            }
            return cTEnc;
        }

        // UTF-16 content type encoding
        if (cTEnc.equals(XmlStreamReaderConstants.UTF_16)) {
            if (bomEnc != null && bomEnc.startsWith(XmlStreamReaderConstants.UTF_16)) {
                return bomEnc;
            }
            final String msg = MessageFormat.format(XmlStreamReaderConstants.HTTP_EX_2, cTMime, cTEnc, bomEnc, xmlGuessEnc, xmlEnc);
            throw new XmlStreamReaderException(msg, cTMime, cTEnc, bomEnc, xmlGuessEnc, xmlEnc);
        }

        // UTF-32BE or UTF-132E content type encoding
        if (cTEnc.equals(XmlStreamReaderConstants.UTF_32BE) || cTEnc.equals(XmlStreamReaderConstants.UTF_32LE)) {
            if (bomEnc != null) {
                final String msg = MessageFormat.format(XmlStreamReaderConstants.HTTP_EX_1, cTMime, cTEnc, bomEnc, xmlGuessEnc, xmlEnc);
                throw new XmlStreamReaderException(msg, cTMime, cTEnc, bomEnc, xmlGuessEnc, xmlEnc);
            }
            return cTEnc;
        }

        // UTF-32 content type encoding
        if (cTEnc.equals(XmlStreamReaderConstants.UTF_32)) {
            if (bomEnc != null && bomEnc.startsWith(XmlStreamReaderConstants.UTF_32)) {
                return bomEnc;
            }
            final String msg = MessageFormat.format(XmlStreamReaderConstants.HTTP_EX_2, cTMime, cTEnc, bomEnc, xmlGuessEnc, xmlEnc);
            throw new XmlStreamReaderException(msg, cTMime, cTEnc, bomEnc, xmlGuessEnc, xmlEnc);
        }

        return cTEnc;
    }
}
