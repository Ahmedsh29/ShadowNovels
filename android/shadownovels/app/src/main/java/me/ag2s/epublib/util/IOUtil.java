package me.ag2s.epublib.util;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;
import java.net.URLConnection;
import java.nio.CharBuffer;
import java.nio.channels.ReadableByteChannel;
import java.nio.charset.Charset;

import me.ag2s.epublib.util.commons.io.IOConsumer;

/**
 * Most of the functions herein are re-implementations of the ones in
 * apache io IOUtils.
 * <p>
 * The reason for re-implementing this is that the functions are fairly simple
 * and using my own implementation saves the inclusion of a 200Kb jar file.
 * <p>
 * Implementations live in {@link IOUtilCopy}, {@link IOUtilLargeCopy},
 * {@link IOUtilSkip}, and {@link IOUtilClose}; this class keeps the public API.
 */
public class IOUtil {

    /**
     * Represents the end-of-file (or stream).
     *
     * @since 2.5 (made public)
     */
    public static final int EOF = -1;

    public static final int DEFAULT_BUFFER_SIZE = 1024 * 8;

    public static byte[] toByteArray(Reader in, String encoding) throws IOException {
        return IOUtilCopy.toByteArray(in, encoding);
    }

    public static byte[] toByteArray(InputStream in) throws IOException {
        return IOUtilCopy.toByteArray(in);
    }

    public static byte[] toByteArray(InputStream in, int size) throws IOException {
        return IOUtilCopy.toByteArray(in, size);
    }

    protected static int calcNewNrReadSize(int nrRead, int totalNrNread) {
        return IOUtilLargeCopy.calcNewNrReadSize(nrRead, totalNrNread);
    }

    public static void copy(InputStream in, OutputStream result) throws IOException {
        IOUtilCopy.copy(in, result);
    }

    public static long copy(final InputStream input, final OutputStream output, final int bufferSize)
            throws IOException {
        return IOUtilCopy.copy(input, output, bufferSize);
    }

    @Deprecated
    public static void copy(final InputStream input, final Writer output) throws IOException {
        IOUtilCopy.copy(input, output);
    }

    public static void copy(final InputStream input, final Writer output, final Charset inputCharset)
            throws IOException {
        IOUtilCopy.copy(input, output, inputCharset);
    }

    public static void copy(final InputStream input, final Writer output, final String inputCharsetName)
            throws IOException {
        IOUtilCopy.copy(input, output, inputCharsetName);
    }

    public static long copy(final Reader input, final Appendable output) throws IOException {
        return IOUtilCopy.copy(input, output);
    }

    public static long copy(final Reader input, final Appendable output, final CharBuffer buffer)
            throws IOException {
        return IOUtilCopy.copy(input, output, buffer);
    }

    @Deprecated
    public static void copy(final Reader input, final OutputStream output) throws IOException {
        IOUtilCopy.copy(input, output);
    }

    public static void copy(final Reader input, final OutputStream output, final Charset outputCharset)
            throws IOException {
        IOUtilCopy.copy(input, output, outputCharset);
    }

    public static void copy(final Reader input, final OutputStream output, final String outputCharsetName)
            throws IOException {
        IOUtilCopy.copy(input, output, outputCharsetName);
    }

    public static int copy(final Reader input, final Writer output) throws IOException {
        return IOUtilCopy.copy(input, output);
    }

    public static long copyLarge(final InputStream input, final OutputStream output) throws IOException {
        return IOUtilLargeCopy.copyLarge(input, output);
    }

    public static long copyLarge(final InputStream input, final OutputStream output, final byte[] buffer)
            throws IOException {
        return IOUtilLargeCopy.copyLarge(input, output, buffer);
    }

    public static long copyLarge(final InputStream input, final OutputStream output, final long inputOffset,
                                 final long length) throws IOException {
        return IOUtilLargeCopy.copyLarge(input, output, inputOffset, length);
    }

    public static long copyLarge(final InputStream input, final OutputStream output,
                                 final long inputOffset, final long length, final byte[] buffer)
            throws IOException {
        return IOUtilLargeCopy.copyLarge(input, output, inputOffset, length, buffer);
    }

    public static long copyLarge(final Reader input, final Writer output) throws IOException {
        return IOUtilLargeCopy.copyLarge(input, output);
    }

    public static long copyLarge(final Reader input, final Writer output, final char[] buffer)
            throws IOException {
        return IOUtilLargeCopy.copyLarge(input, output, buffer);
    }

    public static long copyLarge(final Reader input, final Writer output, final long inputOffset,
                                 final long length) throws IOException {
        return IOUtilLargeCopy.copyLarge(input, output, inputOffset, length);
    }

    public static long copyLarge(final Reader input, final Writer output, final long inputOffset,
                                 final long length, final char[] buffer) throws IOException {
        return IOUtilLargeCopy.copyLarge(input, output, inputOffset, length, buffer);
    }

    public static long skip(final InputStream input, final long toSkip) throws IOException {
        return IOUtilSkip.skip(input, toSkip);
    }

    public static long skip(final ReadableByteChannel input, final long toSkip) throws IOException {
        return IOUtilSkip.skip(input, toSkip);
    }

    public static long skip(final Reader input, final long toSkip) throws IOException {
        return IOUtilSkip.skip(input, toSkip);
    }

    public static void skipFully(final InputStream input, final long toSkip) throws IOException {
        IOUtilSkip.skipFully(input, toSkip);
    }

    public static void skipFully(final ReadableByteChannel input, final long toSkip) throws IOException {
        IOUtilSkip.skipFully(input, toSkip);
    }

    public static void skipFully(final Reader input, final long toSkip) throws IOException {
        IOUtilSkip.skipFully(input, toSkip);
    }

    public static int length(final byte[] array) {
        return IOUtilClose.length(array);
    }

    public static int length(final char[] array) {
        return IOUtilClose.length(array);
    }

    public static int length(final CharSequence csq) {
        return IOUtilClose.length(csq);
    }

    public static int length(final Object[] array) {
        return IOUtilClose.length(array);
    }

    public static void close(final Closeable closeable) throws IOException {
        IOUtilClose.close(closeable);
    }

    public static void close(final Closeable... closeables) throws IOException {
        IOUtilClose.close(closeables);
    }

    public static void close(final Closeable closeable, final IOConsumer<IOException> consumer)
            throws IOException {
        IOUtilClose.close(closeable, consumer);
    }

    public static void close(final URLConnection conn) {
        IOUtilClose.close(conn);
    }

    @SuppressWarnings("unused")
    public static String Stream2String(InputStream inputStream) {
        return IOUtilCopy.Stream2String(inputStream);
    }
}
