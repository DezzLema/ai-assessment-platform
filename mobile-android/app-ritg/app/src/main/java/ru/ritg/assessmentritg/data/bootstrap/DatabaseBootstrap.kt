package ru.ritg.assessmentritg.data.bootstrap

import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Наполняет БД до первого обращения интерфейса.
 * Экран входа ждёт [ready], иначе можно войти раньше появления администратора.
 */
@Singleton
class DatabaseBootstrap @Inject constructor(
    private val seeder: DatabaseSeeder
) {

    private val readyDeferred = CompletableDeferred<Unit>()
    private val started = AtomicBoolean(false)

    val ready: Deferred<Unit> get() = readyDeferred

    // Запускает наполнение БД один раз, повторные вызовы игнорируются.
    fun start(scope: CoroutineScope) {
        if (!started.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            try {
                seeder.ensureSeeded()
            } catch (e: Exception) {
                Log.e("DatabaseBootstrap", "Не удалось заполнить БД начальными данными", e)
            } finally {
                readyDeferred.complete(Unit)
            }
        }
    }
}
