package com.voxmotion.core.database

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): VoxMotionDatabase {
        return Room.databaseBuilder(
            context,
            VoxMotionDatabase::class.java,
            "voxmotion_studio.db"
        )
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides fun provideProjectDao(db: VoxMotionDatabase): ProjectDao = db.projectDao()
    @Provides fun provideSnapshotDao(db: VoxMotionDatabase): SnapshotDao = db.snapshotDao()
    @Provides fun provideFolderDao(db: VoxMotionDatabase): FolderDao = db.folderDao()
    @Provides fun provideAssetDao(db: VoxMotionDatabase): AssetDao = db.assetDao()
    @Provides fun provideExportJobDao(db: VoxMotionDatabase): ExportJobDao = db.exportJobDao()
}
