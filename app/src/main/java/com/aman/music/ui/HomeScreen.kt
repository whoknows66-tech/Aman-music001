package com.aman.music.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aman.music.LibraryViewModel
import com.aman.music.data.Song
import com.aman.music.ui.theme.*
import java.util.Calendar

@Composable
fun HomeScreen(lib: LibraryViewModel, currentId: String?, open: (String) -> Unit, goTab: (Int) -> Unit) {
    val a = LocalActions.current
    val library by lib.library.collectAsState()
    val recentlyPlayed by lib.recentlyPlayed.collectAsState()
    val recentlyAdded by lib.recentlyAdded.collectAsState()
    val favorites by lib.favorites.collectAsState()
    val artists by lib.artists.collectAsState()
    val albums by lib.albums.collectAsState()
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Good night" }
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "A.D MUSIC",
                        style = MaterialTheme.typography.labelLarge.copy(brush = Brush.linearGradient(listOf(Purple, Color(0xFFE0C8FF))), letterSpacing = 3.sp, fontWeight = FontWeight.Bold)
                    )
                    Text(greeting, style = MaterialTheme.typography.headlineLarge)
                    Text(
                        if (library.isEmpty()) "Add some music to get started" else plural(library.size, "song") + " ready offline",
                        color = Muted, style = MaterialTheme.typography.bodyMedium
                    )
                }
                IconButton(a.openSearch) { Icon(Icons.Filled.Search, "Search") }
                IconButton(a.openOnline) { Icon(Icons.Filled.Cloud, "Online music") }
                IconButton(a.openTools) { Icon(Icons.Filled.Build, "Library tools") }
                AddMusicButton()
            }
        }
        if (library.isEmpty()) {
            item { EmptyLibrary(Modifier.padding(top = 24.dp)) }
        } else {
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Shortcut(Icons.Filled.MusicNote, "Songs", library.size) { goTab(1) } }
                    item { Shortcut(Icons.Filled.Person, "Artists", artists.size) { goTab(2) } }
                    item { Shortcut(Icons.Filled.Album, "Albums", albums.size) { goTab(3) } }
                    item { Shortcut(Icons.Filled.Favorite, "Favorites", favorites.size) { open("f") } }
                }
            }
            if (recentlyPlayed.isNotEmpty()) {
                item { SectionHeader("Recently played", "See all") { open("r") } }
                item { SongRowLazy(recentlyPlayed.take(20), currentId) }
            }
            if (recentlyAdded.isNotEmpty()) {
                item { SectionHeader("Recently added", "See all") { open("n") } }
                item { SongRowLazy(recentlyAdded.take(20), currentId) }
            }
            if (favorites.isNotEmpty()) {
                item { SectionHeader("Favorites", "See all") { open("f") } }
                item { SongRowLazy(favorites.take(20), currentId) }
            }
            item { SectionHeader("Artists", "See all") { goTab(2) } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(artists.take(20), key = { it.name }) { ArtistCard(it, Modifier.width(130.dp)) { open("a:" + it.name) } }
                }
            }
            item { SectionHeader("Albums", "See all") { goTab(3) } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(albums.take(20), key = { it.id }) { AlbumCard(it, Modifier.width(150.dp)) { open("l:" + it.id) } }
                }
            }
        }
    }
}

@Composable
private fun SongRowLazy(list: List<Song>, currentId: String?) {
    val a = LocalActions.current
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(list, key = { _, s -> s.id }) { i, s -> SongCard(s, s.id.toString() == currentId) { a.play(list, i) } }
    }
}

@Composable
private fun Shortcut(icon: ImageVector, label: String, count: Int, onClick: () -> Unit) {
    Surface(onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = Purple)
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.width(8.dp))
            Text("$count", color = Muted, style = MaterialTheme.typography.labelMedium)
        }
    }
}
