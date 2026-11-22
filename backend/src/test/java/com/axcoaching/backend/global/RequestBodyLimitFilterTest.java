package com.axcoaching.backend.global;

import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter.RequestBodyTooLargeException;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.assertj.core.api.Assertions.*;

/** Chunked bodies (no Content-Length) and multipart bypass; MockMvc always sets Content-Length. */
class RequestBodyLimitFilterTest {
    private static final int LIMIT = (int) RequestBodyLimitFilter.MAX_BODY_BYTES;

    private static MockHttpServletRequest chunked(int bytes, String contentType) {
        var request = new MockHttpServletRequest("PATCH", "/api/creator-profile") {
            @Override public long getContentLengthLong() { return -1; }
            @Override public int getContentLength() { return -1; }
        };
        request.setContentType(contentType);
        request.setContent(new byte[bytes]);
        return request;
    }

    private static long readAll(MockHttpServletRequest request) throws Exception {
        long[] total = {0};
        new RequestBodyLimitFilter().doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            var in = ((HttpServletRequest) req).getInputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) >= 0; ) total[0] += n;
        });
        return total[0];
    }

    @Test void chunkedBodyAtLimitPassesAndOneByteMoreFails() throws Exception {
        assertThat(readAll(chunked(LIMIT, "application/json"))).isEqualTo(LIMIT);
        assertThatThrownBy(() -> readAll(chunked(LIMIT + 1, "application/json")))
                .isInstanceOf(RequestBodyTooLargeException.class);
    }

    @Test void multipartIsLeftToMultipartLimits() throws Exception {
        assertThat(readAll(chunked(LIMIT + 1, "multipart/form-data; boundary=x"))).isEqualTo(LIMIT + 1);
    }
}
