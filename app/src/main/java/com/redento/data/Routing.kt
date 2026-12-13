package com.redento.data

enum class Engine(val label:String) {
    AUTO("Automático"), INNER("InnerTube nativo"), PIPE("NewPipe"), MUSIC("ytmusicapi"),
    DLP("yt-dlp"), PIPED("Piped"), INVIDIOUS("Invidious"),
    YTJS("YouTube.js"), PYTUBE("PyTubeFix"), LAVALINK("Lavalink");
    val bridge get()=this==YTJS || this==PYTUBE || this==LAVALINK
    val audioSupported get()=!bridge && this!=MUSIC
    val server get() = this == PIPED || this == INVIDIOUS || bridge
}
enum class Quality(val label:String, val limit:Int) {
    SAVE("Economia",64), BALANCED("Equilibrada",128), BEST("Máxima",Int.MAX_VALUE)
}
internal fun <T> Iterable<T>.pickAudio(q:Quality, bitrate:(T)->Int):T? =
    filter { bitrate(it) in 1..q.limit }.maxByOrNull(bitrate) ?: minByOrNull(bitrate)

internal fun routes(mode:Engine, searching:Boolean, failed:Engine?=null):List<Engine> {
    val order = if(searching) listOf(Engine.INNER,Engine.PIPE,Engine.MUSIC,Engine.DLP)
        else listOf(Engine.PIPE,Engine.INNER,Engine.DLP)
    return (listOf(mode)+order).distinct().filter { it!=Engine.AUTO && it!=failed && (searching || it.audioSupported) }
}
internal fun serverOrigin(input:String):String? = runCatching {
    val uri=java.net.URI(input.trim())
    require(uri.scheme=="https" && !uri.host.isNullOrBlank() && uri.userInfo==null &&
        uri.query==null && uri.fragment==null && uri.path in listOf("","/"))
    "https://"+uri.rawAuthority
}.getOrNull()

internal class RouteHealth {
    private val until=mutableMapOf<Pair<Boolean,Engine>,Long>()
    @Synchronized fun result(search:Boolean,engine:Engine,ok:Boolean,now:Long, durationMs:Long=0){
        val key = search to engine
        when {
            !ok -> until[key] = now + 120_000L
            !search && durationMs >= 5000L -> until[key] = now + 60_000L
            else -> until.remove(key)
        }
    }
    @Synchronized fun order(mode:Engine,search:Boolean,failed:Engine?,now:Long):List<Engine> {
        val engines=routes(mode,search,failed)
        if(mode!=Engine.AUTO) return engines
        return engines.sortedBy { (until[search to it]?:0)>now }
    }
}

internal suspend fun <T> routeRequest(
    health: RouteHealth, mode: Engine, searching: Boolean, failed: Engine?, action: String,
    nowMs: () -> Long, log: (String, Engine, Long, Boolean) -> Unit, success: (Engine) -> Unit,
    block: suspend (Engine) -> T
): T {
    var problem:Throwable?=null
    for(engine in health.order(mode,searching,failed,nowMs())) {
        val start=nowMs()
        var cancelled=false
        var ok=false
        try {
            val result=block(engine)
            ok=true
            success(engine)
            return result
        } catch(e:kotlinx.coroutines.CancellationException) { cancelled=true; throw e }
        catch(e:Exception) {
            if(classifyDownloadFailure(e.message.orEmpty())==DownloadFailure.RATE_LIMIT) throw e
            problem=e
        } catch(e:LinkageError) { problem=e }
        finally {
            if(!cancelled) {
                val now=nowMs()
                health.result(searching,engine,ok,now,now-start)
                log(action,engine,now-start,ok)
            }
        }
    }
    throw SourcesExhausted(action, problem)
}
