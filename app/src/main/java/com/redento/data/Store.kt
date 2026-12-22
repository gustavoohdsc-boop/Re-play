package com.redento.data

import android.content.Context
import com.redento.domain.HistoryItem
import com.redento.domain.HistoryPage
import com.redento.domain.HistoryDates
import kotlinx.coroutines.flow.update
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import androidx.room.withTransaction
import com.redento.domain.Listening
import com.redento.domain.MusicCollection
import com.redento.domain.Kind
import com.redento.domain.Details
import com.redento.domain.Track
import com.redento.domain.validBookmarks
import com.redento.domain.SoundProfile
import com.redento.domain.bandFrequencies
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

@Entity data class SavedTrack(@PrimaryKey val id: String, val json: String)
data class HistoryGroup(val section:Int, val lastTime:Long, val hits:Int, val json:String)
@Entity(indices=[Index("timestamp"),Index("trackId")]) data class Play(@PrimaryKey val id: String, val trackId: String, val artistId: String, val genre: String, val timestamp: Long, val ms: Long, val json: String)
@Entity(primaryKeys = ["id", "kind", "source"])
data class FavoriteCollection(val id: String, val kind: String, val source: String, val name: String, val art: String, val subtitle: String)
@Entity data class Follow(@PrimaryKey val id: String, val name: String, val art: String)
@Entity data class UserList(@PrimaryKey val id: String, val title: String)
@Entity(primaryKeys = ["listId", "trackId"], foreignKeys = [ForeignKey(entity = UserList::class, parentColumns = ["id"], childColumns = ["listId"], onDelete = ForeignKey.CASCADE)])
data class Member(val listId: String, val trackId: String, val added: Long, val json: String)
@Entity data class SearchEntry(@PrimaryKey val text: String, val timestamp: Long)
@Entity data class Video(@PrimaryKey val alias: String, val id: String?, val result: String)
@Entity data class Quota(@PrimaryKey val day: String, val used: Int)

data class MemberOrder(val trackId: String, val added: Long)

internal fun newPlaylistMembers(id: String, tracks: List<Track>, existing: List<MemberOrder>,
                               now: Long, encode: (Track) -> String): List<Member> {
    val seen = existing.mapTo(hashSetOf()) { it.trackId }
    var last = maxOf(now - 1, existing.maxOfOrNull { it.added } ?: -1L)
    return tracks.mapNotNull { track ->
        if (!seen.add(track.id)) return@mapNotNull null
        last = Math.incrementExact(last)
        Member(id, track.id, last, encode(track))
    }
}

@Dao interface MusicDao {
    // Upserts keep the rowid, so it follows the order in which songs were liked.
    @Query("SELECT * FROM SavedTrack ORDER BY rowid DESC") fun likes(): Flow<List<SavedTrack>>
    @Query("SELECT EXISTS(SELECT 1 FROM SavedTrack WHERE id=:id)") suspend fun isLiked(id: String): Boolean
    @Upsert suspend fun like(item: SavedTrack)
    @Query("DELETE FROM SavedTrack WHERE id = :id") suspend fun unlike(id: String)
    @Query("SELECT * FROM Play ORDER BY timestamp DESC") fun plays(): Flow<List<Play>>
    @Query("SELECT * FROM Play ORDER BY timestamp DESC LIMIT 150") suspend fun recent():List<Play>
    @Query("SELECT * FROM Play WHERE ms >= 30000 AND trackId NOT GLOB 'pod:*' ORDER BY timestamp DESC")
    suspend fun musicHistory(): List<Play>
    @Query("SELECT COUNT(DISTINCT trackId) FROM Play") suspend fun uniqueTracks():Int
    // SQLite returns the JSON from the row with the single MAX aggregate.
    @Query("""SELECT CASE WHEN timestamp >= :today THEN 0 WHEN timestamp >= :yesterday THEN 1
              WHEN timestamp >= :monday THEN 2 ELSE 3 END AS section,
              MAX(timestamp) AS lastTime, SUM(CASE WHEN ms >= 30000 THEN 1 ELSE 0 END) AS hits, json
              FROM Play GROUP BY section,trackId ORDER BY lastTime DESC,trackId ASC LIMIT :amount""")
    suspend fun grouped(today:Long,yesterday:Long,monday:Long,amount:Int):List<HistoryGroup>
    @Upsert suspend fun play(item: Play)
    @Query("SELECT * FROM FavoriteCollection ORDER BY name") fun favorites(): Flow<List<FavoriteCollection>>
    @Query("SELECT EXISTS(SELECT 1 FROM FavoriteCollection WHERE id=:id AND kind=:kind AND source=:source)") suspend fun isFavorite(id: String, kind: String, source: String): Boolean
    @Upsert suspend fun favorite(value: FavoriteCollection)
    @Query("DELETE FROM FavoriteCollection WHERE id = :id AND kind = :kind AND source = :source")
    suspend fun unfavorite(id: String, kind: String, source: String)
    @Query("SELECT * FROM Follow ORDER BY name") fun follows(): Flow<List<Follow>>
    @Query("SELECT EXISTS(SELECT 1 FROM Follow WHERE id=:id)") suspend fun isFollowed(id: String): Boolean
    @Upsert suspend fun follow(item: Follow)
    @Query("DELETE FROM Follow WHERE id = :id") suspend fun unfollow(id: String)
    @Query("SELECT * FROM UserList ORDER BY title") fun lists(): Flow<List<UserList>>
    @Query("SELECT * FROM UserList WHERE id = :id") suspend fun list(id: String): UserList?
    @Upsert suspend fun list(value: UserList)
    @Query("DELETE FROM UserList WHERE id = :id") suspend fun deleteList(id: String)
    @Query("SELECT * FROM Member WHERE listId = :id ORDER BY added") fun members(id: String): Flow<List<Member>>
    @Query("SELECT MAX(added) FROM Member WHERE listId = :id") suspend fun lastMemberTime(id: String): Long?
    @Query("SELECT trackId, added FROM Member WHERE listId = :id ORDER BY added") suspend fun memberOrder(id: String): List<MemberOrder>
    @Upsert suspend fun syncMembers(values: List<Member>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addAll(values: List<Member>)
    @Query("SELECT * FROM Member") suspend fun membership(): List<Member>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(value: Member): Long
    @Query("SELECT * FROM Member WHERE listId = :listId AND trackId = :trackId") suspend fun member(listId: String, trackId: String): Member?
    @Query("DELETE FROM Member WHERE listId = :listId AND trackId = :trackId") suspend fun remove(listId: String, trackId: String)
    @Query("SELECT * FROM SearchEntry ORDER BY timestamp DESC LIMIT 30") fun queries(): Flow<List<SearchEntry>>
    @Upsert suspend fun query(item: SearchEntry)
    @Query("DELETE FROM SearchEntry") suspend fun clearQueries()
    @Query("DELETE FROM SearchEntry WHERE text IN (SELECT text FROM SearchEntry ORDER BY timestamp DESC LIMIT -1 OFFSET 30)") suspend fun pruneQueries()
    @Query("SELECT * FROM Video WHERE alias IN (:aliases) ORDER BY id IS NULL LIMIT 1") suspend fun video(aliases: List<String>): Video?
    @Query("SELECT * FROM Video") suspend fun videoMappings(): List<Video>
    @Upsert suspend fun videos(values: List<Video>)
    @Query("DELETE FROM Video WHERE alias IN (:aliases)") suspend fun deleteVideo(aliases: List<String>)
    @Query("SELECT * FROM Quota WHERE day = :day") suspend fun quota(day: String): Quota?
    @Upsert suspend fun quota(value: Quota)
    @Query("DELETE FROM Quota WHERE day < :day") suspend fun pruneQuota(day: String)
}

@Database(entities = [SavedTrack::class, Play::class, FavoriteCollection::class, Follow::class, UserList::class, Member::class, SearchEntry::class, Video::class, Quota::class], version = 2, autoMigrations = [AutoMigration(from=1,to=2)], exportSchema = true)
abstract class MusicDb : RoomDatabase() { abstract fun dao(): MusicDao }

private val Context.preferences by preferencesDataStore("settings")
@Singleton class Settings @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.preferences
    private val playback = context.getSharedPreferences("playback", Context.MODE_PRIVATE)

    fun episodePositions() = validBookmarks(playback.all)

    fun restorePositions(positions: Map<String, Long>) {
        val edit = playback.edit()
        validBookmarks(positions).forEach { (key, time) ->
            if (!playback.contains(key)) edit.putLong(key, time)
        }
        edit.apply()
    }
    private val googleLists = context.getSharedPreferences("google-imports", Context.MODE_PRIVATE)
    fun fromGoogle(id: String) = googleLists.getBoolean(id, false)
    fun rememberGoogle(id: String) { googleLists.edit().putBoolean(id,true).apply() }
    private val audioPrefs = context.getSharedPreferences("sound", Context.MODE_PRIVATE)
    private val profile = MutableStateFlow(SoundProfile(
        enabled = audioPrefs.getBoolean("equalizer", false),
        normalize = audioPrefs.getBoolean("normalize", false),
        levels = bandFrequencies.map { audioPrefs.getInt("band-$it", 0).coerceIn(-9, 9) }
    ))
    val sound = profile.asStateFlow()
    val compatibility = MutableStateFlow(false)
    fun adjustSound(value: SoundProfile, save: Boolean) {
        profile.value = value
        if (save) {
            val edit = audioPrefs.edit().putBoolean("equalizer", value.enabled).putBoolean("normalize", value.normalize)
            bandFrequencies.forEachIndexed { i, hz -> edit.putInt("band-$hz", value.levels[i]) }
            edit.apply()
        }
    }

    private val themeKey = stringPreferencesKey("theme")
    private val networkKey = androidx.datastore.preferences.core.booleanPreferencesKey("unmetered")
    val unmetered = store.data.map { it[networkKey] ?: false }
    suspend fun setUnmetered(value: Boolean) { store.edit { it[networkKey] = value } }
    private val originalKey = androidx.datastore.preferences.core.booleanPreferencesKey("sourceAudio")
    val originalAudio = store.data.map { it[originalKey] ?: false }
    suspend fun setOriginalAudio(value: Boolean) { store.edit { it[originalKey] = value } }
    private val motionKey = androidx.datastore.preferences.core.booleanPreferencesKey("reduceMotion")
    val reducedMotion = store.data.map { it[motionKey] ?: false }
    suspend fun reduceMotion(value: Boolean) { store.edit { it[motionKey] = value } }
    private val silenceKey = androidx.datastore.preferences.core.booleanPreferencesKey("skipSilence")
    val skipSilence = store.data.map { it[silenceKey] ?: false }
    suspend fun setSkipSilence(value: Boolean) { store.edit { it[silenceKey] = value } }
    // DataStore answers after the first frame. The mirror avoids opening with another theme's colours.
    private val look = context.getSharedPreferences("player-look", Context.MODE_PRIVATE)
    val lastTheme: String get() = look.getString("theme", null) ?: "Dinâmico"
    val theme = store.data.map { it[themeKey] ?: "Dinâmico" }.onEach {
        if (it != lastTheme) look.edit().putString("theme", it).apply()
    }
    suspend fun theme(value: String) { store.edit { it[themeKey] = value } }
}

data class Backup(
    val version: Int, val theme: String, val likes: List<SavedTrack>, val plays: List<Play>,
    val follows: List<Follow>, val lists: List<UserList>, val members: List<Member>, val queries: List<SearchEntry>,
    val favorites: List<FavoriteCollection> = emptyList(),
    val videos: List<Video> = emptyList(),
    val episodePositions: Map<String, Long> = emptyMap()
)

/** Metadata stays identical across playback checkpoints. Keep only the current history's entries. */
internal class ListeningHistory(private val decode: (String) -> Track?) {
    private val metadata = mutableMapOf<String, Track?>()

    fun read(rows: List<Play>): List<Listening> {
        val used = HashSet<String>()
        val events = rows.mapNotNull { row ->
            if (used.add(row.json) && !metadata.containsKey(row.json)) metadata[row.json] = decode(row.json)
            metadata[row.json]?.let { Listening(it, row.timestamp, row.ms) }
        }
        metadata.keys.retainAll(used)
        return events
    }
}

@Singleton class Library @Inject constructor(
    private val db: MusicDb, moshi: Moshi, private val settings: Settings
) {
    private val dao = db.dao()
    private val tracks = moshi.adapter(Track::class.java)
    private val backups = moshi.adapter(Backup::class.java)
    private val writeQueue = Channel<Play>(Channel.UNLIMITED)
    val writeErrors = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val likes = dao.likes().map { rows -> rows.mapNotNull { safeDecode(it.json) } }.flowOn(Dispatchers.Default)
    val plays = flow {
        val history = ListeningHistory(::safeDecode)
        dao.plays().collect { rows -> emit(history.read(rows)) }
    }.flowOn(Dispatchers.Default)
    private val historyRevision = MutableStateFlow(0L)
    // Listen for session changes and qualification at 30s, not every position write.
    internal val recommendationHistory = flow {
        val history = ListeningHistory(::safeDecode)
        historyRevision.collect { emit(history.read(dao.musicHistory())) }
    }.flowOn(Dispatchers.Default)
    val recent = historyRevision.map { ListeningHistory(::safeDecode).read(dao.recent()) }.flowOn(Dispatchers.Default)
    val uniqueTracks = historyRevision.map { dao.uniqueTracks() }
    internal fun grouped(dates:HistoryDates, limit:Int) = historyRevision.map {
        val raw = dao.grouped(dates.today, dates.yesterday, dates.monday, limit+1)
        val seen = hashSetOf<String>()
        val rows = raw.take(limit).mapNotNull { row ->
            val track = safeDecode(row.json) ?: return@mapNotNull null
            HistoryItem(track,row.section,row.lastTime,row.hits,seen.add(track.id))
        }
        HistoryPage(rows,raw.size>limit)
    }.flowOn(Dispatchers.Default)
    val follows = dao.follows()
    val favorites = dao.favorites()
    val playlists = dao.lists()
    val history = dao.queries()

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            var previous:Play? = null
            for (row in writeQueue) {
                try {
                    dao.play(row)
                    val last = previous
                    if (last == null || last.id != row.id || last.json != row.json || (last.ms < 30000 && row.ms >= 30000))
                        historyRevision.update { it+1 }
                    previous = row
                } catch (error: android.database.sqlite.SQLiteException) {
                    android.util.Log.e("Redento", "Falha ao salvar uma escuta", error)
                    writeErrors.tryEmit(Unit)
                }
            }
        }
    }

    internal fun encode(track: Track) = tracks.toJson(track)
    internal fun decode(json: String) = requireNotNull(tracks.fromJson(json))
    private fun safeDecode(json: String) = runCatching { decode(json) }.getOrNull()
    suspend fun saveMix(id: String, title: String, songs: List<Track>) = db.withTransaction {
        dao.list(UserList(id, title))
        dao.addAll(newPlaylistMembers(id, songs, dao.memberOrder(id), System.currentTimeMillis(), ::encode))
    }
    suspend fun importPlaylist(details: Details): String = db.withTransaction {
        val id = "import-" + details.collection.id
        dao.list(UserList(id, details.collection.name))
        dao.addAll(newPlaylistMembers(id, details.tracks, dao.memberOrder(id), System.currentTimeMillis(), ::encode))
        id
    }
    suspend fun applySync(details: Details, changes: com.redento.domain.PlaylistChanges, removeAbsent: Boolean) = db.withTransaction {
        val id = "import-" + details.collection.id
        check(dao.list(id) != null) { "A playlist foi excluída." }
        val existing = dao.memberOrder(id)
        check(existing.map { it.trackId } == changes.before) {
            "A playlist mudou desde a prévia. Sincronize novamente."
        }
        dao.list(UserList(id, details.collection.name))
        val synced = details.tracks + if (removeAbsent) emptyList() else changes.absent
        dao.syncMembers(newPlaylistMembers(id, synced, emptyList(), System.currentTimeMillis(), ::encode))
        if (removeAbsent) changes.absent.forEach { dao.remove(id, it.id) }
        id
    }
    fun record(id: String, track: Track, started: Long, ms: Long) {
        writeQueue.trySend(Play(id, track.id, track.artistId, track.genre, started, ms, encode(track)))
    }
    fun members(id: String) = dao.members(id).map { rows -> rows.mapNotNull { safeDecode(it.json) } }.flowOn(Dispatchers.Default)
    suspend fun playlist(id: String) = dao.list(id)
    suspend fun remember(query: String) = db.withTransaction {
        dao.query(SearchEntry(query, System.currentTimeMillis()))
        dao.pruneQueries()
    }
    suspend fun like(track: Track) = db.withTransaction {
        if (dao.isLiked(track.id)) dao.unlike(track.id)
        else dao.like(SavedTrack(track.id, encode(track)))
    }
    suspend fun favorite(collection: MusicCollection, source: String) = db.withTransaction {
        val key = collection.kind.name
        if (dao.isFavorite(collection.id, key, source)) {
            dao.unfavorite(collection.id, key, source)
        } else dao.favorite(FavoriteCollection(collection.id, key, source, collection.name, collection.art, collection.subtitle))
    }
    suspend fun follow(collection: MusicCollection) = db.withTransaction {
        if (dao.isFollowed(collection.id)) dao.unfollow(collection.id)
        else dao.follow(Follow(collection.id, collection.name, collection.art))
    }
    suspend fun newPlaylist(title: String): String {
        val id = java.util.UUID.randomUUID().toString()
        dao.list(UserList(id, title))
        return id
    }
    suspend fun renamePlaylist(id: String, title: String) = db.withTransaction {
        check(dao.list(id) != null) { "A playlist foi excluída." }
        dao.list(UserList(id, title))
    }
    /** False when the track was already there. */
    suspend fun addToPlaylist(id: String, track: Track): Boolean = db.withTransaction {
        val last = dao.lastMemberTime(id) ?: -1L
        dao.add(Member(id, track.id, maxOf(System.currentTimeMillis(), Math.incrementExact(last)), encode(track))) != -1L
    }
    /** Returns the removed row, which still holds its position in the list. */
    suspend fun removeFromPlaylist(id: String, track: Track): Member? = db.withTransaction {
        dao.member(id, track.id)?.also { dao.remove(id, track.id) }
    }
    suspend fun restoreMember(member: Member) = db.withTransaction {
        check(dao.list(member.listId) != null) { "A playlist foi excluída." }
        dao.add(member)
    }
    suspend fun clearSearches() = dao.clearQueries()
    suspend fun deletePlaylist(id: String) = dao.deleteList(id)

    suspend fun export(): String = db.withTransaction {
        backups.toJson(Backup(1, settings.theme.first(), dao.likes().first().asReversed(), dao.plays().first(),
            dao.follows().first(), dao.lists().first(), dao.membership(), dao.queries().first(),
            dao.favorites().first(), dao.videoMappings(), settings.episodePositions()))
    }

    suspend fun restore(input: okio.BufferedSource) {
        val backup = requireNotNull(backups.fromJson(input)) { "Arquivo JSON inválido." }
        require(backup.version == 1 && backup.theme in listOf("Claro", "Escuro", "Dinâmico", "OLED", "Material You", "Rosa")) { "Formato de backup incompatível." }
        (backup.likes.map { it.json } + backup.plays.map { it.json } + backup.members.map { it.json }).forEach(::decode)
        val now = System.currentTimeMillis()
        require(backup.plays.all { it.ms in 0..366L*86400000 && it.timestamp in 0..now }) { "Registro de escuta inválido." }
        val validKinds = Kind.entries.filter { it != Kind.TRACK }.map { it.name }
        require(backup.favorites.all { it.kind in validKinds && it.source in listOf("catalog", "mix", "daily", "personal") }) {
            "Coleção inválida no backup."
        }
        val aliases = Regex("(deezer:[0-9]+|isrc:[A-Z0-9-]+|spotify:track:[A-Za-z0-9]{22})")
        val videoId = Regex("[A-Za-z0-9_-]{11}")
        require(backup.videos.all {
            it.alias.matches(aliases) && when (it.result) {
                "found" -> it.id?.matches(videoId) == true
                "missing", "pending" -> it.id == null
                else -> false
            }
        }) { "Mapeamento de vídeos inválido." }
        db.withTransaction {
            backup.likes.forEach { dao.like(it) }
            val existing = dao.plays().first().associateBy { it.id }
            backup.plays.forEach { if (it.ms > (existing[it.id]?.ms ?: -1)) dao.play(it) }
            backup.favorites.forEach { dao.favorite(it) }
            backup.follows.forEach { dao.follow(it) }
            backup.lists.forEach { dao.list(it) }
            backup.members.forEach { dao.add(it) }
            backup.queries.forEach { dao.query(it) }
            dao.pruneQueries()
            val existingVideos = dao.videoMappings().associateBy { it.alias }
            dao.videos(backup.videos.filter { row ->
                val existingVideo = existingVideos[row.alias]
                existingVideo == null || (existingVideo.id == null && row.id != null)
            })
        }
        historyRevision.update { it+1 }
        settings.restorePositions(backup.episodePositions)
        settings.theme(backup.theme)
    }
}
