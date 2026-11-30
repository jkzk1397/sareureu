package com.capstone.pause.core.data.di

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.capstone.pause.core.common.AppClock
import com.capstone.pause.core.common.AppLog
import com.capstone.pause.core.common.ApplicationScope
import com.capstone.pause.core.common.Dispatcher
import com.capstone.pause.core.common.PauseDispatchers
import com.capstone.pause.core.common.ShiftableClock
import com.capstone.pause.core.data.insight.DefaultInsightRepository
import com.capstone.pause.core.data.insight.InsightRepository
import com.capstone.pause.core.data.monitoring.DataStoreMonitoringGapRepository
import com.capstone.pause.core.data.monitoring.MonitoringGapRepository
import com.capstone.pause.core.data.plan.PlanRepository
import com.capstone.pause.core.data.plan.PokeRepository
import com.capstone.pause.core.data.plan.RoomPlanRepository
import com.capstone.pause.core.data.plan.RoomPokeRepository
import com.capstone.pause.core.data.profile.ConsentRepository
import com.capstone.pause.core.data.profile.DataStoreProfileRepository
import com.capstone.pause.core.data.profile.ProfileRepository
import com.capstone.pause.core.data.session.RoomSessionRepository
import com.capstone.pause.core.data.session.SessionRepository
import com.capstone.pause.core.data.settings.DataStoreSettingsRepository
import com.capstone.pause.core.data.settings.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 설정 DataStore 한정자. 파일당 인스턴스 하나. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SettingsStore

/** 프로필·동의 DataStore 한정자. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ProfileStore

@Module
@InstallIn(SingletonComponent::class)
internal object DataProvidesModule {
    /** 실제 시계. 시연 모드의 발표용 시각 고정일 때만 시연 숏폼 동안 옮겨진다(`DemoController`). */
    @Provides
    @Singleton
    fun shiftableClock(): ShiftableClock = ShiftableClock(Clock.systemDefaultZone())

    @Provides
    @Singleton
    fun appClock(clock: ShiftableClock): AppClock = AppClock(clock)

    @Provides
    @Dispatcher(PauseDispatchers.IO)
    fun ioDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @Dispatcher(PauseDispatchers.DEFAULT)
    fun defaultDispatcher(): CoroutineDispatcher = Dispatchers.Default

    @Provides
    @Singleton
    @ApplicationScope
    fun applicationScope(@Dispatcher(PauseDispatchers.DEFAULT) dispatcher: CoroutineDispatcher): CoroutineScope =
        CoroutineScope(SupervisorJob() + dispatcher)

    @Provides
    @Singleton
    fun appLog(): AppLog = AndroidAppLog

    @Provides
    @Singleton
    @SettingsStore
    fun settingsStore(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = scope) {
        context.preferencesDataStoreFile("settings")
    }

    @Provides
    @Singleton
    @ProfileStore
    fun profileStore(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = scope) {
        context.preferencesDataStoreFile("profile")
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class DataBindsModule {
    @Binds
    abstract fun settingsRepository(impl: DataStoreSettingsRepository): SettingsRepository

    @Binds
    abstract fun profileRepository(impl: DataStoreProfileRepository): ProfileRepository

    @Binds
    abstract fun consentRepository(impl: DataStoreProfileRepository): ConsentRepository

    @Binds
    abstract fun sessionRepository(impl: RoomSessionRepository): SessionRepository

    @Binds
    abstract fun planRepository(impl: RoomPlanRepository): PlanRepository

    @Binds
    abstract fun pokeRepository(impl: RoomPokeRepository): PokeRepository

    @Binds
    abstract fun insightRepository(impl: DefaultInsightRepository): InsightRepository

    @Binds
    abstract fun monitoringGapRepository(impl: DataStoreMonitoringGapRepository): MonitoringGapRepository
}

/** android.util.Log로 남기는 [AppLog]. 개인정보를 넣지 않는다. */
private object AndroidAppLog : AppLog {
    override fun d(tag: String, message: String) {
        Log.d(tag, message)
    }

    override fun w(tag: String, message: String, throwable: Throwable?) {
        Log.w(tag, message, throwable)
    }

    override fun e(tag: String, message: String, throwable: Throwable?) {
        Log.e(tag, message, throwable)
    }
}
