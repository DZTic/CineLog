package com.example.di

import androidx.room.withTransaction
import com.example.data.*
import com.example.data.repository.BackupRepository
import com.example.data.repository.CustomListRepository
import com.example.data.repository.LogRepository
import com.example.data.repository.TransactionRunner
import com.example.data.repository.WatchlistRepository
import com.example.ui.CineViewModel
import com.example.ui.SharedViewModel
import com.example.ui.detail.DetailViewModel
import com.example.ui.discover.DiscoverViewModel
import com.example.ui.home.HomeViewModel
import com.example.ui.lists.ListsViewModel
import com.example.ui.log.LogViewModel
import com.example.ui.profile.ProfileViewModel
import com.example.ui.saga.SagaDetailViewModel
import com.example.ui.search.SearchViewModel
import com.example.ui.settings.SettingsViewModel
import com.example.ui.watchlist.WatchlistViewModel
import com.example.util.ConnectivityNetworkMonitor
import com.example.util.NetworkMonitor
import com.squareup.moshi.Moshi
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.module

val databaseModule = module {
    single { AppDatabase.getDatabase(androidContext()) }
    single { get<AppDatabase>().logDao() }
    single { get<AppDatabase>().watchlistDao() }
    single { get<AppDatabase>().customListDao() }
    single { get<AppDatabase>().seasonProgressDao() }
    single { get<AppDatabase>().collectionCacheDao() }
    single { get<AppDatabase>().sagaSizeDao() }
    single { get<AppDatabase>().titleMetaCacheDao() }
    single<TransactionRunner> {
        val db = get<AppDatabase>()
        val runner: TransactionRunner = { block -> db.withTransaction { block() } }
        runner
    }
    single { PreferenceManager(androidContext()) }
    single<NetworkMonitor> { ConnectivityNetworkMonitor(androidContext()) }
}

val networkModule = module {
    // Every model has a codegen adapter (@JsonClass(generateAdapter = true)),
    // so no reflective KotlinJsonAdapterFactory (and no kotlin-reflect) is needed.
    single<Moshi> { Moshi.Builder().build() }
}

val repositoryModule = module {
    single { LogRepository(logDao = get()) }
    single { WatchlistRepository(watchlistDao = get()) }
    single { CustomListRepository(customListDao = get()) }
    single {
        BackupRepository(
            logDao = get(),
            watchlistDao = get(),
            customListDao = get(),
            seasonProgressDao = get(),
            moshi = get(),
            transactionRunner = get()
        )
    }
    single {
        Repository(
            logDao = get(),
            watchlistDao = get(),
            customListDao = get(),
            seasonProgressDao = get(),
            collectionCacheDao = get(),
            sagaSizeDao = get(),
            titleMetaCacheDao = get(),
            preferenceManager = get(),
            context = androidContext(),
            moshi = get(),
            backupTransactionRunner = get()
        )
    }
}

val viewModelModule = module {
    viewModel { HomeViewModel(repository = get(), preferenceManager = get(), networkMonitor = get()) }
    viewModel { DiscoverViewModel(repository = get(), networkMonitor = get(), savedStateHandle = get()) }
    viewModel { SearchViewModel(repository = get(), preferenceManager = get()) }
    viewModel { WatchlistViewModel(repository = get(), preferenceManager = get()) }
    viewModel { ListsViewModel(repository = get()) }
    viewModel { ProfileViewModel(repository = get()) }
    viewModel { SettingsViewModel(preferenceManager = get(), repository = get()) }
    viewModel { DetailViewModel(repository = get(), preferenceManager = get()) }
    viewModel { SagaDetailViewModel(repository = get()) }
    viewModel { LogViewModel(repository = get()) }
    viewModel { SharedViewModel(repository = get()) }
    viewModel { CineViewModel(application = null, repository = get(), preferenceManager = get()) }
}

val appModules = listOf(databaseModule, networkModule, repositoryModule, viewModelModule)
