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
 * Гарантирует, что БД наполнена до первого обращения интерфейса.
 *
 * Экран входа ждёт [ready]: иначе на первом запуске пользователь успел бы
 * нажать «Войти» до появления администратора и настроек.
 */
@Singleton
class DatabaseBootstrap @Inject constructor(
    private val seeder: DatabaseSeeder
) {

    private val readyDeferred = CompletableDeferred<Unit>()
    private val started = AtomicBoolean(false)

    val ready: Deferred<Unit> get() = readyDeferred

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
