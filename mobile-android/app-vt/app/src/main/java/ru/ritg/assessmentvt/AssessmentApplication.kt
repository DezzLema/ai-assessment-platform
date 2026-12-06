package ru.ritg.assessmentvt

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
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

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        databaseBootstrap.start(applicationScope)
    }
}
