package com.mangaflow.app

import android.app.Application
import coil.Coil
import com.mangaflow.app.data.download.ChapterDownloadManager
import com.mangaflow.app.data.local.AppPreferences
import com.mangaflow.app.data.local.MangaDatabase
import com.mangaflow.app.data.network.NetworkModule
import com.mangaflow.app.data.repository.MangaRepository
import com.mangaflow.app.data.source.SourceRegistry
import com.mangaflow.app.data.update.AppUpdateManager

class MangaFlowApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Coil.setImageLoader(container.networkModule.imageLoader)
    }
}

class AppContainer(application: Application) {
    val preferences = AppPreferences(application)
    val database = MangaDatabase.getInstance(application)
    val networkModule = NetworkModule(application, preferences)
    val sourceRegistry = SourceRegistry(networkModule.okHttpClient)
    val updateManager = AppUpdateManager(
        context = application,
        client = networkModule.okHttpClient,
        preferences = preferences
    )
    val downloadManager = ChapterDownloadManager(
        context = application,
        client = networkModule.okHttpClient,
        sourceRegistry = sourceRegistry,
        downloadDao = database.downloadDao(),
        libraryDao = database.libraryDao(),
        preferences = preferences
    )
    val repository = MangaRepository(
        preferences = preferences,
        sourceRegistry = sourceRegistry,
        downloadManager = downloadManager,
        cookieJar = networkModule.cookieJar,
        okHttpClient = networkModule.okHttpClient,
        libraryDao = database.libraryDao(),
        progressDao = database.progressDao(),
        downloadDao = database.downloadDao()
    )
}
