package com.pocketgallery.ui.albums

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.AlbumEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AlbumsViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Container.repository

    data class UiState(
        val albums: List<AlbumEntity> = emptyList(),
        /** Photo count per album id (system albums count their bucket). */
        val memberCounts: Map<Long, Int> = emptyMap(),
        val message: Int? = null,
        val token: Int = 0,
    )

    private val message = MutableStateFlow<Pair<Int, Int>?>(null)

    val state: StateFlow<UiState> = combine(
        repo.observeAlbums(),
        Container.db.albumDao().observeMemberCounts(),
        Container.db.photoDao().observeBucketCounts(),
        message,
    ) { albums, memberCounts, bucketCounts, msg ->
        val custom = memberCounts.associate { it.albumId to it.count.toInt() }
        val bucket = bucketCounts.associate { it.bucketId to it.count.toInt() }
        UiState(
            albums = albums,
            memberCounts = albums.associate { album ->
                album.id to (if (album.isSystem) {
                    album.bucketId?.let { bucket[it] } ?: 0
                } else {
                    custom[album.id] ?: 0
                })
            },
            message = msg?.first,
            token = msg?.second ?: 0,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun consumeMessage() {
        message.value = null
    }

    /** Create a custom album; reports success or name-collision. */
    fun createAlbum(name: String, onCreated: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val id = repo.createCustomAlbum(name)
            if (id == null) {
                message.value = R.string.album_name_taken to nextToken()
            } else {
                message.value = R.string.album_created to nextToken()
                onCreated(id)
            }
        }
    }

    fun deleteAlbum(albumId: Long) {
        viewModelScope.launch { repo.deleteCustomAlbum(albumId) }
    }

    fun setArchived(albumId: Long, archived: Boolean) {
        viewModelScope.launch { repo.setAlbumArchived(albumId, archived) }
    }

    private fun nextToken(): Int = (message.value?.second ?: 0) + 1
}
