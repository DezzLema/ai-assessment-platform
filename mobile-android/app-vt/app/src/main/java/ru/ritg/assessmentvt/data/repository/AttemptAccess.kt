package ru.ritg.assessmentvt.data.repository

import ru.ritg.assessmentvt.data.local.AssessmentStatus

// Проверка доступа к тесту перед стартом попытки. Чистая функция без БД и времени,
// покрыта unit-тестами.
object AttemptAccess {

    // Окно доступа: значения теста с учётом индивидуального назначения.
    data class Window(
        val availableFrom: Long?,
        val availableUntil: Long?,
        val maxAttempts: Int?
    )

    enum class DenyReason {
        NOT_PUBLISHED,
        NOT_STARTED_YET,
        DEADLINE_PASSED,
        NO_ATTEMPTS_LEFT
    }

    sealed interface Decision {
        data object Allowed : Decision
        data class Denied(val reason: DenyReason) : Decision
    }

    // Можно ли начать попытку: окно доступа, лимит попыток и незакрытая попытка.
    fun check(
        status: AssessmentStatus,
        now: Long,
        usedAttempts: Int,
        window: Window
    ): Decision {
        if (status != AssessmentStatus.PUBLISHED) {
            return Decision.Denied(DenyReason.NOT_PUBLISHED)
        }
        window.availableFrom?.let { from ->
            if (now < from) return Decision.Denied(DenyReason.NOT_STARTED_YET)
        }
        window.availableUntil?.let { until ->
            if (now > until) return Decision.Denied(DenyReason.DEADLINE_PASSED)
        }
        window.maxAttempts?.let { limit ->
            if (usedAttempts >= limit) return Decision.Denied(DenyReason.NO_ATTEMPTS_LEFT)
        }
        return Decision.Allowed
    }

    // Дедлайн попытки: минимум из старт плюс длительность и дедлайна теста.
    fun expiresAt(startedAt: Long, durationMinutes: Int, availableUntil: Long?): Long {
        val byDuration = startedAt + durationMinutes.coerceAtLeast(1) * 60_000L
        return if (availableUntil != null) minOf(byDuration, availableUntil) else byDuration
    }
}
