package com.auramarker.translate.di

import android.content.Context
import androidx.room.Room
import com.auramarker.translate.data.local.AppDatabase
import com.auramarker.translate.data.local.ChatMessageDao
import com.auramarker.translate.data.ml.LanguageDetector
import com.auramarker.translate.data.ml.ModelDownloader
import com.auramarker.translate.data.ml.OnnxTranslationEngine
import com.auramarker.translate.data.ml.VoskModelDownloader
import com.auramarker.translate.data.ml.VoskSpeechManager
import com.auramarker.translate.data.ml.WhisperModelDownloader
import com.auramarker.translate.data.ml.WhisperSpeechManager
import com.auramarker.translate.data.repository.AsrModelRepositoryImpl
import com.auramarker.translate.data.repository.ChatRepositoryImpl
import com.auramarker.translate.data.repository.LanguageDetectionRepositoryImpl
import com.auramarker.translate.data.repository.TranslationRepositoryImpl
import com.auramarker.translate.domain.repository.AsrModelRepository
import com.auramarker.translate.domain.repository.ChatRepository
import com.auramarker.translate.domain.repository.LanguageDetectionRepository
import com.auramarker.translate.domain.repository.SpeechRecognizer
import com.auramarker.translate.domain.repository.TranslationRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "auratranslate.db",
        ).build()
    }

    @Provides
    @Singleton
    fun provideChatMessageDao(database: AppDatabase): ChatMessageDao {
        return database.chatMessageDao()
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun provideOnnxTranslationEngine(@ApplicationContext context: Context): OnnxTranslationEngine {
        return OnnxTranslationEngine(context)
    }

    @Provides
    @Singleton
    fun provideModelDownloader(
        @ApplicationContext context: Context,
        okHttpClient: OkHttpClient,
    ): ModelDownloader {
        return ModelDownloader(context, okHttpClient)
    }

    @Provides
    @Singleton
    fun provideLanguageDetector(): LanguageDetector {
        return LanguageDetector()
    }

    @Provides
    @Singleton
    fun provideVoskModelDownloader(
        @ApplicationContext context: Context,
        okHttpClient: OkHttpClient,
    ): VoskModelDownloader {
        return VoskModelDownloader(context, okHttpClient)
    }

    @Provides
    @Singleton
    fun provideVoskSpeechManager(
        @ApplicationContext context: Context,
        modelDownloader: VoskModelDownloader,
    ): VoskSpeechManager {
        return VoskSpeechManager(context, modelDownloader)
    }

    @Provides
    @Singleton
    fun provideWhisperModelDownloader(
        @ApplicationContext context: Context,
        okHttpClient: OkHttpClient,
    ): WhisperModelDownloader {
        return WhisperModelDownloader(context, okHttpClient)
    }

    @Provides
    @Singleton
    fun provideWhisperSpeechManager(
        @ApplicationContext context: Context,
        modelDownloader: WhisperModelDownloader,
    ): WhisperSpeechManager {
        return WhisperSpeechManager(context, modelDownloader)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindChatRepository(impl: ChatRepositoryImpl): ChatRepository

    @Binds
    @Singleton
    abstract fun bindTranslationRepository(impl: TranslationRepositoryImpl): TranslationRepository

    @Binds
    @Singleton
    abstract fun bindLanguageDetectionRepository(impl: LanguageDetectionRepositoryImpl): LanguageDetectionRepository

    @Binds
    @Singleton
    abstract fun bindSpeechRecognizer(impl: WhisperSpeechManager): SpeechRecognizer

    @Binds
    @Singleton
    abstract fun bindAsrModelRepository(impl: AsrModelRepositoryImpl): AsrModelRepository
}
