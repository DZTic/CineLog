package com.example.util

import androidx.annotation.StringRes
import com.example.R
import retrofit2.HttpException
import java.io.IOException

/**
 * Maps a loading failure to a user-facing message instead of showing raw exception text
 * such as "HTTP 429" or "Unable to resolve host…" (#155).
 */
@StringRes
fun Throwable.toUserMessageRes(): Int = when (this) {
    is HttpException -> when (code()) {
        429 -> R.string.error_rate_limited
        401, 403 -> R.string.error_unauthorized
        else -> R.string.error_server
    }
    is IOException -> R.string.error_network
    else -> R.string.error_generic
}
