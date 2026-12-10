package me.ag2s.epublib.util.commons.io;

import me.ag2s.epublib.util.IOUtil;

/**
 * Encoding names, BOM definitions, and detection messages for {@link XmlStreamReader}.
 */
final class XmlStreamReaderConstants {

    static final int BUFFER_SIZE = IOUtil.DEFAULT_BUFFER_SIZE;

    static final String UTF_8 = "UTF-8";

    static final String US_ASCII = "US-ASCII";

    static final String UTF_16BE = "UTF-16BE";

    static final String UTF_16LE = "UTF-16LE";

    static final String UTF_32BE = "UTF-32BE";

    static final String UTF_32LE = "UTF-32LE";

    static final String UTF_16 = "UTF-16";

    static final String UTF_32 = "UTF-32";

    static final String EBCDIC = "CP1047";

    static final ByteOrderMark[] BOMS = new ByteOrderMark[]{
            ByteOrderMark.UTF_8,
            ByteOrderMark.UTF_16BE,
            ByteOrderMark.UTF_16LE,
            ByteOrderMark.UTF_32BE,
            ByteOrderMark.UTF_32LE
    };

    // UTF_16LE and UTF_32LE have the same two starting BOM bytes.
    static final ByteOrderMark[] XML_GUESS_BYTES = new ByteOrderMark[]{
            new ByteOrderMark(UTF_8, 0x3C, 0x3F, 0x78, 0x6D),
            new ByteOrderMark(UTF_16BE, 0x00, 0x3C, 0x00, 0x3F),
            new ByteOrderMark(UTF_16LE, 0x3C, 0x00, 0x3F, 0x00),
            new ByteOrderMark(UTF_32BE, 0x00, 0x00, 0x00, 0x3C,
                    0x00, 0x00, 0x00, 0x3F, 0x00, 0x00, 0x00, 0x78, 0x00, 0x00, 0x00, 0x6D),
            new ByteOrderMark(UTF_32LE, 0x3C, 0x00, 0x00, 0x00,
                    0x3F, 0x00, 0x00, 0x00, 0x78, 0x00, 0x00, 0x00, 0x6D, 0x00, 0x00, 0x00),
            new ByteOrderMark(EBCDIC, 0x4C, 0x6F, 0xA7, 0x94)
    };

    static final String RAW_EX_1 =
            "Invalid encoding, BOM [{0}] XML guess [{1}] XML prolog [{2}] encoding mismatch";

    static final String RAW_EX_2 =
            "Invalid encoding, BOM [{0}] XML guess [{1}] XML prolog [{2}] unknown BOM";

    static final String HTTP_EX_1 =
            "Invalid encoding, CT-MIME [{0}] CT-Enc [{1}] BOM [{2}] XML guess [{3}] XML prolog [{4}], BOM must be NULL";

    static final String HTTP_EX_2 =
            "Invalid encoding, CT-MIME [{0}] CT-Enc [{1}] BOM [{2}] XML guess [{3}] XML prolog [{4}], encoding mismatch";

    static final String HTTP_EX_3 =
            "Invalid encoding, CT-MIME [{0}] CT-Enc [{1}] BOM [{2}] XML guess [{3}] XML prolog [{4}], Invalid MIME";
}
