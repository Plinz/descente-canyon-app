package fr.descentecanyon.app.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import fr.descentecanyon.app.domain.repository.OfflineMapRepository
import fr.descentecanyon.app.map.offline.MapLibreOfflineMaps
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class OfflineMapModule {
    @Binds
    @Singleton
    abstract fun bindOfflineMapRepository(impl: MapLibreOfflineMaps): OfflineMapRepository
}
