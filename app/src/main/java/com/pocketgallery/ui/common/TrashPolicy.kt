package com.pocketgallery.ui.common

/**
 * Trash UX policy: the OS trash is recoverable, so the app does not add its own
 * confirmation by default. A cancelled OS request (result != OK) must not be
 * treated as a deletion.
 */
object TrashPolicy {

    const val CONFIRM_BY_DEFAULT = false

    fun shouldRemoveLocalRow(osResultOk: Boolean): Boolean = osResultOk
}
