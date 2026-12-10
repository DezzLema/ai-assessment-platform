<?php

namespace App\Exceptions;

use RuntimeException;

/**
 * Ожидаемая ошибка экзаменационного потока с машинным кодом.
 *
 * Веб-клиент получает `{message, code}`, мобильный — `{code, message, details}`.
 * Коды: window_closed, attempts_exhausted, no_questions, ai_unavailable,
 * already_completed, not_owner, attempt_expired.
 */
class ExamFlowException extends RuntimeException
{
    public function __construct(
        public readonly string $errorCode,
        string $message,
        public readonly int $status = 422
    ) {
        parent::__construct($message);
    }

    public static function windowClosed(string $message = 'Попытка недоступна: окно проведения закрыто.'): self
    {
        return new self('window_closed', $message);
    }

    public static function attemptsExhausted(string $message = 'Исчерпан лимит попыток по этому предмету.'): self
    {
        return new self('attempts_exhausted', $message);
    }

    public static function noQuestions(string $message = 'Для предмета нет вопросов, а материал не позволяет их подготовить.'): self
    {
        return new self('no_questions', $message);
    }

    public static function aiUnavailable(string $message = 'ИИ-сервис временно недоступен. Попробуйте позже.'): self
    {
        return new self('ai_unavailable', $message, 503);
    }

    public static function alreadyCompleted(string $message = 'Попытка уже завершена.'): self
    {
        return new self('already_completed', $message);
    }

    public static function attemptExpired(string $message = 'Время на попытку истекло.'): self
    {
        return new self('attempt_expired', $message);
    }
}
