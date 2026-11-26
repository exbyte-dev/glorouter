package dev.glo.companion.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import dev.glo.companion.R
import dev.glo.companion.net.CleartextBlocked
import dev.glo.companion.net.LoginFailed
import dev.glo.companion.net.RouterBusy
import dev.glo.companion.net.RouterUnreachable

/**
 * What to tell a person, not a developer. The exceptions carry protocol
 * detail (result codes, attempt counts) that helps debugging and means
 * nothing to someone checking their signal, so the screen gets one short,
 * actionable line instead. Messages already written for people pass through.
 */
fun Application.friendly(e: Throwable): String = when (e) {
    is RouterUnreachable -> getString(R.string.err_unreachable)
    is CleartextBlocked -> getString(R.string.err_address)
    is RouterBusy -> getString(R.string.err_busy)
    is LoginFailed -> getString(R.string.err_login)
    else -> e.message?.takeIf { it.length <= 90 } ?: getString(R.string.err_generic)
}

fun AndroidViewModel.friendly(e: Throwable): String = getApplication<Application>().friendly(e)
