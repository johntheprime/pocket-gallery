package com.pocketgallery.ui.albums

import com.pocketgallery.data.db.entity.AlbumEntity

data class AlbumSplit(
    val active: List<AlbumEntity>,
    val archived: List<AlbumEntity>,
)

object AlbumSections {

    fun split(albums: List<AlbumEntity>): AlbumSplit =
        AlbumSplit(
            active = albums.filterNot { it.archived },
            archived = albums.filter { it.archived },
        )
}
