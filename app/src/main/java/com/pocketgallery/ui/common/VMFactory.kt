package com.pocketgallery.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

/** Manual DI: ViewModels built straight from [com.pocketgallery.Container]. */
object VMFactory {
    inline fun <reified T : ViewModel> of(crossinline create: () -> T): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
        }
}
