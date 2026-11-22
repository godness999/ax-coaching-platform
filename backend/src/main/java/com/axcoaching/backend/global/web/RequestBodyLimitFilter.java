package com.axcoaching.backend.global.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * API.md 3.2: a non-multipart request body (JSON) may be at most 1 MiB UTF-8. A declared
 * Content-Length over the limit fails on the first read; a chunked body fails once more than the
 * limit has been read. The failure is a {@link RequestBodyTooLargeException} that ApiExceptionHandler
 * maps to 413 REQUEST_TOO_LARGE. Multipart limits are separate (spring.servlet.multipart.*).
 * Nothing is truncated: a body is either read completely or rejected.
 */
@Component
public class RequestBodyLimitFilter extends OncePerRequestFilter {
    public static final long MAX_BODY_BYTES = 1024L * 1024L;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String type = request.getContentType();
        return type != null && type.toLowerCase().startsWith("multipart/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(new LimitedRequest(request), response);
    }

    /** Thrown while reading; an IOException so message converters report it as unreadable input. */
    public static final class RequestBodyTooLargeException extends IOException {
        RequestBodyTooLargeException() {
            super("Request body exceeds " + MAX_BODY_BYTES + " bytes");
        }
    }

    private static final class LimitedRequest extends HttpServletRequestWrapper {
        private ServletInputStream stream;

        LimitedRequest(HttpServletRequest request) {
            super(request);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) {
                stream = new LimitedInputStream(super.getInputStream(), getContentLengthLong());
            }
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }
    }

    private static final class LimitedInputStream extends ServletInputStream {
        private final ServletInputStream delegate;
        private final long declaredLength;
        private long count;

        LimitedInputStream(ServletInputStream delegate, long declaredLength) {
            this.delegate = delegate;
            this.declaredLength = declaredLength;
        }

        private void checkDeclared() throws IOException {
            if (declaredLength > MAX_BODY_BYTES) throw new RequestBodyTooLargeException();
        }

        private int counted(int read) throws IOException {
            if (read > 0) {
                count += read;
                if (count > MAX_BODY_BYTES) throw new RequestBodyTooLargeException();
            }
            return read;
        }

        @Override
        public int read() throws IOException {
            checkDeclared();
            int value = delegate.read();
            if (value >= 0) counted(1);
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            checkDeclared();
            return counted(delegate.read(buffer, offset, length));
        }

        @Override public boolean isFinished() { return delegate.isFinished(); }
        @Override public boolean isReady() { return delegate.isReady(); }
        @Override public void setReadListener(ReadListener listener) { delegate.setReadListener(listener); }
        @Override public int available() throws IOException { return delegate.available(); }
        @Override public void close() throws IOException { delegate.close(); }
    }
}
