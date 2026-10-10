package com.careerguidance.backend.cvreview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.DelegatingServletInputStream;
import org.springframework.mock.web.MockHttpServletRequest;

import com.careerguidance.backend.cvreview.CvUnreadableException.Reason;

import jakarta.servlet.ServletInputStream;

/**
 * How the request body is read (Decision 58, R1): into memory up to the limit, and a refused body drained first so
 * the refusal reaches a client that is still sending (Stage 1's checkpoint finding).
 */
class CvReviewControllerBodyTest {

    private static final long LIMIT = 5L * 1024 * 1024;

    /** A body of the given size that counts how much of it was read. */
    static final class CountingBody extends ByteArrayInputStream {
        CountingBody(int size) {
            super(new byte[size]);
        }

        long consumed() {
            return pos;
        }
    }

    private static MockHttpServletRequest request(CountingBody body, long declared) {
        return new MockHttpServletRequest("POST", "/api/cv-reviews") {
            @Override
            public long getContentLengthLong() {
                return declared;
            }

            @Override
            public ServletInputStream getInputStream() {
                return new DelegatingServletInputStream(body);
            }
        };
    }

    @Test
    void aBodyWithinTheLimitIsReadWhole() throws IOException {
        CountingBody body = new CountingBody(1000);

        assertThat(CvReviewController.bounded(request(body, 1000), LIMIT)).hasSize(1000);
    }

    @Test
    void aDeclaredBodyOverTheLimitIsReadToItsEndBeforeTheRefusalSoTheClientReceivesIt() {
        int size = (int) LIMIT + 1024 * 1024; // 6 MB, the upload that hung at the checkpoint
        CountingBody body = new CountingBody(size);

        assertThatThrownBy(() -> CvReviewController.bounded(request(body, size), LIMIT))
                .isInstanceOf(CvUnreadableException.class)
                .extracting(e -> ((CvUnreadableException) e).reason()).isEqualTo(Reason.TOO_LARGE);
        assertThat(body.consumed()).isEqualTo(size);
    }

    @Test
    void anUndeclaredBodyThatPassesTheLimitIsAlsoDrainedBeforeTheRefusal() {
        int size = (int) LIMIT + 4096;
        CountingBody body = new CountingBody(size);

        assertThatThrownBy(() -> CvReviewController.bounded(request(body, -1), LIMIT))
                .isInstanceOf(CvUnreadableException.class);
        assertThat(body.consumed()).isEqualTo(size);
    }

    @Test
    void aBodyDeclaredBeyondTheDrainLimitIsRefusedWithoutBeingRead() {
        CountingBody body = new CountingBody(1024);

        assertThatThrownBy(() -> CvReviewController.bounded(request(body, CvReviewController.DRAIN_LIMIT + 1), LIMIT))
                .isInstanceOf(CvUnreadableException.class);
        assertThat(body.consumed()).isZero();
    }

    @Test
    void drainingNeverReadsPastTheDrainLimit() {
        int size = (int) CvReviewController.DRAIN_LIMIT + 1024 * 1024; // more than declared would allow
        CountingBody body = new CountingBody(size);

        assertThatThrownBy(() -> CvReviewController.bounded(request(body, -1), LIMIT))
                .isInstanceOf(CvUnreadableException.class);
        assertThat(body.consumed()).isLessThanOrEqualTo(CvReviewController.DRAIN_LIMIT);
    }
}
