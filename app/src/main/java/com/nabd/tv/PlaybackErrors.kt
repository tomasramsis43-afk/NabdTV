package com.nabd.tv

import androidx.media3.common.PlaybackException

/** Turns a playback failure into a message that tells the viewer what happened and what to try, instead of "could not play". */
object PlaybackErrors {
    enum class Cause { Busy, Denied, Gone, Server, Network, Decoder, Format, Unknown }

    /** Pure classification (unit-tested): [http] is the HTTP status if the server answered, [errorCode] the Media3 error code. */
    fun classify(http: Int?, errorCode: Int): Cause = when {
        http == 429 || http == 503 || http == 458 -> Cause.Busy
        http == 401 || http == 403 || http == 407 || http == 451 -> Cause.Denied
        http == 404 || http == 410 -> Cause.Gone
        http != null && http >= 500 -> Cause.Server
        errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> Cause.Network
        errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
            errorCode in PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED..PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> Cause.Decoder
        errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
            errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
            errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> Cause.Format
        else -> Cause.Unknown
    }

    fun message(cause: Cause): String = when (cause) {
        Cause.Busy -> S(R.string.a_8ebc053f)
        Cause.Denied -> S(R.string.perr_denied)
        Cause.Gone -> S(R.string.perr_gone)
        Cause.Server -> S(R.string.perr_server)
        Cause.Network -> S(R.string.perr_network)
        Cause.Decoder -> S(R.string.perr_decoder)
        Cause.Format -> S(R.string.perr_format)
        Cause.Unknown -> S(R.string.a_ade6c5da)
    }
}
