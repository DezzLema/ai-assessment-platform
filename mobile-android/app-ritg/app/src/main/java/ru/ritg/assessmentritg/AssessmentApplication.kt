package ru.ritg.assessmentritg

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ru.ritg.assessmentritg.data.bootstrap.DatabaseBootstrap
import javax.inject.Inject

@HiltAndroidApp
class AssessmentApplication : Application() {

    @Inject
    lateinit var databaseBootstrap: DatabaseBootstrap

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        databaseBootstrap.start(applicationScope)
    }
}
