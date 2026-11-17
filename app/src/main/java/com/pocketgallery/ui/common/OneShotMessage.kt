package com.pocketgallery.ui.common

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A transient message that must be shown exactly once. Persisting the payload
 * in a surviving ViewModel made re-entering the screen replay old banners
 * (reported: the sync result popped up every time Settings was opened), so the
 * UI consumes it after showing.
 */
class OneShotMessage<T> {

    data class Banner<T>(val value: T, val id: Int)

    private var nextId = 0
    private val current = MutableStateFlow<Banner<T>?>(null)

    val value: Banner<T>? get() = current.value

    fun post(value: T) {
        current.value = Banner(value, ++nextId)
    }

    /** Clears the banner; safe to call twice. */
    fun consume() {
        current.value = null
    }
}
