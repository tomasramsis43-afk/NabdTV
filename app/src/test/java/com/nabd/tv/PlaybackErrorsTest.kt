package com.nabd.tv

import androidx.media3.common.PlaybackException
import com.nabd.tv.PlaybackErrors.Cause
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackErrorsTest {
    private val io = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
    private fun c(http: Int?, code: Int = io) = PlaybackErrors.classify(http, code)

    @Test fun connectionLimitIsBusy() { assertEquals(Cause.Busy, c(429)); assertEquals(Cause.Busy, c(503)) }
    @Test fun refusedLoginIsDenied() { assertEquals(Cause.Denied, c(401)); assertEquals(Cause.Denied, c(403)) }
    @Test fun missingStreamIsGone() { assertEquals(Cause.Gone, c(404)); assertEquals(Cause.Gone, c(410)) }
    @Test fun otherServerErrorsAreServer() { assertEquals(Cause.Server, c(500)); assertEquals(Cause.Server, c(502)) }
    @Test fun noConnectionIsNetwork() {
        assertEquals(Cause.Network, c(null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals(Cause.Network, c(null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
    }
    @Test fun decoderProblemsAreDecoder() {
        assertEquals(Cause.Decoder, c(null, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertEquals(Cause.Decoder, c(null, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
        assertEquals(Cause.Decoder, c(null, PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED))
    }
    @Test fun brokenStreamsAreFormat() {
        assertEquals(Cause.Format, c(null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED))
        assertEquals(Cause.Format, c(null, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED))
    }
    @Test fun anythingElseIsUnknown() { assertEquals(Cause.Unknown, c(null, PlaybackException.ERROR_CODE_UNSPECIFIED)) }
}
