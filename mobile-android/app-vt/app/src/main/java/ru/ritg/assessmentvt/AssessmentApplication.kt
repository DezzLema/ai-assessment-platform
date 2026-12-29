package ru.ritg.assessmentvt

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ru.ritg.assessmentvt.data.bootstrap.DatabaseBootstrap
import javax.inject.Inject

@HiltAndroidApp
class AssessmentApplication : Application() {

    @Inject
    lateinit var databaseBootstrap: DatabaseBootstrap

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Запускаем инициализацию БД в фоне, чтобы не тормозить старт.
    override fun onCreate() {
        super.onCreate()
        databaseBootstrap.start(applicationScope)
    }
}
