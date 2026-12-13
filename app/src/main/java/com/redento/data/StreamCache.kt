package com.redento.data

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.*
import androidx.media3.datasource.cache.*
import java.io.File

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object StreamCache {
    @Volatile private var instance:SimpleCache?=null
    @Synchronized fun factory(context:Context):DataSource.Factory {
        val app=context.applicationContext
        val cache=instance ?: SimpleCache(File(app.cacheDir,"streams-v1"),
            LeastRecentlyUsedCacheEvictor(128L*1024*1024),StandaloneDatabaseProvider(app)).also { instance=it }
        val http=DefaultHttpDataSource.Factory()
        val cached=CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(http)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DefaultDataSource.Factory(app,cached)
    }
    fun clear() { instance?.let { cache -> cache.keys.forEach { cache.removeResource(it) } } }
}
