package com.aman.music.data

import android.content.Context
import android.net.Uri
import android.util.JsonWriter
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

fun norm(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")
fun fingerprint(title: String, artist: String, album: String) = norm(title) + "|" + norm(artist) + "|" + norm(album)
fun durationClose(a: Long, b: Long) = a == 0L || b == 0L || abs(a - b) <= 2000

/** In-memory lookup of the current library used by import and restore to detect duplicates and missing-file matches. */
class LocalIndex(songs: List<Song>) {
    private val byUri = HashMap<String, Song>()
    private val byFp = HashMap<String, MutableList<Song>>()
    init { songs.forEach { add(it) } }
    fun add(s: Song) { byUri[s.uri] = s; byFp.getOrPut(fingerprint(s.title, s.artist, s.album)) { mutableListOf() }.add(s) }
    fun hasUri(u: String) = byUri.containsKey(u)
    fun uriMatch(u: String): Song? = byUri[u]
    fun candidates(title: String, artist: String, album: String, dur: Long): List<Song> =
        byFp[fingerprint(title, artist, album)]?.filter { durationClose(it.durationMs, dur) } ?: emptyList()
    fun findLive(s: Song) = candidates(s.title, s.artist, s.album, s.durationMs).firstOrNull { !it.missing }
    fun findMissing(s: Song) = candidates(s.title, s.artist, s.album, s.durationMs).firstOrNull { it.missing }
    fun relinked(old: Song, newUri: String) {
        byUri.remove(old.uri)
        val n = old.copy(uri = newUri, missing = false)
        byUri[newUri] = n
        byFp[fingerprint(old.title, old.artist, old.album)]?.let { l -> val i = l.indexOfFirst { it.id == old.id }; if (i >= 0) l[i] = n }
    }
}

/**
 * Backup file = UTF-8 JSON, format "aman-music-backup", version 1 (see BACKUP_FORMAT.md).
 * It holds song details, favorites and playlists. It never contains music files and is never sent anywhere.
 */
object Backup {
    const val FORMAT = "aman-music-backup"
    const val VERSION = 1

    class BackupException(msg: String) : Exception(msg)
    data class Options(val library: Boolean, val favorites: Boolean, val playlists: Boolean)
    class BSong(
        val id: Long, val uri: String, val title: String, val artist: String, val album: String, val albumArtist: String,
        val durationMs: Long, val addedAt: Long, val lastPlayedAt: Long, val playCount: Int, val favorite: Boolean
    )
    class BPlaylist(val name: String, val songIds: List<Long>)
    class Parsed(val createdAt: Long, val includes: Set<String>, val songs: List<BSong>, val playlists: List<BPlaylist>)
    class Preview(val parsed: Parsed, val matched: Int, val toAddMissing: Int)
    class Report(
        var matched: Int = 0, var addedMissing: Int = 0, var duplicatesInBackup: Int = 0, var favorites: Int = 0,
        var playlistsCreated: Int = 0, var playlistsMerged: Int = 0, var entriesAdded: Int = 0, var entriesSkipped: Int = 0
    )

    suspend fun export(ctx: Context, dest: Uri, o: Options): Int = withContext(Dispatchers.IO) {
        val dao = MusicDb.get(ctx).dao()
        val songs = dao.snapshot()
        val lists = if (o.playlists) dao.playlistsSnapshot().sortedWith(compareBy({ it.sortOrder }, { it.id })) else emptyList()
        val links = if (o.playlists) dao.allPlaylistLinks().groupBy { it.playlistId } else emptyMap()
        val needed: List<Song> = if (o.library) songs else {
            val ids = HashSet<Long>()
            if (o.favorites) songs.filter { it.favorite }.forEach { ids += it.id }
            links.values.forEach { l -> l.forEach { ids += it.songId } }
            songs.filter { it.id in ids }
        }
        val out = ctx.contentResolver.openOutputStream(dest, "wt") ?: throw BackupException("Could not open the file for writing.")
        out.use {
            JsonWriter(it.bufferedWriter(Charsets.UTF_8)).use { w ->
                w.setIndent("  ")
                w.beginObject()
                w.name("format").value(FORMAT)
                w.name("version").value(VERSION.toLong())
                w.name("createdAt").value(System.currentTimeMillis())
                w.name("includes").beginArray()
                if (o.library) w.value("library"); if (o.favorites) w.value("favorites"); if (o.playlists) w.value("playlists")
                w.endArray()
                w.name("songs").beginArray()
                for (s in needed) {
                    w.beginObject()
                    w.name("id").value(s.id); w.name("uri").value(s.uri); w.name("title").value(s.title)
                    w.name("artist").value(s.artist); w.name("album").value(s.album); w.name("albumArtist").value(s.albumArtist)
                    w.name("durationMs").value(s.durationMs)
                    if (o.library) { w.name("addedAt").value(s.addedAt); w.name("lastPlayedAt").value(s.lastPlayedAt); w.name("playCount").value(s.playCount.toLong()) }
                    if (o.favorites) w.name("favorite").value(s.favorite)
                    w.endObject()
                }
                w.endArray()
                w.name("playlists").beginArray()
                for (p in lists) {
                    w.beginObject(); w.name("name").value(p.name)
                    w.name("songIds").beginArray()
                    (links[p.id] ?: emptyList()).sortedWith(compareBy({ it.position }, { it.songId })).forEach { l -> w.value(l.songId) }
                    w.endArray(); w.endObject()
                }
                w.endArray()
                w.endObject()
            }
        }
        needed.size
    }

    private fun str(o: JSONObject, k: String) = if (o.isNull(k)) "" else o.optString(k)

    /** Reads and validates. Throws BackupException with a plain-language reason; touches nothing in the database. */
    suspend fun read(ctx: Context, src: Uri): Parsed = withContext(Dispatchers.IO) {
        val text = ctx.contentResolver.openInputStream(src)?.use { it.bufferedReader(Charsets.UTF_8).readText() }
            ?: throw BackupException("Could not open that file.")
        if (text.length > 60_000_000) throw BackupException("That file is too large to be an A.D music backup.")
        val root = try { JSONObject(text) } catch (e: JSONException) { throw BackupException("That file is not valid JSON, so it is not an A.D music backup.") }
        if (root.optString("format") != FORMAT) throw BackupException("That file is not an A.D music backup.")
        val v = root.optInt("version", -1)
        if (v < 1) throw BackupException("The backup has no valid version number.")
        if (v > VERSION) throw BackupException("This backup was made by a newer A.D music (format $v). Update the app to restore it.")
        val arr = root.optJSONArray("songs") ?: throw BackupException("The backup has no song list.")
        val songs = ArrayList<BSong>(arr.length()); val ids = HashSet<Long>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: throw BackupException("Song #${i + 1} is damaged.")
            val id = o.optLong("id", -1); val title = str(o, "title").trim()
            if (id < 0 || title.isEmpty()) throw BackupException("Song #${i + 1} is missing its id or title.")
            if (!ids.add(id)) throw BackupException("The backup lists song id $id twice.")
            songs += BSong(
                id, str(o, "uri"), title, str(o, "artist").ifBlank { "Unknown artist" }, str(o, "album").ifBlank { "Unknown album" },
                str(o, "albumArtist"), o.optLong("durationMs", 0).coerceAtLeast(0), o.optLong("addedAt", 0), o.optLong("lastPlayedAt", 0),
                o.optInt("playCount", 0).coerceAtLeast(0), o.optBoolean("favorite", false)
            )
        }
        val pl = ArrayList<BPlaylist>()
        root.optJSONArray("playlists")?.let { pa ->
            for (i in 0 until pa.length()) {
                val o = pa.optJSONObject(i) ?: throw BackupException("Playlist #${i + 1} is damaged.")
                val name = str(o, "name").trim()
                if (name.isEmpty()) throw BackupException("Playlist #${i + 1} has no name.")
                val ia = o.optJSONArray("songIds") ?: throw BackupException("Playlist “$name” has no song list.")
                val list = ArrayList<Long>(ia.length())
                for (j in 0 until ia.length()) {
                    val sid = ia.optLong(j, -1)
                    if (sid !in ids) throw BackupException("Playlist “$name” refers to a song that is not in the backup.")
                    list += sid
                }
                pl += BPlaylist(name, list)
            }
        }
        val inc = HashSet<String>()
        root.optJSONArray("includes")?.let { for (i in 0 until it.length()) inc += it.optString(i) }
        Parsed(root.optLong("createdAt", 0), inc, songs, pl)
    }

    private fun match(index: LocalIndex, b: BSong): Song? =
        index.uriMatch(b.uri) ?: index.candidates(b.title, b.artist, b.album, b.durationMs).let { c -> c.firstOrNull { !it.missing } ?: c.firstOrNull() }

    suspend fun preview(ctx: Context, p: Parsed): Preview = withContext(Dispatchers.IO) {
        val index = LocalIndex(MusicDb.get(ctx).dao().snapshot())
        val m = p.songs.count { match(index, it) != null }
        Preview(p, m, p.songs.size - m)
    }

    /** Merges into the library: existing songs/playlists are kept, duplicates skipped, unmatched songs added as "file missing". */
    suspend fun restore(ctx: Context, p: Parsed): Report = withContext(Dispatchers.IO) {
        val db = MusicDb.get(ctx); val dao = db.dao(); val r = Report()
        db.withTransaction {
            val index = LocalIndex(dao.snapshot())
            val map = HashMap<Long, Long>(); val used = HashSet<Long>()
            for (b in p.songs) {
                var m = match(index, b)
                if (m != null) {
                    if (!used.add(m.id)) r.duplicatesInBackup++ else r.matched++
                    if ("favorites" in p.includes && b.favorite && !m.favorite) { dao.markFavorite(m.id); r.favorites++ }
                    if ("library" in p.includes) dao.mergeStats(m.id, b.playCount, b.lastPlayedAt)
                } else {
                    val uri = b.uri.ifBlank { "missing:" + UUID.randomUUID() }
                    val ns = Song(
                        uri = uri, title = b.title, artist = b.artist, album = b.album, durationMs = b.durationMs,
                        addedAt = if (b.addedAt > 0) b.addedAt else System.currentTimeMillis(),
                        lastPlayedAt = if ("library" in p.includes) b.lastPlayedAt else 0,
                        playCount = if ("library" in p.includes) b.playCount else 0,
                        favorite = "favorites" in p.includes && b.favorite, albumArtist = b.albumArtist, missing = true
                    )
                    m = ns.copy(id = dao.insertSong(ns)); index.add(m); used.add(m.id); r.addedMissing++
                    if (m.favorite) r.favorites++
                }
                map[b.id] = m.id
            }
            val existing = dao.playlistsSnapshot().toMutableList(); var order = dao.nextPlaylistOrder()
            for (bp in p.playlists) {
                var pl = existing.firstOrNull { it.name.equals(bp.name, ignoreCase = true) }
                if (pl == null) {
                    val id = dao.addPlaylist(Playlist(name = bp.name, sortOrder = order))
                    pl = Playlist(id, bp.name, order++); existing += pl; r.playlistsCreated++
                } else r.playlistsMerged++
                for (sid in bp.songIds) {
                    val lid = map[sid] ?: continue
                    if (dao.addToPlaylist(PlaylistSong(pl.id, lid, dao.nextSongPos(pl.id))) != -1L) r.entriesAdded++ else r.entriesSkipped++
                }
            }
        }
        r
    }
}
