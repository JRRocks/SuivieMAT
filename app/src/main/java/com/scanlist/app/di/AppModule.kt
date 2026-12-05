package com.scanlist.app.di

import android.content.Context
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.data.db.dao.ComparisonDao
import com.scanlist.app.data.db.dao.FolderDao
import com.scanlist.app.data.db.dao.MovementDao
import com.scanlist.app.data.db.dao.ShareDao
import com.scanlist.app.share.NearbyPhoneLink
import com.scanlist.app.share.PhoneLink
import com.scanlist.app.data.db.dao.RegexRuleDao
import com.scanlist.app.data.db.dao.ScanItemDao
import com.scanlist.app.update.UpdateRepository
import com.scanlist.app.update.UpdateSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): ScanListDatabase =
        ScanListDatabase.open(context)

    @Provides
    fun provideFolderDao(db: ScanListDatabase): FolderDao = db.folderDao()

    @Provides
    fun provideScanItemDao(db: ScanListDatabase): ScanItemDao = db.scanItemDao()

    @Provides
    fun provideRegexRuleDao(db: ScanListDatabase): RegexRuleDao = db.regexRuleDao()

    @Provides
    fun provideComparisonDao(db: ScanListDatabase): ComparisonDao = db.comparisonDao()

    @Provides
    fun provideMovementDao(db: ScanListDatabase): MovementDao = db.movementDao()

    @Provides
    fun provideShareDao(db: ScanListDatabase): ShareDao = db.shareDao()

    /** La liaison entre deux telephones : les services Google, sauf en test. */
    @Provides
    fun providePhoneLink(link: NearbyPhoneLink): PhoneLink = link

    @Provides
    fun provideUpdateSource(repository: UpdateRepository): UpdateSource = repository
}
